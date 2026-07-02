package com.bingbaihanji.fxgl3d.method.common

import com.bingbaihanji.fxgl3d.method.common.TangentGenerator
import com.bingbaihanji.fxgl3d.model.Mesh
import com.bingbaihanji.fxgl3d.model.RenderMode
import com.bingbaihanji.fxgl3d.model.Vertex
import org.joml.Vector3f
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.test.*

class TangentGeneratorTest {

    @Test
    fun `quad on XY plane has tangent along X`() {
        // 两个三角形组成的四边形，在 XY 平面（法线沿 Z），UV 从左下到右上
        val mesh = makeQuadOnXY()
        val out = TangentGenerator.fillTangents(mesh)
        out.vertices.forEach { v ->
            assertEquals(1.0f, v.tangent[0], 1e-3f)
            assertEquals(0.0f, v.tangent[1], 1e-3f)
            assertEquals(0.0f, v.tangent[2], 1e-3f)
        }
    }

    @Test
    fun `quad on XZ plane has tangent perpendicular to normal Y`() {
        val mesh = makeQuadOnXZ()
        val out = TangentGenerator.fillTangents(mesh)
        out.vertices.forEach { v ->
            val n = v.normal
            val t = Vector3f(v.tangent[0], v.tangent[1], v.tangent[2])
            val dot = abs(n.x * t.x + n.y * t.y + n.z * t.z)
            assertTrue(dot < 0.01f, "Tangent should be perpendicular to normal, dot=$dot")
        }
    }

    @Test
    fun `skips mesh without UV`() {
        val mesh = Mesh(
            vertices = listOf(
                Vertex(position = Vector3f(0f, 0f, 0f), normal = Vector3f(0f, 0f, 1f)),
                Vertex(position = Vector3f(1f, 0f, 0f), normal = Vector3f(0f, 0f, 1f)),
                Vertex(position = Vector3f(0f, 1f, 0f), normal = Vector3f(0f, 0f, 1f)),
            ),
            indices = listOf(0, 1, 2),
        )
        val out = TangentGenerator.fillTangents(mesh)
        // 应该返回同一个 mesh（skipped）
        assertSame(mesh, out)
    }

    @Test
    fun `tangent length is unit or near unit`() {
        val mesh = makeQuadOnXY()
        val out = TangentGenerator.fillTangents(mesh)
        out.vertices.forEach { v ->
            val len = Vector3f(v.tangent[0], v.tangent[1], v.tangent[2]).length()
            assertTrue(abs(len - 1.0f) < 0.01f, "Tangent length should be ~1.0 but was $len")
        }
    }

    @Test
    fun `handedness sign is +-1`() {
        val mesh = makeQuadOnXY()
        val out = TangentGenerator.fillTangents(mesh)
        out.vertices.forEach { v ->
            val h = v.tangent[3]
            assertTrue(h == 1.0f || h == -1.0f, "Handedness should be ±1 but was $h")
        }
    }

    @Test
    fun `skips mesh with non-triangle render mode`() {
        val v = listOf(
            Vertex(position = Vector3f(0f, 0f, 0f), normal = Vector3f(0f, 1f, 0f), texCoords = floatArrayOf(0f, 0f)),
            Vertex(position = Vector3f(1f, 0f, 0f), normal = Vector3f(0f, 1f, 0f), texCoords = floatArrayOf(1f, 0f)),
            Vertex(position = Vector3f(0f, 0f, 1f), normal = Vector3f(0f, 1f, 0f), texCoords = floatArrayOf(0f, 1f)),
        )
        val mesh = Mesh(
            vertices = v,
            indices = listOf(0, 1, 2),
            renderMode = RenderMode.LINES,
        )
        val out = TangentGenerator.fillTangents(mesh)
        assertSame(mesh, out)
    }

    @Test
    fun `degenerate triangle does not produce NaN`() {
        // 零面积三角形
        val mesh = Mesh(
            vertices = listOf(
                Vertex(position = Vector3f(0f, 0f, 0f), normal = Vector3f(0f, 1f, 0f), texCoords = floatArrayOf(0f, 0f)),
                Vertex(position = Vector3f(0f, 0f, 0f), normal = Vector3f(0f, 1f, 0f), texCoords = floatArrayOf(1f, 0f)),
                Vertex(position = Vector3f(0f, 0f, 0f), normal = Vector3f(0f, 1f, 0f), texCoords = floatArrayOf(0f, 1f)),
            ),
            indices = listOf(0, 1, 2),
        )
        val out = TangentGenerator.fillTangents(mesh)
        out.vertices.forEach { v ->
            assertFalse(v.tangent[0].isNaN(), "Tangent x is NaN")
            assertFalse(v.tangent[1].isNaN(), "Tangent y is NaN")
            assertFalse(v.tangent[2].isNaN(), "Tangent z is NaN")
        }
    }

    private fun makeQuadOnXY(): Mesh {
        return Mesh(
            vertices = listOf(
                Vertex(position = Vector3f(0f, 0f, 0f), normal = Vector3f(0f, 0f, 1f), texCoords = floatArrayOf(0f, 0f)),
                Vertex(position = Vector3f(1f, 0f, 0f), normal = Vector3f(0f, 0f, 1f), texCoords = floatArrayOf(1f, 0f)),
                Vertex(position = Vector3f(1f, 1f, 0f), normal = Vector3f(0f, 0f, 1f), texCoords = floatArrayOf(1f, 1f)),
                Vertex(position = Vector3f(0f, 1f, 0f), normal = Vector3f(0f, 0f, 1f), texCoords = floatArrayOf(0f, 1f)),
            ),
            indices = listOf(0, 1, 2, 0, 2, 3),
        )
    }

    private fun makeQuadOnXZ(): Mesh {
        return Mesh(
            vertices = listOf(
                Vertex(position = Vector3f(0f, 0f, 0f), normal = Vector3f(0f, 1f, 0f), texCoords = floatArrayOf(0f, 0f)),
                Vertex(position = Vector3f(1f, 0f, 0f), normal = Vector3f(0f, 1f, 0f), texCoords = floatArrayOf(1f, 0f)),
                Vertex(position = Vector3f(1f, 0f, 1f), normal = Vector3f(0f, 1f, 0f), texCoords = floatArrayOf(1f, 1f)),
                Vertex(position = Vector3f(0f, 0f, 1f), normal = Vector3f(0f, 1f, 0f), texCoords = floatArrayOf(0f, 1f)),
            ),
            indices = listOf(0, 1, 2, 0, 2, 3),
        )
    }
}
