package com.bingbaihanji.fxgl3d.view.renderer

import org.joml.Vector3f

/** 方向光数据：方向、颜色、强度与阴影开关。 */
data class DirectionalLight(
    val direction: Vector3f = Vector3f(-0.5f, -1.0f, -0.5f).normalize(),
    var color: Vector3f = Vector3f(1.0f, 1.0f, 1.0f),
    var intensity: Float = 2.2f,
    var castsShadows: Boolean = true,
)

/** 点光源数据：位置、颜色、强度与衰减系数。 */
data class PointLight(
    val position: Vector3f = Vector3f(0.0f, 2.0f, 0.0f),
    var color: Vector3f = Vector3f(1.0f, 1.0f, 1.0f),
    var intensity: Float = 1.0f,
    var attenuation: Float = 0.09f,
)

/** 光照管理器，管理环境光、方向光与点光源列表，并导出 UBO 数据。 */
class LightManager {
    companion object {
        const val MAX_DIR_LIGHTS = 4
        const val MAX_POINT_LIGHTS = 8
    }

    var ambientColor = Vector3f(0.45f, 0.47f, 0.5f)
    var ambientIntensity = 0.6f
    val directionalLights = mutableListOf(DirectionalLight())
    val pointLights = mutableListOf<PointLight>()

    /** 将所有光源数据序列化为满足 std140 布局的 float 数组。 */
    fun toUBOData(): FloatArray {
        // Layout:
        // vec3 ambientColor (pad to 4), float ambientIntensity (4 total)
        // DirectionalLight[4] = vec3 dir(padded), vec3 color, float intensity = 8 floats each
        // PointLight[8] = vec3 pos(padded), vec3 color, float intensity, float atten = 8 floats each
        // int numDir (padded to vec2), int numPoint = 2 ints
        val data = FloatArray(4 + MAX_DIR_LIGHTS * 8 + MAX_POINT_LIGHTS * 8 + 2)
        var off = 0
        data[off++] = ambientColor.x; data[off++] = ambientColor.y
        data[off++] = ambientColor.z; data[off++] = ambientIntensity

        for (i in 0 until MAX_DIR_LIGHTS) {
            if (i < directionalLights.size) {
                val dl = directionalLights[i]
                val d = dl.direction.normalize(Vector3f())
                data[off++] = d.x; data[off++] = d.y; data[off++] = d.z
                data[off++] = 0f // padding
                data[off++] = dl.color.x; data[off++] = dl.color.y; data[off++] = dl.color.z
                data[off++] = dl.intensity
            } else off += 8
        }
        for (i in 0 until MAX_POINT_LIGHTS) {
            if (i < pointLights.size) {
                val pl = pointLights[i]
                data[off++] = pl.position.x; data[off++] = pl.position.y; data[off++] = pl.position.z
                data[off++] = 0f // padding
                data[off++] = pl.color.x; data[off++] = pl.color.y; data[off++] = pl.color.z
                data[off++] = pl.intensity; data[off++] = pl.attenuation
            } else off += 8
        }
        data[off++] = directionalLights.size.toFloat()
        data[off] = pointLights.size.toFloat()
        return data
    }
}
