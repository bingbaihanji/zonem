package com.bingbaihanji.fxgl3d.controller

import com.bingbaihanji.fxgl3d.api.draw.Renderer
import com.bingbaihanji.fxgl3d.model.AnimationClip
import com.bingbaihanji.fxgl3d.model.QuatKey
import com.bingbaihanji.fxgl3d.model.VectorKey
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f

object AnimationPlayer {
    private lateinit var renderer: Renderer

    /** 注入渲染后端（蒙皮回写 GPU 缓冲时使用）。 */
    fun init(renderer: Renderer) {
        this.renderer = renderer
    }

    var currentClip: AnimationClip? = null
    var currentTime: Double = 0.0
    var playing: Boolean = false
    var speed: Float = 1.0f
    var loop: Boolean = true
    private val nodeMap = mutableMapOf<String, SceneObject>()

    /** Bone matrices per frame — computed by skinning system */
    val boneMatrices = mutableListOf<Matrix4f>()

    /** Per-clip bone-to-node name mapping (bone name → aiNode name) */
    var boneToNodeName: Map<String, String> = emptyMap()

    fun bindObject(obj: SceneObject) {
        nodeMap[obj.name] = obj
    }

    fun unbindAll() {
        nodeMap.clear(); boneToNodeName = emptyMap()
    }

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
        applyTRSAnimation()
    }

    fun play() {
        playing = true
    }

    fun pause() {
        playing = false
    }

    fun stop() {
        playing = false; currentTime = 0.0
    }

    /** Compute bone matrices for skeletal animation at current time */
    fun computeBoneMatrices(): List<Matrix4f>? {
        val clip = currentClip ?: return null
        val skinData = nodeMap.values.firstOrNull()?.skinningData ?: return null
        if (skinData.boneCount == 0) return null

        boneMatrices.clear()

        // Animated local TRS for each channel node at the current time.
        val channelLocals = mutableMapOf<String, Matrix4f>()
        for (ch in clip.channels) {
            val pos = if (ch.positionKeys.isNotEmpty()) interpolateVector(currentTime, ch.positionKeys) else Vector3f()
            val rot = if (ch.rotationKeys.isNotEmpty()) interpolateQuat(currentTime, ch.rotationKeys) else Quaternionf()
            val scl = if (ch.scalingKeys.isNotEmpty()) interpolateVector(currentTime, ch.scalingKeys) else Vector3f(
                1f,
                1f,
                1f
            )
            channelLocals[ch.nodeName] = Matrix4f().translationRotateScale(pos, rot, scl)
        }

        // Memoised global-transform cache for hierarchy traversal.
        val globalCache = mutableMapOf<String, Matrix4f>()

        fun globalOf(nodeName: String): Matrix4f {
            globalCache[nodeName]?.let { return it }
            val local = channelLocals[nodeName]
                ?: skinData.nodeRestLocalMap[nodeName]
                ?: Matrix4f()
            val parentName = skinData.nodeParentMap[nodeName]
            val result = if (!parentName.isNullOrEmpty()) {
                Matrix4f(globalOf(parentName)).mul(local)
            } else {
                Matrix4f(local)
            }
            globalCache[nodeName] = result
            return result
        }

        // boneMatrix = globalAnimatedTransform × inverseBindMatrix
        for (i in skinData.boneNames.indices) {
            val boneName = skinData.boneNames[i]
            val nodeName = boneToNodeName[boneName] ?: boneName
            val invBind = skinData.inverseBindMatrices[i]
            boneMatrices.add(Matrix4f(globalOf(nodeName)).mul(invBind))
        }
        return boneMatrices
    }

    /** Apply CPU skinning to the bound object's vertex buffer */
    fun applySkinning(obj: SceneObject) {
        val skinData = obj.skinningData ?: return
        val matrices = computeBoneMatrices() ?: return
        if (matrices.isEmpty()) return
        obj.skinAndUpdate(renderer, matrices.toTypedArray(), skinData)
    }

    private fun applyTRSAnimation() {
        val clip = currentClip ?: return
        // If there's skinning data, apply to skinned buffer; otherwise apply TRS to nodes
        for (obj in nodeMap.values) {
            if (obj.skinningData != null) {
                applySkinning(obj)
            } else {
                for (channel in clip.channels) {
                    if (channel.nodeName != obj.name) continue
                    val t = currentTime
                    if (channel.positionKeys.isNotEmpty()) obj.transform.position.set(
                        interpolateVector(
                            t,
                            channel.positionKeys
                        )
                    )
                    if (channel.rotationKeys.isNotEmpty()) obj.transform.rotation.set(
                        interpolateQuat(
                            t,
                            channel.rotationKeys
                        )
                    )
                    if (channel.scalingKeys.isNotEmpty()) obj.transform.scale.set(
                        interpolateVector(
                            t,
                            channel.scalingKeys
                        )
                    )
                }
                obj.transform.markDirty()
            }
        }
    }

    private fun interpolateVector(time: Double, keys: List<VectorKey<Vector3f>>): Vector3f {
        if (keys.size == 1) return Vector3f(keys[0].value)
        var idx = 0
        for (i in keys.indices) {
            if (keys[i].time > time) break; idx = i
        }
        val nextIdx = (idx + 1).coerceAtMost(keys.size - 1)
        val k0 = keys[idx];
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
            if (keys[i].time > time) break; idx = i
        }
        val nextIdx = (idx + 1).coerceAtMost(keys.size - 1)
        val k0 = keys[idx];
        val k1 = keys[nextIdx]
        val t = if (k1.time > k0.time) ((time - k0.time) / (k1.time - k0.time)).coerceIn(0.0, 1.0) else 0.0
        val result = Quaternionf()
        k0.value.slerp(k1.value, t.toFloat(), result)
        return result
    }
}
