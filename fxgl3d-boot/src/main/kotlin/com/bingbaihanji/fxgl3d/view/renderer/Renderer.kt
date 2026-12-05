package com.bingbaihanji.fxgl3d.view.renderer

import com.bingbaihanji.fxgl3d.controller.ArcballCamera
import com.bingbaihanji.fxgl3d.controller.SceneGraph
import com.bingbaihanji.fxgl3d.controller.SceneObject
import com.bingbaihanji.fxgl3d.graphics.EnvironmentMap
import com.bingbaihanji.fxgl3d.util.Config
import com.bingbaihanji.fxgl3d.view.renderer.pass.*
import com.bingbaihanji.fxgl3d.view.renderer.post.*
import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.opengl.GL30.*
import org.slf4j.LoggerFactory

private val logger = LoggerFactory.getLogger(Renderer::class.java)

/** 场景渲染器入口，管理所有渲染通道、阴影映射与后处理管线。 */
class Renderer(
    private val sceneGraph: SceneGraph,
    var camera: ArcballCamera? = null,
) {
    val lightManager = LightManager()
    private val shadowMap = ShadowMap()
    private val geometryPass = GeometryPass(lightManager, shadowMap)
    private val wireframePass = WireframePass()
    private val normalPass = NormalPass()
    private val overlayPass = OverlayPass()
    private val outlinePass = OutlinePass()
    val envMap = EnvironmentMap()
    val postPipeline = PostProcessPipeline(800, 600)
    private val skyboxRenderer = SkyboxRenderer()
    private val pbrPass = PBRPass(lightManager, shadowMap, envMap)
    private val trackball = TrackballSphere()
    private val trackballRenderer = TrackballRenderer(trackball)
    private val frustumCuller = FrustumCuller()
    private val occlusionCuller = OcclusionCuller()
    var modelCenter = Vector3f(0f, 0f, 0f)
    var trackballRadius: Float = 1.0f

    private var gridVao = 0;
    private var gridIndexCount = 0
    private var axesVao = 0;
    private var axesIndexCount = 0

    // 可复用列表，避免每帧分配（仅 GL 线程访问，无需同步）
    private val reusableObjects = mutableListOf<SceneObject>()
    private val reusableVisible = mutableListOf<SceneObject>()
    private val reusableOccluded = mutableListOf<SceneObject>()
    private val reusableOpaque = mutableListOf<SceneObject>()
    private val reusableTransparent = mutableListOf<SceneObject>()

    /** 初始化 OpenGL 状态、阴影映射、后处理管线及平移操纵杆。 */
    fun init() {
        glEnable(GL_DEPTH_TEST)
        glDepthFunc(GL_LESS)
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glEnable(0x8642) // GL_PROGRAM_POINT_SIZE
        glCullFace(GL_BACK)
        shadowMap.init()
        postPipeline.init()
        trackball.init()

        postPipeline.addEffect(SSAOEffect().apply { init() })
        postPipeline.addEffect(SSREffect().apply { init() })
        postPipeline.addEffect(BloomEffect().apply { init() })
        postPipeline.addEffect(FXAAEffect().apply { init() })
        postPipeline.addEffect(ACESToneMapEffect().apply { init() })
    }

    /** 每帧执行全部渲染通道：阴影预pass、几何/PBR、轮廓、线框、法线、叠加、Trackball 及后处理。 */
    fun render(
        viewMatrix: Matrix4f, projMatrix: Matrix4f, cameraPos: Vector3f, cameraTarget: Vector3f,
        rotationViewMatrix: Matrix4f, viewportW: Int, viewportH: Int,
        selectedObject: SceneObject?, suppressOutline: Boolean = false,
    ) {
        val bg = Config.render.backgroundColor
        glClearColor(bg.red.toFloat(), bg.green.toFloat(), bg.blue.toFloat(), bg.opacity.toFloat())

        if (Config.render.cullFace) {
            glEnable(GL_CULL_FACE)
        } else {
            glDisable(GL_CULL_FACE)
        }

        // Save current FBO (GLCanvas may use non-zero internal FBO)
        val prevFBO = glGetInteger(GL_FRAMEBUFFER_BINDING)

        envMap.processPendingLoad()
        // IBL 预计算会把 viewport 改成 512x512 等小尺寸，必须立即恢复，否则当帧场景渲染错位
        glViewport(0, 0, viewportW, viewportH)
        postPipeline.resize(viewportW, viewportH)
        if (Config.render.postProcessing) {
            glBindFramebuffer(GL_FRAMEBUFFER, postPipeline.msaaFBO)
        }
        // Clear AFTER binding the correct target (FBO or default framebuffer)
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)

        if (Config.render.showSkybox) {
            val skyScale =
                if (camera?.orthographic == true) (1f / kotlin.math.abs(projMatrix.m00())).coerceAtMost(500f) else 1f
            skyboxRenderer.render(viewMatrix, projMatrix, 0, envMap.hdrEquirectTex, Config.render.skyboxMode, skyScale)
        }

        sceneGraph.getVisibleObjectsInto(reusableObjects)

        // Frustum culling
        val vpMatrix = projMatrix.mul(viewMatrix, org.joml.Matrix4f())
        frustumCuller.cullInto(reusableObjects, vpMatrix, reusableVisible)

        // Occlusion culling (hardware — after frustum, before shadow pass)
        val workingSet: List<SceneObject> = if (Config.render.occlusionCulling) {
            occlusionCuller.cull(reusableVisible, viewMatrix, projMatrix, reusableOccluded)
            reusableOccluded
        } else {
            reusableVisible
        }

        // Shadow depth pre-pass (CSM)
        val dirLights = lightManager.directionalLights
        if (Config.render.usePBR && dirLights.any { it.castsShadows }) {
            shadowPrePass(reusableObjects, dirLights, cameraPos, viewportW, viewportH)
        }

        // Split into opaque and transparent groups (in-place, no allocation)
        reusableOpaque.clear()
        reusableTransparent.clear()
        val sortMat = Matrix4f()
        for (obj in workingSet) {
            if (obj.isTransparent) reusableTransparent.add(obj) else reusableOpaque.add(obj)
        }
        reusableTransparent.sortByDescending { obj ->
            obj.transform.getMatrix(sortMat)
            val dx = sortMat.m30() - cameraPos.x
            val dy = sortMat.m31() - cameraPos.y
            val dz = sortMat.m32() - cameraPos.z
            dx * dx + dy * dy + dz * dz
        }

        try {
            if (Config.render.usePBR) {
                glDepthMask(true)
                pbrPass.render(reusableOpaque, viewMatrix, projMatrix, cameraPos)
                glDepthMask(false)
                try {
                    pbrPass.render(reusableTransparent, viewMatrix, projMatrix, cameraPos)
                } finally {
                    glDepthMask(true)
                }
            } else {
                glDepthMask(true)
                geometryPass.render(reusableOpaque, viewMatrix, projMatrix, cameraPos)
                glDepthMask(false)
                try {
                    geometryPass.render(reusableTransparent, viewMatrix, projMatrix, cameraPos)
                } finally {
                    glDepthMask(true)
                }
            }
        } catch (e: Exception) {
            logger.error("Geometry pass error: {}", e.message)
            glDepthMask(true)
        }

        if (selectedObject != null && !suppressOutline) {
            try {
                outlinePass.render(selectedObject, viewMatrix, projMatrix)
            } catch (e: Exception) {
                logger.error("Outline pass error: {}", e.message)
            }
        }

        if (Config.render.showWireframe)
            try {
                wireframePass.render(reusableObjects, viewMatrix, projMatrix)
            } catch (e: Exception) {
                logger.error("Wireframe pass error: {}", e.message)
            }

        if (Config.render.showNormals)
            try {
                normalPass.render(reusableObjects, viewMatrix, projMatrix)
            } catch (e: Exception) {
                logger.error("Normal pass error: {}", e.message)
            }

        try {
            // Snapshot measurement data (volatile fields read once for frame consistency)
            val measSnapshot = sceneGraph.measurements
            val pendSnapshot = sceneGraph.pendingMeasurePoints
            val prevSnapshot = sceneGraph.previewPoint
            val snapSnapshot = sceneGraph.measureSnapPoints

            overlayPass.render(
                reusableObjects,
                viewMatrix,
                projMatrix,
                gridVao,
                gridIndexCount,
                axesVao,
                axesIndexCount,
                cameraTarget,
                measSnapshot,
                pendSnapshot,
                prevSnapshot,
                snapSnapshot
            )
        } catch (e: Exception) {
            logger.error("Overlay pass error: {}", e.message)
        }

        // Trackball sphere (follows selected object's full transform)
        if (Config.render.showTrackball) {
            trackballRenderer.render(selectedObject, modelCenter, trackballRadius, viewMatrix, projMatrix)
        }

        // Restore full viewport (after any viewport changes)
        glViewport(0, 0, viewportW, viewportH)

        if (selectedObject != null) {
            // translation gizmo removed
        }

        // Resolve MSAA → sceneFBO before post-processing reads the texture
        if (Config.render.postProcessing && Config.render.msaaSamples > 0) {
            postPipeline.resolveToSceneFbo(viewportW, viewportH)
        }

        // Post-processing
        if (Config.render.postProcessing) {
            val projArr = FloatArray(16)
            projMatrix.get(projArr)
            postPipeline.projectionMatrix = projArr
            val viewArr = FloatArray(16)
            viewMatrix.get(viewArr)
            postPipeline.viewMatrix = viewArr
            postPipeline.apply()
            postPipeline.blitToScreen(prevFBO)
        }
    }

    /** 设置网格与坐标轴的 VAO 及索引数量，供 OverlayPass 使用。 */
    fun setOverlayVAOs(gridVao: Int, gridCount: Int, axesVao: Int, axesCount: Int) {
        this.gridVao = gridVao; this.gridIndexCount = gridCount
        this.axesVao = axesVao; this.axesIndexCount = axesCount
    }

    private fun shadowPrePass(
        objects: List<SceneObject>, dirLights: List<com.bingbaihanji.fxgl3d.view.renderer.DirectionalLight>,
        cameraPos: Vector3f, viewportW: Int, viewportH: Int
    ) {
        val cam = camera ?: return
        val shadowLight = dirLights.first { it.castsShadows }
        val camRot = cam.getRotationQuat()
        val camForward = camRot.transform(Vector3f(0f, 0f, -1f)).normalize()
        val camUp = camRot.transform(Vector3f(0f, 1f, 0f)).normalize()
        val camRight = camRot.transform(Vector3f(1f, 0f, 0f)).normalize()
        val camNear = cam.nearPlane
        val camFar = cam.farPlane
        val aspect = viewportW.toFloat() / viewportH.toFloat()
        // 正交投影下视锥截面不随距离变化，直接用正交半高；透视才用 tan(fov) 推算
        val nearH: Float
        val farH: Float
        if (cam.orthographic) {
            val camDist = cam.getPosition().distance(cam.getTarget())
            val h = camDist * 0.8f * kotlin.math.max(1f, aspect)
            nearH = h; farH = h
        } else {
            val halfFovTan = kotlin.math.tan(cam.fov / 2f)
            val maxHExtent = halfFovTan * kotlin.math.max(1f, aspect)
            nearH = maxHExtent * camNear
            farH = maxHExtent * camFar
        }
        shadowMap.renderDepthMap(
            objects, shadowLight.direction, cameraPos,
            camForward, camUp, camRight, camNear, camFar,
            nearH, farH
        )
    }

    /** 释放所有 GPU 资源：操纵杆、阴影映射、环境贴图、后处理管线。 */
    fun dispose() {
        shadowMap.dispose()
        envMap.dispose()
        postPipeline.dispose()
        occlusionCuller.dispose()
        skyboxRenderer.dispose()
        trackball.dispose()
        geometryPass.dispose()
        pbrPass.dispose()
        ShaderManager.dispose()
    }
}
