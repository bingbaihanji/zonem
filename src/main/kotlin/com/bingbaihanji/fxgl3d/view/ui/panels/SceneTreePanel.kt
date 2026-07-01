package com.bingbaihanji.fxgl3d.view.ui.panels

import com.bingbaihanji.fxgl3d.controller.ModelGpuReadyEvent
import com.bingbaihanji.fxgl3d.controller.ModelLoadedEvent
import com.bingbaihanji.fxgl3d.controller.ModelRemovedEvent
import com.bingbaihanji.fxgl3d.controller.SceneManager
import com.bingbaihanji.fxgl3d.controller.SceneObject
import com.bingbaihanji.fxgl3d.controller.SelectionChangedEvent
import com.bingbaihanji.fxgl3d.util.Disposable
import com.bingbaihanji.fxgl3d.util.EventBus
import javafx.scene.control.CheckBoxTreeItem
import javafx.scene.control.TreeView
import javafx.scene.control.cell.CheckBoxTreeCell
import javafx.scene.layout.VBox

/** 场景树面板，以树形结构展示场景中所有对象。 */
class SceneTreePanel(private val sceneManager: SceneManager) : VBox(), Disposable {
    private val rootItem = CheckBoxTreeItem<String>("场景")
    private val treeView = TreeView(rootItem)
    private val itemObjects = mutableMapOf<CheckBoxTreeItem<String>, SceneObject>()
    private val subscriptions = mutableListOf<EventBus.Subscription>()
    private var updatingSelection = false

    init {
        rootItem.isIndependent = true
        treeView.isShowRoot = true
        treeView.cellFactory = { _ ->
            val cell = object : CheckBoxTreeCell<String>() {
                private val cachedMenu = javafx.scene.control.ContextMenu()

                override fun updateItem(item: String?, empty: Boolean) {
                    super.updateItem(item, empty)
                    if (!empty && item != null && item != "场景") {
                        val obj = treeItemObject(treeItem as? CheckBoxTreeItem<String>)
                        if (obj != null) {
                            cachedMenu.items.setAll(
                                javafx.scene.control.MenuItem("居中观察").apply {
                                    setOnAction {
                                        val (min, max) = obj.model.boundingBox
                                        val cx = (min.x + max.x) / 2f
                                        val cy = (min.y + max.y) / 2f
                                        val cz = (min.z + max.z) / 2f
                                        sceneManager.camera.setTarget(cx, cy, cz)
                                    }
                                },
                                javafx.scene.control.SeparatorMenuItem(),
                                javafx.scene.control.MenuItem("删除").apply {
                                    setOnAction { sceneManager.removeModel(obj) }
                                },
                            )
                            contextMenu = cachedMenu
                        }
                    } else {
                        contextMenu = null
                    }
                }
            }
            cell
        }
        children.add(treeView)
        maxWidth = 200.0

        treeView.selectionModel.selectedItemProperty().addListener { _, _, newVal ->
            if (updatingSelection) return@addListener
            val item = newVal?.value ?: return@addListener
            if (item == "场景") {
                sceneManager.selectObject(null)
                return@addListener
            }
            val obj = treeItemObject(newVal as? CheckBoxTreeItem<String>)
            if (obj != null) sceneManager.selectObject(obj)
        }

        subscriptions += EventBus.subscribeUI<ModelLoadedEvent> { event ->
            val item = CheckBoxTreeItem<String>(displayName(event.sceneObject.name, event.sceneObject.gpuReady))
            itemObjects[item] = event.sceneObject
            item.isIndependent = true
            item.isSelected = true
            item.selectedProperty().addListener { _, _, selected ->
                event.sceneObject.visible = selected
            }
            // Find parent tree item if object has a parent
            val parentObj = event.sceneObject.parent
            if (parentObj != null) {
                val parentItem = findTreeItem(parentObj)
                if (parentItem != null) {
                    parentItem.children.add(item)
                } else {
                    rootItem.children.add(item)
                }
            } else {
                rootItem.children.add(item)
            }
        }

        subscriptions += EventBus.subscribeUI<ModelRemovedEvent> { event ->
            removeTreeItem(event.sceneObject)
        }

        subscriptions += EventBus.subscribeUI<ModelGpuReadyEvent> { event ->
            findTreeItem(event.sceneObject)?.value = displayName(event.sceneObject.name, true)
        }

        subscriptions += EventBus.subscribeUI<SelectionChangedEvent> { event ->
            updatingSelection = true
            try {
                val obj = event.sceneObject
                if (obj == null) {
                    treeView.selectionModel.clearSelection()
                } else {
                    val item = findTreeItem(obj)
                    if (item != null) {
                        treeView.selectionModel.select(item)
                    }
                }
            } finally {
                updatingSelection = false
            }
        }
    }

    private fun treeItemObject(item: CheckBoxTreeItem<String>?) = item?.let { itemObjects[it] }

    private fun findTreeItem(obj: SceneObject): CheckBoxTreeItem<String>? {
        fun search(item: CheckBoxTreeItem<String>): CheckBoxTreeItem<String>? {
            if (itemObjects[item] === obj) return item
            for (child in item.children) {
                val found = search(child as CheckBoxTreeItem<String>)
                if (found != null) return found
            }
            return null
        }
        return search(rootItem)
    }

    private fun removeTreeItem(obj: SceneObject) {
        val item = findTreeItem(obj) ?: return
        removeMappings(item)
        (item.parent as? CheckBoxTreeItem<String>)?.children?.remove(item)
    }

    private fun removeMappings(item: CheckBoxTreeItem<String>) {
        itemObjects.remove(item)
        item.children.forEach { child ->
            removeMappings(child as CheckBoxTreeItem<String>)
        }
    }

    private fun displayName(name: String, ready: Boolean): String =
        if (ready) name else "$name (上传中)"

    override fun dispose() {
        subscriptions.forEach { it.close() }
        subscriptions.clear()
        itemObjects.clear()
    }

}
