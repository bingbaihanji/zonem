package com.bingbaihanji.fxgl3d.view.ui.panels

import com.bingbaihanji.fxgl3d.controller.SceneManager
import com.bingbaihanji.fxgl3d.util.Config
import com.bingbaihanji.fxgl3d.view.ui.DarkTheme
import javafx.geometry.Insets
import javafx.scene.control.*
import javafx.scene.layout.GridPane
import javafx.scene.layout.VBox
import javafx.scene.paint.Color

/** 光源设置实时对话框：环境光、平行光、点光源、模型发光统一控制 */
object LightingDialog {

    fun show(sceneManager: SceneManager) {
        val lm = sceneManager.renderer.lightManager
        val dirLight = lm.directionalLights.firstOrNull() ?: return
        val ptLight = lm.pointLights.firstOrNull()
        val cfg = Config.render

        // ---- 环境光 ----
        val ambientColorPicker = ColorPicker(
            Color.color(
                lm.ambientColor.x.toDouble(),
                lm.ambientColor.y.toDouble(),
                lm.ambientColor.z.toDouble()
            )
        ).apply {
            setOnAction { _ ->
                val c = value; lm.ambientColor.set(
                c.red.toFloat(),
                c.green.toFloat(),
                c.blue.toFloat()
            )
            }
        }

        val ambientIntensityS = Slider(0.0, 3.0, cfg.ambientStrength.toDouble()).apply {
            prefWidth = 120.0
            valueProperty().addListener { _, _, v -> Config.update { it.copy(ambientStrength = v.toFloat()) } }
        }

        // ---- 平行光 ----
        var dirPrevIntensity = dirLight.intensity
        val dirEnableCb = CheckBox("启用").apply {
            isSelected = dirLight.intensity > 0.01f
            setOnAction {
                if (isSelected) dirLight.intensity = dirPrevIntensity.coerceAtLeast(0.1f)
                else {
                    dirPrevIntensity = dirLight.intensity; dirLight.intensity = 0f
                }
            }
        }

        val dirColorPicker = ColorPicker(
            Color.color(dirLight.color.x.toDouble(), dirLight.color.y.toDouble(), dirLight.color.z.toDouble())
        ).apply {
            setOnAction { _ ->
                val c = value; dirLight.color.set(
                c.red.toFloat(),
                c.green.toFloat(),
                c.blue.toFloat()
            )
            }
        }

        val dirIntensityS = Slider(0.0, 5.0, dirLight.intensity.toDouble()).apply {
            prefWidth = 120.0
            valueProperty().addListener { _, _, v ->
                dirLight.intensity = v.toFloat()
                dirEnableCb.isSelected = v.toDouble() > 0.01
            }
        }

        fun makeDirSlider(init: Double, onChange: (Float) -> Unit): Slider =
            Slider(-1.0, 1.0, init).apply {
                prefWidth = 100.0; isShowTickLabels = false
                valueProperty().addListener { _, _, v -> onChange(v.toFloat()) }
            }

        val dirX = makeDirSlider(dirLight.direction.x.toDouble()) { dirLight.direction.x = it }
        val dirY = makeDirSlider(dirLight.direction.y.toDouble()) { dirLight.direction.y = it }
        val dirZ = makeDirSlider(dirLight.direction.z.toDouble()) { dirLight.direction.z = it }

        // ---- 点光源 ----
        val ptPane = if (ptLight != null) {
            var ptPrevIntensity = ptLight.intensity
            val ptEnableCb = CheckBox("启用").apply {
                isSelected = ptLight.intensity > 0.01f
                setOnAction {
                    if (isSelected) ptLight.intensity = ptPrevIntensity.coerceAtLeast(0.1f)
                    else {
                        ptPrevIntensity = ptLight.intensity; ptLight.intensity = 0f
                    }
                }
            }

            val ptColorPicker = ColorPicker(
                Color.color(ptLight.color.x.toDouble(), ptLight.color.y.toDouble(), ptLight.color.z.toDouble())
            ).apply {
                setOnAction { _ ->
                    val c = value; ptLight.color.set(
                    c.red.toFloat(),
                    c.green.toFloat(),
                    c.blue.toFloat()
                )
                }
            }

            val ptIntensityS = Slider(0.0, 10.0, ptLight.intensity.toDouble()).apply {
                prefWidth = 120.0
                valueProperty().addListener { _, _, v ->
                    ptLight.intensity = v.toFloat()
                    ptEnableCb.isSelected = v.toDouble() > 0.01
                }
            }

            val ptAttS = Slider(0.01, 1.0, ptLight.attenuation.toDouble()).apply {
                prefWidth = 120.0
                valueProperty().addListener { _, _, v -> ptLight.attenuation = v.toFloat() }
            }

            fun makePtSlider(init: Double, onChange: (Float) -> Unit): Slider =
                Slider(-20.0, 20.0, init).apply {
                    prefWidth = 100.0
                    valueProperty().addListener { _, _, v -> onChange(v.toFloat()) }
                }

            val ptX = makePtSlider(ptLight.position.x.toDouble()) { ptLight.position.x = it }
            val ptY = makePtSlider(ptLight.position.y.toDouble()) { ptLight.position.y = it }
            val ptZ = makePtSlider(ptLight.position.z.toDouble()) { ptLight.position.z = it }

            TitledPane("点光源", GridPane().apply {
                hgap = 8.0; vgap = 6.0; padding = Insets(8.0)
                add(ptEnableCb, 0, 0, 2, 1)
                add(Label("位置 X:"), 0, 1); add(ptX, 1, 1)
                add(Label("位置 Y:"), 0, 2); add(ptY, 1, 2)
                add(Label("位置 Z:"), 0, 3); add(ptZ, 1, 3)
                add(Label("强度:"), 0, 4); add(ptIntensityS, 1, 4)
                add(Label("衰减:"), 0, 5); add(ptAttS, 1, 5)
                add(Label("颜色:"), 0, 6); add(ptColorPicker, 1, 6)
            }).apply { isExpanded = false }
        } else null

        // ---- 模型发光 ----
        val emissiveS = Slider(0.0, 3.0, cfg.emissiveIntensity.toDouble()).apply {
            prefWidth = 120.0
            valueProperty().addListener { _, _, v -> Config.update { it.copy(emissiveIntensity = v.toFloat()) } }
        }

        // ---- Layout ----
        val pane = VBox(12.0).apply { padding = Insets(12.0) }

        val ambientPane = TitledPane("环境光", GridPane().apply {
            hgap = 8.0; vgap = 6.0; padding = Insets(8.0)
            add(Label("颜色:"), 0, 0); add(ambientColorPicker, 1, 0)
            add(Label("强度:"), 0, 1); add(ambientIntensityS, 1, 1)
        }).apply { isExpanded = false }

        val dirPane = TitledPane("平行光", GridPane().apply {
            hgap = 8.0; vgap = 6.0; padding = Insets(8.0)
            add(dirEnableCb, 0, 0, 2, 1)
            add(Label("方向 X:"), 0, 1); add(dirX, 1, 1)
            add(Label("方向 Y:"), 0, 2); add(dirY, 1, 2)
            add(Label("方向 Z:"), 0, 3); add(dirZ, 1, 3)
            add(Label("强度:"), 0, 4); add(dirIntensityS, 1, 4)
            add(Label("颜色:"), 0, 5); add(dirColorPicker, 1, 5)
        }).apply { isExpanded = true }

        val emissivePane = TitledPane("模型发光", GridPane().apply {
            hgap = 8.0; vgap = 6.0; padding = Insets(8.0)
            add(Label("强度:"), 0, 0); add(emissiveS, 1, 0)
        }).apply { isExpanded = false }

        pane.children.addAll(dirPane, ambientPane, emissivePane)
        if (ptPane != null) pane.children.add(ptPane)

        val dialog = Dialog<ButtonType>().also { it.dialogPane.stylesheets.add(DarkTheme.CSS) }
        dialog.title = "光源设置"
        dialog.isResizable = false
        dialog.dialogPane.stylesheets.add(
            javaClass.getResource("/styles/dark-theme.css")!!.toExternalForm()
        ); dialog.dialogPane.content = pane
        dialog.dialogPane.buttonTypes.add(ButtonType.CLOSE)
        dialog.show()
    }
}
