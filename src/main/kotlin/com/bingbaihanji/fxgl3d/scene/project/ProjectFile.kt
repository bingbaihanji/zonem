package com.bingbaihanji.fxgl3d.scene.project

import com.bingbaihanji.fxgl3d.controller.ArcballCamera
import com.bingbaihanji.fxgl3d.controller.SceneObject
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import java.io.File

/** 项目文件数据：包含版本号、相机状态和对象列表 */
data class ProjectData(
    var version: Int = 1,
    var camera: CameraData = CameraData(),
    var objects: List<ObjectData> = emptyList(),
)

/** 相机数据：目标点坐标、距离和旋转 */
data class CameraData(
    var targetX: Float = 0f, var targetY: Float = 0f, var targetZ: Float = 0f,
    var distance: Float = 5f,
    var quatX: Float = 0f, var quatY: Float = 0f, var quatZ: Float = 0f, var quatW: Float = 1f,
)

/** 对象数据：路径、名称、可见性和完整变换信息 */
data class ObjectData(
    var id: String = "",
    var name: String = "",
    var path: String = "",
    var visible: Boolean = true,
    var posX: Float = 0f, var posY: Float = 0f, var posZ: Float = 0f,
    var quatX: Float = 0f, var quatY: Float = 0f, var quatZ: Float = 0f, var quatW: Float = 1f,
    var scaleX: Float = 1f, var scaleY: Float = 1f, var scaleZ: Float = 1f,
)

/** 项目文件读写工具：以 JSON 格式保存/加载相机和对象状态 */
object ProjectFile {
    private val gson: Gson = GsonBuilder().setPrettyPrinting().create()

    fun save(path: String, camera: ArcballCamera, objects: List<SceneObject>) {
        val target = camera.getTarget()
        val dist = camera.getPosition().distance(target)
        val q = camera.getRotationQuat()
        val data = ProjectData(
            version = 1,
            camera = CameraData(
                targetX = target.x, targetY = target.y, targetZ = target.z,
                distance = dist,
                quatX = q.x, quatY = q.y, quatZ = q.z, quatW = q.w,
            ),
            objects = objects.map { obj ->
                ObjectData(
                    id = obj.persistentId,
                    name = obj.name,
                    path = obj.sourcePath ?: obj.sourceDir ?: "",
                    visible = obj.visible,
                    posX = obj.transform.position.x,
                    posY = obj.transform.position.y,
                    posZ = obj.transform.position.z,
                    quatX = obj.transform.rotation.x,
                    quatY = obj.transform.rotation.y,
                    quatZ = obj.transform.rotation.z,
                    quatW = obj.transform.rotation.w,
                    scaleX = obj.transform.scale.x,
                    scaleY = obj.transform.scale.y,
                    scaleZ = obj.transform.scale.z,
                )
            }
        )
        File(path).writeText(gson.toJson(data))
    }

    fun load(path: String): ProjectData {
        val text = File(path).readText()
        return gson.fromJson(text, ProjectData::class.java)
    }
}
