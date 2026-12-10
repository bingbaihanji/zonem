package com.bingbaihanji.zonem.draw.opengl

import com.bingbaihanji.zonem.api.structure.EnvironmentStatus
import com.bingbaihanji.zonem.api.draw.GpuTaskQueue
import com.bingbaihanji.zonem.api.structure.ImageData
import com.bingbaihanji.zonem.api.draw.MeshHandle
import com.bingbaihanji.zonem.api.structure.PrimitiveTopology
import com.bingbaihanji.zonem.api.structure.RenderFrame
import com.bingbaihanji.zonem.api.structure.RenderItem
import com.bingbaihanji.zonem.api.structure.RenderMeshData
import com.bingbaihanji.zonem.api.structure.RenderSettings
import com.bingbaihanji.zonem.api.structure.RenderStats
import com.bingbaihanji.zonem.api.draw.Renderer as ApiRenderer
import com.bingbaihanji.zonem.draw.opengl.graphics.EnvironmentMap
import com.bingbaihanji.zonem.draw.opengl.graphics.GPUBuffer
import com.bingbaihanji.zonem.draw.opengl.graphics.MaterialTextures
import com.bingbaihanji.zonem.draw.opengl.graphics.VertexLayout
import com.bingbaihanji.zonem.draw.opengl.pass.*
import com.bingbaihanji.zonem.draw.opengl.post.*
import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL30.*
import org.slf4j.LoggerFactory
import java.nio.ByteBuffer

private val logger = LoggerFactory.getLogger(OpenGlRenderer::class.java)

/**
 * 场景渲染器入口，实现 api.draw.Renderer 契约。
 * 只消费 RenderFrame 快照；不引用 core 场景类型（SceneGraph/SceneObject/相机）。
 */
class OpenGlRenderer : ApiRenderer {
    private val shadowMap = ShadowMap()
    private val geometryPass = GeometryPass(shadowMap)
    private val wireframePass = WireframePass()
    private val normalPass = NormalPass()
    private val overlayPass = OverlayPass()
    private val outlinePass = OutlinePass()
    val envMap = EnvironmentMap()
    val postPipeline = PostProcessPipeline(800, 600)
    private val skyboxRenderer = SkyboxRenderer()
    private val pbrPass = PBRPass(shadowMap, envMap)
    private val trackball = TrackballSphere()
    private val trackballRenderer = TrackballRenderer(trackball)
    private val frustumCuller = FrustumCuller()
    private val occlusionCuller = OcclusionCuller()
    private val gpuPicker = GpuPicker()
    private val gridHelper = GridHelper()
    private val standardLayout = VertexLayout().withStride(16)
        .addAttribute(0, 3)  // position
        .addAttribute(1, 3)  // normal
        .addAttribute(2, 2)  // texCoord
        .addAttribute(3, 4)  // color
        .addAttribute(4, 4)  // tangent

    private val gpuTasks: GpuTaskQueue = GlTaskQueue

    private var gridVersion = -1L
    private var viewportW = 800
    private var viewportH = 600
    private var lastFrame: RenderFrame? = null
    private var stats: RenderStats = RenderStats.empty()
    @Volatile
    private var envStatus: EnvironmentStatus = EnvironmentStatus.NONE

    // 可复用列表，避免每帧分配（仅 GL 线程访问，无需同步）
    private val reusableVisible = mutableListOf<RenderItem>()
    private val reusableOccluded = mutableListOf<RenderItem>()
    private val reusableOpaque = mutableListOf<RenderItem>()
    private val reusableTransparent = mutableListOf<RenderItem>()

    /** 初始化 OpenGL 状态、阴影映射、网格、后处理管线。 */
    override fun init() {
        glEnable(GL_DEPTH_TEST)
        glDepthFunc(GL_LESS)
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glEnable(0x8642) // GL_PROGRAM_POINT_SIZE
        glCullFace(GL_BACK)
        shadowMap.init()
        gridHelper.init()
        postPipeline.init(RenderSettings.defaults())
        trackball.init()

        postPipeline.addEffect(SSAOEffect().apply { init() })
        postPipeline.addEffect(SSREffect().apply { init() })
        postPipeline.addEffect(BloomEffect().apply { init() })
        postPipeline.addEffect(FXAAEffect().apply { init() })
        postPipeline.addEffect(ACESToneMapEffect().apply { init() })
    }

    override fun resize(width: Int, height: Int) {
        viewportW = width
        viewportH = height
    }

    /** 每帧执行全部渲染通道：阴影预pass、几何/PBR、轮廓、线框、法线、叠加、Trackball 及后处理。 */
    override fun render(frame: RenderFrame) {
        val startNs = System.nanoTime()
        GlTaskQueue.processPending()
        lastFrame = frame
        val settings = frame.settings
        val pipeline = settings.pipeline

        val vpw = frame.viewportWidth.takeIf { it > 0 } ?: viewportW
        val vph = frame.viewportHeight.takeIf { it > 0 } ?: viewportH
        viewportW = vpw
        viewportH = vph

        val bg = settings.colors.backgroundColor
        glClearColor(bg.r, bg.g, bg.b, bg.a)

        if (pipeline.cullFace) glEnable(GL_CULL_FACE) else glDisable(GL_CULL_FACE)

        // Save current FBO (GLCanvas may use non-zero internal FBO)
        val prevFBO = glGetInteger(GL_FRAMEBUFFER_BINDING)

        envMap.processPendingLoad()
        if (envStatus == EnvironmentStatus.LOADING) {
            envStatus = if (envMap.isLoaded) EnvironmentStatus.READY else EnvironmentStatus.FAILED
        }
        // IBL 预计算会把 viewport 改成小尺寸，必须立即恢复
        glViewport(0, 0, vpw, vph)
        postPipeline.resize(vpw, vph, settings)
        if (pipeline.postProcessing) {
            glBindFramebuffer(GL_FRAMEBUFFER, postPipeline.msaaFBO)
        }
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)

        if (settings.environment.showSkybox) {
            val skyScale =
                if (frame.isOrthographic) (1f / kotlin.math.abs(frame.projectionMatrix.m00())).coerceAtMost(500f) else 1f
            skyboxRenderer.render(
                frame.viewMatrix, frame.projectionMatrix, 0,
                envMap.hdrEquirectTex, settings.environment.skyboxMode, skyScale
            )
        }

        // Frustum culling（frame.items 为可见项全量）
        val vpMatrix = frame.projectionMatrix.mul(frame.viewMatrix, Matrix4f())
        frustumCuller.cullInto(frame.items, vpMatrix, reusableVisible)

        // Occlusion culling (hardware — after frustum, before shadow pass)
        val workingSet: List<RenderItem> = if (pipeline.occlusionCulling) {
            occlusionCuller.cull(reusableVisible, frame, reusableOccluded)
            reusableOccluded
        } else {
            reusableVisible
        }

        // Shadow depth pre-pass (CSM)
        val dirLights = frame.directionalLights
        if (pipeline.usePBR && dirLights.any { it.castsShadows }) {
            shadowPrePass(workingSet, frame, dirLights.first { it.castsShadows }.direction, vpw, vph)
        }

        // Split into opaque and transparent groups (in-place, no allocation)
        reusableOpaque.clear()
        reusableTransparent.clear()
        for (item in workingSet) {
            if (item.isTransparent) reusableTransparent.add(item) else reusableOpaque.add(item)
        }
        val camPos = frame.cameraPosition
        reusableTransparent.sortByDescending { item ->
            val dx = item.worldPosition.x - camPos.x
            val dy = item.worldPosition.y - camPos.y
            val dz = item.worldPosition.z - camPos.z
            dx * dx + dy * dy + dz * dz
        }

        // 网格化(线框):与 Android SceneMode WIREFRAME 对齐——只用线框绘制实体,
        // 线色来自正常材质着色(贴图/顶点色),不再叠加黑色 WireframePass。
        // 点云化优先于点云模式(两者在菜单中互斥)。
        val lineMode = settings.debug.showWireframe && !settings.debug.showPointCloud
        if (lineMode) {
            glPolygonMode(GL_FRONT_AND_BACK, GL_LINE)
            glLineWidth(1.0f)
        }
        try {
            if (pipeline.usePBR) {
                glDepthMask(true)
                pbrPass.render(frame, reusableOpaque)
                glDepthMask(false)
                try {
                    pbrPass.render(frame, reusableTransparent)
                } finally {
                    glDepthMask(true)
                }
            } else {
                glDepthMask(true)
                geometryPass.render(frame, reusableOpaque)
                glDepthMask(false)
                try {
                    geometryPass.render(frame, reusableTransparent)
                } finally {
                    glDepthMask(true)
                }
            }
        } catch (e: Exception) {
            logger.error("Geometry pass error: {}", e.message)
            glDepthMask(true)
        } finally {
            if (lineMode) glPolygonMode(GL_FRONT_AND_BACK, GL_FILL)
        }

        // 统计主通道绘制调用/图元数
        stats = collectStats(workingSet, (System.nanoTime() - startNs) / 1_000_000f)

        if ((frame.selectedPickId >= 0 || frame.selectedPartPickId >= 0) && !frame.isSuppressOutline) {
            try {
                outlinePass.render(
                    frame.items,
                    frame.selectedPickId,
                    frame.selectedPartPickId,
                    frame.viewMatrix,
                    frame.projectionMatrix,
                )
            } catch (e: Exception) {
                logger.error("Outline pass error: {}", e.message)
            }
        }

        // 线框已由实体 pass 的 GL_LINE 多边形模式呈现(彩色材质线),不再叠加黑色线框。

        if (settings.debug.showNormals) {
            try {
                normalPass.render(frame, frame.items, frame.viewMatrix, frame.projectionMatrix)
            } catch (e: Exception) {
                logger.error("Normal pass error: {}", e.message)
            }
        }

        try {
            val overlay = frame.overlay
            if (overlay.gridVersion != gridVersion) {
                gridHelper.rebuild(overlay.gridSize.toInt().coerceAtLeast(1), overlay.gridStep)
                gridVersion = overlay.gridVersion
            }
            overlayPass.render(frame, gridHelper.vao, gridHelper.indexCount)
        } catch (e: Exception) {
            logger.error("Overlay pass error: {}", e.message)
        }

        // Trackball sphere (follows selected object's transform)
        if (settings.debug.showTrackball) {
            val selected = frame.items.firstOrNull { it.pickId == frame.selectedPickId }
            trackballRenderer.render(frame, selected)
        }

        // Restore full viewport (after any viewport changes)
        glViewport(0, 0, vpw, vph)

        // Resolve MSAA → sceneFBO before post-processing reads the texture
        if (pipeline.postProcessing && pipeline.msaaSamples > 0) {
            postPipeline.resolveToSceneFbo(vpw, vph)
        }

        // Post-processing
        if (pipeline.postProcessing) {
            postPipeline.projectionMatrix = frame.projectionMatrix.get(FloatArray(16))
            postPipeline.viewMatrix = frame.viewMatrix.get(FloatArray(16))
            postPipeline.apply(settings)
            postPipeline.blitToScreen(prevFBO, settings)
        }
    }

    private fun collectStats(items: List<RenderItem>, frameTimeMs: Float): RenderStats {
        var drawCalls = 0
        var triangles = 0L
        var points = 0L
        for (item in items) {
            for (i in 0 until item.subMeshCount) {
                val sub = item.getSubMesh(i)
                val mesh = sub.getActiveMesh() as? GPUBuffer ?: continue
                drawCalls++
                when (sub.topology) {
                    PrimitiveTopology.TRIANGLES ->
                        triangles += if (mesh.indexCount > 0) mesh.indexCount / 3 else mesh.vertexCount / 3

                    PrimitiveTopology.POINTS -> points += mesh.vertexCount
                    PrimitiveTopology.LINES -> {}
                }
            }
        }
        return RenderStats(frameTimeMs, 0f, drawCalls, triangles, points)
    }

    private fun shadowPrePass(
        items: List<RenderItem>, frame: RenderFrame, lightDir: Vector3f,
        viewportW: Int, viewportH: Int
    ) {
        val camNear = frame.cameraNear
        val camFar = frame.cameraFar
        val aspect = viewportW.toFloat() / viewportH.toFloat()
        // 正交投影下视锥截面不随距离变化，直接用正交半高；透视才用 tan(fov) 推算
        val nearH: Float
        val farH: Float
        if (frame.isOrthographic) {
            val h = frame.targetDistance * 0.8f * kotlin.math.max(1f, aspect)
            nearH = h; farH = h
        } else {
            val halfFovTan = kotlin.math.tan(frame.cameraFov / 2f)
            val maxHExtent = halfFovTan * kotlin.math.max(1f, aspect)
            nearH = maxHExtent * camNear
            farH = maxHExtent * camFar
        }
        shadowMap.renderDepthMap(
            items, lightDir, frame.cameraPosition,
            frame.cameraForward, frame.cameraUp, frame.cameraRight, camNear, camFar,
            nearH, farH
        )
    }

    // ---- 网格资源托管 ----

    override fun createMesh(data: RenderMeshData): MeshHandle {
        val buffer = GPUBuffer(data.vertexCount, data.indexCount, glMode(data.topology))
        data.vertices?.let { buffer.uploadVertexData(it, standardLayout) }
        buffer.uploadIndexData(data.indices)
        return buffer
    }

    override fun createLodMesh(data: RenderMeshData, base: MeshHandle): MeshHandle {
        val baseBuffer = base as? GPUBuffer ?: return createMesh(data)
        val vertices = data.vertices
        if (vertices != null) {
            val buffer = GPUBuffer(data.vertexCount, data.indexCount, baseBuffer.renderMode)
            buffer.uploadVertexData(vertices, standardLayout)
            buffer.uploadIndexData(data.indices)
            return buffer
        }
        // 点云 LOD：与主缓冲区共享顶点 VBO，仅上传索引
        val buffer = GPUBuffer(baseBuffer.vertexCount, data.indexCount, baseBuffer.renderMode, sharedVbo = baseBuffer.vbo)
        buffer.attachSharedVertexData(standardLayout)
        buffer.uploadIndexData(data.indices)
        return buffer
    }

    override fun destroyMesh(handle: MeshHandle) {
        MaterialTextures.releaseHandle(handle)
        (handle as? GPUBuffer)?.dispose()
    }

    override fun updateSkinnedMesh(handle: MeshHandle, vertexData: java.nio.FloatBuffer) {
        val buffer = handle as? GPUBuffer ?: return
        glBindBuffer(GL_ARRAY_BUFFER, buffer.vbo)
        glBufferSubData(GL_ARRAY_BUFFER, 0, vertexData)
        glBindBuffer(GL_ARRAY_BUFFER, 0)
    }

    // ---- 环境贴图 / 着色器 ----

    override fun loadEnvironmentMap(path: String) {
        envMap.requestLoadHDR(path)
        envStatus = EnvironmentStatus.LOADING
    }

    override fun getEnvironmentStatus(): EnvironmentStatus = envStatus

    override fun reloadShaders() {
        ShaderManager.reloadAll()
    }

    // ---- GPU 拾取 ----

    override fun requestPick(x: Int, y: Int) {
        gpuPicker.requestPick(x.toFloat(), y.toFloat())
    }

    override fun pollPickId(): Int {
        val frame = lastFrame ?: return -1
        return gpuPicker.executePick(frame)
    }

    // ---- 截图 / 统计 / 任务队列 ----

    override fun readPixels(): ImageData {
        val w = viewportW
        val h = viewportH
        if (w <= 0 || h <= 0) return ImageData(0, 0, ByteBuffer.allocate(0))
        val direct = BufferUtils.createByteBuffer(w * h * 4)
        glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, direct)

        // 上下翻转（OpenGL 原点在左下）并复制到堆缓冲交给 gui 编码
        val rowSize = w * 4
        val flipped = ByteBuffer.allocate(w * h * 4)
        val row = ByteArray(rowSize)
        for (y in h - 1 downTo 0) {
            direct.position(y * rowSize)
            direct.get(row, 0, rowSize)
            flipped.put(row)
        }
        flipped.flip()
        return ImageData(w, h, flipped)
    }

    override fun getStats(): RenderStats = stats

    override fun getGpuTasks(): GpuTaskQueue = gpuTasks

    /** 释放所有 GPU 资源：阴影、环境贴图、后处理、拾取、网格与共享代理。 */
    override fun dispose() {
        shadowMap.dispose()
        envMap.dispose()
        postPipeline.dispose()
        occlusionCuller.dispose()
        BboxWireframe.dispose()
        skyboxRenderer.dispose()
        trackball.dispose()
        gpuPicker.dispose()
        gridHelper.dispose()
        geometryPass.dispose()
        pbrPass.dispose()
        MeasureRenderer.dispose()
        MaterialTextures.clear()
        ShaderManager.dispose()
        gridVersion = -1L
        lastFrame = null
    }

    private fun glMode(topology: PrimitiveTopology): Int = when (topology) {
        PrimitiveTopology.POINTS -> GL_POINTS
        PrimitiveTopology.LINES -> GL_LINES
        PrimitiveTopology.TRIANGLES -> GL_TRIANGLES
    }
}
