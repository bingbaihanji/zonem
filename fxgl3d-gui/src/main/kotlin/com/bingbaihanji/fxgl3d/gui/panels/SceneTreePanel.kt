package com.bingbaihanji.fxgl3d.gui.panels

import com.bingbaihanji.fxgl3d.core.*
import com.bingbaihanji.fxgl3d.gui.platform.EventBusUiAdapter
import com.bingbaihanji.fxgl3d.model.ModelPart
import com.bingbaihanji.fxgl3d.util.Disposable
import com.bingbaihanji.fxgl3d.util.EventBus
import javafx.scene.control.CheckBox
import javafx.scene.control.CheckBoxTreeItem
import javafx.scene.control.ContextMenu
import javafx.scene.control.MenuItem
import javafx.scene.control.SeparatorMenuItem
import javafx.scene.control.TreeCell
import javafx.scene.control.TreeItem
import javafx.scene.control.TreeView
import javafx.scene.layout.VBox

/** 场景树面板：场景 → 模型实体 → 部件。 */
class SceneTreePanel(private val sceneManager: SceneManager) : VBox(), Disposable {
    private data class RowTarget(val sceneObject: SceneObject, val partIndex: Int?)

    private val rootItem = CheckBoxTreeItem<String>("场景")
    private val treeView = TreeView(rootItem)
    private val itemTargets = mutableMapOf<TreeItem<String>, RowTarget>()
    private val subscriptions = mutableListOf<EventBus.Subscription>()
    private var updatingSelection = false

    init {
        rootItem.isIndependent = true
        treeView.isShowRoot = true
        treeView.cellFactory = { _ ->
            object : TreeCell<String>() {
                private val checkBox = CheckBox()
                private val cachedMenu = ContextMenu()
                private var boundCheckItem: CheckBoxTreeItem<String>? = null

                override fun updateItem(item: String?, empty: Boolean) {
                    super.updateItem(item, empty)
                    boundCheckItem?.let {
                        checkBox.selectedProperty().unbindBidirectional(it.selectedProperty())
                    }
                    boundCheckItem = null

                    if (empty || item == null) {
                        text = null
                        graphic = null
                        contextMenu = null
                        return
                    }

                    text = item
                    val target = treeItem?.let { itemTargets[it] }
                    val obj = target?.sceneObject
                    if (obj == null || target.partIndex != null) {
                        graphic = null
                        contextMenu = null
                        return
                    }

                    val checkItem = treeItem as? CheckBoxTreeItem<String>
                    if (checkItem != null) {
                        checkBox.selectedProperty().bindBidirectional(checkItem.selectedProperty())
                        boundCheckItem = checkItem
                        graphic = checkBox
                    } else {
                        graphic = null
                    }
                    cachedMenu.items.setAll(
                        MenuItem("居中观察").apply {
                            setOnAction {
                                val (min, max) = obj.model.boundingBox
                                val cx = (min.x + max.x) / 2f
                                val cy = (min.y + max.y) / 2f
                                val cz = (min.z + max.z) / 2f
                                sceneManager.camera.setTarget(cx, cy, cz)
                            }
                        },
                        SeparatorMenuItem(),
                        MenuItem("删除").apply {
                            setOnAction { sceneManager.removeModel(obj) }
                        },
                    )
                    contextMenu = cachedMenu
                }
            }
        }
        children.add(treeView)
        maxWidth = 200.0

        treeView.selectionModel.selectedItemProperty().addListener { _, _, newVal ->
            if (updatingSelection || newVal == null) return@addListener
            if (newVal === rootItem) {
                sceneManager.selectObject(null)
                return@addListener
            }
            val target = itemTargets[newVal] ?: return@addListener
            if (target.partIndex != null) {
                sceneManager.selectPart(target.sceneObject, target.partIndex)
            } else {
                sceneManager.selectObject(target.sceneObject)
            }
        }

        subscriptions += EventBusUiAdapter.subscribeUI<ModelLoadedEvent> { event ->
            val item = CheckBoxTreeItem<String>(displayName(event.sceneObject.name, event.sceneObject.gpuReady))
            itemTargets[item] = RowTarget(event.sceneObject, null)
            item.isIndependent = true
            item.isSelected = true
            item.selectedProperty().addListener { _, _, selected ->
                event.sceneObject.visible = selected
            }
            addPartItems(item, event.sceneObject)
            item.isExpanded = true

            val parentObj = event.sceneObject.parent
            val parentItem = if (parentObj != null) findTreeItem(parentObj, null) else null
            if (parentItem != null) {
                parentItem.children.add(item)
            } else {
                rootItem.children.add(item)
            }
        }

        subscriptions += EventBusUiAdapter.subscribeUI<ModelRemovedEvent> { event ->
            removeTreeItem(event.sceneObject)
        }

        subscriptions += EventBusUiAdapter.subscribeUI<ModelGpuReadyEvent> { event ->
            findTreeItem(event.sceneObject, null)?.value = displayName(event.sceneObject.name, true)
        }

        subscriptions += EventBusUiAdapter.subscribeUI<SelectionChangedEvent> { event ->
            updatingSelection = true
            try {
                val obj = event.sceneObject
                if (obj == null) {
                    treeView.selectionModel.clearSelection()
                } else {
                    val item = findTreeItem(obj, event.partIndex)
                    if (item != null) {
                        if (event.partIndex != null) item.parent?.isExpanded = true
                        treeView.selectionModel.select(item)
                    }
                }
            } finally {
                updatingSelection = false
            }
        }
    }

    private fun addPartItems(parent: TreeItem<String>, obj: SceneObject) {
        obj.model.parts.forEachIndexed { index, part ->
            val item = TreeItem(partDisplayName(obj, index, part))
            itemTargets[item] = RowTarget(obj, index)
            parent.children.add(item)
        }
    }

    private fun partDisplayName(obj: SceneObject, index: Int, part: ModelPart): String {
        val base = part.name.ifBlank { "部件 ${index + 1}" }
        val materialNames = part.meshIndices.mapNotNull { meshIndex ->
            obj.model.meshes.getOrNull(meshIndex)?.let { mesh ->
                obj.model.materials.getOrNull(mesh.materialIndex)?.name
            }
        }.filter { it.isNotBlank() && it != "default" }.distinct()
        return if (materialNames.size > 1) "$base [${materialNames.joinToString(", ")}]" else base
    }

    private fun findTreeItem(obj: SceneObject, partIndex: Int?): TreeItem<String>? {
        fun search(item: TreeItem<String>): TreeItem<String>? {
            val target = itemTargets[item]
            if (target != null && target.sceneObject === obj && target.partIndex == partIndex) return item
            for (child in item.children) {
                val found = search(child)
                if (found != null) return found
            }
            return null
        }
        return search(rootItem)
    }

    private fun removeTreeItem(obj: SceneObject) {
        val item = findTreeItem(obj, null) ?: return
        removeMappings(item)
        item.parent?.children?.remove(item)
    }

    private fun removeMappings(item: TreeItem<String>) {
        itemTargets.remove(item)
        item.children.forEach { removeMappings(it) }
    }

    private fun displayName(name: String, ready: Boolean): String =
        if (ready) name else "$name (上传中)"

    override fun dispose() {
        subscriptions.forEach { it.close() }
        subscriptions.clear()
        itemTargets.clear()
    }
}
