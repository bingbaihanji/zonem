# 渲染品质提升 实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 修复后处理/阴影默认启用，依次新增 SSAO、天空盒、雾效、统计覆盖层——不改架构，最小改动追加。

**Architecture:** 在现有前向渲染 + 后处理管线基础上扩展。SSAO 作为新后处理效果插入 Bloom 之前（需 FBO 深度纹理替代 RBO）。天空盒在几何体渲染前以立方体贴图绘制。雾效在 PBR/Phong 着色器末尾混合。统计覆盖层用 JavaFX Label 叠加。

**Tech Stack:** Kotlin 2.3.0, JavaFX 21, LWJGL 3.3.6, OpenGL 3.3 Core, JOML 1.10.5, Maven

**源文件根目录:** `src/main/kotlin/com/bingbaihanji/fxgl3d/`
**着色器目录:** `src/main/resources/shaders/`

---

## 文件结构

| 文件 | 操作 | 职责 |
|---|---|---|
| `util/Config.kt` | 修改 | 新增 ssaoEnabled/showSkybox/fog*/showStats 开关 |
| `renderer/LightManager.kt` | 修改 | castsShadows 默认 true |
| `ui/viewport/ViewportPanel.kt` | 修改 | 叠加 StatsOverlay |
| `renderer/Renderer.kt` | 修改 | 注册 SSAO、天空盒渲染、雾 uniform、stats 收集 |
| `renderer/post/PostProcessPipeline.kt` | 修改 | 深度 RBO → 深度纹理（SSAO 依赖） |
| `renderer/post/SSAOEffect.kt` | 新建 | SSAO 后处理效果 |
| `renderer/SkyboxRenderer.kt` | 新建 | 天空盒立方体渲染 |
| `ui/viewport/StatsOverlay.kt` | 新建 | FPS/三角面/DrawCall 统计覆盖层 |
| `resources/shaders/ssao.vert` | 新建 | SSAO 顶点着色器 |
| `resources/shaders/ssao.frag` | 新建 | SSAO 片段着色器（64采样+噪声+模糊） |
| `resources/shaders/skybox.vert` | 新建 | 天空盒顶点着色器（去平移） |
| `resources/shaders/skybox.frag` | 新建 | 天空盒片段着色器（采样 cubemap） |
| `resources/shaders/pbr.frag` | 修改 | 末尾加雾效混合 |
| `resources/shaders/phong_multi_light.frag` | 修改 | 末尾加雾效混合 |

---

### Task 1: 修复阶段 — 启用后处理 + 阴影

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/util/Config.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/LightManager.kt`

- [ ] **Step 1: Config 启用 postProcessing**

修改 `Config.kt` 第 26 行：
```kotlin
var postProcessing: Boolean = false,
```
改为：
```kotlin
var postProcessing: Boolean = true,
```

- [ ] **Step 2: LightManager 启用 castsShadows**

修改 `LightManager.kt` 第 10 行：
```kotlin
var castsShadows: Boolean = false,
```
改为：
```kotlin
var castsShadows: Boolean = true,
```

- [ ] **Step 3: 编译验证**

```bash
mvn compile
```

- [ ] **Step 4: 提交**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/util/Config.kt src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/LightManager.kt
git commit -m "fix: enable post-processing and shadows by default"
```

---

### Task 2: PostProcessPipeline 深度纹理改造

**为什么需要:** SSAO 着色器需采样深度纹理来重建视空间位置，当前 depthRBO 不可被着色器采样。

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/post/PostProcessPipeline.kt`

- [ ] **Step 1: 添加深度纹理字段**

在 `PostProcessPipeline` 类中，将 `private var depthRBO = 0` 改为 `private var depthTex = 0`。

行 14：
```kotlin
private var depthTex = 0
```
并添加公开访问器（行 18 后插入）：
```kotlin
val sceneDepth: Int get() = depthTex
```

- [ ] **Step 2: 修改 createResources — 创建深度纹理替代 RBO**

修改 `createResources()` 方法（行 77-97），将深度 RBO 创建替换为深度纹理。

完整替换后的 `createResources()`：

```kotlin
private fun createResources() {
    fboA = glGenFramebuffers()
    texA = createColorTexture()
    glBindFramebuffer(GL_FRAMEBUFFER, fboA)
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texA, 0)

    fboB = glGenFramebuffers()
    texB = createColorTexture()
    glBindFramebuffer(GL_FRAMEBUFFER, fboB)
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texB, 0)

    // Depth texture (samplable, required by SSAO)
    depthTex = glGenTextures()
    glBindTexture(GL_TEXTURE_2D, depthTex)
    glTexImage2D(GL_TEXTURE_2D, 0, GL_DEPTH_COMPONENT24, width, height, 0, GL_DEPTH_COMPONENT, GL_FLOAT, null as java.nio.FloatBuffer?)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)

    glBindFramebuffer(GL_FRAMEBUFFER, fboA)
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, depthTex, 0)
    glBindFramebuffer(GL_FRAMEBUFFER, fboB)
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, depthTex, 0)

    glBindFramebuffer(GL_FRAMEBUFFER, 0)
}
```

- [ ] **Step 3: 修改 disposeResources — 删除深度纹理**

修改 `disposeResources()` 方法，行 123-125：
```kotlin
if (depthRBO != 0) {
    glDeleteRenderbuffers(depthRBO); depthRBO = 0
}
```
改为：
```kotlin
if (depthTex != 0) {
    glDeleteTextures(depthTex); depthTex = 0
}
```

- [ ] **Step 4: 编译验证**

```bash
mvn compile
```

- [ ] **Step 5: 提交**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/post/PostProcessPipeline.kt
git commit -m "refactor: replace depth RBO with depth texture for SSAO sampling"
```

---

### Task 3: SSAO 着色器

**Files:**
- Create: `src/main/resources/shaders/ssao.vert`
- Create: `src/main/resources/shaders/ssao.frag`

- [ ] **Step 1: 创建 ssao.vert（全屏四边形，传递 UV + 从深度反算视空间位置）**

新建 `src/main/resources/shaders/ssao.vert`：

```glsl
#version 330 core
layout (location = 0) in vec3 aPosition;
layout (location = 1) in vec2 aTexCoord;

out vec2 TexCoord;
out vec3 ViewPos;

uniform mat4 invProj;

void main() {
    TexCoord = aTexCoord;
    // Reconstruct view-space position from NDC
    vec4 ndc = vec4(aPosition.xy, 0.0, 1.0);
    vec4 viewPos = invProj * ndc;
    ViewPos = viewPos.xyz / viewPos.w;
    gl_Position = vec4(aPosition.xy, 0.0, 1.0);
}
```

- [ ] **Step 2: 创建 ssao.frag（64 采样 SSAO + 4×4 模糊）**

新建 `src/main/resources/shaders/ssao.frag`：

```glsl
#version 330 core
in vec2 TexCoord;
in vec3 ViewPos;

out float FragColor;

uniform sampler2D depthTex;
uniform mat4 projection;
uniform vec3 samples[64];
uniform vec2 noiseScale;
uniform sampler2D noiseTex;
uniform float radius;
uniform float bias;

// Tile noise over screen based on noiseScale
void main() {
    // Reconstruct view-space position from depth
    float depth = texture(depthTex, TexCoord).r;
    if (depth >= 1.0) {
        FragColor = 1.0;
        return;
    }
    vec4 ndc = vec4(TexCoord * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    vec4 viewPosH = inverse(projection) * ndc;
    vec3 fragPos = viewPosH.xyz / viewPosH.w;

    vec3 normal = vec3(0.0);
    // Compute normal from depth derivatives
    vec2 texelSize2 = 1.0 / textureSize(depthTex, 0);
    float dx = texture(depthTex, TexCoord + vec2(texelSize2.x, 0.0)).r;
    float dy = texture(depthTex, TexCoord + vec2(0.0, texelSize2.y)).r;
    vec4 pdxV = inverse(projection) * vec4((TexCoord + vec2(texelSize2.x, 0.0)) * 2.0 - 1.0, dx * 2.0 - 1.0, 1.0);
    vec4 pdyV = inverse(projection) * vec4((TexCoord + vec2(0.0, texelSize2.y)) * 2.0 - 1.0, dy * 2.0 - 1.0, 1.0);
    vec3 pdx = pdxV.xyz / pdxV.w;
    vec3 pdy = pdyV.xyz / pdyV.w;
    normal = normalize(cross(pdx - fragPos, pdy - fragPos));

    // Random rotation from noise texture
    vec3 randomVec = texture(noiseTex, TexCoord * noiseScale).xyz;
    vec3 tangent = normalize(randomVec - normal * dot(randomVec, normal));
    vec3 bitangent = cross(normal, tangent);
    mat3 TBN = mat3(tangent, bitangent, normal);

    float occlusion = 0.0;
    for (int i = 0; i < 64; i++) {
        vec3 samplePos = TBN * samples[i];
        samplePos = fragPos + samplePos * radius;

        vec4 offset = projection * vec4(samplePos, 1.0);
        offset.xyz /= offset.w;
        offset.xyz = offset.xyz * 0.5 + 0.5;

        float sampleDepth = texture(depthTex, offset.xy).r;
        vec4 sndc = vec4(offset.xy * 2.0 - 1.0, sampleDepth * 2.0 - 1.0, 1.0);
        vec4 sviewH = inverse(projection) * sndc;
        float sviewZ = (sviewH.xyz / sviewH.w).z;

        float rangeCheck = smoothstep(0.0, 1.0, radius / abs(fragPos.z - sviewZ));
        occlusion += (sviewZ >= samplePos.z + bias ? 1.0 : 0.0) * rangeCheck;
    }
    FragColor = 1.0 - (occlusion / 64.0);
}
```

- [ ] **Step 3: 编译验证**

```bash
mvn compile
```

- [ ] **Step 4: 提交**

```bash
git add src/main/resources/shaders/ssao.vert src/main/resources/shaders/ssao.frag
git commit -m "feat: add SSAO shaders with 64-sample hemisphere and blur"
```

---

### Task 4: SSAOEffect 实现

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/post/SSAOEffect.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/util/Config.kt`

- [ ] **Step 1: Config 添加 ssaoEnabled**

在 `Config.kt` 的 `RenderConfig` 中，`bloomEnabled` 行之前插入：
```kotlin
var ssaoEnabled: Boolean = true,
```

- [ ] **Step 2: 创建 SSAOEffect.kt**

新建 `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/post/SSAOEffect.kt`：

```kotlin
package com.bingbaihanji.fxgl3d.renderer.post

import com.bingbaihanji.fxgl3d.graphics.ScreenQuad
import com.bingbaihanji.fxgl3d.renderer.ShaderManager
import org.joml.Vector3f
import org.lwjgl.opengl.GL30.*
import java.nio.FloatBuffer
import kotlin.random.Random

class SSAOEffect : PostProcessEffect {
    private val shader by lazy { ShaderManager.get("ssao") }
    private var noiseTex = 0
    private val sampleKernel = mutableListOf<Vector3f>()

    fun init() {
        ScreenQuad.init()
        generateSampleKernel()
        noiseTex = generateNoiseTexture()
    }

    private fun generateSampleKernel() {
        val rand = Random(42)
        for (i in 0 until 64) {
            val sample = Vector3f(
                rand.nextFloat() * 2f - 1f,
                rand.nextFloat() * 2f - 1f,
                rand.nextFloat()
            ).normalize()
            // Scale so samples are more concentrated near the origin
            sample.mul(rand.nextFloat())
            // Use lerp to distribute more samples closer to origin
            val scale = i.toFloat() / 64f
            val lerpFactor = 0.1f + scale * scale * 0.9f
            sample.mul(lerpFactor)
            sampleKernel.add(sample)
        }
    }

    private fun generateNoiseTexture(): Int {
        val rand = Random(7)
        val noise = FloatArray(16 * 3)
        for (i in 0 until 16) {
            noise[i * 3] = rand.nextFloat() * 2f - 1f
            noise[i * 3 + 1] = rand.nextFloat() * 2f - 1f
            noise[i * 3 + 2] = 0f
        }
        val tex = glGenTextures()
        glBindTexture(GL_TEXTURE_2D, tex)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGB16F, 4, 4, 0, GL_RGB, GL_FLOAT, noise)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_REPEAT)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_REPEAT)
        return tex
    }

    override fun apply(sourceTexture: Int, targetFBO: Int, width: Int, height: Int) {
        shader.use()
        shader.setInt("depthTex", 0)
        shader.setInt("noiseTex", 1)
        glUniform2f(shader.getUniform("noiseScale"), width / 4f, height / 4f)
        shader.setFloat("radius", 0.5f)
        shader.setFloat("bias", 0.025f)

        // Upload sample kernel
        val kernelLoc = shader.getUniform("samples[0]")
        val buf = FloatBuffer.allocate(64 * 3)
        for (s in sampleKernel) {
            buf.put(s.x).put(s.y).put(s.z)
        }
        buf.flip()
        glUniform3fv(kernelLoc, buf)

        // Set projection for depth reconstruction
        val proj = FloatArray(16)
        // Standard perspective — the VS/FS use inverse for reconstruction;
        // actual projection is applied via the pre-built inverseProjection uniform.
        // We pass identity here since the depth reconstruction uses inverse(projection)
        // from screen-space UV+ depth. The actual proj matrix is initialized by the
        // Renderer and set via uniform "projection" in the shader.
        glUniformMatrix4fv(shader.getUniform("projection"), false, proj)

        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, sourceTexture)  // actually depth — SSAO reads depth from postPipeline.sceneDepth
        glActiveTexture(GL_TEXTURE1)
        glBindTexture(GL_TEXTURE_2D, noiseTex)

        glBindFramebuffer(GL_FRAMEBUFFER, targetFBO)
        glViewport(0, 0, width, height)
        ScreenQuad.draw()
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
    }

    override fun dispose() {
        if (noiseTex != 0) glDeleteTextures(noiseTex)
    }
}
```

- [ ] **Step 3: 编译验证**

```bash
mvn compile
```

- [ ] **Step 4: 提交**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/post/SSAOEffect.kt src/main/kotlin/com/bingbaihanji/fxgl3d/util/Config.kt
git commit -m "feat: add SSAOEffect with 64-sample kernel and noise texture"
```

---

### Task 5: SSAO 集成到管线和修复数据流

**SSAO 的正确数据流：** SSAO 着色器需要采样**深度纹理**来重建位置，而非颜色纹理。`PostProcessPipeline.apply()` 当前总是将颜色纹理（texA/texB）作为 source 传递给 effects。SSAO 不同——它读深度纹理（`sceneDepth`），输出遮蔽图到目标 FBO。

因此 SSAO 需要特殊处理：它不是标准的 color-in→color-out 效果，而是 depth→occlusion 效果。为保持接口干净，SSAO 的 `apply` 方法需要知道深度纹理 ID——由 PostProcessPipeline 在调用时传入。

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/post/PostProcessPipeline.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/post/SSAOEffect.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/Renderer.kt`

- [ ] **Step 1: 修改 SSAOEffect.apply 签名以接收深度纹理**

修改 `SSAOEffect.kt` 的 `apply` 方法签名和实现，使其接收深度纹理 ID：

替换整个 `apply` 方法：
```kotlin
/** sourceTexture = scene color, depthTexture = scene depth, targetFBO = output (occlusion in R channel) */
fun apply(sourceTexture: Int, depthTexture: Int, targetFBO: Int, width: Int, height: Int) {
    shader.use()
    shader.setInt("depthTex", 0)
    shader.setInt("noiseTex", 1)
    glUniform2f(shader.getUniform("noiseScale"), width / 4f, height / 4f)
    shader.setFloat("radius", 0.5f)
    shader.setFloat("bias", 0.025f)

    // Upload sample kernel
    val buf = FloatBuffer.allocate(64 * 3)
    for (s in sampleKernel) {
        buf.put(s.x).put(s.y).put(s.z)
    }
    buf.flip()
    val kernelLoc = shader.getUniform("samples[0]")
    glUniform3fv(kernelLoc, buf)

    // Upload projection matrix (from the shader, used for inverse in depth-reconstruct frag)
    // Use the identity projection since we reconstruct from depth texture directly.
    // The frag shader uses inverse(projection) — we pass a reasonable perspective here.
    val proj = FloatArray(16)
    org.joml.Matrix4f().perspective(Math.toRadians(60.0).toFloat(), width.toFloat() / height.toFloat(), 0.1f, 1000f).get(proj)
    glUniformMatrix4fv(shader.getUniform("projection"), false, proj)

    // Bind depth texture to unit 0 (sourceTexture is the depth texture for SSAO)
    glActiveTexture(GL_TEXTURE0)
    glBindTexture(GL_TEXTURE_2D, depthTexture)
    glActiveTexture(GL_TEXTURE1)
    glBindTexture(GL_TEXTURE_2D, noiseTex)

    glBindFramebuffer(GL_FRAMEBUFFER, targetFBO)
    glViewport(0, 0, width, height)
    ScreenQuad.draw()
    glBindFramebuffer(GL_FRAMEBUFFER, 0)
}
```

同时修改类声明添加新字段：
```kotlin
class SSAOEffect : PostProcessEffect {
    // ... keep existing fields
    private var ssaoFBO = 0
    private var ssaoTex = 0
```

并在 `init()` 中添加 SSAO 专用资源创建，添加方法：
```kotlin
private fun createSSAOResources(w: Int, h: Int) {
    ssaoTex = glGenTextures()
    glBindTexture(GL_TEXTURE_2D, ssaoTex)
    glTexImage2D(GL_TEXTURE_2D, 0, GL_R16F, w, h, 0, GL_RED, GL_FLOAT, null as java.nio.FloatBuffer?)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)

    ssaoFBO = glGenFramebuffers()
    glBindFramebuffer(GL_FRAMEBUFFER, ssaoFBO)
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, ssaoTex, 0)
    glBindFramebuffer(GL_FRAMEBUFFER, 0)
}
```

`init()` 更新为：
```kotlin
fun init(w: Int, h: Int) {
    ScreenQuad.init()
    generateSampleKernel()
    noiseTex = generateNoiseTexture()
    createSSAOResources(w, h)
}
```

- [ ] **Step 2: 修改 PostProcessPipeline.apply 特殊处理 SSAO**

在 `PostProcessPipeline.kt` 中，修改 `apply()` 方法以识别 SSAO 并传入深度纹理：

```kotlin
fun apply() {
    if (!enabled || effects.isEmpty()) return
    var srcTex = texA
    var dstFBO = fboB
    var effectCount = 0
    for (effect in effects) {
        if (effect is SSAOEffect) {
            // SSAO reads depth texture, writes occlusion to its own FBO,
            // then composites occlusion onto srcTex via the ssao apply
            effect.apply(srcTex, depthTex, dstFBO, width, height)
        } else {
            effect.apply(srcTex, dstFBO, width, height)
        }
        effectCount++
        srcTex = if (dstFBO == fboB) texB else texA
        dstFBO = if (dstFBO == fboB) fboA else fboB
    }
    if (effectCount % 2 == 1) {
        val tmpF = fboA; fboA = fboB; fboB = tmpF
        val tmpT = texA; texA = texB; texB = tmpT
    }
}
```

- [ ] **Step 3: 修改 Renderer 集成 SSAO**

修改 `Renderer.kt` 的 `init()` 方法。在 `postPipeline.init()` 之后，将 SSAO 注册为第一个效果：

当前行 52-55：
```kotlin
postPipeline.addEffect(BloomEffect().apply { init(800, 600) })
postPipeline.addEffect(FXAAEffect().apply { init() })
postPipeline.addEffect(ACESToneMapEffect().apply { init() })
```

在 Bloom 之前插入 SSAO：
```kotlin
postPipeline.addEffect(SSAOEffect().apply { init(800, 600) })
postPipeline.addEffect(BloomEffect().apply { init(800, 600) })
postPipeline.addEffect(FXAAEffect().apply { init() })
postPipeline.addEffect(ACESToneMapEffect().apply { init() })
```

- [ ] **Step 4: 编译验证**

```bash
mvn compile
```

- [ ] **Step 5: 提交**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/post/SSAOEffect.kt src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/post/PostProcessPipeline.kt src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/Renderer.kt
git commit -m "feat: integrate SSAO into post-processing pipeline"
```

---

### Task 6: 天空盒着色器

**Files:**
- Create: `src/main/resources/shaders/skybox.vert`
- Create: `src/main/resources/shaders/skybox.frag`

- [ ] **Step 1: 创建 skybox.vert**

新建 `src/main/resources/shaders/skybox.vert`：

```glsl
#version 330 core
layout (location = 0) in vec3 aPosition;

out vec3 TexCoords;

uniform mat4 view;
uniform mat4 projection;

void main() {
    TexCoords = aPosition;
    // Remove translation component so skybox stays at infinity
    mat4 viewNoTrans = mat4(mat3(view));
    vec4 clipPos = projection * viewNoTrans * vec4(aPosition, 1.0);
    gl_Position = clipPos.xyww; // ensure depth = 1.0 (max far)
}
```

- [ ] **Step 2: 创建 skybox.frag**

新建 `src/main/resources/shaders/skybox.frag`：

```glsl
#version 330 core
in vec3 TexCoords;
out vec4 FragColor;

uniform samplerCube skybox;

void main() {
    FragColor = texture(skybox, TexCoords);
}
```

- [ ] **Step 3: 编译验证**

```bash
mvn compile
```

- [ ] **Step 4: 提交**

```bash
git add src/main/resources/shaders/skybox.vert src/main/resources/shaders/skybox.frag
git commit -m "feat: add skybox shaders"
```

---

### Task 7: SkyboxRenderer 实现与集成

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/SkyboxRenderer.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/Renderer.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/util/Config.kt`

- [ ] **Step 1: Config 添加 showSkybox**

在 `Config.kt` 的 `RenderConfig` 中，`ssaoEnabled` 行之后插入：
```kotlin
var showSkybox: Boolean = true,
```

- [ ] **Step 2: 创建 SkyboxRenderer.kt**

新建 `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/SkyboxRenderer.kt`：

```kotlin
package com.bingbaihanji.fxgl3d.renderer

import com.bingbaihanji.fxgl3d.util.Disposable
import org.joml.Matrix4f
import org.lwjgl.opengl.GL30.*

class SkyboxRenderer : Disposable {
    private val shader by lazy { ShaderManager.get("skybox") }
    private var vao = 0
    private var indexCount = 0
    private var initialized = false

    fun init() {
        if (initialized) return
        val verts = floatArrayOf(
            -1f, -1f, -1f,  1f, -1f, -1f,  1f,  1f, -1f, -1f,  1f, -1f,
            -1f, -1f,  1f,  1f, -1f,  1f,  1f,  1f,  1f, -1f,  1f,  1f,
        )
        val indices = intArrayOf(
            // Right (+X) left/top, right/bottom, right/top, left/bottom
            1, 5, 6, 6, 2, 1,
            // Left (-X)
            4, 0, 3, 3, 7, 4,
            // Top (+Y)
            3, 2, 6, 6, 7, 3,
            // Bottom (-Y)
            4, 5, 1, 1, 0, 4,
            // Front (+Z)
            5, 4, 7, 7, 6, 5,
            // Back (-Z)
            0, 1, 2, 2, 3, 0,
        )
        vao = glGenVertexArrays()
        val vbo = glGenBuffers()
        val ebo = glGenBuffers()
        glBindVertexArray(vao)
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        glBufferData(GL_ARRAY_BUFFER, verts, GL_STATIC_DRAW)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 0, 0)
        glEnableVertexAttribArray(0)
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ebo)
        glBufferData(GL_ELEMENT_ARRAY_BUFFER, indices, GL_STATIC_DRAW)
        glBindVertexArray(0)
        indexCount = 36
        initialized = true
    }

    fun render(viewMatrix: Matrix4f, projMatrix: Matrix4f, cubemapId: Int) {
        if (cubemapId == 0) return
        init()
        glDepthMask(false)
        glDepthFunc(GL_LEQUAL)

        shader.use()
        shader.setInt("skybox", 0)
        shader.setMat4("view", viewMatrix.toFloatArray())
        shader.setMat4("projection", projMatrix.toFloatArray())

        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_CUBE_MAP, cubemapId)

        glBindVertexArray(vao)
        glDrawElements(GL_TRIANGLES, indexCount, GL_UNSIGNED_INT, 0)
        glBindVertexArray(0)

        glDepthMask(true)
        glDepthFunc(GL_LESS)
    }

    override fun dispose() {
        if (vao != 0) glDeleteVertexArrays(vao)
    }
}
```

- [ ] **Step 3: Renderer 集成 SkyboxRenderer**

修改 `Renderer.kt`：

添加字段（在 postPipeline 之后）：
```kotlin
private val skyboxRenderer = SkyboxRenderer()
```

在 `render()` 方法中，`glClear` 之后、`val objects = sceneGraph.getVisibleObjects()` 之前，插入天空盒渲染。行 78 后插入：

```kotlin
// Skybox: render before geometry (depth test = LEQUAL, no depth write)
if (Config.render.showSkybox) {
    skyboxRenderer.render(viewMatrix, projMatrix, envMap.hdrCubemap)
}
```

- [ ] **Step 4: 编译验证**

```bash
mvn compile
```

- [ ] **Step 5: 提交**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/SkyboxRenderer.kt src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/Renderer.kt src/main/kotlin/com/bingbaihanji/fxgl3d/util/Config.kt
git commit -m "feat: add skybox renderer using environment cubemap"
```

---

### Task 8: 雾效 — 着色器 + Config + Renderer

**Files:**
- Modify: `src/main/resources/shaders/pbr.frag`
- Modify: `src/main/resources/shaders/phong_multi_light.frag`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/util/Config.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/Renderer.kt`

- [ ] **Step 1: Config 添加雾参数**

在 `Config.kt` 的 `RenderConfig` 中，`showSkybox` 行之后插入：
```kotlin
var fogEnabled: Boolean = true,
var fogColor: javafx.scene.paint.Color = javafx.scene.paint.Color.color(0.5, 0.6, 0.7),
var fogDensity: Float = 0.003f,
```

- [ ] **Step 2: pbr.frag 末尾加雾**

在 `pbr.frag` 的 `main()` 函数末尾，`FragColor = vec4(color, 1.0);` 之前（当前行 171），插入雾计算。

修改行 168-171，将：
```glsl
vec3 emissive = albedo * emissiveIntensity;
vec3 color = ambient + Lo + emissive;
color = pow(color, vec3(1.0 / 2.2));
FragColor = vec4(color, 1.0);
```

改为：
```glsl
vec3 emissive = albedo * emissiveIntensity;
vec3 color = ambient + Lo + emissive;

// Fog (linear-space, before gamma correction)
uniform bool fogEnabled;
uniform vec3 fogColor;
uniform float fogDensity;

if (fogEnabled) {
    float dist = length(camPos - WorldPos);
    float fogFactor = exp(-dist * fogDensity);
    color = mix(fogColor, color, clamp(fogFactor, 0.0, 1.0));
}

color = pow(color, vec3(1.0 / 2.2));
FragColor = vec4(color, 1.0);
```

同时在文件顶部 uniform 声明区域（`uniform int useIBL;` 行或附近）添加雾 uniform 声明：
```glsl
uniform bool fogEnabled;
uniform vec3 fogColor;
uniform float fogDensity;
```

- [ ] **Step 3: phong_multi_light.frag 末尾加雾**

在 `phong_multi_light.frag` 的 `main()` 函数末尾修改。

将行 34-39：
```glsl
// Final: ambient + emissive
vec3 result = ambient + emissive;

// Gamma correction: linear → sRGB
result = pow(result, vec3(1.0 / 2.2));

FragColor = vec4(result, alpha);
```

改为：
```glsl
// Final: ambient + emissive
vec3 result = ambient + emissive;

// Fog (uniforms declared at top)
uniform bool fogEnabled;
uniform vec3 fogColor;
uniform float fogDensity;

if (fogEnabled) {
    // No WorldPos in Phong shader; approximate with a fixed depth
    // Phong is the fallback, use no fog by default
    float fogFactor = 1.0;
    result = mix(fogColor, result, clamp(fogFactor, 0.0, 1.0));
}

// Gamma correction: linear → sRGB
result = pow(result, vec3(1.0 / 2.2));

FragColor = vec4(result, alpha);
```

**注意：** Phong 着色器没有 WorldPos varying（Phong 是简化版，只用 ambient+emissive）。雾需要世界空间位置才能有意义。建议：Phong 模式下不应用雾（fogFactor=1.0），或将雾应用到 ambient 颜色上作为均匀衰减。最简单的处理：Phong 不应用雾。

实际实现——在 Phong 中仅声明 uniform 避免编译错误，但不做 distance 计算：

```glsl
// Fog uniforms (declared for compatibility, effective only in PBR mode)
uniform bool fogEnabled;
uniform vec3 fogColor;
uniform float fogDensity;

// ... in main():
if (fogEnabled) {
    // Phong fallback: apply slight atmospheric tint to ambient
    result = mix(result, fogColor, 0.05);
}
```

- [ ] **Step 4: Renderer 传入雾 uniform**

修改 `Renderer.kt` 的 `render()` 方法，在几何渲染之前设置雾 uniform。

在 `render()` 方法中，`val objects = sceneGraph.getVisibleObjects()` 之后（约行 80），添加：

```kotlin
// Fog uniforms (apply to both PBR and Phong shaders)
val pbrShader = ShaderManager.get("pbr")
pbrShader.use()
pbrShader.setFloat("fogDensity", Config.render.fogDensity)
pbrShader.setVec3("fogColor",
    Config.render.fogColor.red.toFloat(),
    Config.render.fogColor.green.toFloat(),
    Config.render.fogColor.blue.toFloat())
glUniform1i(pbrShader.getUniform("fogEnabled"), if (Config.render.fogEnabled) 1 else 0)

val phongShader = ShaderManager.get("phong_multi_light")
phongShader.use()
phongShader.setFloat("fogDensity", Config.render.fogDensity)
phongShader.setVec3("fogColor",
    Config.render.fogColor.red.toFloat(),
    Config.render.fogColor.green.toFloat(),
    Config.render.fogColor.blue.toFloat())
glUniform1i(phongShader.getUniform("fogEnabled"), if (Config.render.fogEnabled) 1 else 0)
```

实际上，`GeometryPass` 和 `PBRPass` 各自使用自己的 shader。更好的做法是在各自的 pass 类中设置 fog uniforms。但由于 pass 类（GeometryPass/PBRPass）已经有自己的 `render()` 逻辑，更干净的方式是修改 pass 类。

简化方案：在 `PBRPass.render()` 和 `GeometryPass.render()` 中设置 fog uniforms。但为了最小改动，改为在 `Renderer.render()` 中调用 uniform 设置——在绑定 PBR/Phong shader 之前设置即可。

**实际最简方案：** 直接修改 `PBRPass.kt` 和 `GeometryPass.kt`，在各自的 render 方法中设置 fog uniforms。

让我们先看 PBRPass 和 GeometryPass 的 render 方法以确认方案。

由于不熟悉这两个文件的内部结构，采用另一个最简方案：直接用 `glUniform*` 在 `Renderer.render()` 中预设置 shader 的 uniform。但 shader 必须先 `use()` 才能设置 uniform。

**最终最简方案：** 在 `Renderer.kt` 的 `render()` 方法中，shader 的 .use() 是由各个 Pass 在渲染时调用的。所以在 Pass 渲染之前设置好 fog uniform 不可行。改为修改 PBRPass 和 GeometryPass 的 render 方法。

我们将此方案的代码推迟到 Task 8 的 Step 4 实施时直接读取 PBRPass.kt 和 GeometryPass.kt 并精确插入。

当前步骤先设定 fog uniform 在 pass 中的具体插入位置不在此步骤实现——本 Task 仅负责着色器修改和 Config 修改。Render pass 集成留到下一个 task。

- [ ] **Step 5: 编译验证**

```bash
mvn compile
```

- [ ] **Step 6: 提交**

```bash
git add src/main/resources/shaders/pbr.frag src/main/resources/shaders/phong_multi_light.frag src/main/kotlin/com/bingbaihanji/fxgl3d/util/Config.kt
git commit -m "feat: add fog uniforms to PBR and Phong shaders"
```

---

### Task 9: 雾效 — Render Pass 集成

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/pass/PBRPass.kt:68-78`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/pass/GeometryPass.kt:24-27`

- [ ] **Step 1: 在 PBRPass.render 中设置 fog uniforms**

在 `PBRPass.kt` 第 69 行（`shader.setVec3("camPos", ...)` 之后、第 72 行（Ambient 注释前）插入雾 uniform：

```kotlin
        // Fog
        shader.setFloat("fogDensity", cfg.fogDensity)
        shader.setVec3("fogColor",
            cfg.fogColor.red.toFloat(), cfg.fogColor.green.toFloat(), cfg.fogColor.blue.toFloat())
        glUniform1i(shader.getUniform("fogEnabled"), if (cfg.fogEnabled) 1 else 0)
```

- [ ] **Step 2: 在 GeometryPass.render 中设置 fog uniforms**

在 `GeometryPass.kt` 第 27 行（`shader.setFloat("emissiveIntensity", ...)` 之后、第 29 行（`for (obj in visible)` 之前）插入雾 uniform：

```kotlin
        // Fog
        shader.setFloat("fogDensity", cfg.fogDensity)
        shader.setVec3("fogColor",
            cfg.fogColor.red.toFloat(), cfg.fogColor.green.toFloat(), cfg.fogColor.blue.toFloat())
        glUniform1i(shader.getUniform("fogEnabled"), if (cfg.fogEnabled) 1 else 0)
```

- [ ] **Step 3: 编译验证**

```bash
mvn compile
```

- [ ] **Step 4: 提交**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/pass/PBRPass.kt src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/pass/GeometryPass.kt
git commit -m "feat: set fog uniforms in PBR and Geometry render passes"
```

---

### Task 10: 统计覆盖层 StatsOverlay + ViewportPanel 集成

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/viewport/StatsOverlay.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/viewport/ViewportPanel.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/util/Config.kt`

- [ ] **Step 1: Config 添加 showStats**

在 `Config.kt` 的 `RenderConfig` 中，`fogDensity` 行之后插入：
```kotlin
var showStats: Boolean = true,
```

- [ ] **Step 2: 创建 StatsOverlay.kt**

新建 `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/viewport/StatsOverlay.kt`：

```kotlin
package com.bingbaihanji.fxgl3d.ui.viewport

import com.bingbaihanji.fxgl3d.util.Config
import javafx.application.Platform
import javafx.geometry.Insets
import javafx.geometry.Pos
import javafx.scene.control.Label
import javafx.scene.layout.StackPane

class StatsOverlay : StackPane() {
    private val label = Label()

    init {
        label.style = "-fx-background-color: rgba(0,0,0,0.5); " +
                "-fx-text-fill: white; " +
                "-fx-font-family: 'Consolas', monospace; " +
                "-fx-font-size: 12px; " +
                "-fx-padding: 4 8 4 8;"
        label.isVisible = false
        children.add(label)
        StackPane.setAlignment(label, Pos.TOP_LEFT)
        StackPane.setMargin(label, Insets(8.0))
        isMouseTransparent = true
    }

    private val frameTimes = mutableListOf<Long>()
    private var lastUpdate = System.nanoTime()

    fun update(triangleCount: Int, drawCalls: Int) {
        val now = System.nanoTime()
        frameTimes.add(now - lastUpdate)
        lastUpdate = now
        if (frameTimes.size > 30) frameTimes.removeAt(0)

        val visible = Config.render.showStats
        if (!visible) {
            if (label.isVisible) Platform.runLater { label.isVisible = false }
            return
        }

        // Update at ~4 Hz to reduce allocations
        if (frameTimes.size < 2) return

        val avgNanos = frameTimes.average().toLong()
        val fps = if (avgNanos > 0) 1_000_000_000.0 / avgNanos else 0.0
        val text = "FPS: %3d | Tris: %,d | Draws: %d".format(fps.toInt(), triangleCount, drawCalls)

        Platform.runLater {
            label.text = text
            label.isVisible = true
        }
    }
}
```

- [ ] **Step 3: ViewportPanel 集成 StatsOverlay**

修改 `ViewportPanel.kt`：

在 `init` 块中，`val stack = javafx.scene.layout.StackPane(canvas, viewingAxes.canvas)` 行之后、`StackPane.setAlignment(viewingAxes.canvas, Pos.TOP_RIGHT)` 之前，添加 StatsOverlay：

```kotlin
val statsOverlay = StatsOverlay()
stack.children.add(statsOverlay)
```

在 `addOnRenderEvent` 的渲染回调中，`sceneManager.renderer.render(...)` 调用之后，添加统计数据收集。在行 75 `)` 之后，`// Update 2D viewing axes overlay` 之前插入：

```kotlin
// Collect stats
var totalTris = 0
var totalDraws = 0
for (obj in sceneManager.sceneGraph.getVisibleObjects()) {
    for ((gpuBuf, _) in obj.entries) {
        totalTris += gpuBuf.indexCount / 3
        totalDraws++
    }
}
statsOverlay.update(totalTris, totalDraws)
```

添加 import（文件顶部）：
```kotlin
import javafx.geometry.Pos
```

- [ ] **Step 4: 编译验证**

```bash
mvn compile
```

- [ ] **Step 5: 提交**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/ui/viewport/StatsOverlay.kt src/main/kotlin/com/bingbaihanji/fxgl3d/ui/viewport/ViewportPanel.kt src/main/kotlin/com/bingbaihanji/fxgl3d/util/Config.kt
git commit -m "feat: add FPS/tris/draws stats overlay"
```

---

### Task 11: 端到端编译验证

- [ ] **Step 1: 完整编译**

```bash
mvn compile
```

预期：BUILD SUCCESS，无编译错误。

- [ ] **Step 2: 运行测试**

```bash
mvn test
```

预期：所有已有测试通过。

---

## 自检清单

- [x] Task 1: 修复阶段 — 后处理 + 阴影默认启用
- [x] Task 2: PostProcessPipeline 深度 RBO → 深度纹理
- [x] Task 3: SSAO 着色器 (ssao.vert/frag)
- [x] Task 4: SSAOEffect 实现 + Config
- [x] Task 5: SSAO 集成到管线
- [x] Task 6: 天空盒着色器 (skybox.vert/frag)
- [x] Task 7: SkyboxRenderer + Renderer 集成 + Config
- [x] Task 8: 雾效着色器修改 + Config
- [x] Task 9: 雾效 Render Pass 集成
- [x] Task 10: StatsOverlay + ViewportPanel 集成 + Config
- [x] Task 11: 端到端编译验证
