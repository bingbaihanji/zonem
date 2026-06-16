package com.bingbaihanji.fxgl3d.ui.profiler

import com.bingbaihanji.fxgl3d.util.EventBus
import javafx.animation.AnimationTimer
import javafx.geometry.Insets
import javafx.geometry.Pos
import javafx.scene.Scene
import javafx.scene.chart.AreaChart
import javafx.scene.chart.BarChart
import javafx.scene.chart.CategoryAxis
import javafx.scene.chart.NumberAxis
import javafx.scene.chart.XYChart
import javafx.scene.control.Label
import javafx.scene.layout.BorderPane
import javafx.scene.layout.GridPane
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import javafx.scene.layout.VBox
import javafx.stage.Stage
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.max

/** GPU 性能分析窗口：显示实时帧率、帧耗时、吞吐量与场景规模。 */
class GPUProfiler private constructor() {
    private val stage = Stage()
    private val dataQueue = ConcurrentLinkedQueue<GpuStatsEvent>()
    private val visibleSeconds = 60.0
    private val chartSampleIntervalNs = 200_000_000L
    private val maxPoints = 300
    private val history = ArrayDeque<GpuStatsEvent>()
    private val historyLimit = 300

    private val fpsSeries = XYChart.Series<Number, Number>().apply { name = "FPS" }
    private val frameTimeSeries = XYChart.Series<Number, Number>().apply { name = "Frame ms" }
    private val drawCallSeries = XYChart.Series<Number, Number>().apply { name = "Draw Calls" }
    private val triSeries = XYChart.Series<Number, Number>().apply { name = "Triangles K" }
    private val throughputTriSeries = XYChart.Series<String, Number>().apply { name = "Triangles K/s" }
    private val throughputDrawSeries = XYChart.Series<String, Number>().apply { name = "Draw Calls/s" }

    private val charts = mutableListOf<AreaChart<Number, Number>>()
    private var timeOffset = 0L
    private var lastSec = 0.0
    private var bucketStartNs = 0L
    private var bucketTriangles = 0L
    private var bucketDrawCalls = 0L
    private var bucketIndex = 0
    private var lastChartSampleNs = 0L

    private val fpsValue = metricValue("0")
    private val frameValue = metricValue("0.0 ms")
    private val p95Value = metricValue("0.0 ms")
    private val drawValue = metricValue("0")
    private val triValue = metricValue("0")
    private val vertexValue = metricValue("0")
    private val objectValue = metricValue("0")
    private val textureValue = metricValue("0 MB")
    private val healthValue = metricValue("No data")

    private val subscriber: (GpuStatsEvent) -> Unit = { dataQueue.add(it) }
    private val timer = object : AnimationTimer() {
        override fun handle(now: Long) {
            drainQueue()
        }
    }

    init {
        val root = BorderPane().apply {
            padding = Insets(12.0)
            style = ROOT_STYLE
        }

        val metrics = GridPane().apply {
            hgap = 10.0
            vgap = 10.0
            add(metricCard("FPS", fpsValue), 0, 0)
            add(metricCard("Frame", frameValue), 1, 0)
            add(metricCard("P95", p95Value), 2, 0)
            add(metricCard("Draws", drawValue), 3, 0)
            add(metricCard("Triangles", triValue), 0, 1)
            add(metricCard("Vertices", vertexValue), 1, 1)
            add(metricCard("Objects", objectValue), 2, 1)
            add(metricCard("Textures", textureValue), 3, 1)
        }
        repeat(4) { GridPane.setHgrow(metrics.children[it], Priority.ALWAYS) }

        val chartGrid = GridPane().apply {
            hgap = 10.0
            vgap = 10.0
        }

        val fpsChart = areaChart("FPS", "sec", "fps", 0.0, 144.0).also { it.data.add(fpsSeries) }
        val frameChart = areaChart("Frame Time", "sec", "ms", 0.0, 50.0).also { it.data.add(frameTimeSeries) }
        val drawChart = areaChart("Draw Calls", "sec", "calls", 0.0, 1000.0).also { it.data.add(drawCallSeries) }
        val triChart = areaChart("Triangles", "sec", "K", 0.0, 1000.0).also { it.data.add(triSeries) }

        listOf(fpsChart, frameChart, drawChart, triChart).forEach {
            GridPane.setHgrow(it, Priority.ALWAYS)
            GridPane.setVgrow(it, Priority.ALWAYS)
        }
        chartGrid.add(fpsChart, 0, 0)
        chartGrid.add(frameChart, 1, 0)
        chartGrid.add(drawChart, 0, 1)
        chartGrid.add(triChart, 1, 1)

        val throughputChart = BarChart(CategoryAxis(), NumberAxis()).apply {
            title = "Throughput"
            animated = false
            legendSide = javafx.geometry.Side.RIGHT
            minHeight = 170.0
            maxHeight = 170.0
            data.addAll(throughputTriSeries, throughputDrawSeries)
            style = CHART_STYLE
        }

        val content = VBox(10.0, metrics, chartGrid, throughputChart, footer()).apply {
            VBox.setVgrow(chartGrid, Priority.ALWAYS)
        }
        root.center = content

        stage.title = "GPU 性能分析"
        stage.scene = Scene(root, 1180.0, 760.0).apply {
            GPUProfiler::class.java.getResource("/styles/gpu-profiler.css")?.toExternalForm()?.let(stylesheets::add)
        }
        stage.setOnCloseRequest {
            timer.stop()
            EventBus.unsubscribe(subscriber)
            instance = null
        }

        EventBus.subscribe(subscriber)
        timer.start()
        stage.show()
    }

    private fun areaChart(
        title: String,
        xLabel: String,
        yLabel: String,
        yLower: Double,
        yUpper: Double,
    ): AreaChart<Number, Number> {
        val xAxis = NumberAxis(0.0, 60.0, 10.0).apply {
            label = xLabel
            isAutoRanging = false
        }
        val yAxis = NumberAxis(yLower, yUpper, (yUpper - yLower) / 5.0).apply {
            label = yLabel
            isAutoRanging = false
        }
        return AreaChart(xAxis, yAxis).apply {
            this.title = title
            animated = false
            createSymbols = false
            style = CHART_STYLE
            charts.add(this)
        }
    }

    private fun drainQueue() {
        var latest: GpuStatsEvent? = null
        while (true) {
            val e = dataQueue.poll() ?: break
            latest = e
            appendSample(e)
        }
        latest?.let { updateMetricCards(it) }
        updateAxes()
    }

    private fun appendSample(e: GpuStatsEvent) {
        if (timeOffset == 0L) timeOffset = e.timestamp
        if (bucketStartNs == 0L) bucketStartNs = e.timestamp

        val sec = ((e.timestamp - timeOffset) / 1_000_000_000.0).coerceAtLeast(0.0)
        lastSec = sec
        bucketTriangles += e.triangles.toLong()
        bucketDrawCalls += e.drawCalls.toLong()

        history.addLast(e)
        while (history.size > historyLimit) history.removeFirst()

        if (lastChartSampleNs == 0L || e.timestamp - lastChartSampleNs >= chartSampleIntervalNs) {
            lastChartSampleNs = e.timestamp
            fpsSeries.data.add(XYChart.Data(sec, e.fps.toDouble()))
            frameTimeSeries.data.add(XYChart.Data(sec, e.frameTimeMs.toDouble()))
            drawCallSeries.data.add(XYChart.Data(sec, e.drawCalls))
            triSeries.data.add(XYChart.Data(sec, e.triangles / 1000.0))
            trimSeries()
        }
        updateYAxis(e)

        if (e.timestamp - bucketStartNs >= 1_000_000_000L) {
            val label = "${bucketIndex}s"
            throughputTriSeries.data.add(XYChart.Data(label, bucketTriangles / 1000.0))
            throughputDrawSeries.data.add(XYChart.Data(label, bucketDrawCalls))
            if (throughputTriSeries.data.size > 45) {
                throughputTriSeries.data.removeAt(0)
                throughputDrawSeries.data.removeAt(0)
            }
            bucketTriangles = 0
            bucketDrawCalls = 0
            bucketStartNs = e.timestamp
            bucketIndex++
        }
    }

    private fun trimSeries() {
        listOf(fpsSeries, frameTimeSeries, drawCallSeries, triSeries).forEach { series ->
            while (series.data.size > maxPoints) series.data.removeAt(0)
        }
    }

    private fun updateAxes() {
        val lower = max(0.0, lastSec - visibleSeconds)
        val upper = when {
            lastSec < 10.0 -> 10.0
            lastSec < visibleSeconds -> lastSec
            else -> lastSec
        }
        charts.forEach {
            (it.xAxis as NumberAxis).lowerBound = lower
            (it.xAxis as NumberAxis).upperBound = upper
        }
    }

    private fun updateYAxis(e: GpuStatsEvent) {
        (charts[2].yAxis as NumberAxis).upperBound = nextNiceUpper(e.drawCalls.toDouble(), 50.0)
        (charts[3].yAxis as NumberAxis).upperBound = nextNiceUpper(e.triangles / 1000.0, 100.0)
        (charts[1].yAxis as NumberAxis).upperBound = nextNiceUpper(e.frameTimeMs.toDouble(), 16.67)
    }

    private fun updateMetricCards(e: GpuStatsEvent) {
        val frameTimes = history.map { it.frameTimeMs.toDouble() }.sorted()
        val p95 = if (frameTimes.isEmpty()) 0.0 else frameTimes[(frameTimes.size * 95 / 100).coerceAtMost(frameTimes.lastIndex)]
        val avgFrame = if (history.isEmpty()) e.frameTimeMs.toDouble() else history.map { it.frameTimeMs }.average()

        fpsValue.text = "%.0f".format(e.fps)
        frameValue.text = "%.2f ms".format(avgFrame)
        p95Value.text = "%.2f ms".format(p95)
        drawValue.text = "%,d".format(e.drawCalls)
        triValue.text = "%,d".format(e.triangles)
        vertexValue.text = "%,d".format(e.vertices)
        objectValue.text = "%,d".format(e.objects)
        textureValue.text = "%.1f MB".format(e.textureMemMB)

        val frameBudget = when {
            p95 <= 16.67 -> "Stable 60 FPS"
            p95 <= 33.34 -> "Below 60 FPS"
            else -> "GPU bound / heavy scene"
        }
        healthValue.text = frameBudget
        healthValue.style = VALUE_STYLE + when {
            p95 <= 16.67 -> "-fx-text-fill: #47d18c;"
            p95 <= 33.34 -> "-fx-text-fill: #f0c35b;"
            else -> "-fx-text-fill: #ff6b6b;"
        }
    }

    private fun footer(): HBox {
        val title = Label("Status").apply { style = LABEL_STYLE }
        return HBox(10.0, title, healthValue).apply {
            alignment = Pos.CENTER_LEFT
            padding = Insets(8.0, 10.0, 0.0, 10.0)
            style = "-fx-border-color: #3a3f47 transparent transparent transparent;"
        }
    }

    private fun metricCard(title: String, value: Label): VBox {
        return VBox(4.0, Label(title).apply { style = LABEL_STYLE }, value).apply {
            padding = Insets(10.0, 12.0, 10.0, 12.0)
            minWidth = 160.0
            style = CARD_STYLE
            GridPane.setHgrow(this, Priority.ALWAYS)
        }
    }

    private fun metricValue(text: String): Label = Label(text).apply { style = VALUE_STYLE }

    private fun nextNiceUpper(value: Double, minimum: Double): Double {
        val target = max(value * 1.25, minimum)
        return when {
            target <= 10.0 -> 10.0
            target <= 50.0 -> 50.0
            target <= 100.0 -> 100.0
            target <= 500.0 -> 500.0
            target <= 1000.0 -> 1000.0
            else -> kotlin.math.ceil(target / 1000.0) * 1000.0
        }
    }

    companion object {
        private var instance: GPUProfiler? = null

        fun show() {
            val profiler = instance
            if (profiler != null) {
                profiler.stage.show()
                profiler.stage.toFront()
            } else {
                instance = GPUProfiler()
            }
        }

        private const val ROOT_STYLE =
            "-fx-background-color: #171a1f; -fx-font-family: 'Segoe UI', 'Microsoft YaHei UI', sans-serif;"
        private const val CARD_STYLE =
            "-fx-background-color: #222831; -fx-border-color: #343b46; -fx-border-radius: 6; -fx-background-radius: 6;"
        private const val LABEL_STYLE =
            "-fx-text-fill: #9aa4b2; -fx-font-size: 11px;"
        private const val VALUE_STYLE =
            "-fx-text-fill: #e8edf3; -fx-font-size: 20px; -fx-font-weight: 600;"
        private const val CHART_STYLE =
            "-fx-background-color: #222831; -fx-background-radius: 6; -fx-border-color: #343b46; -fx-border-radius: 6;"
    }
}
