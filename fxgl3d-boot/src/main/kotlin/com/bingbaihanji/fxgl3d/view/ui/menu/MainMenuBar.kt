package com.bingbaihanji.fxgl3d.view.ui.menu

import com.bingbaihanji.fxgl3d.controller.AlgorithmController
import com.bingbaihanji.fxgl3d.controller.TaskRunner

import com.bingbaihanji.fxgl3d.controller.SceneManager
import com.bingbaihanji.fxgl3d.controller.StatusMessageEvent
import com.bingbaihanji.fxgl3d.util.Config
import com.bingbaihanji.fxgl3d.util.EventBus
import com.bingbaihanji.fxgl3d.util.FileDialog
import com.bingbaihanji.fxgl3d.util.ScreenshotRequestEvent
import com.bingbaihanji.fxgl3d.view.ui.DarkTheme
import com.bingbaihanji.fxgl3d.view.ui.panels.LightingDialog
import javafx.scene.control.*
import javafx.scene.image.Image
import javafx.scene.image.ImageView
import javafx.stage.Stage

/** 主菜单栏，包含文件、视图、渲染等菜单项。 */
class MainMenuBar(
    private val stage: Stage,
    private val sceneManager: SceneManager,
) : MenuBar() {
    private fun icon(name: String) = ImageView(Image(javaClass.getResourceAsStream("/icon/$name.png"))).apply {
        fitWidth = 16.0; fitHeight = 16.0; isPreserveRatio = true
    }

    init {
        menus.addAll(
            createFileMenu(),
            createViewMenu(),
            createRenderMenu(),
            createTextureMenu(),
            createEmissiveMenu(),
            createToolsMenu(),
            createSettingsMenu()
        )
    }

    private fun createFileMenu(): Menu {
        val file = Menu("文件")
        val openItem = MenuItem("打开...").apply {
            graphic = icon("open")
            setOnAction {
                FileDialog.openModel(stage)?.let { sceneManager.loadModel(it) }
            }
        }
        val loadHdrItem = MenuItem("加载环境贴图(HDR)...").apply {
            graphic = icon("texture")
            setOnAction {
                val chooser = javafx.stage.FileChooser().apply {
                    title = "加载 HDR 环境贴图"
                    extensionFilters.add(javafx.stage.FileChooser.ExtensionFilter("HDR/EXR 环境贴图", "*.hdr", "*.exr"))
                    extensionFilters.add(javafx.stage.FileChooser.ExtensionFilter("所有文件", "*.*"))
                }
                val file = chooser.showOpenDialog(stage) ?: return@setOnAction
                EventBus.publish(StatusMessageEvent("加载环境贴图: ${file.name}"))
                sceneManager.renderer.envMap.requestLoadHDR(file.absolutePath)
                Config.update { it.copy(skyboxMode = 1, showSkybox = true) }
            }
        }
        val exitItem = MenuItem("退出").apply { setOnAction { stage.close() } }
        val screenshotItem = MenuItem("导出截图...").apply {
            graphic = icon("export")
            setOnAction {
                val chooser = javafx.stage.FileChooser().apply {
                    title = "导出截图"
                    extensionFilters.add(javafx.stage.FileChooser.ExtensionFilter("PNG 图片", "*.png"))
                    initialFileName = "screenshot.png"
                }
                val file = chooser.showSaveDialog(stage) ?: return@setOnAction
                EventBus.publish(ScreenshotRequestEvent(file.absolutePath))
            }
        }
        val clearItem = MenuItem("清空场景").apply {
            graphic = icon("clear")
            setOnAction {
                if (sceneManager.sceneGraph.allObjects.isEmpty()) return@setOnAction
                val alert =
                    Alert(Alert.AlertType.CONFIRMATION, "确定要清空所有已加载的模型吗？", ButtonType.YES, ButtonType.NO)
                alert.dialogPane.stylesheets.add(DarkTheme.CSS)
                alert.title = "清空场景"
                alert.showAndWait().ifPresent { result ->
                    if (result == ButtonType.YES) sceneManager.clearAll()
                }
            }
        }
        val saveProjectItem = MenuItem("保存项目...").apply {
            graphic = icon("save")
            setOnAction {
                val chooser = javafx.stage.FileChooser().apply {
                    title = "保存项目"
                    extensionFilters.add(javafx.stage.FileChooser.ExtensionFilter("FX3D 项目", "*.fx3d"))
                    initialFileName = "project.fx3d"
                }
                val file = chooser.showSaveDialog(stage) ?: return@setOnAction
                sceneManager.saveProject(file.absolutePath)
            }
        }
        val loadProjectItem = MenuItem("打开项目...").apply {
            setOnAction {
                val chooser = javafx.stage.FileChooser().apply {
                    title = "打开项目"
                    extensionFilters.add(javafx.stage.FileChooser.ExtensionFilter("FX3D 项目", "*.fx3d"))
                }
                val file = chooser.showOpenDialog(stage) ?: return@setOnAction
                sceneManager.loadProject(file.absolutePath)
            }
        }
        val exportItem = Menu("导出为...").apply {
            items.addAll(
                MenuItem("OBJ...").apply {
                    setOnAction {
                        val obj = sceneManager.selectedObject ?: return@setOnAction
                        val chooser = javafx.stage.FileChooser().apply {
                            title = "导出 OBJ"
                            extensionFilters.add(javafx.stage.FileChooser.ExtensionFilter("OBJ 文件", "*.obj"))
                            initialFileName = "${obj.name}.obj"
                        }
                        val file = chooser.showSaveDialog(stage) ?: return@setOnAction
                        com.bingbaihanji.fxgl3d.loader.ObjWriter().write(obj.model, obj.transform, file.absolutePath)
                    }
                },
                MenuItem("STL (二进制)...").apply {
                    setOnAction {
                        val obj = sceneManager.selectedObject ?: return@setOnAction
                        val chooser = javafx.stage.FileChooser().apply {
                            title = "导出 STL"
                            extensionFilters.add(javafx.stage.FileChooser.ExtensionFilter("STL 文件", "*.stl"))
                            initialFileName = "${obj.name}.stl"
                        }
                        val file = chooser.showSaveDialog(stage) ?: return@setOnAction
                        com.bingbaihanji.fxgl3d.loader.StlWriter(binary = true)
                            .write(obj.model, obj.transform, file.absolutePath)
                    }
                },
            )
        }
        file.items.addAll(
            openItem,
            loadHdrItem,
            screenshotItem,
            saveProjectItem,
            loadProjectItem,
            exportItem,
            SeparatorMenuItem(),
            clearItem,
            exitItem
        )
        return file
    }

    private fun createViewMenu(): Menu {
        val view = Menu("视图")
        val resetItem = MenuItem("重置视角").apply {
            graphic = icon("ref")
            setOnAction { sceneManager.resetCamera() }
        }
        lateinit var orthoItem: CheckMenuItem
        lateinit var perspItem: CheckMenuItem
        orthoItem = CheckMenuItem("正交投影").apply {
            graphic = icon("orthogonalProjection")
            setOnAction {
                perspItem.isSelected = !isSelected
                sceneManager.camera.orthographic = isSelected
                sceneManager.camera.updateProjection()
            }
        }
        perspItem = CheckMenuItem("透视投影").apply {
            graphic = icon("perspectiveProjection")
            isSelected = true
            setOnAction {
                orthoItem.isSelected = !isSelected
                sceneManager.camera.orthographic = !isSelected
                sceneManager.camera.updateProjection()
            }
        }
        val bgColorItem = MenuItem("背景颜色...").apply {
            graphic = icon("backgroundColor")
            setOnAction {
                val picker = ColorPicker(Config.render.backgroundColor)
                picker.setOnAction { Config.update { it.copy(backgroundColor = picker.value) } }
                val dialog = Dialog<Unit>().also { it.dialogPane.stylesheets.add(DarkTheme.CSS); }
                dialog.dialogPane.content = picker
                dialog.dialogPane.buttonTypes.add(ButtonType.OK)
                dialog.showAndWait()
            }
        }
        // ---- 剖切平面 ----
        val clipItem = CheckMenuItem("剖切平面").apply {
            selectedProperty().bindBidirectional(Config.clipPlaneEnabledProperty)
        }
        fun setClipNormal(x: Float, y: Float, z: Float) {
            Config.update { it.copy(clipNormalX = x, clipNormalY = y, clipNormalZ = z) }
        }
        fun moveClip(sign: Float) {
            val step = (sceneManager.selectedObject?.boundingRadius ?: 1f) * 0.05f
            Config.update { it.copy(clipOffset = it.clipOffset + sign * step) }
        }
        val clipMenu = Menu("剖切设置").apply {
            val nxItem = MenuItem("法线 +X").apply { setOnAction { setClipNormal(1f, 0f, 0f) } }
            val nyItem = MenuItem("法线 +Y").apply { setOnAction { setClipNormal(0f, 1f, 0f) } }
            val nzItem = MenuItem("法线 +Z").apply { setOnAction { setClipNormal(0f, 0f, 1f) } }
            val flipItem = MenuItem("翻转法线").apply {
                setOnAction {
                    Config.update {
                        it.copy(clipNormalX = -it.clipNormalX, clipNormalY = -it.clipNormalY, clipNormalZ = -it.clipNormalZ)
                    }
                }
            }
            val inItem = MenuItem("推进平面").apply { setOnAction { moveClip(1f) } }
            val outItem = MenuItem("外移平面").apply { setOnAction { moveClip(-1f) } }
            val centerItem = MenuItem("居中到选中对象").apply {
                setOnAction {
                    val obj = sceneManager.selectedObject ?: return@setOnAction
                    val worldCenter = obj.transform.getMatrix().transformPosition(org.joml.Vector3f(obj.modelCenter))
                    val cfg = Config.render
                    val offset = cfg.clipNormalX * worldCenter.x + cfg.clipNormalY * worldCenter.y + cfg.clipNormalZ * worldCenter.z
                    Config.update { it.copy(clipOffset = offset) }
                }
            }
            items.addAll(
                nxItem, nyItem, nzItem, flipItem, SeparatorMenuItem(),
                inItem, outItem, centerItem
            )
        }
        view.items.addAll(
            resetItem, SeparatorMenuItem(), orthoItem, perspItem, SeparatorMenuItem(), bgColorItem,
            SeparatorMenuItem(), clipItem, clipMenu
        )
        return view
    }

    private fun createRenderMenu(): Menu {
        val render = Menu("渲染")
        val wireframeItem = CheckMenuItem("线框").apply {
            selectedProperty().bindBidirectional(Config.showWireframeProperty)
        }
        val normalsItem = CheckMenuItem("法线").apply {
            selectedProperty().bindBidirectional(Config.showNormalsProperty)
        }
        val bboxItem = CheckMenuItem("包围盒").apply {
            graphic = icon("surroundBox")
            selectedProperty().bindBidirectional(Config.showBoundingBoxProperty)
        }
        val gridItem = CheckMenuItem("参考网格").apply {
            selectedProperty().bindBidirectional(Config.showGridProperty)
        }
        val cullItem = CheckMenuItem("背面剔除").apply {
            selectedProperty().bindBidirectional(Config.cullFaceProperty)
        }
        val pointSizeItem = MenuItem("点云大小...").apply {
            setOnAction {
                val slider = Slider(0.5, 10.0, Config.render.pointSize.toDouble())
                slider.isShowTickLabels = true; slider.isShowTickMarks = true
                slider.valueProperty().addListener { _, _, v -> Config.update { it.copy(pointSize = v.toFloat()) } }
                val dialog = Dialog<Unit>().also { it.dialogPane.stylesheets.add(DarkTheme.CSS); }
                dialog.dialogPane.content = slider
                dialog.dialogPane.buttonTypes.add(ButtonType.OK)
                dialog.showAndWait()
            }
        }
        render.items.addAll(wireframeItem, normalsItem, bboxItem, gridItem, cullItem, pointSizeItem)
        return render
    }

    private fun createTextureMenu(): Menu {
        val tex = Menu("纹理")
        val showTexItem = CheckMenuItem("显示纹理").apply {
            graphic = icon("texture")
            selectedProperty().bindBidirectional(Config.showTextureProperty)
        }
        val baseColorItem = MenuItem("基础颜色...").apply {
            setOnAction {
                val picker = ColorPicker(Config.render.baseColor)
                picker.setOnAction { Config.update { it.copy(baseColor = picker.value) } }
                val dialog = Dialog<Unit>().also { it.dialogPane.stylesheets.add(DarkTheme.CSS); }
                dialog.dialogPane.content = picker
                dialog.dialogPane.buttonTypes.add(ButtonType.OK)
                dialog.showAndWait()
            }
        }
        val ambientItem = MenuItem("环境光强度...").apply {
            graphic = icon("ambientLight")
            setOnAction {
                val slider = Slider(0.0, 1.5, Config.render.ambientStrength.toDouble())
                slider.isShowTickLabels = true; slider.isShowTickMarks = true
                slider.valueProperty()
                    .addListener { _, _, v -> Config.update { it.copy(ambientStrength = v.toFloat()) } }
                val dialog = Dialog<Unit>().also { it.dialogPane.stylesheets.add(DarkTheme.CSS); }
                dialog.dialogPane.content = slider
                dialog.dialogPane.buttonTypes.add(ButtonType.OK)
                dialog.showAndWait()
            }
        }
        tex.items.addAll(showTexItem, baseColorItem, ambientItem)
        return tex
    }

    private fun createToolsMenu(): Menu {
        val tools = Menu("工具")

        val gpuProfilerItem = MenuItem("GPU 性能分析").apply {
            graphic = icon("GPU")
            setOnAction { com.bingbaihanji.fxgl3d.view.ui.profiler.GPUProfiler.show() }
        }

        val measureDistItem = RadioMenuItem("距离测量").apply {
            graphic = icon("distance")
            setOnAction { sceneManager.measureManager.activateMode(com.bingbaihanji.fxgl3d.controller.MeasureMode.DISTANCE) }
        }
        val measureAngleItem = RadioMenuItem("角度测量").apply {
            graphic = icon("angle")
            setOnAction { sceneManager.measureManager.activateMode(com.bingbaihanji.fxgl3d.controller.MeasureMode.ANGLE) }
        }
        val measureOffItem = RadioMenuItem("关闭测量").apply {
            isSelected = true
            setOnAction { sceneManager.measureManager.activateMode(com.bingbaihanji.fxgl3d.controller.MeasureMode.OFF) }
        }
        val measureGroup = ToggleGroup()
        measureDistItem.toggleGroup = measureGroup
        measureAngleItem.toggleGroup = measureGroup
        measureOffItem.toggleGroup = measureGroup

        val clearMeasuresItem = MenuItem("清除所有测量").apply {
            setOnAction { sceneManager.measureManager.clearAll() }
        }

        // Point cloud processing
        val pcMenu = Menu("点云处理")
        val estNormalsItem = MenuItem("估计法线 (PCA)").apply {
            setOnAction { AlgorithmController.processSelectedCloudNormals() }
        }
        val smoothNormsItem = MenuItem("平滑法线").apply {
            setOnAction { AlgorithmController.processSelectedCloudSmoothNormals() }
        }
        val cleanCloudItem = MenuItem("清洗点云 (去重+去离群)").apply {
            setOnAction { AlgorithmController.processSelectedCloudClean() }
        }
        val sampleCloudItem = MenuItem("降采样 (体素)").apply {
            setOnAction { AlgorithmController.processSelectedCloudSample() }
        }
        val bprItem = MenuItem("曲面重建 (Ball Pivoting)").apply {
            setOnAction { AlgorithmController.reconstructSurface() }
        }
        val poissonItem = MenuItem("曲面重建 (Poisson)").apply {
            setOnAction { AlgorithmController.reconstructSurfacePoisson() }
        }
        val dbscanItem = MenuItem("DBSCAN 聚类").apply {
            setOnAction { AlgorithmController.clusterSelectedCloud() }
        }
        val issKeypointsItem = MenuItem("ISS 关键点").apply { setOnAction { AlgorithmController.detectKeypoints() } }
        val ransacPlaneItem = MenuItem("RANSAC 平面检测").apply { setOnAction { AlgorithmController.detectPlanes() } }
        pcMenu.items.addAll(
            estNormalsItem, smoothNormsItem, cleanCloudItem, sampleCloudItem,
            SeparatorMenuItem(), dbscanItem, issKeypointsItem, ransacPlaneItem,
            SeparatorMenuItem(), bprItem, poissonItem
        )

        // Mesh processing
        val meshMenu = Menu("网格处理")
        val smoothLapItem =
            MenuItem("Laplacian 平滑").apply { setOnAction { AlgorithmController.processSelectedMeshSmooth("laplacian") } }
        val smoothTaubinItem =
            MenuItem("Taubin 平滑").apply { setOnAction { AlgorithmController.processSelectedMeshSmooth("taubin") } }
        val recomputeNormsItem =
            MenuItem("重新计算法线").apply { setOnAction { AlgorithmController.processSelectedMeshRecalcNormals() } }
        val qemSimplifyItem =
            MenuItem("QEM 简化 (50%)").apply { setOnAction { AlgorithmController.simplifySelectedMesh(0.5f) } }
        val splitCompItem = MenuItem("分离连通分量").apply { setOnAction { AlgorithmController.splitSelectedByComponents() } }
        val loopSubdiv1Item = MenuItem("Loop 细分 (×1)").apply { setOnAction { AlgorithmController.subdivideSelectedMesh(1) } }
        val convexHullItem = MenuItem("凸包 (QuickHull)").apply { setOnAction { AlgorithmController.computeConvexHull() } }
        val laplacianDefItem = MenuItem("Laplacian 变形").apply { setOnAction { AlgorithmController.deformSelectedMesh() } }
        meshMenu.items.addAll(
            smoothLapItem, smoothTaubinItem, recomputeNormsItem,
            SeparatorMenuItem(), qemSimplifyItem, splitCompItem,
            SeparatorMenuItem(), loopSubdiv1Item, convexHullItem, laplacianDefItem
        )

        // Registration
        val regMenu = Menu("配准")
        val icpPlaneItem =
            MenuItem("Point-to-Plane ICP").apply { setOnAction { AlgorithmController.registerSelectedICPPlane() } }
        val fgrItem = MenuItem("Fast Global Registration").apply { setOnAction { AlgorithmController.registerFastGlobal() } }
        val poseGraphItem = MenuItem("位姿图优化").apply { setOnAction { AlgorithmController.optimizePoseGraph() } }
        regMenu.items.addAll(icpPlaneItem, fgrItem, SeparatorMenuItem(), poseGraphItem)

        // Analysis
        val analysisMenu = Menu("分析")
        val curvatureItem = MenuItem("计算曲率").apply { setOnAction { AlgorithmController.processSelectedMeshCurvature() } }
        val geomMeasureItem =
            MenuItem("几何测量").apply { setOnAction { AlgorithmController.processSelectedMeshGeomMeasures() } }
        val topoMeasureItem =
            MenuItem("拓扑测量").apply { setOnAction { AlgorithmController.processSelectedMeshTopoMeasures() } }
        val pcaAxesItem = MenuItem("PCA 主轴分析").apply { setOnAction { AlgorithmController.processSelectedPCA() } }
        val hausdorffItem = MenuItem("Hausdorff 距离").apply { setOnAction { AlgorithmController.processSelectedHausdorff() } }
        val deviationItem =
            MenuItem("偏差热力图对比").apply { setOnAction { AlgorithmController.compareSelectedWithTarget() } }
        analysisMenu.items.addAll(
            curvatureItem, geomMeasureItem, topoMeasureItem, pcaAxesItem, hausdorffItem, deviationItem
        )

        val cancelProcItem = MenuItem("取消当前处理").apply {
            setOnAction { TaskRunner.cancelCurrent() }
        }
        tools.items.addAll(
            gpuProfilerItem, SeparatorMenuItem(),
            measureDistItem, measureAngleItem, measureOffItem, clearMeasuresItem,
            SeparatorMenuItem(), cancelProcItem,
            SeparatorMenuItem(), pcMenu, meshMenu, regMenu, analysisMenu
        )
        return tools
    }

    private fun createSettingsMenu(): Menu {
        val settings = Menu("设置")

        val cameraItem = MenuItem("相机设置...").apply {
            graphic = icon("camera")
            setOnAction {
                val cam = sceneManager.camera

                // Near clip plane spinner
                val nearFactory =
                    SpinnerValueFactory.DoubleSpinnerValueFactory(0.0001, 10000.0, cam.nearPlane.toDouble(), 0.0)
                nearFactory.converter = object : javafx.util.StringConverter<Double>() {
                    override fun toString(value: Double?) = if (value != null) "%.6f".format(value) else ""
                    override fun fromString(string: String?) = string?.toDoubleOrNull() ?: 0.0
                }
                val nearSpinner = Spinner<Double>().apply {
                    valueFactory = nearFactory
                    isEditable = true; prefWidth = 140.0
                    editor.text = "%.6f".format(cam.nearPlane)
                }

                // Far clip plane spinner
                val farFactory =
                    SpinnerValueFactory.DoubleSpinnerValueFactory(0.01, 1000000.0, cam.farPlane.toDouble(), 1.0)
                farFactory.converter = object : javafx.util.StringConverter<Double>() {
                    override fun toString(value: Double?) = if (value != null) "%.1f".format(value) else ""
                    override fun fromString(string: String?) = string?.toDoubleOrNull() ?: 0.0
                }
                val farSpinner = Spinner<Double>().apply {
                    valueFactory = farFactory
                    isEditable = true; prefWidth = 140.0
                    editor.text = "%.1f".format(cam.farPlane)
                }

                // Lock checkbox
                val lockCb = CheckBox("锁定裁剪面（加载模型时不自动覆盖）").apply {
                    isSelected = cam.clipPlanesLocked
                }

                val grid = javafx.scene.layout.GridPane().apply {
                    hgap = 10.0; vgap = 8.0
                    padding = javafx.geometry.Insets(12.0)
                    add(Label("近裁剪面:"), 0, 0); add(nearSpinner, 1, 0)
                    add(Label("远裁剪面:"), 0, 1); add(farSpinner, 1, 1)
                    add(lockCb, 0, 2, 2, 1)
                    val hint =
                        Label("自动计算: near = size×0.5, far = size×100 (ModelImporter.kt:49-50)\n初始默认: near=0.1, far=100 (ArcballCamera.kt:26-27)").apply {
                            style = "-fx-text-fill: gray; -fx-font-size: 11;"
                            isWrapText = true
                        }
                    add(hint, 0, 3, 2, 1)
                }

                val dialog = Dialog<ButtonType>().also { it.dialogPane.stylesheets.add(DarkTheme.CSS); }
                dialog.title = "相机设置"
                dialog.dialogPane.graphic = icon("camera")
                dialog.dialogPane.content = grid
                dialog.dialogPane.buttonTypes.addAll(ButtonType.OK, ButtonType.CANCEL)

                dialog.showAndWait().ifPresent { result ->
                    if (result != ButtonType.OK) return@ifPresent
                    val near = nearSpinner.value.toFloat()
                    val far = farSpinner.value.toFloat()
                    if (near > 0f && far > near) {
                        cam.nearPlane = near
                        cam.farPlane = far
                        cam.clipPlanesLocked = lockCb.isSelected
                        cam.updateProjection()
                    }
                }
            }
        }

        val msaaItem = MenuItem("抗锯齿 (MSAA)...").apply {
            setOnAction {
                val cb = ComboBox<String>().apply {
                    items.addAll("2x", "4x", "8x")
                    selectionModel.select(
                        when (Config.render.msaaSamples) {
                            2 -> 0; 4 -> 1; 8 -> 2; else -> 1
                        }
                    )
                }
                val label = Label("更改需重启程序生效")
                label.style = "-fx-text-fill: gray; -fx-font-size: 11;"
                val box = javafx.scene.layout.VBox(8.0, cb, label).apply { padding = javafx.geometry.Insets(12.0) }

                val dialog = Dialog<ButtonType>().also { it.dialogPane.stylesheets.add(DarkTheme.CSS); }
                dialog.title = "MSAA 抗锯齿"
                dialog.dialogPane.content = box
                dialog.dialogPane.buttonTypes.addAll(ButtonType.OK, ButtonType.CANCEL)
                dialog.showAndWait().ifPresent { result ->
                    if (result != ButtonType.OK) return@ifPresent
                    Config.update {
                        it.copy(
                            msaaSamples = when (cb.selectionModel.selectedIndex) {
                                0 -> 2; 1 -> 4; 2 -> 8; else -> 4
                            }
                        )
                    }
                }
            }
        }

        val pbrItem = CheckMenuItem("PBR 渲染").apply {
            selectedProperty().bindBidirectional(Config.usePBRProperty)
        }
        val ssaoItem = CheckMenuItem("SSAO 环境光遮蔽").apply {
            selectedProperty().bindBidirectional(Config.ssaoEnabledProperty)
        }
        val ssrItem = CheckMenuItem("SSR 屏幕空间反射").apply {
            selectedProperty().bindBidirectional(Config.ssrEnabledProperty)
        }
        val bloomItem = CheckMenuItem("Bloom 泛光").apply {
            selectedProperty().bindBidirectional(Config.bloomEnabledProperty)
        }
        val fxaaItem = CheckMenuItem("FXAA 抗锯齿").apply {
            selectedProperty().bindBidirectional(Config.fxaaEnabledProperty)
        }
        val tonemapItem = CheckMenuItem("ACES 色调映射").apply {
            selectedProperty().bindBidirectional(Config.tonemapEnabledProperty)
        }
        val postItem = CheckMenuItem("后处理管线").apply {
            selectedProperty().bindBidirectional(Config.postProcessingProperty)
        }
        val skyboxItem = CheckMenuItem("天空盒").apply {
            selectedProperty().bindBidirectional(Config.showSkyboxProperty)
        }
        val lodItem = CheckMenuItem("LOD 层级细节").apply {
            selectedProperty().bindBidirectional(Config.lodEnabledProperty)
            setOnAction {
                if (isSelected) {
                    // 对已加载对象补生成 LOD（后台线程生成，GL 线程挂载）
                    for (obj in sceneManager.sceneGraph.allObjects) {
                        if (obj.gpuReady && obj.entries.none { it.lodBuffers != null }) {
                            sceneManager.scheduleLodGeneration(obj)
                        }
                    }
                }
            }
        }

        // ---- SSAO 参数 ----
        val ssaoParamsItem = MenuItem("SSAO 参数...").apply {
            setOnAction {
                val radiusSlider = Slider(0.1, 5.0, Config.render.ssaoRadius.toDouble()).apply {
                    isShowTickLabels = true; isShowTickMarks = true; prefWidth = 250.0
                }
                val intensitySlider = Slider(0.0, 3.0, Config.render.ssaoIntensity.toDouble()).apply {
                    isShowTickLabels = true; isShowTickMarks = true; prefWidth = 250.0
                }
                val samplesBox = ComboBox<Int>().apply {
                    items.addAll(8, 16, 32, 64)
                    val validSamples = listOf(8, 16, 32, 64)
                    val idx = validSamples.indexOfFirst { it >= Config.render.ssaoSamples }.coerceAtLeast(0)
                    selectionModel.select(validSamples[idx])
                }
                val grid = javafx.scene.layout.GridPane().apply {
                    hgap = 10.0; vgap = 8.0; padding = javafx.geometry.Insets(12.0)
                    add(Label("半径:"), 0, 0); add(radiusSlider, 1, 0)
                    add(Label("强度:"), 0, 1); add(intensitySlider, 1, 1)
                    add(Label("采样数:"), 0, 2); add(samplesBox, 1, 2)
                }
                val dialog = Dialog<ButtonType>().also { it.dialogPane.stylesheets.add(DarkTheme.CSS) }
                dialog.title = "SSAO 参数"
                dialog.dialogPane.content = grid
                dialog.dialogPane.buttonTypes.addAll(ButtonType.OK, ButtonType.CANCEL)
                dialog.showAndWait().ifPresent { result ->
                    if (result != ButtonType.OK) return@ifPresent
                    Config.update {
                        it.copy(
                            ssaoRadius = radiusSlider.value.toFloat(),
                            ssaoIntensity = intensitySlider.value.toFloat(),
                            ssaoSamples = samplesBox.value ?: 16
                        )
                    }
                }
            }
        }

        // ---- Bloom 参数 ----
        val bloomParamsItem = MenuItem("Bloom 参数...").apply {
            setOnAction {
                val thresholdSlider = Slider(0.1, 5.0, Config.render.bloomThreshold.toDouble()).apply {
                    isShowTickLabels = true; isShowTickMarks = true; prefWidth = 250.0
                }
                val intensitySlider = Slider(0.0, 2.0, Config.render.bloomIntensity.toDouble()).apply {
                    isShowTickLabels = true; isShowTickMarks = true; prefWidth = 250.0
                }
                val grid = javafx.scene.layout.GridPane().apply {
                    hgap = 10.0; vgap = 8.0; padding = javafx.geometry.Insets(12.0)
                    add(Label("亮度阈值:"), 0, 0); add(thresholdSlider, 1, 0)
                    add(Label("混合强度:"), 0, 1); add(intensitySlider, 1, 1)
                }
                val dialog = Dialog<ButtonType>().also { it.dialogPane.stylesheets.add(DarkTheme.CSS) }
                dialog.title = "Bloom 参数"
                dialog.dialogPane.content = grid
                dialog.dialogPane.buttonTypes.addAll(ButtonType.OK, ButtonType.CANCEL)
                dialog.showAndWait().ifPresent { result ->
                    if (result != ButtonType.OK) return@ifPresent
                    Config.update {
                        it.copy(
                            bloomThreshold = thresholdSlider.value.toFloat(),
                            bloomIntensity = intensitySlider.value.toFloat()
                        )
                    }
                }
            }
        }

        // ---- 雾效参数 ----
        val fogParamsItem = MenuItem("雾效设置...").apply {
            setOnAction {
                val modeBox = ComboBox<String>().apply {
                    items.addAll("关闭", "指数雾", "高度雾")
                    selectionModel.select(Config.render.fogMode.coerceIn(0, 2))
                }
                val densitySlider = Slider(0.001, 0.5, Config.render.fogDensity.toDouble()).apply {
                    isShowTickLabels = true; isShowTickMarks = true; prefWidth = 250.0
                }
                val falloffSlider = Slider(0.001, 0.1, Config.render.fogHeightFalloff.toDouble()).apply {
                    isShowTickLabels = true; isShowTickMarks = true; prefWidth = 250.0
                }
                val fogColorPicker = ColorPicker(Config.render.fogColor)
                val grid = javafx.scene.layout.GridPane().apply {
                    hgap = 10.0; vgap = 8.0; padding = javafx.geometry.Insets(12.0)
                    add(Label("模式:"), 0, 0); add(modeBox, 1, 0)
                    add(Label("密度:"), 0, 1); add(densitySlider, 1, 1)
                    add(Label("高度衰减:"), 0, 2); add(falloffSlider, 1, 2)
                    add(Label("颜色:"), 0, 3); add(fogColorPicker, 1, 3)
                }
                val dialog = Dialog<ButtonType>().also { it.dialogPane.stylesheets.add(DarkTheme.CSS) }
                dialog.title = "雾效设置"
                dialog.dialogPane.content = grid
                dialog.dialogPane.buttonTypes.addAll(ButtonType.OK, ButtonType.CANCEL)
                dialog.showAndWait().ifPresent { result ->
                    if (result != ButtonType.OK) return@ifPresent
                    val mode = modeBox.selectionModel.selectedIndex
                    Config.update {
                        it.copy(
                            fogMode = mode,
                            fogDensity = densitySlider.value.toFloat(),
                            fogHeightFalloff = falloffSlider.value.toFloat(),
                            fogColor = fogColorPicker.value
                        )
                    }
                    // Keep fogEnabledProperty synced with mode
                    Config.fogEnabledProperty.set(mode > 0)
                }
            }
        }

        val lightItem = MenuItem("光源设置...").apply {
            setOnAction { LightingDialog.show(sceneManager) }
        }

        settings.items.addAll(
            cameraItem, SeparatorMenuItem(), msaaItem, SeparatorMenuItem(),
            pbrItem, ssaoItem, ssrItem, bloomItem, fxaaItem, tonemapItem, postItem, skyboxItem, lodItem,
            SeparatorMenuItem(), ssaoParamsItem, bloomParamsItem, fogParamsItem,
            SeparatorMenuItem(), lightItem
        )
        return settings
    }

    private fun createEmissiveMenu(): Menu {
        val emissive = Menu("模型光照")
        val intensityItem = MenuItem("纹理发光强度...").apply {
            setOnAction {
                val slider = Slider(0.0, 3.0, Config.render.emissiveIntensity.toDouble())
                slider.isShowTickLabels = true; slider.isShowTickMarks = true
                slider.valueProperty()
                    .addListener { _, _, v -> Config.update { it.copy(emissiveIntensity = v.toFloat()) } }
                val dialog = Dialog<Unit>().also { it.dialogPane.stylesheets.add(DarkTheme.CSS); }
                dialog.dialogPane.content = slider
                dialog.dialogPane.buttonTypes.add(ButtonType.OK)
                dialog.showAndWait()
            }
        }
        emissive.items.addAll(intensityItem)
        return emissive
    }
}
