package com.bingbaihanji.fxgl3d.view.ui.viewport

import javafx.scene.canvas.Canvas
import javafx.scene.canvas.GraphicsContext
import javafx.scene.paint.Color
import javafx.scene.shape.StrokeLineCap
import javafx.scene.text.Font
import javafx.scene.transform.Affine
import org.joml.Quaternionf
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** 视角指示器，在视口角落显示当前相机朝向的坐标轴方向。 */
class ViewingAxes(size: Double) {
    companion object {
        private const val BORDER = 5.0
        private const val FONT_SIZE = 12.0
        private const val CIRCLE_SEGMENTS = 128
        private const val LABEL_OFFSET = 10.0
        private const val AXIS_LENGTH_FACTOR = 0.85

        private val X_COLOR = Color.ORANGERED
        private val Y_COLOR = Color.LIME
        private val Z_COLOR = Color.DODGERBLUE
    }

    val canvas = Canvas(size, size)
    private val font = Font.font("Arial", FONT_SIZE)
    private val currentTransform = Affine()
    private val circleXs = DoubleArray(CIRCLE_SEGMENTS + 1)
    private val circleYs = DoubleArray(CIRCLE_SEGMENTS + 1)
    private var centerX = 0.0
    private var centerY = 0.0
    private var axisLen = 0.0

    // Screen-space endpoints
    private var xNeg = DoubleArray(2);
    private var xPos = DoubleArray(2)
    private var yNeg = DoubleArray(2);
    private var yPos = DoubleArray(2)
    private var zNeg = DoubleArray(2);
    private var zPos = DoubleArray(2)

    init {
        setSize(size)
    }

    /** 设置控件尺寸并重绘。 */
    fun setSize(size: Double) {
        canvas.width = size
        canvas.height = size
        centerX = size / 2.0
        centerY = size / 2.0
        axisLen = (size / 2.0 - BORDER) * AXIS_LENGTH_FACTOR
        draw()
    }

    private val rotMatrix = org.joml.Matrix4f()
    private val rotArray = FloatArray(16)

    /** 用相机旋转四元数更新坐标轴朝向。 */
    fun update(rot: Quaternionf) {
        rotMatrix.identity().rotation(rot)
        rotMatrix.get(rotArray)
        currentTransform.setToTransform(
            Affine(
                rotArray[0].toDouble(), rotArray[1].toDouble(), rotArray[2].toDouble(), 0.0,
                rotArray[4].toDouble(), rotArray[5].toDouble(), rotArray[6].toDouble(), 0.0,
                rotArray[8].toDouble(), rotArray[9].toDouble(), rotArray[10].toDouble(), 0.0,
            )
        )
        draw()
    }

    private fun draw() {
        currentTransform.tx = centerX; currentTransform.ty = centerY; currentTransform.tz = 0.0

        // Project axis endpoints
        val t = currentTransform

        // Canvas Y is down, 3D Y is up — flip Y output
        fun proj(wx: Double, wy: Double, wz: Double) = doubleArrayOf(
            t.mxx * wx + t.mxy * wy + t.mxz * wz + t.tx,
            t.ty - (t.myx * wx + t.myy * wy + t.myz * wz)
        )
        xNeg = proj(-axisLen, 0.0, 0.0); xPos = proj(axisLen, 0.0, 0.0)
        yNeg = proj(0.0, -axisLen, 0.0); yPos = proj(0.0, axisLen, 0.0)
        zNeg = proj(0.0, 0.0, -axisLen); zPos = proj(0.0, 0.0, axisLen)

        val gc = canvas.graphicsContext2D
        gc.clearRect(0.0, 0.0, canvas.width, canvas.height)
        gc.lineCap = StrokeLineCap.ROUND

        // Sphere glow
        gc.fill = Color.GRAY.deriveColor(0.0, 1.0, 1.0, 0.06)
        gc.fillOval(centerX - axisLen * 1.05, centerY - axisLen * 1.05, axisLen * 2.1, axisLen * 2.1)
        gc.fill = Color.GRAY.deriveColor(0.0, 1.0, 1.0, 0.03)
        gc.fillOval(centerX - axisLen * 1.2, centerY - axisLen * 1.2, axisLen * 2.4, axisLen * 2.4)

        // Projected ellipses (dashed)
        drawEllipse(gc, Axis.YZ, X_COLOR); drawEllipse(gc, Axis.XZ, Y_COLOR); drawEllipse(gc, Axis.XY, Z_COLOR)

        // Axes + labels (solid lines)
        gc.setLineDashes(); gc.lineWidth = 2.0; gc.font = font
        drawAxis(gc, xNeg, xPos, X_COLOR, "X")
        drawAxis(gc, yNeg, yPos, Y_COLOR, "Y")
        drawAxis(gc, zNeg, zPos, Z_COLOR, "Z")
    }

    private fun drawAxis(gc: GraphicsContext, neg: DoubleArray, pos: DoubleArray, color: Color, label: String) {
        gc.stroke = color
        gc.strokeLine(neg[0], neg[1], centerX, centerY)
        gc.strokeLine(centerX, centerY, pos[0], pos[1])

        gc.fill = color
        fun labelAt(pt: DoubleArray, prefix: String) {
            val dx = pt[0] - centerX;
            val dy = pt[1] - centerY
            val len = sqrt(dx * dx + dy * dy)
            if (len > 0) gc.fillText("$prefix$label", pt[0] + dx / len * LABEL_OFFSET, pt[1] + dy / len * LABEL_OFFSET)
        }
        labelAt(neg, "-"); labelAt(pos, "+")
    }

    private fun drawEllipse(gc: GraphicsContext, plane: Axis, color: Color) {
        val t = currentTransform
        val mxx = t.mxx;
        val mxy = t.mxy;
        val mxz = t.mxz;
        val tx = t.tx
        val myx = t.myx;
        val myy = t.myy;
        val myz = t.myz;
        val ty = t.ty

        for (i in 0..CIRCLE_SEGMENTS) {
            val angle = i.toDouble() / CIRCLE_SEGMENTS * 2.0 * PI
            val c = cos(angle) * axisLen;
            val s = sin(angle) * axisLen
            val (wx, wy, wz) = when (plane) {
                Axis.YZ -> Triple(0.0, c, s)
                Axis.XZ -> Triple(c, 0.0, s)
                Axis.XY -> Triple(c, s, 0.0)
            }
            circleXs[i] = mxx * wx + mxy * wy + mxz * wz + tx
            circleYs[i] = ty - (myx * wx + myy * wy + myz * wz)
        }
        gc.setLineDashes(5.0, 5.0); gc.lineWidth = 1.0
        gc.stroke = color.deriveColor(0.0, 1.0, 0.7, 0.45)
        gc.strokePolyline(circleXs, circleYs, CIRCLE_SEGMENTS + 1)
    }

    private enum class Axis { YZ, XZ, XY }
}
