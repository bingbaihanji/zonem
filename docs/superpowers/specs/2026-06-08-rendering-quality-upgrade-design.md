# 渲染质量升级设计文档

**日期：** 2026-06-08  
**范围：** 路线 A + MSAA 4x  
**目标：** 补全现有渲染管线的视觉短板，提升 glTF 模型的真实感，使后处理特效可默认开启

---

## 1. 背景与目标

项目已实现 PBR 渲染管线（Cook-Torrance BRDF + IBL）、后处理（SSAO / Bloom / FXAA / ACES Tonemap）和骨骼动画，但以下关键特性缺失或不完整：

- Assimp 已计算切线数据，着色器未使用 → 法线贴图无法工作
- `Material` 只有 `diffuseTexture`，glTF 的 metallicRoughness / AO / emissive 贴图被忽略
- 无多重采样抗锯齿，FXAA 对几何边缘效果有限
- Bloom 使用固定核高斯模糊，pass 数偏多
- SSAO 默认关闭，64 采样开销阻碍常态使用

**成功标准：** 加载含法线贴图的 glTF 模型后，表面细节、粗糙度变化、自发光均正确显示；几何边缘无明显锯齿；SSAO 在中低端显卡上默认开启不掉帧。

---

## 2. 架构总览

### 2.1 改动范围

```
model/
  Vertex.kt          ← 新增 tangent: Vector4f
  Material.kt        ← 新增 metallicRoughnessMap / aoMap / emissiveMap / emissiveFactor

graphics/
  GPUBuffer.kt       ← stride 48→64，新增 attrib location 4（tangent）

loader/
  GltfLoader.kt      ← 提取切线 + 4 类 PBR 贴图
  ObjLoader.kt 等    ← 补默认切线 (1,0,0,1)

renderer/
  pass/PBRPass.kt    ← 绑定新增 texture unit 4-7，上传 hasXxxMap uniform
  post/
    PostProcessPipeline.kt  ← 新增 msaaFBO + resolvedFBO，resolveToTexture()
    BloomEffect.kt          ← 替换为 Dual Kawase 算法（4 级 mip 链）
    SSAOEffect.kt           ← 半分辨率支持，采样数由 uniform 驱动
  Renderer.kt        ← 几何 pass 后触发 MSAA resolve

shaders/
  pbr.vert/frag      ← TBN 矩阵、4 类贴图采样
  phong_multi_light.vert/frag ← TBN 矩阵（Phong 模式同步受益）
  bloom_downsample.frag  ← 新建（替换 bloom_blur）
  bloom_upsample.frag    ← 新建

util/
  Config.kt          ← msaaSamples=4，ssaoEnabled=true，ssaoSamples=16，ssaoHalfRes=true
```

### 2.2 不变的部分

- 后处理乒乓 FBO 架构（A/B 双缓冲）保持不变，MSAA FBO 是在其前面新增的一级
- IBL 预计算流程、ShadowMap、视锥剔除、动画系统均不涉及
- Phong 模式（`usePBR = false`）：法线贴图同步支持，其余贴图类型忽略

---

## 3. Section 1：法线贴图

### 3.1 顶点格式变更

```
旧：position(3f) | normal(3f) | texCoord(2f) | color(4f)  = 12 floats = 48 bytes
新：position(3f) | normal(3f) | texCoord(2f) | color(4f) | tangent(4f) = 16 floats = 64 bytes
```

`tangent.w = ±1`（手性），副切线在着色器中重建：
```glsl
vec3 bitangent = cross(normal, tangent.xyz) * tangent.w;
```

### 3.2 Vertex.kt

```kotlin
data class Vertex(
    val position: Vector3f,
    val normal: Vector3f,
    val texCoord: Vector2f,
    val color: Vector4f,
    val tangent: Vector4f = Vector4f(1f, 0f, 0f, 1f)  // 新增
)
```

### 3.3 GPUBuffer.kt

```kotlin
// stride: 48 → 64
glVertexAttribPointer(0, 3, GL_FLOAT, false, 64, 0)   // position
glVertexAttribPointer(1, 3, GL_FLOAT, false, 64, 12)  // normal
glVertexAttribPointer(2, 2, GL_FLOAT, false, 64, 24)  // texCoord
glVertexAttribPointer(3, 4, GL_FLOAT, false, 64, 32)  // color
glVertexAttribPointer(4, 4, GL_FLOAT, false, 64, 48)  // tangent（新增）
glEnableVertexAttribArray(4)
```

### 3.4 GltfLoader.kt

```kotlin
// 从 AIMesh 提取切线
val t = mesh.mTangents()?.get(i) ?: AIVector3D.create()
val b = mesh.mBitangents()?.get(i) ?: AIVector3D.create()
val handedness = if (
    Vector3f(t.x(), t.y(), t.z())
        .cross(Vector3f(n.x(), n.y(), n.z()), Vector3f())
        .dot(Vector3f(b.x(), b.y(), b.z())) < 0f
) -1f else 1f
tangent = Vector4f(t.x(), t.y(), t.z(), handedness)
```

其他加载器（OBJ / PLY / STL / PCD）无切线数据，保留默认值 `(1,0,0,1)`。

### 3.5 着色器（pbr.vert）

```glsl
layout(location = 4) in vec4 aTangent;
out mat3 TBN;

void main() {
    vec3 T = normalize(vec3(model * vec4(aTangent.xyz, 0.0)));
    vec3 N = normalize(vec3(model * vec4(aNormal, 0.0)));
    T = normalize(T - dot(T, N) * N);  // Gram-Schmidt 正交化
    vec3 B = cross(N, T) * aTangent.w;
    TBN = mat3(T, B, N);
}
```

### 3.6 着色器（pbr.frag）

```glsl
uniform bool hasNormalMap;
uniform sampler2D normalMap;  // texture unit 4

vec3 N;
if (hasNormalMap) {
    vec3 n = texture(normalMap, texCoord).rgb * 2.0 - 1.0;
    N = normalize(TBN * n);
} else {
    N = normalize(TBN[2]);
}
```

### 3.7 Material.kt 新增字段

```kotlin
var normalMap: Texture? = null
```

### 3.8 PBRPass.kt 绑定

```kotlin
val hasNormal = mat.normalMap != null
shader.setUniform("hasNormalMap", hasNormal)
if (hasNormal) {
    glActiveTexture(GL_TEXTURE4)
    glBindTexture(GL_TEXTURE_2D, mat.normalMap!!.id)
    shader.setUniform("normalMap", 4)
}
```

---

## 4. Section 2：PBR 纹理完整化

### 4.1 Material.kt 新增字段

```kotlin
var metallicRoughnessMap: Texture? = null   // G=roughness, B=metallic（glTF 规范）
var aoMap: Texture? = null                  // R=AO
var emissiveMap: Texture? = null
var emissiveFactor: Vector3f = Vector3f(1f, 1f, 1f)
```

### 4.2 Texture Unit 分配

| Unit | 用途 |
|------|------|
| 0 | baseColor / diffuse |
| 1 | irradianceMap（IBL）|
| 2 | prefilterMap（IBL）|
| 3 | brdfLUT |
| 4 | normalMap |
| 5 | metallicRoughnessMap |
| 6 | aoMap |
| 7 | emissiveMap |
| 8 | shadowMap |

### 4.3 GltfLoader.kt 提取逻辑

```kotlin
aiMaterial.mTextures()?.let { textures ->
    // baseColor: aiTextureType_DIFFUSE 或 aiTextureType_BASE_COLOR
    // metallicRoughness: aiTextureType_UNKNOWN (glTF 规范)
    // ao: aiTextureType_LIGHTMAP
    // emissive: aiTextureType_EMISSIVE
    // normal: aiTextureType_NORMALS
}
// emissiveFactor 从 AI_MATKEY_COLOR_EMISSIVE 读取
```

### 4.4 pbr.frag 修改

```glsl
// MetallicRoughness
vec2 mr = hasMetallicRoughnessMap
    ? texture(metallicRoughnessMap, texCoord).gb
    : vec2(material.roughness, material.metallic);
float roughness = clamp(mr.x, 0.04, 1.0);
float metallic  = clamp(mr.y, 0.0,  1.0);

// AO
float ao = hasAoMap ? texture(aoMap, texCoord).r : 1.0;

// Emissive
vec3 emissive = hasEmissiveMap
    ? texture(emissiveMap, texCoord).rgb * emissiveFactor
    : material.emissiveColor * emissiveIntensity;

// 最终输出加上 emissive
fragColor = vec4(color + emissive, alpha);
```

---

## 5. Section 3：MSAA 4x

### 5.1 FBO 架构

```
几何渲染阶段：
  glBindFramebuffer(msaaFBO)
  → 渲染所有不透明/半透明物体、辅助线、Gizmo

Resolve：
  glBlitFramebuffer(msaaFBO → resolvedFBO)  // color + depth

后处理阶段：
  PostProcessPipeline 输入 resolvedFBO 的 color texture

后处理关闭时：
  glBlitFramebuffer(msaaFBO → default FBO 0)
```

### 5.2 PostProcessPipeline.kt 新增成员

```kotlin
private var msaaFBO = 0
private var msaaColorRBO = 0   // Renderbuffer（不需要纹理采样）
private var msaaDepthRBO = 0

// resolvedFBO 复用现有 sceneFBO（已有 color texture + depth texture）

fun buildMsaaFbo(width: Int, height: Int, samples: Int) {
    msaaFBO = glGenFramebuffers()
    glBindFramebuffer(GL_FRAMEBUFFER, msaaFBO)

    msaaColorRBO = glGenRenderbuffers()
    glBindRenderbuffer(GL_RENDERBUFFER, msaaColorRBO)
    glRenderbufferStorageMultisample(GL_RENDERBUFFER, samples, GL_RGBA16F, width, height)
    glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, msaaColorRBO)

    msaaDepthRBO = glGenRenderbuffers()
    glBindRenderbuffer(GL_RENDERBUFFER, msaaDepthRBO)
    glRenderbufferStorageMultisample(GL_RENDERBUFFER, samples, GL_DEPTH24_STENCIL8, width, height)
    glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_STENCIL_ATTACHMENT, GL_RENDERBUFFER, msaaDepthRBO)
}

fun resolveToSceneFbo(width: Int, height: Int) {
    glBindFramebuffer(GL_READ_FRAMEBUFFER, msaaFBO)
    glBindFramebuffer(GL_DRAW_FRAMEBUFFER, sceneFBO)
    glBlitFramebuffer(0, 0, width, height, 0, 0, width, height,
        GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT, GL_NEAREST)
}
```

### 5.3 Config.kt

```kotlin
var msaaSamples: Int = 4   // 0=关闭, 2, 4, 8
```

### 5.4 Renderer.kt 改动点

```kotlin
// 帧开始：绑定 MSAA FBO（若启用）
val targetFbo = if (config.msaaSamples > 0 && postProcessing) pipeline.msaaFBO else pipeline.sceneFBO

// 几何 pass 结束后，resolve
if (config.msaaSamples > 0 && postProcessing) {
    pipeline.resolveToSceneFbo(width, height)
}
```

### 5.5 资源释放

`msaaFBO` / `msaaColorRBO` / `msaaDepthRBO` 在 resize 和 dispose 时需要 `glDeleteFramebuffers` / `glDeleteRenderbuffers`。

---

## 6. Section 4：Dual Kawase Bloom + SSAO 优化

### 6.1 Dual Kawase Bloom

**算法流程：**
```
亮度提取（bloom_extract.frag，不变）→ 阈值图（halfRes）

降采样链（bloom_downsample.frag）：
  halfRes → 1/4 → 1/8 → 1/16 → 1/32

升采样链（bloom_upsample.frag）：
  1/32 → 1/16 → 1/8 → 1/4 → halfRes

合成（bloom_composite.frag，不变）：原图 + 升采样结果 × bloomStrength
```

**bloom_downsample.frag（13-tap，UE4 方案）：**
```glsl
uniform sampler2D srcTexture;
uniform vec2 srcTexelSize;

vec3 Sample(vec2 uv) { return texture(srcTexture, uv).rgb; }

void main() {
    vec2 uv = texCoord;
    vec2 ts = srcTexelSize;
    // 中心 + 4 角 + 4 边中点 + 4 角间点
    vec3 a = Sample(uv + vec2(-2,-2)*ts);
    vec3 b = Sample(uv + vec2( 0,-2)*ts);
    vec3 c = Sample(uv + vec2( 2,-2)*ts);
    vec3 d = Sample(uv + vec2(-1,-1)*ts);
    vec3 e = Sample(uv + vec2( 1,-1)*ts);
    vec3 f = Sample(uv + vec2(-2, 0)*ts);
    vec3 g = Sample(uv);
    vec3 h = Sample(uv + vec2( 2, 0)*ts);
    vec3 i = Sample(uv + vec2(-1, 1)*ts);
    vec3 j = Sample(uv + vec2( 1, 1)*ts);
    vec3 k = Sample(uv + vec2(-2, 2)*ts);
    vec3 l = Sample(uv + vec2( 0, 2)*ts);
    vec3 m = Sample(uv + vec2( 2, 2)*ts);

    fragColor = vec4(
        g * 0.125
        + (a+c+k+m) * 0.03125
        + (b+d+f+h+i+j+l) * 0.0625
        + (e) * 0.125,
        1.0);
}
```

**bloom_upsample.frag（3×3 tent 滤波）：**
```glsl
uniform float filterRadius;

void main() {
    vec2 ts = srcTexelSize * filterRadius;
    vec3 a = Sample(uv + vec2(-1, 1)*ts);
    vec3 b = Sample(uv + vec2( 0, 1)*ts);
    // ...共 9 采样
    fragColor = vec4(((a+c+g+i)*1.0 + (b+d+f+h)*2.0 + e*4.0) / 16.0, 1.0);
}
```

**BloomEffect.kt：**
- 新建 4 级降采样 FBO 数组（每级半分辨率）
- `render()` 先降采样链，再升采样链，最后合成
- resize 时重建 FBO 数组

### 6.2 SSAO 优化

**Config.kt 默认值变更：**
```kotlin
var ssaoEnabled:   Boolean = true   // false → true
var ssaoSamples:   Int     = 16     // 64 → 16
var ssaoHalfRes:   Boolean = true   // 新增
```

**SSAOEffect.kt：**
```kotlin
// ssaoHalfRes = true 时，SSAO pass 和 blur pass 都在半分辨率 FBO 上执行
// 最终后处理合成时 sampler 双线性插值自动上采样
val ssaoWidth  = if (config.ssaoHalfRes) width  / 2 else width
val ssaoHeight = if (config.ssaoHalfRes) height / 2 else height
// ssaoFBO 和 ssaoBlurFBO 均用 ssaoWidth × ssaoHeight 重建（resize 时同步）
```

**ssao.frag：**
```glsl
uniform int   uSamples;   // 由 ssaoSamples 驱动，最大 64
for (int i = 0; i < uSamples; i++) { ... }
```

---

## 7. 实现顺序与依赖

```
Step 1: Vertex.kt + GPUBuffer.kt（顶点格式，基础依赖）
        → 所有后续着色器和加载器变更的前提

Step 2: GltfLoader.kt（提取切线 + PBR 贴图）
        → 依赖 Step 1（Vertex 格式）和 Material.kt 新字段

Step 3: 着色器更新（pbr.vert/frag, phong_multi_light.vert/frag）
        → 依赖 Step 1（顶点属性布局）

Step 4: PBRPass.kt（绑定新增贴图）
        → 依赖 Step 2 + Step 3

Step 5: PostProcessPipeline.kt + Renderer.kt（MSAA FBO）
        → 独立，不依赖 Step 1-4

Step 6: BloomEffect.kt + 新建 bloom_downsample/upsample.frag
        → 独立

Step 7: SSAOEffect.kt + Config.kt 默认值
        → 独立

Step 8: ObjLoader 等其他加载器（补默认切线）
        → 依赖 Step 1
```

**Steps 5/6/7 可并行。Steps 1→2→3→4 必须串行。**

---

## 8. 测试要点

| 测试项 | 验证方式 |
|-------|---------|
| 法线贴图 | 加载含 normalMap 的 glTF（如 DamagedHelmet），对比开关效果 |
| PBR 贴图 | 加载 metallic=1.0 的 glTF 球，检查高光随 roughness 变化 |
| MSAA | 放大几何边缘截图，对比 msaaSamples=0 vs 4 |
| Bloom | 高自发光材质下检查泛光扩散范围和无闪烁 |
| SSAO | 模型接触地面处应有接触阴影，半分辨率下无明显分辨率边界 |
| 回归 | Phong 模式（usePBR=false）下所有已有功能正常 |
| 内存 | 加载/卸载模型 10 次，检查 VRAM 无泄漏（新增 Texture dispose） |
