package com.bingbaihanji.fxgl3d.renderer

import com.bingbaihanji.fxgl3d.graphics.EnvironmentMap
import com.bingbaihanji.fxgl3d.renderer.pass.*
import com.bingbaihanji.fxgl3d.renderer.post.BloomEffect
import com.bingbaihanji.fxgl3d.renderer.post.FXAAEffect
import com.bingbaihanji.fxgl3d.renderer.post.ACESToneMapEffect
import com.bingbaihanji.fxgl3d.renderer.post.PostProcessPipeline
import com.bingbaihanji.fxgl3d.renderer.post.SSAOEffect
import com.bingbaihanji.fxgl3d.scene.SceneGraph
import com.bingbaihanji.fxgl3d.scene.SceneObject
import com.bingbaihanji.fxgl3d.scene.TrackballSphere
import com.bingbaihanji.fxgl3d.util.Config
import com.bingbaihanji.fxgl3d.util.toFloatArray
import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.opengl.GL30.*
import org.slf4j.LoggerFactory

private val logger = LoggerFactory.getLogger(Renderer::class.java)

/** 场景渲染器入口，管理所有渲染通道、阴影映射与后处理管线。 */
class Renderer(
    private val sceneGraph: SceneGraph,
) {
    private val geometryPass = GeometryPass()
    private val wireframePass = WireframePass()
    private val normalPass = NormalPass()
    private val overlayPass = OverlayPass()
    private val outlinePass = OutlinePass()
    private val lightManager = LightManager()
    private val shadowMap = ShadowMap()
    val envMap = EnvironmentMap()
    val postPipeline = PostProcessPipeline(800, 600)
    private val skyboxRenderer = SkyboxRenderer()
    private val pbrPass = PBRPass(lightManager, shadowMap, envMap)
    private val trackball = TrackballSphere()
    private val trackballRenderer = TrackballRenderer(trackball)
    private val frustumCuller = FrustumCuller()
    var modelCenter = Vector3f(0f, 0f, 0f)
    var trackballRadius: Float = 1.0f

    private var gridVao = 0;
    private var gridIndexCount = 0
    private var axesVao = 0;
    private var axesIndexCount = 0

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
        postPipeline.addEffect(BloomEffect().apply { init() })
        postPipeline.addEffect(FXAAEffect().apply { init() })
        postPipeline.addEffect(ACESToneMapEffect().apply { init() })
    }

    /** 每帧执行全部渲染通道：阴影预pass、几何/PBR、轮廓、线框、法线、叠加、Trackball 及后处理。 */
    fun render(
        viewMatrix: Matrix4f, projMatrix: Matrix4f, cameraPos: Vector3f, cameraTarget: Vector3f,
        rotationViewMatrix: Matrix4f, viewportW: Int, viewportH: Int,
        selectedObject: SceneObject?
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
        postPipeline.resize(viewportW, viewportH)
        if (Config.render.postProcessing) {
            glBindFramebuffer(GL_FRAMEBUFFER, postPipeline.msaaFBO)
        }
        // Clear AFTER binding the correct target (FBO or default framebuffer)
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)

        if (Config.render.showSkybox) {
            // Ortho: scale cube to fill ortho frustum; perspective: scale=1
            val skyScale = if (projMatrix.m33() > 0.5f) (1f / kotlin.math.abs(projMatrix.m00())).coerceAtMost(500f) else 1f
            skyboxRenderer.render(viewMatrix, projMatrix, 0, envMap.hdrEquirectTex, Config.render.skyboxMode, skyScale)
        }

        val objects = sceneGraph.getVisibleObjects()

        // Frustum culling
        val vpMatrix = projMatrix.mul(viewMatrix, org.joml.Matrix4f())
        val visibleObjects = frustumCuller.cull(objects, vpMatrix)

        // Shadow depth pre-pass
        val dirLights = lightManager.directionalLights
        if (Config.render.usePBR && dirLights.any { it.castsShadows }) {
            val shadowLight = dirLights.first { it.castsShadows }
            shadowMap.renderDepthMap(objects, shadowLight.direction, cameraTarget)
            // ShadowMap now restores framebuffer + viewport automatically
        }

        // Split into opaque and transparent groups
        val opaque = visibleObjects.filter { !it.isTransparent }
        val transparent = visibleObjects.filter { it.isTransparent }
            .sortedByDescending { obj ->
                val (min, max) = obj.model.boundingBox
                val center = Vector3f(
                    (min.x + max.x) / 2f,
                    (min.y + max.y) / 2f,
                    (min.z + max.z) / 2f
                )
                obj.transform.getMatrix().transformPosition(center).distanceSquared(cameraPos)
            }

        try {
            if (Config.render.usePBR) {
                glDepthMask(true)
                pbrPass.render(opaque, viewMatrix, projMatrix, cameraPos)
                glDepthMask(false)
                try {
                    pbrPass.render(transparent, viewMatrix, projMatrix, cameraPos)
                } finally {
                    glDepthMask(true)
                }
            } else {
                glDepthMask(true)
                geometryPass.render(opaque, viewMatrix, projMatrix)
                glDepthMask(false)
                try {
                    geometryPass.render(transparent, viewMatrix, projMatrix)
                } finally {
                    glDepthMask(true)
                }
            }
        } catch (e: Exception) {
            logger.error("Geometry pass error: {}", e.message)
            glDepthMask(true)
        }

        if (selectedObject != null) {
            try {
                outlinePass.render(selectedObject, viewMatrix, projMatrix)
            } catch (e: Exception) {
                logger.error("Outline pass error: {}", e.message)
            }
        }

        if (Config.render.showWireframe)
            try {
                wireframePass.render(objects, viewMatrix, projMatrix)
            } catch (e: Exception) {
                logger.error("Wireframe pass error: {}", e.message)
            }

        if (Config.render.showNormals)
            try {
                normalPass.render(objects, viewMatrix, projMatrix)
            } catch (e: Exception) {
                logger.error("Normal pass error: {}", e.message)
            }

        try {
            overlayPass.render(
                objects,
                viewMatrix,
                projMatrix,
                gridVao,
                gridIndexCount,
                axesVao,
                axesIndexCount,
                cameraTarget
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
            postPipeline.apply()
            postPipeline.blitToScreen(prevFBO)
        }
    }

    /** 设置网格与坐标轴的 VAO 及索引数量，供 OverlayPass 使用。 */
    fun setOverlayVAOs(gridVao: Int, gridCount: Int, axesVao: Int, axesCount: Int) {
        this.gridVao = gridVao; this.gridIndexCount = gridCount
        this.axesVao = axesVao; this.axesIndexCount = axesCount
    }

    /** 释放所有 GPU 资源：操纵杆、阴影映射、环境贴图、后处理管线。 */
    fun dispose() {
        shadowMap.dispose()
        envMap.dispose()
        postPipeline.dispose()
    }
}
