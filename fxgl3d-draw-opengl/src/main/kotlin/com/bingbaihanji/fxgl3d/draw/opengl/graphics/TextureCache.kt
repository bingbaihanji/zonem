package com.bingbaihanji.fxgl3d.draw.opengl.graphics

import org.slf4j.LoggerFactory

/**
 * 纹理引用计数缓存：同一路径 + 色彩空间的纹理只解码/上传一次，
 * 多个网格/模型共享同一 GL 纹理，引用归零时才真正删除。
 *
 * 必须在 GL 线程调用（与 SceneObject.uploadToGPU / dispose 同一线程）。
 */
object TextureCache {
    private val logger = LoggerFactory.getLogger(TextureCache::class.java)

    private class Entry(val texture: Texture, var refs: Int)

    private val cache = HashMap<String, Entry>()

    /** 获取纹理（命中缓存则引用计数 +1）；加载失败返回 null */
    @Synchronized
    fun acquire(path: String, sRGB: Boolean): Texture? {
        val key = (if (sRGB) "s:" else "l:") + path
        cache[key]?.let {
            it.refs++
            return it.texture
        }
        val tex = try {
            if (sRGB) Texture.loadFromFile(path) else Texture.loadFromFileLinear(path)
        } catch (e: Exception) {
            logger.warn("Failed to load texture: {} - {}", path, e.message)
            return null
        }
        cache[key] = Entry(tex, 1)
        return tex
    }

    /** 释放一个引用；归零时删除 GL 纹理 */
    @Synchronized
    fun release(texture: Texture?) {
        if (texture == null) return
        val it = cache.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (e.value.texture === texture) {
                if (--e.value.refs <= 0) {
                    e.value.texture.dispose()
                    it.remove()
                }
                return
            }
        }
        // 不经过缓存创建的纹理（理论上不应出现），直接删除防泄漏
        texture.dispose()
    }

    /** 清空缓存并删除所有纹理（渲染器销毁时调用） */
    fun clear() {
        cache.values.forEach { it.texture.dispose() }
        cache.clear()
    }

    val size: Int get() = cache.size
}
