package com.bingbaihanji.fxgl3d.model

import org.joml.Vector3f
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertContentEquals
import kotlin.test.assertTrue

class VertexTest {
    @Test
    fun `create vertex with position and default values`() {
        val v = Vertex(Vector3f(1f, 2f, 3f))
        assertEquals(Vector3f(1f, 2f, 3f), v.position)
        assertEquals(Vector3f(0f, 1f, 0f), v.normal)
        assertContentEquals(floatArrayOf(0f, 0f), v.texCoords)
    }

    @Test
    fun `add bone data fills first empty slot`() {
        val v = Vertex(Vector3f())
        v.addBoneData(42, 0.75f)
        assertEquals(42, v.boneIds[0])
        assertEquals(0.75f, v.boneWeights[0])
        assertEquals(-1, v.boneIds[1])
    }

    @Test
    fun `add bone data to full vertex does not overwrite`() {
        val v = Vertex(Vector3f(), boneIds = intArrayOf(1, 2, 3, 4), boneWeights = floatArrayOf(0.25f, 0.25f, 0.25f, 0.25f))
        v.addBoneData(5, 0.5f)
        assertEquals(4, v.boneIds[3])
    }

    @Test
    fun `vertex has default tangent (1,0,0,1)`() {
        val v = Vertex(Vector3f(1f, 2f, 3f))
        assertContentEquals(floatArrayOf(1f, 0f, 0f, 1f), v.tangent)
    }
}
