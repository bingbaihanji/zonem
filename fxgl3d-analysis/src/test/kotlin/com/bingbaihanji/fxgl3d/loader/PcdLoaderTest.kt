package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.model.RenderMode
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PcdLoaderTest {

    private val loader = PcdLoader()

    @Test
    fun `extensions returns pcd`() {
        assertEquals(listOf(".pcd"), loader.getExtensions())
    }

    @Test
    fun `load ascii pcd`() {
        val pcdContent = """VERSION .7
FIELDS x y z
SIZE 4 4 4
TYPE F F F
COUNT 1 1 1
WIDTH 3
HEIGHT 1
POINTS 3
DATA ascii
0.0 0.0 0.0
1.0 0.0 0.0
0.0 1.0 0.0
"""
        val tempFile = File.createTempFile("test", ".pcd")
        tempFile.writeText(pcdContent)
        try {
            val model = loader.load(tempFile.absolutePath).model
            val mesh = model.meshes[0]
            assertEquals(3, mesh.vertexCount)
            assertEquals(RenderMode.POINTS, mesh.renderMode)
            assertEquals(3, mesh.indices.size)
            assertTrue(mesh.vertices.all { it.color == null })
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `load ascii pcd with rgb`() {
        val pcdContent = """VERSION .7
FIELDS x y z rgb
SIZE 4 4 4 4
TYPE F F F I
COUNT 1 1 1 1
WIDTH 2
HEIGHT 1
POINTS 2
DATA ascii
0.0 0.0 0.0 4278190335
1.0 0.0 0.0 4294901760
"""
        // 4278190335 = 0xFF0000FF -> r=255, g=0, b=255
        // 4294901760 = 0xFFFF0000 -> r=0, g=0, b=255
        val tempFile = File.createTempFile("rgb", ".pcd")
        tempFile.writeText(pcdContent)
        try {
            val model = loader.load(tempFile.absolutePath).model
            val mesh = model.meshes[0]
            assertEquals(2, mesh.vertexCount)
            assertTrue(mesh.hasColors)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `load binary pcd`() {
        val header = """VERSION .7
FIELDS x y z
SIZE 4 4 4
TYPE F F F
COUNT 1 1 1
WIDTH 3
HEIGHT 1
POINTS 3
DATA binary
"""
        val tempFile = File.createTempFile("binary", ".pcd")
        try {
            tempFile.writeText(header, Charsets.US_ASCII)

            // Append binary data: 3 vertices, 3 floats each = 36 bytes
            val bb = java.nio.ByteBuffer.allocate(3 * 3 * 4)
            bb.order(java.nio.ByteOrder.LITTLE_ENDIAN)
            bb.putFloat(0f); bb.putFloat(0f); bb.putFloat(0f)
            bb.putFloat(1f); bb.putFloat(0f); bb.putFloat(0f)
            bb.putFloat(0f); bb.putFloat(1f); bb.putFloat(0f)
            tempFile.appendBytes(bb.array())

            val model = loader.load(tempFile.absolutePath).model
            val mesh = model.meshes[0]
            assertEquals(3, mesh.vertexCount)
            assertEquals(RenderMode.POINTS, mesh.renderMode)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `probe returns correct count`() {
        val pcdContent = """VERSION .7
FIELDS x y z
SIZE 4 4 4
TYPE F F F
COUNT 1 1 1
WIDTH 100
HEIGHT 1
POINTS 100
DATA ascii
"""
        val tempFile = File.createTempFile("probe", ".pcd")
        tempFile.writeText(pcdContent)
        try {
            val info = loader.probe(tempFile.absolutePath)
            assertEquals(100, info.vertexCount)
            assertEquals(0, info.triangleCount)
        } finally {
            tempFile.delete()
        }
    }
}
