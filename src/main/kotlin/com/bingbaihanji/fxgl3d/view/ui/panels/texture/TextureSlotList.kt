package com.bingbaihanji.fxgl3d.view.ui.panels.texture

import javafx.collections.FXCollections
import javafx.scene.control.ListView
import javafx.scene.control.SelectionMode
import javafx.scene.layout.VBox

/** 左侧贴图槽位列表 */
class TextureSlotList(
    private val slots: List<TextureSlot>,
    private val onSelect: (TextureSlot) -> Unit,
) {
    private val listView = ListView<String>().apply {
        items = FXCollections.observableArrayList(slots.map { it.label })
        selectionModel.selectionMode = SelectionMode.SINGLE
        prefWidth = 180.0
        style = "-fx-background-color: #252525; -fx-control-inner-background: #252525; -fx-text-fill: #ddd;"
        setCellFactory {
            object : javafx.scene.control.ListCell<String>() {
                override fun updateItem(item: String?, empty: Boolean) {
                    super.updateItem(item, empty)
                    text = if (empty) null else item
                    style = "-fx-text-fill: #ddd; -fx-background-color: transparent;"
                }
            }
        }
        selectionModel.selectedIndexProperty().addListener { _, _, newVal ->
            val idx = newVal.toInt()
            if (idx >= 0 && idx < slots.size) onSelect(slots[idx])
        }
    }

    val view: VBox = VBox(listView).apply {
        style = "-fx-padding: 4; -fx-background-color: #252525;"
    }

    fun selectFirst() {
        if (slots.isNotEmpty()) listView.selectionModel.select(0)
    }
}
