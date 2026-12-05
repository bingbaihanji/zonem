package com.bingbaihanji.fxgl3d.draw.opengl.graphics

/**
 * 渲染器侧的材质贴图缓存：按 (路径, 色彩空间) 只加载一次。
 * 必须在 GL 线程调用；渲染器销毁时 [clear] 统一释放。
 */
object MaterialTextures {
    private val cache = HashMap<String, Texture?>()

    fun acquire(path: String?, sRGB: Boolean): Texture? {
        if (path.isNullOrBlank()) return null
        val key = (if (sRGB) "s:" else "l:") + path
        if (cache.containsKey(key)) return cache[key]
        val texture = TextureCache.acquire(path, sRGB)
        cache[key] = texture
        return texture
    }

    fun clear() {
        cache.clear()
        TextureCache.clear()
    }
}
