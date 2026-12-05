package com.bingbaihanji.fxgl3d.loader

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ObjLoaderTest {

    private val loader = ObjLoader()

    @Test
    fun `extensions returns obj`() {
        assertEquals(listOf(".obj"), loader.getExtensions())
    }

    @Test
    fun `load cube obj from test resources`() {
        val resource = javaClass.classLoader.getResource("models/cube.obj") ?: throw IllegalStateException("cube.obj not found")
        val model = loader.load(resource.file).model
        assertEquals("cube", model.name)
        // 8 unique positions, some may be deduplicated with normals/texcoords
        assertTrue(model.meshes.isNotEmpty())
        val mesh = model.meshes[0]
        // A cube has 12 triangles = 36 indices
        assertEquals(36, mesh.indices.size)
        assertEquals(12, mesh.triangleCount)
        assertTrue(mesh.vertexCount > 0)
        assertTrue(mesh.hasNormals)
        assertTrue(mesh.hasTexCoords)
    }

    @Test
    fun `probe returns correct counts`() {
        val resource = javaClass.classLoader.getResource("models/cube.obj") ?: throw IllegalStateException("cube.obj not found")
        val info = loader.probe(resource.file)
        assertEquals(8, info.vertexCount)
        assertEquals(12, info.triangleCount)
        assertTrue(info.hasNormals)
        assertTrue(info.hasTexCoords)
    }

    @Test
    fun `load handles n-gon triangulation`() {
        // Create a temp OBJ with a quad (4 vertices -> 2 triangles)
        val objContent = """
v 0 0 0
v 1 0 0
v 1 1 0
v 0 1 0
f 1 2 3 4
""".trimIndent()
        val tempFile = File.createTempFile("quad", ".obj")
        tempFile.writeText(objContent)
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
    fun `probe with empty obj`() {
        val tempFile = File.createTempFile("empty", ".obj")
        tempFile.writeText("# empty file\n")
        try {
            val info = loader.probe(tempFile.absolutePath)
            assertEquals(0, info.vertexCount)
            assertEquals(0, info.triangleCount)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `load empty obj produces valid model`() {
        val tempFile = File.createTempFile("empty", ".obj")
        tempFile.writeText("# just a comment\n")
        try {
            val model = loader.load(tempFile.absolutePath).model
            assertTrue(model.meshes.isEmpty() || model.meshes[0].vertices.isEmpty())
        } finally {
            tempFile.delete()
        }
    }
}
