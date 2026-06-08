# PBR黑屏修复 + SSAO/天空盒/雾效优化 实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task.

**Goal:** 修复 PBR 黑屏，优化 SSAO 为可配置+模糊通道，实现程序化/HDR 双模式天空盒，雾效支持指数/高度/关闭三种模式。

**Architecture:** PBR pass 修复纹理单元泄漏。SSAO 通过半分辨率+blur pass 去噪。SkyboxRenderer 根据 `Config.skyboxMode` 切换程序化/HDR。pbr.frag 根据 `fogMode` 切换雾模式。所有参数通过 Config 暴露。

**Tech Stack:** Kotlin 2.3.0, LWJGL 3.3.6, OpenGL 3.3 Core, JOML 1.10.5

---

### Task 1: PBR 黑屏修复

**Files:** `renderer/pass/PBRPass.kt`, `renderer/Renderer.kt`

PBR 黑屏根因是纹理单元未恢复 + FBO viewport 未重设。

- [ ] **Step 1: PBRPass 末尾恢复纹理单元**

在 `PBRPass.render()` 方法末尾（`for (obj in visible)` 循环闭括号之后），加一行：

```kotlin
        glActiveTexture(GL_TEXTURE0)
```

- [ ] **Step 2: Renderer 中阴影 pass 后重建 FBO viewport**

在 `Renderer.render()` 的阴影 pass 块中，`shadowMap.renderDepthMap` 之后已有 viewport 重设。确认 `glViewport(0, 0, viewportW, viewportH)` 在阴影后、几何前被调用。

- [ ] **Step 3: 编译**

```bash
mvn compile
```

---

### Task 2: Config 扩展

**Files:** `util/Config.kt`

- [ ] **Step 1: 添加 SSAO/雾/天空盒配置字段**

修改 `RenderConfig`，替换/新增以下字段：

```kotlin
    // SSAO
    var ssaoEnabled: Boolean = false,
    var ssaoSamples: Int = 16,
    var ssaoRadius: Float = 0.5f,
    var ssaoIntensity: Float = 1.0f,
    // Skybox
    var skyboxMode: Int = 0,  // 0=procedural, 1=HDR
    var showSkybox: Boolean = false,
    // Fog
    var fogMode: Int = 0,  // 0=off, 1=exp, 2=height
    var fogDensity: Float = 0.003f,
    var fogColor: javafx.scene.paint.Color = javafx.scene.paint.Color.color(0.5, 0.6, 0.7),
    var fogHeightFalloff: Float = 0.01f,
```

- [ ] **Step 2: 编译**

```bash
mvn compile
```

---

### Task 3: SSAO 优化

**Files:** `resources/shaders/ssao.frag`, `resources/shaders/ssao_blur.frag` (新建), `renderer/post/SSAOEffect.kt`, `renderer/post/PostProcessPipeline.kt`

- [ ] **Step 1: 修改 ssao.frag — 投影矩阵从外部传入**

当前 `ssao.frag` 第 79-83 行硬编码投影矩阵。确认代码中已从 Kotlin 端传入实际矩阵（`glUniformMatrix4fv(shader.getUniform("projection"), false, proj)`）。修改 `SSAOEffect.apply()` 接受投影矩阵参数。

- [ ] **Step 2: 半分辨率渲染**

修改 `SSAOEffect.apply()` 中的 viewport 为半分辨率：

```kotlin
val hw = width / 2
val hh = height / 2
glViewport(0, 0, hw, hh)
```

- [ ] **Step 3: 创建 ssao_blur.frag**

新建 `src/main/resources/shaders/ssao_blur.frag`（4×4 盒式模糊）：

```glsl
#version 330 core
in vec2 TexCoord;
out vec4 FragColor;
uniform sampler2D source;

void main() {
    vec2 ts = 1.0 / textureSize(source, 0);
    vec4 result = vec4(0.0);
    for (int x = -2; x <= 1; x++) {
        for (int y = -2; y <= 1; y++) {
            result += texture(source, TexCoord + vec2(x, y) * ts);
        }
    }
    FragColor = result / 16.0;
}
```

同时创建 `ssao_blur.vert`（copy of post.vert）。

- [ ] **Step 4: 修改 PostProcessPipeline.apply() 在 SSAO 后插 blur**

在 `apply()` 的 SSAO 调用后，自动运行 blur pass：

```kotlin
if (effect is SSAOEffect) {
    effect.apply(srcTex, depthTexA, dstFBO, width, height)
    // Auto-insert blur pass for SSAO
    if (blurEffect == null) blurEffect = SSAOBlurEffect()
    blurEffect.apply(if (dstFBO == fboB) texB else texA, 
        if (dstFBO == fboB) fboA else fboB, width, height)
    effectCount += 2
    // adjust ping-pong for extra pass
    ...
}
```

简化方案：直接在 `SSAOEffect.apply()` 末尾加 blur（内部处理，不增加管线复杂度）。

- [ ] **Step 5: 编译**

```bash
mvn compile
```

---

### Task 4: 天空盒双模式

**Files:** `resources/shaders/skybox_procedural.vert` (新建), `resources/shaders/skybox_procedural.frag` (新建), `renderer/SkyboxRenderer.kt`

- [ ] **Step 1: 创建程序化天空盒 shader**

`skybox_procedural.vert`（copy of skybox.vert）。

`skybox_procedural.frag`：

```glsl
#version 330 core
in vec3 TexCoords;
out vec4 FragColor;

uniform vec3 sunDir;
uniform float time;

void main() {
    vec3 dir = normalize(TexCoords);
    float h = dir.y * 0.5 + 0.5;  // height [0,1]
    
    // Sky gradient: blue top -> gray horizon -> dark bottom
    vec3 topColor = vec3(0.2, 0.4, 0.9);
    vec3 horizonColor = vec3(0.6, 0.7, 0.8);
    vec3 bottomColor = vec3(0.15, 0.15, 0.2);
    
    vec3 sky;
    if (h > 0.5) {
        sky = mix(horizonColor, topColor, (h - 0.5) * 2.0);
    } else {
        sky = mix(bottomColor, horizonColor, h * 2.0);
    }
    
    // Sun highlight
    float sunDot = max(dot(dir, normalize(sunDir)), 0.0);
    sky += vec3(1.0, 0.9, 0.6) * pow(sunDot, 64.0) * 0.5;
    sky += vec3(1.0, 0.95, 0.8) * pow(sunDot, 4.0) * 0.1;
    
    FragColor = vec4(sky, 1.0);
}
```

- [ ] **Step 2: 修改 SkyboxRenderer 支持双模式**

修改 `SkyboxRenderer.render()`：

```kotlin
fun render(viewMatrix: Matrix4f, projMatrix: Matrix4f, cubemapId: Int, mode: Int) {
    init()
    if (mode == 1 && cubemapId != 0) {
        // HDR cubemap mode
        renderCubemap(viewMatrix, projMatrix, cubemapId)
    } else {
        // Procedural mode
        renderProcedural(viewMatrix, projMatrix)
    }
}
```

- [ ] **Step 3: 编译**

```bash
mvn compile
```

---

### Task 5: 雾效三模式

**Files:** `resources/shaders/pbr.frag`, `renderer/pass/PBRPass.kt`

- [ ] **Step 1: 修改 pbr.frag 雾逻辑**

替换当前雾代码（第 177-181 行）：

```glsl
    // Fog
    if (fogMode == 1) {
        float dist = length(camPos - WorldPos);
        float fogFactor = exp(-dist * fogDensity);
        color = mix(fogColor, color, clamp(fogFactor, 0.0, 1.0));
    } else if (fogMode == 2) {
        float dist = length(camPos - WorldPos);
        float heightFactor = exp(-WorldPos.y * fogHeightFalloff);
        float fogFactor = exp(-dist * fogDensity * heightFactor);
        color = mix(fogColor, color, clamp(fogFactor, 0.0, 1.0));
    }
```

将 `uniform bool fogEnabled` 改为 `uniform int fogMode`。新增 `uniform float fogHeightFalloff`。

- [ ] **Step 2: 修改 PBRPass 雾 uniform 绑定**

```kotlin
shader.setInt("fogMode", cfg.fogMode)
shader.setFloat("fogDensity", cfg.fogDensity)
shader.setFloat("fogHeightFalloff", cfg.fogHeightFalloff)
shader.setVec3("fogColor", ...)
```

- [ ] **Step 3: 编译**

```bash
mvn compile
```

---

### Task 6: 集成 SSAO + 天空盒 + 雾到 Renderer

**Files:** `renderer/Renderer.kt`

- [ ] **Step 1: 注册 SSAO 到管线并传入投影矩阵**

```kotlin
if (Config.render.ssaoEnabled) {
    postPipeline.addEffect(SSAOEffect().apply { init() })
}
```

```kotlin
// In render(): pass projection matrix to SSAO
// The projection matrix is already available as projMatrix parameter
```

- [ ] **Step 2: 天空盒调用使用 Config**

```kotlin
if (Config.render.showSkybox) {
    skyboxRenderer.render(viewMatrix, projMatrix, envMap.hdrCubemap, Config.render.skyboxMode)
}
```

- [ ] **Step 3: 编译**

```bash
mvn compile
```

---

## 自检

- [x] PBR 黑屏 → Task 1
- [x] Config 扩展 → Task 2
- [x] SSAO 优化 → Task 3
- [x] 天空盒双模式 → Task 4
- [x] 雾效三模式 → Task 5
- [x] 集成 → Task 6
- [x] 无 TBD/TODO
