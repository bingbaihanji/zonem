package com.bingbaihanji.fxgl3d.gui.panels

import com.bingbaihanji.fxgl3d.api.structure.DirectionalLightData
import com.bingbaihanji.fxgl3d.api.structure.PointLightData
import com.bingbaihanji.fxgl3d.api.structure.Rgba
import com.bingbaihanji.fxgl3d.core.SceneManager
import com.bingbaihanji.fxgl3d.gui.settings.Config
import com.bingbaihanji.fxgl3d.gui.DarkTheme
import javafx.geometry.Insets
import javafx.scene.control.*
import javafx.scene.layout.GridPane
import javafx.scene.layout.VBox
import javafx.scene.paint.Color
import org.joml.Vector3f

/** 光源设置实时对话框：环境光、平行光、点光源、模型发光统一控制 */
object LightingDialog {

    fun show(sceneManager: SceneManager) {
        val lighting = sceneManager.lighting
        val dirLight = lighting.directionalLights().firstOrNull() ?: return
        val ptLight = lighting.pointLights().firstOrNull()
        val cfg = Config.render

        // ---- 环境光 ----
        val ambientColorPicker = ColorPicker(
            Color.color(
                lighting.ambientColor.r.toDouble(),
                lighting.ambientColor.g.toDouble(),
                lighting.ambientColor.b.toDouble()
            )
        ).apply {
            setOnAction { _ ->
                val c = value
                lighting.ambientColor = Rgba(c.red.toFloat(), c.green.toFloat(), c.blue.toFloat(), 1f)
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
                val intensity = if (isSelected) {
                    dirPrevIntensity.coerceAtLeast(0.1f)
                } else {
                    dirPrevIntensity = lighting.directionalLights().firstOrNull()?.intensity ?: 0f
                    0f
                }
                lighting.updateDirectional(0) { data ->
                    DirectionalLightData(data.direction, data.color, intensity, data.castsShadows)
                }
            }
        }

        val dirColorPicker = ColorPicker(
            Color.color(dirLight.color.r.toDouble(), dirLight.color.g.toDouble(), dirLight.color.b.toDouble())
        ).apply {
            setOnAction { _ ->
                val c = value
                lighting.updateDirectional(0) { data ->
                    DirectionalLightData(
                        data.direction,
                        Rgba(c.red.toFloat(), c.green.toFloat(), c.blue.toFloat(), 1f),
                        data.intensity,
                        data.castsShadows,
                    )
                }
            }
        }

        val dirIntensityS = Slider(0.0, 5.0, dirLight.intensity.toDouble()).apply {
            prefWidth = 120.0
            valueProperty().addListener { _, _, v ->
                lighting.updateDirectional(0) { data ->
                    DirectionalLightData(data.direction, data.color, v.toFloat(), data.castsShadows)
                }
                dirEnableCb.isSelected = v.toDouble() > 0.01
            }
        }

        fun makeDirSlider(init: Double, component: Int): Slider =
            Slider(-1.0, 1.0, init).apply {
                prefWidth = 100.0; isShowTickLabels = false
                valueProperty().addListener { _, _, v ->
                    lighting.updateDirectional(0) { data ->
                        val dir = Vector3f(data.direction)
                        when (component) {
                            0 -> dir.x = v.toFloat()
                            1 -> dir.y = v.toFloat()
                            else -> dir.z = v.toFloat()
                        }
                        DirectionalLightData(dir, data.color, data.intensity, data.castsShadows)
                    }
                }
            }

        val dirX = makeDirSlider(dirLight.direction.x.toDouble(), 0)
        val dirY = makeDirSlider(dirLight.direction.y.toDouble(), 1)
        val dirZ = makeDirSlider(dirLight.direction.z.toDouble(), 2)

        // ---- 点光源 ----
        val ptPane = if (ptLight != null) {
            var ptPrevIntensity = ptLight.intensity
            val ptEnableCb = CheckBox("启用").apply {
                isSelected = ptLight.intensity > 0.01f
                setOnAction {
                    val intensity = if (isSelected) {
                        ptPrevIntensity.coerceAtLeast(0.1f)
                    } else {
                        ptPrevIntensity = lighting.pointLights().firstOrNull()?.intensity ?: 0f
                        0f
                    }
                    lighting.updatePoint(0) { data ->
                        PointLightData(data.position, data.color, intensity, data.attenuation)
                    }
                }
            }

            val ptColorPicker = ColorPicker(
                Color.color(ptLight.color.r.toDouble(), ptLight.color.g.toDouble(), ptLight.color.b.toDouble())
            ).apply {
                setOnAction { _ ->
                    val c = value
                    lighting.updatePoint(0) { data ->
                        PointLightData(
                            data.position,
                            Rgba(c.red.toFloat(), c.green.toFloat(), c.blue.toFloat(), 1f),
                            data.intensity,
                            data.attenuation,
                        )
                    }
                }
            }

            val ptIntensityS = Slider(0.0, 10.0, ptLight.intensity.toDouble()).apply {
                prefWidth = 120.0
                valueProperty().addListener { _, _, v ->
                    lighting.updatePoint(0) { data ->
                        PointLightData(data.position, data.color, v.toFloat(), data.attenuation)
                    }
                    ptEnableCb.isSelected = v.toDouble() > 0.01
                }
            }

            val ptAttS = Slider(0.01, 1.0, ptLight.attenuation.toDouble()).apply {
                prefWidth = 120.0
                valueProperty().addListener { _, _, v ->
                    lighting.updatePoint(0) { data ->
                        PointLightData(data.position, data.color, data.intensity, v.toFloat())
                    }
                }
            }

            fun makePtSlider(init: Double, component: Int): Slider =
                Slider(-20.0, 20.0, init).apply {
                    prefWidth = 100.0
                    valueProperty().addListener { _, _, v ->
                        lighting.updatePoint(0) { data ->
                            val pos = Vector3f(data.position)
                            when (component) {
                                0 -> pos.x = v.toFloat()
                                1 -> pos.y = v.toFloat()
                                else -> pos.z = v.toFloat()
                            }
                            PointLightData(pos, data.color, data.intensity, data.attenuation)
                        }
                    }
                }

            val ptX = makePtSlider(ptLight.position.x.toDouble(), 0)
            val ptY = makePtSlider(ptLight.position.y.toDouble(), 1)
            val ptZ = makePtSlider(ptLight.position.z.toDouble(), 2)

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
