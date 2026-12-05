package com.bingbaihanji.fxgl3d.loader

import org.junit.jupiter.api.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StlLoaderTest {

    private val loader = StlLoader()

    @Test
    fun `extensions returns stl`() {
        assertEquals(listOf(".stl"), loader.getExtensions())
    }

    @Test
    fun `load ascii stl`() {
        val asciiStl = """solid cube
  facet normal 0 0 -1
    outer loop
      vertex -0.5 -0.5 -0.5
      vertex  0.5 -0.5 -0.5
      vertex  0.5  0.5 -0.5
    endloop
  endfacet
  facet normal 0 0 -1
    outer loop
      vertex -0.5 -0.5 -0.5
      vertex  0.5  0.5 -0.5
      vertex -0.5  0.5 -0.5
    endloop
  endfacet
endsolid cube
"""
        val tempFile = File.createTempFile("test", ".stl")
        tempFile.writeText(asciiStl)
        try {
            val model = loader.load(tempFile.absolutePath).model
            assertEquals(tempFile.nameWithoutExtension, model.name)
            val mesh = model.meshes[0]
            assertEquals(6, mesh.indices.size, "2 triangles = 6 indices")
            assertEquals(2, mesh.triangleCount)
            assertTrue(mesh.hasNormals)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `load binary stl`() {
        val tempFile = File.createTempFile("test_binary", ".stl")
        try {
            // Build a binary STL with 1 triangle
            val byteCount = 80 + 4 + 50 // header + count + 1 triangle
            val buffer = ByteBuffer.allocate(byteCount).order(ByteOrder.LITTLE_ENDIAN)

            // 80-byte header
            for (i in 0 until 80) {
                buffer.put(0.toByte())
            }

            // Triangle count
            buffer.putInt(1)

            // Normal (3 floats)
            buffer.putFloat(0f)
            buffer.putFloat(0f)
            buffer.putFloat(-1f)

            // Vertex 1
            buffer.putFloat(0f)
            buffer.putFloat(0f)
            buffer.putFloat(0f)

            // Vertex 2
            buffer.putFloat(1f)
            buffer.putFloat(0f)
            buffer.putFloat(0f)

            // Vertex 3
            buffer.putFloat(0f)
            buffer.putFloat(1f)
            buffer.putFloat(0f)

            // Attribute byte count (2 bytes)
            buffer.putShort(0)

            tempFile.writeBytes(buffer.array())
            val model = loader.load(tempFile.absolutePath).model
            val mesh = model.meshes[0]
            assertEquals(3, mesh.indices.size, "1 triangle = 3 indices")
            assertEquals(1, mesh.triangleCount)
            assertTrue(mesh.hasNormals)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `probe ascii stl`() {
        val asciiStl = """solid test
  facet normal 0 0 1
    outer loop
      vertex 0 0 0
      vertex 1 0 0
      vertex 0 1 0
    endloop
  endfacet
endsolid test
"""
        val tempFile = File.createTempFile("probe_ascii", ".stl")
        tempFile.writeText(asciiStl)
        try {
            val info = loader.probe(tempFile.absolutePath)
            assertEquals(3, info.vertexCount)
            assertEquals(1, info.triangleCount)
            assertTrue(info.hasNormals)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `probe binary stl`() {
        val tempFile = File.createTempFile("probe_binary", ".stl")
        try {
            val buffer = ByteBuffer.allocate(84).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until 80) buffer.put(0.toByte())
            buffer.putInt(5) // 5 triangles
            tempFile.writeBytes(buffer.array())
            val info = loader.probe(tempFile.absolutePath)
            assertEquals(15, info.vertexCount)
            assertEquals(5, info.triangleCount)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `auto-detect ascii vs binary`() {
        // Binary STL header sometimes starts with "solid" too - verify our detection works
        val tempFile = File.createTempFile("detect_binary", ".stl")
        try {
            val buffer = ByteBuffer.allocate(80 + 4 + 50).order(ByteOrder.LITTLE_ENDIAN)
            // Write "solid" at start of binary header to test detection
            // Must NOT contain "facet" so the detector treats it as binary
            val header = "solid binary file with no ascii content here    ".padEnd(80, ' ')
            for (c in header) buffer.put(c.code.toByte())
            buffer.putInt(1) // 1 triangle

            // Triangle data (1 triangle = 50 bytes)
            // Normal
            buffer.putFloat(0f); buffer.putFloat(0f); buffer.putFloat(-1f)
            // Vertex 1
            buffer.putFloat(0f); buffer.putFloat(0f); buffer.putFloat(0f)
            // Vertex 2
            buffer.putFloat(1f); buffer.putFloat(0f); buffer.putFloat(0f)
            // Vertex 3
            buffer.putFloat(0f); buffer.putFloat(1f); buffer.putFloat(0f)
            // Attribute byte count
            buffer.putShort(0)

            tempFile.writeBytes(buffer.array())

            // Use probe to verify detection
            val info = loader.probe(tempFile.absolutePath)
            assertEquals(3, info.vertexCount)
            assertEquals(1, info.triangleCount)

            // Also verify full load works
            val model = loader.load(tempFile.absolutePath).model
            assertEquals(3, model.meshes[0].vertexCount)
            assertEquals(3, model.meshes[0].indices.size)
        } finally {
            tempFile.delete()
        }
    }
}
