package com.bingbaihanji.fxgl3d.view.ui.panels

import com.bingbaihanji.fxgl3d.controller.*
import com.bingbaihanji.fxgl3d.util.Disposable
import com.bingbaihanji.fxgl3d.bridge.EventBusUiAdapter
import com.bingbaihanji.fxgl3d.util.EventBus
import javafx.geometry.Pos
import javafx.scene.control.*
import javafx.scene.layout.GridPane
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import javafx.scene.layout.VBox
import org.joml.Quaternionf
import org.joml.Vector3f

/** 变换面板，提供位置、旋转、缩放的滑块和数值调节。 */
class TransformPanel(private val sceneManager: SceneManager) : VBox(6.0), Disposable {
    private var currentObj: SceneObject? = null
    private var updatingUI = false // prevent feedback loops
    private val subscriptions = mutableListOf<EventBus.Subscription>()

    // Undo/Redo snapshot tracking
    private var pendingOldPos: Vector3f? = null
    private var pendingOldRot: Quaternionf? = null
    private var pendingOldScale: Vector3f? = null

    // Position
    private val pxSlider = createSlider(-100.0, 100.0, 0.0)
    private val pySlider = createSlider(-100.0, 100.0, 0.0)
    private val pzSlider = createSlider(-100.0, 100.0, 0.0)
    private val pxField = createField()
    private val pyField = createField()
    private val pzField = createField()

    // Rotation (degrees)
    private val rxSlider = createSlider(-180.0, 180.0, 0.0)
    private val rySlider = createSlider(-180.0, 180.0, 0.0)
    private val rzSlider = createSlider(-180.0, 180.0, 0.0)
    private val rxField = createField()
    private val ryField = createField()
    private val rzField = createField()

    // Scale (max 100x)
    private val sxSlider = createSlider(0.01, 100.0, 1.0)
    private val sySlider = createSlider(0.01, 100.0, 1.0)
    private val szSlider = createSlider(0.01, 100.0, 1.0)
    private val sxField = createField()
    private val syField = createField()
    private val szField = createField()

    private val title = Label("变换").apply { style = "-fx-font-weight: bold; -fx-font-size: 12px;" }

    init {
        prefWidth = 220.0
        style = "-fx-padding: 8; -fx-background-color: #181825; -fx-border-color: #313244; -fx-border-width: 1 0 0 0;"

        val tabPane = TabPane().apply {
            tabClosingPolicy = TabPane.TabClosingPolicy.UNAVAILABLE
            tabs.addAll(
                createTab(
                    "位置", pxSlider, pySlider, pzSlider, pxField, pyField, pzField,
                    { s -> s.value.toFloat() }) { x, y, z -> setPosition(x, y, z) },
                createTab(
                    "旋转", rxSlider, rySlider, rzSlider, rxField, ryField, rzField,
                    { s -> s.value.toFloat() }) { x, y, z -> setRotation(x, y, z) },
                createTab(
                    "缩放", sxSlider, sySlider, szSlider, sxField, syField, szField,
                    { s -> s.value.toFloat() }) { x, y, z -> setScale(x, y, z) },
            )
        }

        children.addAll(title, tabPane)
        isVisible = false
        isManaged = false

        subscriptions += EventBusUiAdapter.subscribeUI<SelectionChangedEvent> { event ->
            currentObj = event.sceneObject
            val visible = currentObj != null
            isVisible = visible
            isManaged = visible
            if (currentObj != null) refreshFields()
        }
    }

    private fun createTab(
        label: String,
        xSlider: Slider, ySlider: Slider, zSlider: Slider,
        xField: TextField, yField: TextField, zField: TextField,
        sliderToValue: (Slider) -> Float,
        apply: (Float, Float, Float) -> Unit,
    ): Tab {
        val grid = GridPane().apply { hgap = 4.0; vgap = 4.0; alignment = Pos.CENTER }

        fun addRow(row: Int, axis: String, slider: Slider, field: TextField) {
            grid.add(Label(axis), 0, row)
            grid.add(slider, 1, row)
            grid.add(field, 2, row)
            GridPane.setHgrow(slider, Priority.ALWAYS)
            HBox.setHgrow(slider, Priority.ALWAYS)

            // Slider → field + apply (live)
            slider.valueProperty().addListener { _, _, v ->
                if (updatingUI) return@addListener
                field.text = "%.3f".format(v.toFloat())
                val x = sliderToValue(xSlider)
                val y = sliderToValue(ySlider)
                val z = sliderToValue(zSlider)
                apply(x, y, z)
            }
            // Undo snapshot on drag start/end
            slider.valueChangingProperty().addListener { _, _, changing ->
                if (changing) snapshotBefore() else snapshotAfter()
            }
            // Field → slider (on Enter or focus lost)
            field.setOnAction {
                val v = field.text.toFloatOrNull() ?: return@setOnAction
                snapshotBefore()
                updatingUI = true
                slider.value = v.toDouble().coerceIn(slider.min, slider.max)
                updatingUI = false
                val x = sliderToValue(xSlider)
                val y = sliderToValue(ySlider)
                val z = sliderToValue(zSlider)
                apply(x, y, z)
                snapshotAfter()
            }
            field.focusedProperty().addListener { _, _, focused ->
                if (!focused) {
                    val v = field.text.toFloatOrNull() ?: return@addListener
                    snapshotBefore()
                    updatingUI = true
                    slider.value = v.toDouble().coerceIn(slider.min, slider.max)
                    updatingUI = false
                    apply(xSlider.value.toFloat(), ySlider.value.toFloat(), zSlider.value.toFloat())
                    snapshotAfter()
                }
            }
        }
        addRow(0, "X", xSlider, xField)
        addRow(1, "Y", ySlider, yField)
        addRow(2, "Z", zSlider, zField)

        grid.prefWidth = 210.0
        return Tab(label, VBox(4.0).apply { alignment = Pos.CENTER; children.add(grid) })
    }

    private fun createSlider(min: Double, max: Double, value: Double): Slider =
        Slider(min, max, value).apply {
            prefWidth = 120.0
            isShowTickLabels = false
            isShowTickMarks = false
        }

    private fun createField(): TextField = TextField().apply {
        prefWidth = 58.0; style = "-fx-font-size: 10px; -fx-padding: 1 3;"
    }

    private fun setPosition(x: Float, y: Float, z: Float) {
        currentObj?.transform?.position?.set(x, y, z)
        currentObj?.transform?.markDirty()
    }

    private fun setRotation(x: Float, y: Float, z: Float) {
        currentObj?.transform?.setEulerDegrees(x, y, z)
    }

    private fun setScale(x: Float, y: Float, z: Float) {
        currentObj?.transform?.scale?.set(x, y, z)
        currentObj?.transform?.markDirty()
    }

    private fun refreshFields() {
        val t = currentObj?.transform ?: return
        updatingUI = true
        for ((s, v) in listOf(pxSlider to t.position.x, pySlider to t.position.y, pzSlider to t.position.z)) {
            val a = kotlin.math.abs(v)
            if (a > s.max) s.max = a * 1.5; if (-a < s.min) s.min = -a * 1.5
        }
        pxSlider.value = t.position.x.toDouble()
        pySlider.value = t.position.y.toDouble()
        pzSlider.value = t.position.z.toDouble()
        pxField.text = "%.3f".format(t.position.x)
        pyField.text = "%.3f".format(t.position.y)
        pzField.text = "%.3f".format(t.position.z)

        val euler = t.getEulerDegrees()
        rxSlider.value = euler.x.coerceIn(-180f, 180f).toDouble()
        rySlider.value = euler.y.coerceIn(-180f, 180f).toDouble()
        rzSlider.value = euler.z.coerceIn(-180f, 180f).toDouble()
        rxField.text = "%.2f".format(euler.x)
        ryField.text = "%.2f".format(euler.y)
        rzField.text = "%.2f".format(euler.z)

        // Expand slider range if current scale exceeds max
        for ((s, v) in listOf(sxSlider to t.scale.x, sySlider to t.scale.y, szSlider to t.scale.z)) {
            if (v.toDouble() > s.max) s.max = v.toDouble() * 1.5
        }
        sxSlider.value = t.scale.x.toDouble()
        sySlider.value = t.scale.y.toDouble()
        szSlider.value = t.scale.z.toDouble()
        sxField.text = "%.3f".format(t.scale.x)
        syField.text = "%.3f".format(t.scale.y)
        szField.text = "%.3f".format(t.scale.z)
        updatingUI = false
    }

    private fun snapshotBefore() {
        val t = currentObj?.transform ?: return
        if (pendingOldPos == null) {
            pendingOldPos = Vector3f(t.position)
            pendingOldRot = Quaternionf(t.rotation)
            pendingOldScale = Vector3f(t.scale)
        }
    }

    private fun snapshotAfter() {
        val obj = currentObj ?: return
        val oldPos = pendingOldPos ?: return
        val oldRot = pendingOldRot ?: return
        val oldScale = pendingOldScale ?: return
        val t = obj.transform
        val newPos = Vector3f(t.position)
        val newRot = Quaternionf(t.rotation)
        val newScale = Vector3f(t.scale)
        if (!oldPos.equals(newPos) || !oldRot.equals(newRot) || !oldScale.equals(newScale)) {
            CommandHistory.record(TransformCommand(obj, oldPos, oldRot, oldScale, newPos, newRot, newScale))
        }
        clearSnapshot()
    }

    private fun clearSnapshot() {
        pendingOldPos = null; pendingOldRot = null; pendingOldScale = null
    }

    override fun dispose() {
        subscriptions.forEach { it.close() }
        subscriptions.clear()
        currentObj = null
    }
}
