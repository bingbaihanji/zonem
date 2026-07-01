package com.bingbaihanji.fxgl3d.view.ui.panels.texture

import javafx.geometry.Pos
import javafx.scene.canvas.Canvas
import javafx.scene.canvas.GraphicsContext
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.control.ToggleButton
import javafx.scene.control.ToggleGroup
import javafx.scene.image.Image
import javafx.scene.image.ImageView
import javafx.scene.input.MouseButton
import javafx.scene.input.ScrollEvent
import javafx.scene.layout.HBox
import javafx.scene.layout.StackPane
import javafx.scene.paint.Color

/** 预览区：棋盘背景 + ImageView + 工具栏（通道、Fit、100%、+、-） */
class TextureCanvas {

    enum class Channel { RGB, R, G, B, A }

    private var currentChannel = Channel.RGB
    private var originalImage: Image? = null
    private var channelImages: Map<Channel, Image> = emptyMap()
    private var zoom: Double = 1.0
    private var panX: Double = 0.0
    private var panY: Double = 0.0
    private var lastDragX: Double = 0.0
    private var lastDragY: Double = 0.0
    private var fitMode: Boolean = true

    private val checkerCanvas = Canvas()
    private val imageView = ImageView().apply {
        isPreserveRatio = true
        isSmooth = false   // 像素艺术友好
    }
    private val messageLabel = Label().apply {
        style = "-fx-text-fill: #ddd; -fx-font-size: 13px;"
    }
    private val zoomLabel = Label("100%").apply {
        style = "-fx-text-fill: #ddd; -fx-padding: 0 8;"
    }

    private val stack = StackPane(checkerCanvas, imageView, messageLabel).apply {
        style = "-fx-background-color: #1a1a1a;"
        alignment = Pos.CENTER
        isPickOnBounds = true
        widthProperty().addListener { _, _, _ -> handleViewportResize() }
        heightProperty().addListener { _, _, _ -> handleViewportResize() }
    }

    val view: StackPane get() = stack

    // ---- Toolbar ----
    val toolbar: HBox

    init {
        val tg = ToggleGroup()
        val btnRGB = makeChannelBtn("RGB", Channel.RGB, tg, selected = true)
        val btnR = makeChannelBtn("R", Channel.R, tg)
        val btnG = makeChannelBtn("G", Channel.G, tg)
        val btnB = makeChannelBtn("B", Channel.B, tg)
        val btnA = makeChannelBtn("A", Channel.A, tg)

        val btnFit = Button("Fit").apply { setOnAction { zoomFit() } }
        val btnReal = Button("100%").apply { setOnAction { setZoom(1.0) } }
        val btnPlus = Button("+").apply { setOnAction { setZoom(zoom * 1.25) } }
        val btnMinus = Button("-").apply { setOnAction { setZoom(zoom / 1.25) } }

        toolbar = HBox(
            6.0,
            Label("通道:").apply { style = "-fx-text-fill: #ddd; -fx-padding: 0 4 0 8;" },
            btnRGB, btnR, btnG, btnB, btnA,
            Label("|").apply { style = "-fx-text-fill: #555; -fx-padding: 0 8;" },
            btnFit, btnReal, btnPlus, btnMinus,
            zoomLabel
        ).apply {
            alignment = Pos.CENTER_LEFT
            style = "-fx-padding: 6; -fx-background-color: #2d2d2d;"
        }

        // 鼠标交互
        stack.addEventFilter(ScrollEvent.SCROLL) { e ->
            val delta = if (e.deltaY > 0) 1.12 else 1.0 / 1.12
            setZoom(zoom * delta, e.x, e.y)
            e.consume()
        }
        stack.setOnMousePressed { e ->
            if (e.button == MouseButton.PRIMARY && imageView.image != null) {
                lastDragX = e.x; lastDragY = e.y
                stack.cursor = javafx.scene.Cursor.CLOSED_HAND
                e.consume()
            }
        }
        stack.setOnMouseReleased {
            stack.cursor = javafx.scene.Cursor.DEFAULT
        }
        stack.setOnMouseDragged { e ->
            if (e.isPrimaryButtonDown && imageView.image != null) {
                panX += e.x - lastDragX
                panY += e.y - lastDragY
                lastDragX = e.x; lastDragY = e.y
                fitMode = false
                applyZoom()
                e.consume()
            }
        }
    }

    private fun makeChannelBtn(
        label: String,
        channel: Channel,
        tg: ToggleGroup,
        selected: Boolean = false
    ): ToggleButton {
        return ToggleButton(label).apply {
            toggleGroup = tg
            isSelected = selected
            setOnAction {
                if (isSelected) {
                    currentChannel = channel
                    refreshImage()
                }
            }
        }
    }

    fun showImage(image: Image, channels: Map<Channel, Image>) {
        originalImage = image
        channelImages = channels
        messageLabel.text = ""
        currentChannel = Channel.RGB
        refreshImage()
        zoomFit()
    }

    fun showLoading() {
        messageLabel.text = "加载中..."
        imageView.image = null
        resetViewState()
    }

    fun showMessage(msg: String) {
        imageView.image = null
        messageLabel.text = msg
        resetViewState()
    }

    private fun refreshImage() {
        val img = if (currentChannel == Channel.RGB) originalImage else channelImages[currentChannel]
        imageView.image = img
        applyZoom()
    }

    private fun zoomFit() {
        val img = imageView.image ?: return
        val vw = stack.width.coerceAtLeast(1.0)
        val vh = stack.height.coerceAtLeast(1.0)
        zoom = minOf(vw / img.width, vh / img.height).coerceIn(0.01, 32.0)
        panX = 0.0; panY = 0.0
        fitMode = true
        applyZoom()
    }

    private fun setZoom(z: Double, pivotX: Double? = null, pivotY: Double? = null) {
        val oldZoom = zoom
        val newZoom = z.coerceIn(0.05, 32.0)
        if (newZoom == oldZoom) return

        if (pivotX != null && pivotY != null) {
            val viewCenterX = stack.width / 2.0
            val viewCenterY = stack.height / 2.0
            val relX = pivotX - viewCenterX
            val relY = pivotY - viewCenterY
            val imagePointX = (relX - panX) / oldZoom
            val imagePointY = (relY - panY) / oldZoom
            panX = relX - imagePointX * newZoom
            panY = relY - imagePointY * newZoom
        }

        zoom = newZoom
        fitMode = false
        applyZoom()
    }

    private fun applyZoom() {
        val img = imageView.image ?: return
        clampPan(img)
        imageView.fitWidth = img.width * zoom
        imageView.fitHeight = img.height * zoom
        imageView.translateX = panX
        imageView.translateY = panY
        zoomLabel.text = "${(zoom * 100).toInt()}%"
    }

    private fun handleViewportResize() {
        redrawChecker()
        if (fitMode && imageView.image != null) {
            zoomFit()
        } else {
            applyZoom()
        }
    }

    private fun clampPan(img: Image) {
        val imageW = img.width * zoom
        val imageH = img.height * zoom
        val limitX = kotlin.math.abs(imageW - stack.width) / 2.0
        val limitY = kotlin.math.abs(imageH - stack.height) / 2.0
        panX = panX.coerceIn(-limitX, limitX)
        panY = panY.coerceIn(-limitY, limitY)
    }

    private fun resetViewState() {
        zoom = 1.0
        panX = 0.0
        panY = 0.0
        fitMode = true
        zoomLabel.text = "100%"
    }

    private fun redrawChecker() {
        val w = stack.width
        val h = stack.height
        if (w <= 0 || h <= 0) return
        checkerCanvas.width = w
        checkerCanvas.height = h
        val gc: GraphicsContext = checkerCanvas.graphicsContext2D
        val cell = 16.0
        var y = 0.0
        var row = 0
        while (y < h) {
            var x = 0.0
            var col = 0
            while (x < w) {
                gc.fill = if ((row + col) % 2 == 0) Color.rgb(60, 60, 60) else Color.rgb(80, 80, 80)
                gc.fillRect(x, y, cell, cell)
                x += cell; col++
            }
            y += cell; row++
        }
    }
}
