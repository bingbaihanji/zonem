package com.bingbaihanji.fxgl3d.ui.panels

import com.bingbaihanji.fxgl3d.scene.ModelLoadedEvent
import com.bingbaihanji.fxgl3d.scene.ModelGpuReadyEvent
import com.bingbaihanji.fxgl3d.scene.ModelRemovedEvent
import com.bingbaihanji.fxgl3d.scene.SceneManager
import com.bingbaihanji.fxgl3d.scene.SelectionChangedEvent
import com.bingbaihanji.fxgl3d.util.EventBus
import javafx.scene.control.CheckBoxTreeItem
import javafx.scene.control.TreeView
import javafx.scene.control.cell.CheckBoxTreeCell
import javafx.scene.layout.VBox

/** 场景树面板，以树形结构展示场景中所有对象。 */
class SceneTreePanel(private val sceneManager: SceneManager) : VBox() {
    private val rootItem = CheckBoxTreeItem<String>("场景")
    private val treeView = TreeView(rootItem)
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
                        val obj = findObject(item)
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
            val obj = findObject(item)
            if (obj != null) sceneManager.selectObject(obj)
        }

        EventBus.subscribe<ModelLoadedEvent> { event ->
            val item = CheckBoxTreeItem<String>(displayName(event.sceneObject.name, event.sceneObject.gpuReady))
            item.isIndependent = true
            item.isSelected = true
            item.selectedProperty().addListener { _, _, selected ->
                findObject(event.sceneObject.name)?.let { it.visible = selected }
            }
            // Find parent tree item if object has a parent
            val parentObj = event.sceneObject.parent
            if (parentObj != null) {
                val parentItem = findTreeItem(parentObj.name)
                if (parentItem != null) {
                    parentItem.children.add(item)
                } else {
                    rootItem.children.add(item)
                }
            } else {
                rootItem.children.add(item)
            }
        }

        EventBus.subscribe<ModelRemovedEvent> { event ->
            rootItem.children.removeIf { itemName(it.value) == event.sceneObject.name }
        }

        EventBus.subscribe<ModelGpuReadyEvent> { event ->
            findTreeItem(event.sceneObject.name)?.value = displayName(event.sceneObject.name, true)
        }

        EventBus.subscribe<SelectionChangedEvent> { event ->
            updatingSelection = true
            try {
                if (event.sceneObject == null) {
                    treeView.selectionModel.clearSelection()
                } else {
                    val item = rootItem.children.find { itemName(it.value) == event.sceneObject.name }
                    if (item != null) {
                        val idx = rootItem.children.indexOf(item)
                        if (idx >= 0) {
                            treeView.selectionModel.select(idx + 1) // root is row 0
                        }
                    }
                }
            } finally {
                updatingSelection = false
            }
        }
    }

    private fun findObject(name: String) =
        sceneManager.sceneGraph.allObjects.find { it.name == itemName(name) }

    private fun findTreeItem(name: String): CheckBoxTreeItem<String>? {
        fun search(item: CheckBoxTreeItem<String>): CheckBoxTreeItem<String>? {
            if (itemName(item.value) == name) return item
            for (child in item.children) {
                val found = search(child as CheckBoxTreeItem<String>)
                if (found != null) return found
            }
            return null
        }
        return search(rootItem)
    }

    private fun displayName(name: String, ready: Boolean): String =
        if (ready) name else "$name (上传中)"

    private fun itemName(label: String): String =
        label.removeSuffix(" (上传中)")
}
