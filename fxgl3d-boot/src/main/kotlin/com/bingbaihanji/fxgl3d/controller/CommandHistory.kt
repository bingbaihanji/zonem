package com.bingbaihanji.fxgl3d.controller

import com.bingbaihanji.fxgl3d.util.EventBus
import org.joml.Quaternionf
import org.joml.Vector3f

/** 可撤销的操作命令。execute() 用于首次执行或 redo，undo() 回退操作。 */
interface Command {
    fun execute()
    fun undo()
    fun description(): String
}

/** 撤销/重做管理器。维护两个固定容量栈，提供 Ctrl+Z / Ctrl+Y 支持。 */
object CommandHistory {
    private const val MAX_SIZE = 64
    private val undoStack = ArrayDeque<Command>(MAX_SIZE)
    private val redoStack = ArrayDeque<Command>(MAX_SIZE)

    /** 执行命令并压入撤销栈（新操作会清空重做栈）。 */
    fun execute(cmd: Command) {
        cmd.execute()
        undoStack.addLast(cmd)
        redoStack.clear()
        if (undoStack.size > MAX_SIZE) undoStack.removeFirst()
    }

    /** 记录已由调用方自行执行的操作（仅纳入撤销栈，不重复调用 execute）。 */
    fun record(cmd: Command) {
        undoStack.addLast(cmd)
        redoStack.clear()
        if (undoStack.size > MAX_SIZE) undoStack.removeFirst()
    }

    /** 撤销最近一条命令。 */
    fun undo() {
        val cmd = undoStack.removeLastOrNull() ?: return
        try {
            cmd.undo()
            redoStack.addLast(cmd)
            if (redoStack.size > MAX_SIZE) redoStack.removeFirst()
            EventBus.publish(StatusMessageEvent("撤销: ${cmd.description()}"))
        } catch (e: Exception) {
            EventBus.publish(StatusMessageEvent("撤销失败: ${e.message}"))
        }
    }

    /** 重做最近撤销的命令。 */
    fun redo() {
        val cmd = redoStack.removeLastOrNull() ?: return
        try {
            cmd.execute()
            undoStack.addLast(cmd)
            if (undoStack.size > MAX_SIZE) undoStack.removeFirst()
            EventBus.publish(StatusMessageEvent("重做: ${cmd.description()}"))
        } catch (e: Exception) {
            EventBus.publish(StatusMessageEvent("重做失败: ${e.message}"))
        }
    }

    /** 丢弃所有历史记录（场景清空时调用）。 */
    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
}

// ---- 具体命令实现 ----

/** 变换修改命令：记录 SceneObject 变换前后状态，支持撤销。 */
class TransformCommand(
    private val obj: SceneObject,
    private val oldPos: Vector3f,
    private val oldRot: Quaternionf,
    private val oldScale: Vector3f,
    private val newPos: Vector3f,
    private val newRot: Quaternionf,
    private val newScale: Vector3f,
) : Command {
    override fun execute() {
        obj.transform.position.set(newPos)
        obj.transform.rotation.set(newRot)
        obj.transform.scale.set(newScale)
        obj.transform.markDirty()
    }

    override fun undo() {
        obj.transform.position.set(oldPos)
        obj.transform.rotation.set(oldRot)
        obj.transform.scale.set(oldScale)
        obj.transform.markDirty()
    }

    override fun description() = "变换 ${obj.name}"
}

/** 添加对象命令：撤销时从场景中移除。 */
class AddObjectCommand(
    private val sceneGraph: SceneGraph,
    private val obj: SceneObject,
) : Command {
    override fun execute() {
        sceneGraph.add(obj)
    }

    override fun undo() {
        sceneGraph.detach(obj)
    }

    override fun description() = "添加 ${obj.name}"
}

/** 移除对象命令：撤销时将对象重新加入场景并取消待销毁 GPU 资源。 */
class RemoveObjectCommand(
    private val sceneGraph: SceneGraph,
    private val sceneManager: SceneManager,
    private val obj: SceneObject,
) : Command {
    override fun execute() {
        sceneGraph.detach(obj)
    }

    override fun undo() {
        sceneGraph.add(obj)
        sceneManager.cancelPendingDisposal(obj)
    }

    override fun description() = "删除 ${obj.name}"
}

/** 一次操作产生多个对象的命令（如连通分量拆分、DBSCAN 聚类、RANSAC 平面），撤销时整体移除。 */
class AddObjectsCommand(
    private val sceneGraph: SceneGraph,
    private val objs: List<SceneObject>,
    private val desc: String,
) : Command {
    override fun execute() {
        objs.forEach { sceneGraph.add(it) }
    }

    override fun undo() {
        objs.forEach { sceneGraph.detach(it) }
    }

    override fun description() = desc
}
