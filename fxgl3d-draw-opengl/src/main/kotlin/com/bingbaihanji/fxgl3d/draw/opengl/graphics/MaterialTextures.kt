package com.bingbaihanji.fxgl3d.draw.opengl.graphics

import com.bingbaihanji.fxgl3d.api.draw.MeshHandle
import java.util.IdentityHashMap

/**
 * 渲染器侧的材质贴图缓存：按 (路径, 色彩空间) 只加载一次，并按 mesh handle 引用计数。
 * 同一路径被多个 mesh 共享时，最后一个 handle 销毁才真正释放 GL 纹理。
 * 必须在 GL 线程调用；渲染器销毁时 [clear] 统一释放。
 */
object MaterialTextures {
    private val cache = HashMap<String, Texture?>()
    private val pathRefCounts = HashMap<String, Int>()
    private val handlePaths = IdentityHashMap<MeshHandle, MutableSet<String>>()

    fun acquire(owner: MeshHandle, path: String?, sRGB: Boolean): Texture? {
        if (path.isNullOrBlank()) return null
        val key = (if (sRGB) "s:" else "l:") + path
        val paths = handlePaths.getOrPut(owner) { mutableSetOf() }
        if (paths.add(key)) {
            pathRefCounts[key] = (pathRefCounts[key] ?: 0) + 1
            if (!cache.containsKey(key)) {
                cache[key] = TextureCache.acquire(path, sRGB)
            }
        }
        return cache[key]
    }

    /** mesh 销毁时释放它占用的所有材质贴图引用。 */
    fun releaseHandle(owner: MeshHandle) {
        val paths = handlePaths.remove(owner) ?: return
        for (key in paths) {
            val refs = (pathRefCounts[key] ?: 1) - 1
            if (refs <= 0) {
                pathRefCounts.remove(key)
                val texture = cache.remove(key)
                TextureCache.release(texture)
            } else {
                pathRefCounts[key] = refs
            }
        }
    }

    fun clear() {
        cache.clear()
        pathRefCounts.clear()
        handlePaths.clear()
        TextureCache.clear()
    }
}
