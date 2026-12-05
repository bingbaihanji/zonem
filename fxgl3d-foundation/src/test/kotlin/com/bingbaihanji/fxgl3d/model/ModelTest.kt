package com.bingbaihanji.fxgl3d.model

import org.joml.Vector3f
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class ModelTest {
    @Test
    fun `computeAABB from vertices`() {
        val mesh = Mesh(
            vertices = listOf(
                Vertex(Vector3f(-1f, -1f, -1f)),
                Vertex(Vector3f(2f, 3f, 4f)),
            ),
            indices = listOf()
        )
        val model = Model("test", listOf(mesh))
        assertEquals(Vector3f(-1f, -1f, -1f), model.boundingBox.first)
        assertEquals(Vector3f(2f, 3f, 4f), model.boundingBox.second)
    }

    @Test
    fun `empty mesh gives zero AABB`() {
        val model = Model("empty", listOf())
        assertEquals(Vector3f(0f, 0f, 0f), model.boundingBox.first)
        assertEquals(Vector3f(0f, 0f, 0f), model.boundingBox.second)
    }

    @Test
    fun `mesh flipNormals inverts all normals`() {
        val mesh = Mesh(
            vertices = listOf(Vertex(Vector3f(), normal = Vector3f(0f, 0f, 1f))),
            indices = listOf()
        )
        val flipped = mesh.flipNormals()
        assertEquals(0f, flipped.vertices[0].normal.x, 0.001f)
        assertEquals(0f, flipped.vertices[0].normal.y, 0.001f)
        assertEquals(-1f, flipped.vertices[0].normal.z)
    }
}
