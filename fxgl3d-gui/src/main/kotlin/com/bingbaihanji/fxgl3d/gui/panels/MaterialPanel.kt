package com.bingbaihanji.fxgl3d.gui.panels

import com.bingbaihanji.fxgl3d.core.SceneManager
import com.bingbaihanji.fxgl3d.core.SceneObject
import com.bingbaihanji.fxgl3d.core.SelectionChangedEvent
import com.bingbaihanji.fxgl3d.util.Disposable
import com.bingbaihanji.fxgl3d.gui.platform.EventBusUiAdapter
import com.bingbaihanji.fxgl3d.util.EventBus
import com.bingbaihanji.fxgl3d.gui.panels.texture.TextureViewer
import javafx.geometry.Pos
import javafx.scene.control.*
import javafx.scene.layout.GridPane
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import javafx.scene.layout.VBox
import javafx.scene.paint.Color

/** PBR 材质编辑面板，选中物体后可调节 metallic/roughness/AO/自发光等参数。 */
class MaterialPanel(private val sceneManager: SceneManager) : VBox(6.0), Disposable {
    private var currentObj: SceneObject? = null
    private var updatingUI = false
    private val subscriptions = mutableListOf<EventBus.Subscription>()

    private val title = Label("材质").apply { style = "-fx-font-weight: bold; -fx-font-size: 12px;" }

    private val overrideCb = CheckBox("覆盖贴图参数（使用滑块值）").apply {
        style = "-fx-font-size: 10px;"
        setOnAction {
            currentObj?.materialOverride = isSelected
        }
    }

    private val metallicSlider = Slider(0.0, 1.0, 0.0).apply { prefWidth = 120.0 }
    private val roughnessSlider = Slider(0.0, 1.0, 0.5).apply { prefWidth = 120.0 }
    private val aoSlider = Slider(0.0, 1.0, 1.0).apply { prefWidth = 120.0 }
    private val emissiveIntensitySlider = Slider(0.0, 3.0, 0.25).apply { prefWidth = 120.0 }

    private val metallicField = createField("0.00")
    private val roughnessField = createField("0.50")
    private val aoField = createField("1.00")
    private val emissiveIntensityField = createField("0.25")

    private val emissiveColorPicker = javafx.scene.control.ColorPicker(Color.WHITE).apply {
        prefWidth = 60.0; style = "-fx-padding: 1;"
    }

    private val viewTextureBtn = Button("查看纹理...").apply {
        prefWidth = 180.0
        setOnAction { openTextureViewer() }
    }

    init {
        prefWidth = 220.0
        style = "-fx-padding: 8; -fx-background-color: #181825; -fx-border-color: #313244; -fx-border-width: 1 0 0 0;"

        val grid = GridPane().apply { hgap = 4.0; vgap = 4.0; alignment = Pos.CENTER }

        // Row 0-3: PBR parameters
        addSliderRow(grid, 0, "金属度", metallicSlider, metallicField) { v ->
            currentObj?.model?.materials?.firstOrNull()?.metallic = v.toFloat()
            ensureOverride()
        }
        addSliderRow(grid, 1, "粗糙度", roughnessSlider, roughnessField) { v ->
            currentObj?.model?.materials?.firstOrNull()?.roughness = v.toFloat()
            ensureOverride()
        }
        addSliderRow(grid, 2, "AO", aoSlider, aoField) { v ->
            currentObj?.model?.materials?.firstOrNull()?.ao = v.toFloat()
            ensureOverride()
        }
        addSliderRow(grid, 3, "自发光", emissiveIntensitySlider, emissiveIntensityField) { v ->
            currentObj?.model?.materials?.firstOrNull()
            com.bingbaihanji.fxgl3d.gui.settings.Config.update { it.copy(emissiveIntensity = v.toFloat()) }
        }

        // Row 4: Emissive color
        grid.add(Label("发光色"), 0, 4)
        grid.add(emissiveColorPicker, 1, 4)
        GridPane.setColumnSpan(emissiveColorPicker, 2)
        emissiveColorPicker.setOnAction {
            com.bingbaihanji.fxgl3d.gui.settings.Config.update { it.copy(emissiveColor = emissiveColorPicker.value) }
        }

        // Row 5: override checkbox
        grid.add(overrideCb, 0, 5)
        GridPane.setColumnSpan(overrideCb, 3)

        children.addAll(title, grid, viewTextureBtn)
        isVisible = false; isManaged = false

        subscriptions += EventBusUiAdapter.subscribeUI<SelectionChangedEvent> { event ->
            currentObj = event.sceneObject
            val hasMat = currentObj?.model?.materials?.firstOrNull() != null
            isVisible = hasMat; isManaged = hasMat
            if (hasMat) refreshFields()
        }
    }

    private fun addSliderRow(
        grid: GridPane, row: Int, label: String,
        slider: Slider, field: TextField,
        onChange: (Double) -> Unit,
    ) {
        grid.add(Label(label), 0, row)
        grid.add(slider, 1, row)
        grid.add(field, 2, row)
        GridPane.setHgrow(slider, Priority.ALWAYS)
        HBox.setHgrow(slider, Priority.ALWAYS)

        // Suppress outline + auto-enable override during drag so user can see material changes
        slider.valueChangingProperty().addListener { _, _, changing ->
            sceneManager.suppressOutline = changing
            if (changing && currentObj != null) {
                currentObj!!.materialOverride = true
                overrideCb.isSelected = true
            }
        }
        slider.valueProperty().addListener { _, _, v ->
            if (updatingUI) return@addListener
            field.text = "%.2f".format(v)
            onChange(v.toDouble())
        }
        field.focusedProperty().addListener { _, _, focused ->
            sceneManager.suppressOutline = focused
            if (!focused) {
                val v = field.text.toFloatOrNull() ?: return@addListener
                updatingUI = true
                slider.value = v.toDouble().coerceIn(slider.min, slider.max)
                updatingUI = false
                onChange(v.toDouble())
            }
        }
        field.setOnAction {
            val v = field.text.toFloatOrNull() ?: return@setOnAction
            updatingUI = true
            slider.value = v.toDouble().coerceIn(slider.min, slider.max)
            updatingUI = false
            onChange(v.toDouble())
        }
    }

    private fun refreshFields() {
        val obj = currentObj ?: return
        val mat = obj.model.materials.firstOrNull() ?: return
        updatingUI = true
        overrideCb.isSelected = obj.materialOverride
        metallicSlider.value = mat.metallic.toDouble()
        metallicField.text = "%.2f".format(mat.metallic)
        roughnessSlider.value = mat.roughness.toDouble()
        roughnessField.text = "%.2f".format(mat.roughness)
        aoSlider.value = mat.ao.toDouble()
        aoField.text = "%.2f".format(mat.ao)
        val cfg = com.bingbaihanji.fxgl3d.gui.settings.Config.render
        emissiveIntensitySlider.value = cfg.emissiveIntensity.toDouble()
        emissiveIntensityField.text = "%.2f".format(cfg.emissiveIntensity)
        updatingUI = false
    }

    private fun ensureOverride() {
        val obj = currentObj ?: return
        if (!obj.materialOverride) {
            obj.materialOverride = true
            overrideCb.isSelected = true
        }
    }

    private fun openTextureViewer() {
        currentObj?.let { TextureViewer.show(it) }
    }

    private fun createField(text: String) = TextField(text).apply {
        prefWidth = 50.0; style = "-fx-font-size: 10px; -fx-padding: 1 3;"
    }

    override fun dispose() {
        subscriptions.forEach { it.close() }
        subscriptions.clear()
        currentObj = null
    }
}
