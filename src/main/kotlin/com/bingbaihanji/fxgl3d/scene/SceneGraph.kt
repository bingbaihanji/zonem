package com.bingbaihanji.fxgl3d.scene

import com.bingbaihanji.fxgl3d.util.Disposable
import java.util.concurrent.locks.ReentrantReadWriteLock

/**
 * 场景图：管理所有 SceneObject 的扁平列表，支持父子层级。
 * 使用 ReentrantReadWriteLock 保护跨线程访问（UI 线程写，GL 线程读）。
 */
class SceneGraph : Disposable {
    private val lock = ReentrantReadWriteLock()
    private val objects = mutableListOf<SceneObject>()

    fun add(obj: SceneObject) {
        lock.writeLock().lock()
        try {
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
            obj.dispose(); return objects.remove(obj)
        } finally {
            lock.writeLock().unlock()
        }
    }

    fun clear() {
        lock.writeLock().lock()
        try {
            objects.forEach { it.dispose() }; objects.clear()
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
            fun collect(obj: SceneObject) {
                if (obj.visible) {
                    result.add(obj); obj.children.forEach { collect(it) }
                }
            }
            objects.filter { it.parent == null }.forEach { collect(it) }
            return result
        } finally {
            lock.readLock().unlock()
        }
    }

    fun addChild(parent: SceneObject, child: SceneObject) {
        lock.writeLock().lock()
        try {
            child.parent = parent; parent.children.add(child); objects.add(child)
        } finally {
            lock.writeLock().unlock()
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
