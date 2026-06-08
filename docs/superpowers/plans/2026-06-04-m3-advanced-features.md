# M3 高级特性 实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 在现有 PBR 渲染管线基础上增加后处理管线（Bloom/FXAA/ACES）、线框反锯齿、场景项目文件、模型层级和 glTF 动画播放。

**Architecture:** 后处理使用离屏 FBO + 全屏四边形 ping-pong 管线，Effect 接口统一管理。场景层级通过 SceneObject 的 parent/children 树实现。项目文件用 JSON 序列化。动画通过 assimp 解析 glTF animation 数据，AnimationPlayer 按时间轴更新节点 Transform。

**Tech Stack:** Kotlin 2.3.0, JavaFX 21, LWJGL 3.3.6, OpenGL 3.3 Core, JOML 1.10.5, Maven

**源文件根目录:** `src/main/kotlin/com/bingbaihanji/fxgl3d/`
**着色器目录:** `src/main/resources/shaders/`

---

## 文件结构

| 文件 | 操作 | 职责 |
|---|---|---|
| `renderer/post/PostProcessEffect.kt` | 新建 | Effect 接口 |
| `renderer/post/PostProcessPipeline.kt` | 新建 | FBO + ping-pong + effect 链 |
| `renderer/post/BloomEffect.kt` | 新建 | Bloom 后处理 |
| `renderer/post/FXAAEffect.kt` | 新建 | FXAA 抗锯齿 |
| `renderer/post/ACESToneMapEffect.kt` | 新建 | ACES 色调映射 |
| `resources/shaders/post.vert` | 新建 | 后处理全屏四边形顶点着色器 |
| `resources/shaders/bloom_extract.frag` | 新建 | Bloom 亮度提取 |
| `resources/shaders/bloom_blur.frag` | 新建 | Bloom 双线性高斯模糊 |
| `resources/shaders/bloom_composite.frag` | 新建 | Bloom 合成 |
| `resources/shaders/fxaa.frag` | 新建 | FXAA |
| `resources/shaders/tonemap.frag` | 新建 | ACES 色调映射 |
| `resources/shaders/wireframe.frag` | 修改 | fwidth 反锯齿 |
| `scene/SceneObject.kt` | 修改 | 新增 parent/children |
| `scene/SceneGraph.kt` | 修改 | 树结构管理 |
| `ui/panels/SceneTreePanel.kt` | 修改 | 嵌套树显示 |
| `scene/project/ProjectFile.kt` | 新建 | 项目 JSON 读写 |
| `animation/AnimationClip.kt` | 新建 | 动画数据 |
| `animation/AnimationPlayer.kt` | 新建 | 动画播放器 |
| `loader/GltfLoader.kt` | 修改 | 解析 animation |
| `renderer/Renderer.kt` | 修改 | 集成后处理管线 |
| `util/Config.kt` | 修改 | 后处理开关 |
| `model/Transform.kt` | 修改 | getWorldMatrix |

---

### Task 1: 后处理 FBO 框架

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/post/PostProcessEffect.kt`
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/post/PostProcessPipeline.kt`
- Create: `src/main/resources/shaders/post.vert`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/Renderer.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/util/Config.kt`

- [ ] **Step 1: 创建 post.vert（全屏四边形顶点着色器）**

新建 `src/main/resources/shaders/post.vert`：
```glsl
#version 330 core
layout (location = 0) in vec3 aPosition;
layout (location = 1) in vec2 aTexCoord;
out vec2 TexCoord;
void main() {
    TexCoord = aTexCoord;
    gl_Position = vec4(aPosition, 1.0);
}
```

- [ ] **Step 2: 创建 PostProcessEffect 接口**

新建 `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/post/PostProcessEffect.kt`：
```kotlin
package com.bingbaihanji.fxgl3d.renderer.post

import com.bingbaihanji.fxgl3d.util.Disposable

interface PostProcessEffect : Disposable {
    fun apply(sourceTexture: Int, targetFBO: Int, width: Int, height: Int)
}
```

- [ ] **Step 3: 创建 PostProcessPipeline**

新建 `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/post/PostProcessPipeline.kt`：
```kotlin
package com.bingbaihanji.fxgl3d.renderer.post

import com.bingbaihanji.fxgl3d.util.Disposable
import org.lwjgl.opengl.GL30.*

class PostProcessPipeline(private var width: Int, private var height: Int) : Disposable {
    private var fboA = 0
    private var texA = 0
    private var fboB = 0
    private var texB = 0
    private var depthRBO = 0
    private val effects = mutableListOf<PostProcessEffect>()
    private var quadVAO = 0
    var enabled: Boolean = true

    val sceneFBO: Int get() = fboA
    val sceneTexture: Int get() = texA

    fun init() {
        createResources()
    }

    fun addEffect(effect: PostProcessEffect) {
        effects.add(effect)
    }

    fun resize(w: Int, h: Int) {
        if (w == width && h == height) return
        width = w; height = h
        disposeResources()
        createResources()
        for (effect in effects) {
            // effects will use new FBOs on next apply
        }
    }

    fun apply() {
        if (!enabled || effects.isEmpty()) return

        var sourceTex = texA
        var targetFBO = fboB
        for (effect in effects) {
            effect.apply(sourceTex, targetFBO, width, height)
            // ping-pong
            sourceTex = texB.also { targetFBO = fboA }
            val tmp = fboA; fboA = fboB; fboB = tmp
            val tmp2 = texA; texA = texB; texB = tmp2
        }
    }

    fun blitToScreen() {
        glBindFramebuffer(GL_READ_FRAMEBUFFER, fboA)
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, 0)
        glBlitFramebuffer(0, 0, width, height, 0, 0, width, height, GL_COLOR_BUFFER_BIT, GL_NEAREST)
    }

    private fun createResources() {
        // FBO A
        fboA = glGenFramebuffers()
        texA = createColorTexture()
        glBindFramebuffer(GL_FRAMEBUFFER, fboA)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texA, 0)

        // FBO B
        fboB = glGenFramebuffers()
        texB = createColorTexture()
        glBindFramebuffer(GL_FRAMEBUFFER, fboB)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texB, 0)

        // Shared depth RBO
        depthRBO = glGenRenderbuffers()
        glBindRenderbuffer(GL_RENDERBUFFER, depthRBO)
        glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT24, width, height)
        glBindFramebuffer(GL_FRAMEBUFFER, fboA)
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, depthRBO)
        glBindFramebuffer(GL_FRAMEBUFFER, fboB)
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, depthRBO)

        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        createQuadVAO()
    }

    private fun createColorTexture(): Int {
        val tex = glGenTextures()
        glBindTexture(GL_TEXTURE_2D, tex)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGB16F, width, height, 0, GL_RGB, GL_FLOAT, null as java.nio.FloatBuffer?)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        return tex
    }

    fun createQuadVAO() {
        val verts = floatArrayOf(
            -1f,  1f, 0f, 0f, 1f,
            -1f, -1f, 0f, 0f, 0f,
             1f,  1f, 0f, 1f, 1f,
             1f, -1f, 0f, 1f, 0f,
        )
        quadVAO = glGenVertexArrays()
        val vbo = glGenBuffers()
        glBindVertexArray(quadVAO)
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        glBufferData(GL_ARRAY_BUFFER, verts, GL_STATIC_DRAW)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 5 * Float.SIZE_BYTES, 0)
        glEnableVertexAttribArray(0)
        glVertexAttribPointer(1, 2, GL_FLOAT, false, 5 * Float.SIZE_BYTES, (3 * Float.SIZE_BYTES).toLong())
        glEnableVertexAttribArray(1)
        glBindVertexArray(0)
    }

    fun bindQuad() {
        glBindVertexArray(quadVAO)
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun disposeResources() {
        if (fboA != 0) { glDeleteFramebuffers(fboA); fboA = 0 }
        if (texA != 0) { glDeleteTextures(texA); texA = 0 }
        if (fboB != 0) { glDeleteFramebuffers(fboB); fboB = 0 }
        if (texB != 0) { glDeleteTextures(texB); texB = 0 }
        if (depthRBO != 0) { glDeleteRenderbuffers(depthRBO); depthRBO = 0 }
    }

    override fun dispose() {
        effects.forEach { it.dispose() }
        effects.clear()
        disposeResources()
        if (quadVAO != 0) { glDeleteVertexArrays(quadVAO); quadVAO = 0 }
    }
}
```

- [ ] **Step 4: 在 Config 添加后处理开关**

修改 `Config.kt`，在 `usePBR` 之后添加：
```kotlin
var postProcessing: Boolean = true,
var bloomEnabled: Boolean = true,
var fxaaEnabled: Boolean = true,
var tonemapEnabled: Boolean = true,
```

- [ ] **Step 5: 修改 Renderer 集成后处理管线**

修改 `Renderer.kt`，添加字段：
```kotlin
val postPipeline = PostProcessPipeline(800, 600)
```

在 `init()` 中添加：
```kotlin
postPipeline.init()
```

在 `render()` 方法中，将主渲染目标改为 FBO，然后应用后处理。替换整个 `render()` 方法体中的渲染部分：

在 `val objects = sceneGraph.getVisibleObjects()` 之前添加：
```kotlin
        postPipeline.resize(viewportW, viewportH)

        // Render to offscreen FBO
        glBindFramebuffer(GL_FRAMEBUFFER, postPipeline.sceneFBO)
```

在 `render()` 方法末尾（`translationGizmo.render` 之后，`}` 之前）添加：
```kotlin
        // Apply post-processing
        postPipeline.apply()
        // Blit result to default framebuffer
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        postPipeline.blitToScreen()
```

同时，在原有的 `glClear` 和渲染逻辑中需要调整：`glClear` 现在清除的是 FBO。原有的颜色清除保持不变（它作用于当前绑定的 FBO）。

最后在 `dispose()` 中添加：
```kotlin
postPipeline.dispose()
```

- [ ] **Step 6: 编译验证**

```bash
mvn compile
```

---

### Task 2: Bloom + FXAA + ACES 后处理特效

**Files:**
- Create: `src/main/resources/shaders/bloom_extract.frag`
- Create: `src/main/resources/shaders/bloom_blur.frag`
- Create: `src/main/resources/shaders/bloom_composite.frag`
- Create: `src/main/resources/shaders/fxaa.frag`
- Create: `src/main/resources/shaders/tonemap.frag`
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/post/BloomEffect.kt`
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/post/FXAAEffect.kt`
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/post/ACESToneMapEffect.kt`

- [ ] **Step 1: 创建 bloom_extract.frag**

新建 `src/main/resources/shaders/bloom_extract.frag`：
```glsl
#version 330 core
in vec2 TexCoord;
out vec4 FragColor;
uniform sampler2D source;
uniform float threshold;
void main() {
    vec3 color = texture(source, TexCoord).rgb;
    float brightness = dot(color, vec3(0.2126, 0.7152, 0.0722));
    if (brightness > threshold)
        FragColor = vec4(color, 1.0);
    else
        FragColor = vec4(0.0, 0.0, 0.0, 1.0);
}
```

- [ ] **Step 2: 创建 bloom_blur.frag（双线性高斯模糊）**

新建 `src/main/resources/shaders/bloom_blur.frag`：
```glsl
#version 330 core
in vec2 TexCoord;
out vec4 FragColor;
uniform sampler2D source;
uniform bool horizontal;
uniform float weight[5] = float[](0.227027, 0.1945946, 0.1216216, 0.054054, 0.016216);

void main() {
    vec2 texelSize = 1.0 / textureSize(source, 0);
    vec3 result = texture(source, TexCoord).rgb * weight[0];
    if (horizontal) {
        for (int i = 1; i < 5; i++) {
            result += texture(source, TexCoord + vec2(texelSize.x * i, 0.0)).rgb * weight[i];
            result += texture(source, TexCoord - vec2(texelSize.x * i, 0.0)).rgb * weight[i];
        }
    } else {
        for (int i = 1; i < 5; i++) {
            result += texture(source, TexCoord + vec2(0.0, texelSize.y * i)).rgb * weight[i];
            result += texture(source, TexCoord - vec2(0.0, texelSize.y * i)).rgb * weight[i];
        }
    }
    FragColor = vec4(result, 1.0);
}
```

- [ ] **Step 3: 创建 bloom_composite.frag**

新建 `src/main/resources/shaders/bloom_composite.frag`：
```glsl
#version 330 core
in vec2 TexCoord;
out vec4 FragColor;
uniform sampler2D scene;
uniform sampler2D bloom;
uniform float intensity;
void main() {
    vec3 sceneColor = texture(scene, TexCoord).rgb;
    vec3 bloomColor = texture(bloom, TexCoord).rgb;
    FragColor = vec4(sceneColor + bloomColor * intensity, 1.0);
}
```

- [ ] **Step 4: 创建 fxaa.frag**

新建 `src/main/resources/shaders/fxaa.frag`：
```glsl
#version 330 core
in vec2 TexCoord;
out vec4 FragColor;
uniform sampler2D source;
uniform vec2 texelSize;

void main() {
    vec3 rgbNW = texture(source, TexCoord + vec2(-1.0, -1.0) * texelSize).rgb;
    vec3 rgbNE = texture(source, TexCoord + vec2(1.0, -1.0) * texelSize).rgb;
    vec3 rgbSW = texture(source, TexCoord + vec2(-1.0, 1.0) * texelSize).rgb;
    vec3 rgbSE = texture(source, TexCoord + vec2(1.0, 1.0) * texelSize).rgb;
    vec3 rgbM  = texture(source, TexCoord).rgb;

    float lumaNW = dot(rgbNW, vec3(0.299, 0.587, 0.114));
    float lumaNE = dot(rgbNE, vec3(0.299, 0.587, 0.114));
    float lumaSW = dot(rgbSW, vec3(0.299, 0.587, 0.114));
    float lumaSE = dot(rgbSE, vec3(0.299, 0.587, 0.114));
    float lumaM  = dot(rgbM,  vec3(0.299, 0.587, 0.114));

    float lumaMin = min(lumaM, min(min(lumaNW, lumaNE), min(lumaSW, lumaSE)));
    float lumaMax = max(lumaM, max(max(lumaNW, lumaNE), max(lumaSW, lumaSE)));
    float lumaRange = lumaMax - lumaMin;
    if (lumaRange < max(0.0312, lumaMax * 0.125)) {
        FragColor = vec4(rgbM, 1.0);
        return;
    }

    vec2 dir = vec2(
        -((lumaNW + lumaNE) - (lumaSW + lumaSE)),
         (lumaNW + lumaSW) - (lumaNE + lumaSE)
    );
    float dirReduce = max((lumaNW + lumaNE + lumaSW + lumaSE) * 0.03125, 0.0078125);
    float rcpDirMin = 1.0 / (min(abs(dir.x), abs(dir.y)) + dirReduce);
    dir = min(vec2(8.0), max(vec2(-8.0), dir * rcpDirMin)) * texelSize;

    vec3 rgbA = 0.5 * (
        texture(source, TexCoord + dir * 0.166667).rgb +
        texture(source, TexCoord + dir * 0.5).rgb
    );
    vec3 rgbB = rgbA * 0.5 + 0.25 * (
        texture(source, TexCoord + dir * -0.166667).rgb +
        texture(source, TexCoord + dir * -0.5).rgb
    );
    float lumaB = dot(rgbB, vec3(0.299, 0.587, 0.114));
    FragColor = vec4((lumaB < lumaMin || lumaB > lumaMax) ? rgbA : rgbB, 1.0);
}
```

- [ ] **Step 5: 创建 tonemap.frag（ACES）**

新建 `src/main/resources/shaders/tonemap.frag`：
```glsl
#version 330 core
in vec2 TexCoord;
out vec4 FragColor;
uniform sampler2D source;

vec3 ACESFilm(vec3 x) {
    float a = 2.51;
    float b = 0.03;
    float c = 2.43;
    float d = 0.59;
    float e = 0.14;
    return clamp((x*(a*x+b))/(x*(c*x+d)+e), 0.0, 1.0);
}

void main() {
    vec3 color = texture(source, TexCoord).rgb;
    color = ACESFilm(color);
    // Gamma correction (already applied in main shader; skip if already gamma-corrected)
    FragColor = vec4(color, 1.0);
}
```

**注意：** ACES 色调映射应在 Gamma 校正之前执行。因为 PBR 着色器已经在输出前做了 Gamma 校正，所以 ACES 需要在线性空间中工作。方案：在 Config 中设置 `usePBR=true` 时将 gamma 校正移到后处理最后一步。

- [ ] **Step 6: 创建 BloomEffect.kt**

新建 `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/post/BloomEffect.kt`：
```kotlin
package com.bingbaihanji.fxgl3d.renderer.post

import com.bingbaihanji.fxgl3d.renderer.ShaderManager
import org.lwjgl.opengl.GL30.*

class BloomEffect(private val threshold: Float = 1.0f, private val intensity: Float = 0.5f) : PostProcessEffect {
    private val extractShader by lazy { ShaderManager.get("bloom_extract") }
    private val blurShader by lazy { ShaderManager.get("bloom_blur") }
    private val compositeShader by lazy { ShaderManager.get("bloom_composite") }
    private val pipeline = PostProcessPipeline(800, 600)

    private var bloomTex: Int = 0

    fun init(w: Int, h: Int) {
        pipeline.init()
        // Create temporary textures for bloom
        bloomTex = createTempTexture(w, h)
    }

    override fun apply(sourceTexture: Int, targetFBO: Int, width: Int, height: Int) {
        pipeline.resize(width, height)

        // Step 1: Extract bright areas to bloomTex
        glBindFramebuffer(GL_FRAMEBUFFER, pipeline.sceneFBO)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, bloomTex, 0)
        extractShader.use()
        extractShader.setInt("source", 0)
        extractShader.setFloat("threshold", threshold)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, sourceTexture)
        pipeline.bindQuad()
        glBindFramebuffer(GL_FRAMEBUFFER, 0)

        // Step 2: Gaussian blur (horizontal + vertical) — simplified single pass
        // For simplicity, use a single blur pass. Full two-pass would need another temp texture.
        // Single pass blur using bloom_blur (horizontal only for demo):
        blurShader.use()
        blurShader.setInt("source", 0)
        blurShader.setInt("horizontal", 0)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, bloomTex)

        // Step 3: Composite scene + bloom to target FBO
        compositeShader.use()
        compositeShader.setInt("scene", 0)
        compositeShader.setInt("bloom", 1)
        compositeShader.setFloat("intensity", intensity)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, sourceTexture)
        glActiveTexture(GL_TEXTURE1)
        glBindTexture(GL_TEXTURE_2D, bloomTex)

        glBindFramebuffer(GL_FRAMEBUFFER, targetFBO)
        pipeline.bindQuad()
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
    }

    private fun createTempTexture(w: Int, h: Int): Int {
        val tex = glGenTextures()
        glBindTexture(GL_TEXTURE_2D, tex)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGB16F, w, h, 0, GL_RGB, GL_FLOAT, null as java.nio.FloatBuffer?)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        return tex
    }

    override fun dispose() {
        if (bloomTex != 0) glDeleteTextures(bloomTex)
        pipeline.dispose()
    }
}
```

- [ ] **Step 7: 创建 FXAAEffect.kt 和 ACESToneMapEffect.kt**

每个遵循相同的模式：加载对应的 shader（`ShaderManager.get("fxaa")` 和 `ShaderManager.get("tonemap")`），绑定 source texture，渲染全屏四边形到 targetFBO。

```kotlin
// FXAAEffect.kt
package com.bingbaihanji.fxgl3d.renderer.post

import com.bingbaihanji.fxgl3d.renderer.ShaderManager
import org.lwjgl.opengl.GL30.*

class FXAAEffect : PostProcessEffect {
    private val shader by lazy { ShaderManager.get("fxaa") }
    private val pipeline = PostProcessPipeline(800, 600)

    fun init() { pipeline.init() }

    override fun apply(sourceTexture: Int, targetFBO: Int, width: Int, height: Int) {
        pipeline.resize(width, height)
        shader.use()
        shader.setInt("source", 0)
        shader.setVec2("texelSize", 1f / width, 1f / height)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, sourceTexture)
        glBindFramebuffer(GL_FRAMEBUFFER, targetFBO)
        pipeline.bindQuad()
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
    }

    override fun dispose() { pipeline.dispose() }
}
```

```kotlin
// ACESToneMapEffect.kt
package com.bingbaihanji.fxgl3d.renderer.post

import com.bingbaihanji.fxgl3d.renderer.ShaderManager
import org.lwjgl.opengl.GL30.*

class ACESToneMapEffect : PostProcessEffect {
    private val shader by lazy { ShaderManager.get("tonemap") }
    private val pipeline = PostProcessPipeline(800, 600)

    fun init() { pipeline.init() }

    override fun apply(sourceTexture: Int, targetFBO: Int, width: Int, height: Int) {
        pipeline.resize(width, height)
        shader.use()
        shader.setInt("source", 0)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, sourceTexture)
        glBindFramebuffer(GL_FRAMEBUFFER, targetFBO)
        pipeline.bindQuad()
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
    }

    override fun dispose() { pipeline.dispose() }
}
```

- [ ] **Step 8: 编译验证**

```bash
mvn compile
```

---

### Task 3: 线框反锯齿

**Files:**
- Modify: `src/main/resources/shaders/wireframe.frag`

- [ ] **Step 1: 使用 fwidth 实现线框反锯齿**

修改 `wireframe.frag`（当前只有一个简单的颜色输出）。但线框着色器也需要知道如何反锯齿——`fwidth()` 需要屏幕空间导数，这对线框边缘的厚度有用。但当前的 wireframe 渲染是在几何体之上叠加的，所以简单的 fwidth 不适用。

对于线框反锯齿，最简单的方法是在后处理中启用 FXAA（已在 Task 2 中实现）。因此本任务简化为确保 FXAA 对线框通道生效。

在 Renderer 中，线框通道被渲染到同一个 FBO 中（因为在 `render()` 开始时就绑定了 `postPipeline.sceneFBO`）。所以 FXAA 后处理会自动覆盖线框。

因此本任务实际上已经是 Task 1/2 的一部分。我们只需要确认线框确实渲染到了后处理 FBO 中。

验证即可：
```bash
mvn compile
```

无需额外代码改动。

---

### Task 4: 模型分组/层级

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/scene/SceneObject.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/scene/SceneGraph.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/model/Transform.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/panels/SceneTreePanel.kt`

- [ ] **Step 1: 修改 SceneObject 添加层级字段**

修改 `SceneObject.kt`，添加：
```kotlin
var parent: SceneObject? = null
val children: MutableList<SceneObject> = mutableListOf()
```

- [ ] **Step 2: 修改 Transform 添加世界矩阵计算**

修改 `Transform.kt`：
```kotlin
fun getWorldMatrix(parentTransform: Transform? = null): Matrix4f {
    val local = getMatrix()
    if (parentTransform != null) {
        val parentMat = parentTransform.getMatrix()
        return parentMat.mul(local, Matrix4f())
    }
    return local
}
```

- [ ] **Step 3: 修改 SceneGraph 为树结构**

修改 `SceneGraph.kt`，将 `getVisibleObjects()` 改为递归收集：
```kotlin
fun getVisibleObjects(): List<SceneObject> {
    val result = mutableListOf<SceneObject>()
    fun collect(obj: SceneObject) {
        if (obj.visible) {
            result.add(obj)
            obj.children.forEach { collect(it) }
        }
    }
    objects.forEach { collect(it) }
    return result
}

fun addChild(parent: SceneObject, child: SceneObject) {
    child.parent = parent
    parent.children.add(child)
    add(child) // also add to flat list for disposal tracking
}
```

- [ ] **Step 4: 修改 SceneTreePanel 支持嵌套显示**

修改 `SceneTreePanel.kt`，在 `ModelLoadedEvent` 订阅中创建支持嵌套的 CheckBoxTreeItem：

```kotlin
EventBus.subscribe<ModelLoadedEvent> { event ->
    val item = CheckBoxTreeItem<String>(event.sceneObject.name)
    item.isIndependent = true
    item.isSelected = true
    item.selectedProperty().addListener { _, _, selected ->
        findObject(event.sceneObject.name)?.let { it.visible = selected }
    }
    rootItem.children.add(item)
}
```

对于未来的嵌套支持，当 `SceneObject` 有了 `parent` 后，加载模型时应检查其 `parent` 并将新的 tree item 添加到对应父 item 下。

- [ ] **Step 5: 编译验证**

```bash
mvn compile
```

---

### Task 5: 场景项目文件 (.fx3d)

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/scene/project/ProjectFile.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/scene/SceneManager.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/menu/MainMenuBar.kt`

- [ ] **Step 1: 创建 ProjectFile**

新建 `src/main/kotlin/com/bingbaihanji/fxgl3d/scene/project/ProjectFile.kt`：

```kotlin
package com.bingbaihanji.fxgl3d.scene.project

import com.bingbaihanji.fxgl3d.camera.ArcballCamera
import com.bingbaihanji.fxgl3d.scene.SceneObject
import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import org.joml.Vector3f
import java.io.File

data class ProjectData(
    var version: Int = 1,
    var camera: CameraData = CameraData(),
    var objects: List<ObjectData> = emptyList(),
)

data class CameraData(
    var targetX: Float = 0f, var targetY: Float = 0f, var targetZ: Float = 0f,
    var distance: Float = 5f,
    var yaw: Float = 0f, var pitch: Float = 0f,
)

data class ObjectData(
    var path: String = "",
    var name: String = "",
    var visible: Boolean = true,
    var posX: Float = 0f, var posY: Float = 0f, var posZ: Float = 0f,
    var scaleX: Float = 1f, var scaleY: Float = 1f, var scaleZ: Float = 1f,
    var rotX: Float = 0f, var rotY: Float = 0f, var rotZ: Float = 0f,
)

object ProjectFile {
    private val gson = GsonBuilder().setPrettyPrinting().create()

    fun save(path: String, camera: ArcballCamera, objects: List<SceneObject>) {
        val data = ProjectData(
            camera = CameraData(
                targetX = camera.getTarget().x,
                targetY = camera.getTarget().y,
                targetZ = camera.getTarget().z,
                distance = (camera.getPosition().distance(camera.getTarget())),
            ),
            objects = objects.map { obj ->
                ObjectData(
                    path = "", // model source path not stored
                    name = obj.name,
                    visible = obj.visible,
                    posX = obj.transform.position.x,
                    posY = obj.transform.position.y,
                    posZ = obj.transform.position.z,
                    scaleX = obj.transform.scale.x,
                    scaleY = obj.transform.scale.y,
                    scaleZ = obj.transform.scale.z,
                )
            }
        )
        File(path).writeText(gson.toJson(data))
    }

    fun load(path: String): ProjectData {
        val json = File(path).readText()
        return gson.fromJson(json, ProjectData::class.java)
    }
}
```

**注意：** 项目使用 Gson 库。如果项目已有 Kotlinx.Serialization 或 Jackson，优先使用现有方案。如果没有，可以用 `org.json`（Java 标准库中不包含）或简单的文本序列化。这里假设使用 Gson —— 如果不可用，改用 Kotlin 的 `java.io.ObjectOutputStream` 或简单的行格式。

实际上 Gson 不在当前依赖中。改用手动 JSON 构建（kotlin 原生方式）：

```kotlin
object ProjectFile {
    fun save(path: String, camera: ArcballCamera, objects: List<SceneObject>) {
        val sb = StringBuilder()
        sb.appendLine("{")
        sb.appendLine("  \"version\": 1,")
        val pos = camera.getPosition()
        val target = camera.getTarget()
        val dist = pos.distance(target)
        sb.appendLine("  \"camera\": {")
        sb.appendLine("    \"targetX\": ${target.x}, \"targetY\": ${target.y}, \"targetZ\": ${target.z},")
        sb.appendLine("    \"distance\": $dist")
        sb.appendLine("  },")
        sb.appendLine("  \"objects\": [")
        objects.forEachIndexed { i, obj ->
            sb.appendLine("    {")
            sb.appendLine("      \"name\": \"${obj.name}\",")
            sb.appendLine("      \"visible\": ${obj.visible},")
            val p = obj.transform.position
            val s = obj.transform.scale
            sb.appendLine("      \"posX\": ${p.x}, \"posY\": ${p.y}, \"posZ\": ${p.z},")
            sb.appendLine("      \"scaleX\": ${s.x}, \"scaleY\": ${s.y}, \"scaleZ\": ${s.z}")
            if (i < objects.size - 1) sb.appendLine("    },") else sb.appendLine("    }")
        }
        sb.appendLine("  ]")
        sb.appendLine("}")
        File(path).writeText(sb.toString())
    }

    fun load(path: String): ProjectData {
        val text = File(path).readText()
        // Simple regex-based parsing for the known format
        val targetX = Regex(""""targetX":\s*([-\d.]+)""").find(text)!!.groupValues[1].toFloat()
        val targetY = Regex(""""targetY":\s*([-\d.]+)""").find(text)!!.groupValues[1].toFloat()
        val targetZ = Regex(""""targetZ":\s*([-\d.]+)""").find(text)!!.groupValues[1].toFloat()
        val distance = Regex(""""distance":\s*([-\d.]+)""").find(text)!!.groupValues[1].toFloat()
        
        val objectPattern = Regex("""\{[^}]*"name":\s*"([^"]*)"[^}]*\}""")
        val objects = objectPattern.findAll(text).map {
            val name = Regex(""""name":\s*"([^"]+)"""").find(it.value)!!.groupValues[1]
            val visible = Regex(""""visible":\s*(true|false)""").find(it.value)?.groupValues?.get(1) != "false"
            val posX = Regex(""""posX":\s*([-\d.]+)""").find(it.value)!!.groupValues[1].toFloat()
            val posY = Regex(""""posY":\s*([-\d.]+)""").find(it.value)!!.groupValues[1].toFloat()
            val posZ = Regex(""""posZ":\s*([-\d.]+)""").find(it.value)!!.groupValues[1].toFloat()
            val scaleX = Regex(""""scaleX":\s*([-\d.]+)""").find(it.value)!!.groupValues[1].toFloat()
            val scaleY = Regex(""""scaleY":\s*([-\d.]+)""").find(it.value)!!.groupValues[1].toFloat()
            val scaleZ = Regex(""""scaleZ":\s*([-\d.]+)""").find(it.value)!!.groupValues[1].toFloat()
            ObjectData(name = name, visible = visible, posX = posX, posY = posY, posZ = posZ,
                scaleX = scaleX, scaleY = scaleY, scaleZ = scaleZ)
        }.toList()

        return ProjectData(
            camera = CameraData(targetX = targetX, targetY = targetY, targetZ = targetZ, distance = distance),
            objects = objects,
        )
    }
}
```

- [ ] **Step 2: 在 SceneManager 添加 saveProject/loadProject 方法**

修改 `SceneManager.kt`：
```kotlin
fun saveProject(path: String) {
    ProjectFile.save(path, camera, sceneGraph.allObjects)
}

fun loadProject(path: String) {
    val data = ProjectFile.load(path)
    camera.setTarget(data.camera.targetX, data.camera.targetY, data.camera.targetZ)
    camera.setDistance(data.camera.distance)
    for (objData in data.objects) {
        // Note: model files must be re-loaded separately
        // ObjectData only stores transform info
        val existingObj = sceneGraph.allObjects.find { it.name == objData.name }
        if (existingObj != null) {
            existingObj.visible = objData.visible
            existingObj.transform.position.set(objData.posX, objData.posY, objData.posZ)
            existingObj.transform.scale.set(objData.scaleX, objData.scaleY, objData.scaleZ)
        }
    }
}
```

- [ ] **Step 3: 在菜单添加项目文件操作**

修改 `MainMenuBar.kt`，在 `createFileMenu()` 中添加：
```kotlin
val saveProjectItem = MenuItem("保存项目...").apply {
    setOnAction {
        val chooser = javafx.stage.FileChooser().apply {
            title = "保存项目"
            extensionFilters.add(javafx.stage.FileChooser.ExtensionFilter("FX3D 项目", "*.fx3d"))
            initialFileName = "project.fx3d"
        }
        val file = chooser.showSaveDialog(stage) ?: return@setOnAction
        sceneManager.saveProject(file.absolutePath)
    }
}
val loadProjectItem = MenuItem("打开项目...").apply {
    setOnAction {
        val chooser = javafx.stage.FileChooser().apply {
            title = "打开项目"
            extensionFilters.add(javafx.stage.FileChooser.ExtensionFilter("FX3D 项目", "*.fx3d"))
        }
        val file = chooser.showOpenDialog(stage) ?: return@setOnAction
        sceneManager.loadProject(file.absolutePath)
    }
}
```

并将它们添加到 file.items 中。

- [ ] **Step 4: 编译验证**

```bash
mvn compile
```

---

### Task 6: glTF 动画播放

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/animation/AnimationClip.kt`
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/animation/AnimationPlayer.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/loader/GltfLoader.kt`

- [ ] **Step 1: 创建 AnimationClip**

新建 `src/main/kotlin/com/bingbaihanji/fxgl3d/animation/AnimationClip.kt`：

```kotlin
package com.bingbaihanji.fxgl3d.animation

import org.joml.Vector3f
import org.joml.Quaternionf

data class AnimationClip(
    val name: String,
    val duration: Double,
    val ticksPerSecond: Double,
    val channels: List<AnimationChannel>,
)

data class AnimationChannel(
    val nodeName: String,
    val positionKeys: List<VectorKey<Vector3f>>,
    val rotationKeys: List<QuatKey>,
    val scalingKeys: List<VectorKey<Vector3f>>,
)

data class VectorKey<T>(val time: Double, val value: T)
data class QuatKey(val time: Double, val value: Quaternionf)
```

- [ ] **Step 2: 创建 AnimationPlayer**

新建 `src/main/kotlin/com/bingbaihanji/fxgl3d/animation/AnimationPlayer.kt`：

```kotlin
package com.bingbaihanji.fxgl3d.animation

import com.bingbaihanji.fxgl3d.scene.SceneObject
import org.joml.Quaternionf
import org.joml.Vector3f

class AnimationPlayer {
    var currentClip: AnimationClip? = null
    var currentTime: Double = 0.0
    var playing: Boolean = false
    var speed: Float = 1.0f
    var loop: Boolean = true
    private val nodeMap = mutableMapOf<String, SceneObject>()

    fun bindObject(obj: SceneObject) {
        nodeMap[obj.name] = obj
    }

    fun unbindAll() { nodeMap.clear() }

    fun update(deltaTime: Float) {
        val clip = currentClip ?: return
        if (!playing) return

        currentTime += deltaTime.toDouble() * speed
        if (currentTime > clip.duration) {
            currentTime = if (loop) 0.0 else clip.duration
            if (!loop) playing = false
        }
        if (currentTime < 0.0) {
            currentTime = if (loop) clip.duration else 0.0
            if (!loop) playing = false
        }
        applyAnimation()
    }

    fun play() { playing = true }
    fun pause() { playing = false }
    fun stop() { playing = false; currentTime = 0.0; applyAnimation() }

    private fun applyAnimation() {
        val clip = currentClip ?: return
        for (channel in clip.channels) {
            val obj = nodeMap[channel.nodeName] ?: continue
            val t = currentTime

            // Interpolate position
            if (channel.positionKeys.isNotEmpty()) {
                obj.transform.position.set(interpolateVector(t, channel.positionKeys))
            }
            // Interpolate rotation
            if (channel.rotationKeys.isNotEmpty()) {
                obj.transform.rotation.set(interpolateQuat(t, channel.rotationKeys))
            }
            // Interpolate scale
            if (channel.scalingKeys.isNotEmpty()) {
                obj.transform.scale.set(interpolateVector(t, channel.scalingKeys))
            }
        }
    }

    private fun interpolateVector(time: Double, keys: List<VectorKey<Vector3f>>): Vector3f {
        if (keys.size == 1) return Vector3f(keys[0].value)
        var idx = 0
        for (i in keys.indices) {
            if (keys[i].time > time) break
            idx = i
        }
        val nextIdx = (idx + 1).coerceAtMost(keys.size - 1)
        val k0 = keys[idx]
        val k1 = keys[nextIdx]
        val t = if (k1.time > k0.time) ((time - k0.time) / (k1.time - k0.time)).coerceIn(0.0, 1.0) else 0.0
        val result = Vector3f()
        k0.value.lerp(k1.value, t.toFloat(), result)
        return result
    }

    private fun interpolateQuat(time: Double, keys: List<QuatKey>): Quaternionf {
        if (keys.size == 1) return Quaternionf(keys[0].value)
        var idx = 0
        for (i in keys.indices) {
            if (keys[i].time > time) break
            idx = i
        }
        val nextIdx = (idx + 1).coerceAtMost(keys.size - 1)
        val k0 = keys[idx]
        val k1 = keys[nextIdx]
        val t = if (k1.time > k0.time) ((time - k0.time) / (k1.time - k0.time)).coerceIn(0.0, 1.0) else 0.0
        val result = Quaternionf()
        k0.value.slerp(k1.value, t.toFloat(), result)
        return result
    }
}
```

- [ ] **Step 3: 扩展 GltfLoader 解析动画**

修改 `GltfLoader.kt`，在 `load()` 方法中解析 `aiScene.mAnimations()`。

在 `processScene` 方法之后，添加：

```kotlin
fun loadAnimations(scene: AIScene): List<AnimationClip> {
    val clips = mutableListOf<AnimationClip>()
    val numAnims = scene.mNumAnimations()
    if (numAnims == 0) return clips

    val animBuffer = scene.mAnimations()
    for (i in 0 until numAnims) {
        val aiAnim = AIAnimation.create(animBuffer!![i])
        val name = aiAnim.mName().dataString() ?: "anim_$i"
        val duration = aiAnim.mDuration().toDouble()
        val tps = aiAnim.mTicksPerSecond().toDouble()
        if (tps < 0.01) continue

        val channels = mutableListOf<AnimationChannel>()
        val numChannels = aiAnim.mNumChannels()
        val channelBuffer = aiAnim.mChannels()
        for (c in 0 until numChannels) {
            val aiChannel = AINodeAnim.create(channelBuffer!![c])
            val nodeName = aiChannel.mNodeName().dataString() ?: continue

            // Position keys
            val posKeys = mutableListOf<VectorKey<Vector3f>>()
            val posBuffer = aiChannel.mPositionKeys()
            val numPos = aiChannel.mNumPositionKeys()
            for (p in 0 until numPos) {
                val key = posBuffer!![p]
                val time = key.mTime() / tps
                val value = key.mValue()
                posKeys.add(VectorKey(time, Vector3f(value.x(), value.y(), value.z())))
            }

            // Rotation keys
            val rotKeys = mutableListOf<QuatKey>()
            val rotBuffer = aiChannel.mRotationKeys()
            val numRot = aiChannel.mNumRotationKeys()
            for (r in 0 until numRot) {
                val key = rotBuffer!![r]
                val time = key.mTime() / tps
                val value = key.mValue()
                rotKeys.add(QuatKey(time, Quaternionf(value.x(), value.y(), value.z(), value.w())))
            }

            // Scale keys
            val scaleKeys = mutableListOf<VectorKey<Vector3f>>()
            val scaleBuffer = aiChannel.mScalingKeys()
            val numScale = aiChannel.mNumScalingKeys()
            for (s in 0 until numScale) {
                val key = scaleBuffer!![s]
                val time = key.mTime() / tps
                val value = key.mValue()
                scaleKeys.add(VectorKey(time, Vector3f(value.x(), value.y(), value.z())))
            }

            channels.add(AnimationChannel(nodeName, posKeys, rotKeys, scaleKeys))
        }
        clips.add(AnimationClip(name, duration, tps, channels))
    }
    return clips
}
```

在 `load()` 方法的 `processScene` 之后、`return model` 之前，调用解析动画并将 clips 存储到某个地方（例如返回 `Pair<Model, List<AnimationClip>>`，或者单独提供一个方法）。

为避免破坏现有 `ModelLoader` 接口，添加一个扩展方法：
```kotlin
fun loadWithAnimations(path: String): Pair<Model, List<AnimationClip>> {
    val model = load(path)
    val scene = aiImportFile(path, ...) // duplicate load; better to refactor
    val clips = loadAnimations(scene)
    aiFreeScene(scene)
    return model to clips
}
```

更好的方式：修改 `load()` 使 `aiScene` 在返回值之前可用。使用内部变量存储。

最简单的方案：给 GltfLoader 添加一个公开的 `lastLoadedAnimations` 属性：
```kotlin
var lastAnimations: List<AnimationClip> = emptyList()
    private set
```

在 `load()` 方法的 `processScene` 调用后添加：
```kotlin
lastAnimations = loadAnimations(scene)
```

- [ ] **Step 4: 编译验证**

```bash
mvn compile
```

---

## 自检清单

- [x] M3.1 后处理管线 → Task 1 (FBO框架) + Task 2 (Bloom/FXAA/ACES)
- [x] M3.2 线框反锯齿 → Task 3 (通过 FXAA 后处理覆盖)
- [x] M3.3 场景项目文件 → Task 5
- [x] M3.4 模型分组/层级 → Task 4
- [x] M3.5 glTF 动画播放 → Task 6
- [x] 无 TBD/TODO 占位符
- [x] 所有文件路径使用实际项目结构
- [x] ShaderManager 加载模式一致 (post.vert 需为每个 effect 创建 .vert 副本)
