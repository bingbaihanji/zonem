package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.model.Mesh
import com.bingbaihanji.fxgl3d.model.Model
import com.bingbaihanji.fxgl3d.model.Vertex
import org.joml.Vector3f
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.assertTrue

class ObjWriterTest {

    @Test
    fun `write OBJ produces valid file`(@TempDir tempDir: Path) {
        val verts = listOf(
            Vertex(Vector3f(0f, 0f, 0f), Vector3f(0f, 1f, 0f), floatArrayOf(0f, 0f)),
            Vertex(Vector3f(1f, 0f, 0f), Vector3f(0f, 1f, 0f), floatArrayOf(1f, 0f)),
            Vertex(Vector3f(0f, 1f, 0f), Vector3f(0f, 1f, 0f), floatArrayOf(0f, 1f)),
        )
        val mesh = Mesh(vertices = verts, indices = listOf(0, 1, 2))
        val model = Model(name = "Test", meshes = listOf(mesh))

        val outFile = tempDir.resolve("test.obj").toFile()
        ObjWriter().write(model, outFile.absolutePath)

        val content = outFile.readText()
        assertTrue(content.contains("o Test"), "Should contain object name")
        assertTrue(content.contains("v 0.0 0.0 0.0"), "Should contain first vertex")
        assertTrue(content.contains("vn 0.0 1.0 0.0"), "Should contain normal")
        assertTrue(content.contains("f "), "Should contain face")
    }
}
