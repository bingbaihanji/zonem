package com.bingbaihanji.fxgl3d.loader

import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlyLoaderTest {

    private val loader = PlyLoader()

    @Test
    fun `extensions returns ply`() {
        assertEquals(listOf(".ply"), loader.getExtensions())
    }

    @Test
    fun `load ascii ply with triangle`() {
        val plyContent = """ply
format ascii 1.0
element vertex 3
property float x
property float y
property float z
element face 1
property list uchar int vertex_indices
end_header
0 0 0
1 0 0
0 1 0
3 0 1 2
"""
        val tempFile = File.createTempFile("test", ".ply")
        tempFile.writeText(plyContent)
        try {
            val model = loader.load(tempFile.absolutePath).model
            val mesh = model.meshes[0]
            assertEquals(3, mesh.indices.size, "1 triangle = 3 indices")
            assertEquals(1, mesh.triangleCount)
            assertEquals(3, mesh.vertexCount)
            assertEquals(com.bingbaihanji.fxgl3d.model.RenderMode.TRIANGLES, mesh.renderMode)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `load ascii ply with quad face`() {
        val plyContent = """ply
format ascii 1.0
element vertex 4
property float x
property float y
property float z
element face 1
property list uchar int vertex_indices
end_header
0 0 0
1 0 0
1 1 0
0 1 0
4 0 1 2 3
"""
        val tempFile = File.createTempFile("quad", ".ply")
        tempFile.writeText(plyContent)
        try {
            val model = loader.load(tempFile.absolutePath).model
            val mesh = model.meshes[0]
            assertEquals(6, mesh.indices.size, "Quad should become 2 triangles = 6 indices")
            assertEquals(2, mesh.triangleCount)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `load point cloud ply`() {
        val plyContent = """ply
format ascii 1.0
element vertex 4
property float x
property float y
property float z
end_header
0 0 0
1 0 0
0 1 0
0 0 1
"""
        val tempFile = File.createTempFile("pointcloud", ".ply")
        tempFile.writeText(plyContent)
        try {
            val model = loader.load(tempFile.absolutePath).model
            val mesh = model.meshes[0]
            assertEquals(4, mesh.vertexCount)
            assertEquals(4, mesh.indices.size)
            assertEquals(com.bingbaihanji.fxgl3d.model.RenderMode.POINTS, mesh.renderMode)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `probe returns correct counts`() {
        val plyContent = """ply
format ascii 1.0
element vertex 8
property float x
property float y
property float z
property float nx
property float ny
property float nz
element face 6
property list uchar int vertex_indices
end_header
"""
        val tempFile = File.createTempFile("probe", ".ply")
        tempFile.writeText(plyContent)
        try {
            val info = loader.probe(tempFile.absolutePath)
            assertEquals(8, info.vertexCount)
            assertEquals(6, info.triangleCount)
            assertTrue(info.hasNormals)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `load binary le ply`() {
        // Create a simple binary little-endian PLY with 1 triangle
        val header = """ply
format binary_little_endian 1.0
element vertex 3
property float x
property float y
property float z
element face 1
property list uchar int vertex_indices
end_header
""".replace("\n", "\r\n") // force CRLF for testing header offset accuracy

        val tempFile = File.createTempFile("binary_le", ".ply")
        try {
            tempFile.writeText(header, Charsets.US_ASCII)

            // Write binary vertex data: 3 vertices (3 floats each)
            val bb = java.nio.ByteBuffer.allocate(3 * 12 + 1 + 3 * 4)
            bb.order(java.nio.ByteOrder.LITTLE_ENDIAN)
            // Vertex 0
            bb.putFloat(0f); bb.putFloat(0f); bb.putFloat(0f)
            // Vertex 1
            bb.putFloat(1f); bb.putFloat(0f); bb.putFloat(0f)
            // Vertex 2
            bb.putFloat(0f); bb.putFloat(1f); bb.putFloat(0f)
            // Face: count=3, indices=0,1,2
            bb.put(3.toByte())
            bb.putInt(0); bb.putInt(1); bb.putInt(2)

            tempFile.appendBytes(bb.array())

            val model = loader.load(tempFile.absolutePath).model
            val mesh = model.meshes[0]
            assertEquals(3, mesh.indices.size, "1 triangle = 3 indices")
            assertEquals(1, mesh.triangleCount)
            assertEquals(3, mesh.vertexCount)
        } finally {
            tempFile.delete()
        }
    }
}
