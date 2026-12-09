package com.bingbaihanji.fxgl3d.core

import com.bingbaihanji.fxgl3d.util.Disposable
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantReadWriteLock

/** GPU 拾取命中结果：partIndex 为 null 表示命中整个实体。 */
data class PickTarget(val sceneObject: SceneObject, val partIndex: Int?)

/**
 * 场景图：管理所有 SceneObject 的扁平列表，支持父子层级。
 * 使用 ReentrantReadWriteLock 保护跨线程访问（UI 线程写，GL 线程读）。
 */
object SceneGraph : Disposable {
    private val lock = ReentrantReadWriteLock()
    private val objects = mutableListOf<SceneObject>()
    private val nextPickId = AtomicInteger(1)

    /** 入场景时分配实体与各部件唯一 pickId（>0，供 GPU 拾取/选中匹配）。 */
    private fun ensurePickIds(obj: SceneObject) {
        if (obj.pickId <= 0) obj.pickId = nextPickId.getAndIncrement()
        val partCount = obj.model.parts.size
        if (obj.partPickIds.size != partCount) obj.partPickIds = IntArray(partCount)
        for (i in 0 until partCount) {
            if (obj.partPickIds[i] <= 0) obj.partPickIds[i] = nextPickId.getAndIncrement()
        }
    }

    fun add(obj: SceneObject) {
        lock.writeLock().lock()
        try {
            ensurePickIds(obj)
            objects.add(obj)
        } finally {
            lock.writeLock().unlock()
        }
    }

    fun detach(obj: SceneObject): Boolean {
        lock.writeLock().lock()
        try {
            return objects.remove(obj)
        } finally {
            lock.writeLock().unlock()
        }
    }

    fun remove(obj: SceneObject): Boolean {
        lock.writeLock().lock()
        try {
            return objects.remove(obj)
        } finally {
            lock.writeLock().unlock()
        }
    }

    /** 清空对象列表；GPU 资源由 SceneManager 通过 Renderer 级联释放。 */
    fun clear() {
        lock.writeLock().lock()
        try {
            objects.clear()
        } finally {
            lock.writeLock().unlock()
        }
    }

    fun detachAll(): List<SceneObject> {
        lock.writeLock().lock()
        try {
            val copy = objects.toList(); objects.clear(); return copy
        } finally {
            lock.writeLock().unlock()
        }
    }

    fun getVisibleObjects(): List<SceneObject> {
        lock.readLock().lock()
        try {
            val result = mutableListOf<SceneObject>()
            collectVisibleInto(result)
            return result
        } finally {
            lock.readLock().unlock()
        }
    }

    /** 将可见对象收集到调用方提供的可复用列表中（避免每帧分配新列表） */
    fun getVisibleObjectsInto(target: MutableList<SceneObject>) {
        lock.readLock().lock()
        try {
            target.clear()
            collectVisibleInto(target)
        } finally {
            lock.readLock().unlock()
        }
    }

    private fun collectVisibleInto(target: MutableList<SceneObject>) {
        fun collect(obj: SceneObject) {
            if (obj.visible) {
                target.add(obj); obj.children.forEach { collect(it) }
            }
        }
        objects.filter { it.parent == null }.forEach { collect(it) }
    }

    fun addChild(parent: SceneObject, child: SceneObject) {
        lock.writeLock().lock()
        try {
            ensurePickIds(child)
            child.parent = parent; parent.children.add(child); objects.add(child)
        } finally {
            lock.writeLock().unlock()
        }
    }

    /** 按 GPU 拾取 ID 查找实体或部件；找不到返回 null。 */
    fun resolvePick(id: Int): PickTarget? {
        if (id <= 0) return null
        lock.readLock().lock()
        try {
            for (obj in objects) {
                if (obj.pickId == id) return PickTarget(obj, null)
                val partIndex = obj.partPickIds.indexOfFirst { it == id }
                if (partIndex >= 0) return PickTarget(obj, partIndex)
            }
            return null
        } finally {
            lock.readLock().unlock()
        }
    }

    val allObjects: List<SceneObject>
        get() {
            lock.readLock().lock()
            try {
                return objects.toList()
            } finally {
                lock.readLock().unlock()
            }
        }

    val totalTriangles: Int
        get() {
            lock.readLock().lock()
            try {
                return objects.sumOf { it.model.totalTriangles }
            } finally {
                lock.readLock().unlock()
            }
        }

    val totalVertices: Int
        get() {
            lock.readLock().lock()
            try {
                return objects.sumOf { it.model.totalVertices }
            } finally {
                lock.readLock().unlock()
            }
        }

    override fun dispose() = clear()
}
