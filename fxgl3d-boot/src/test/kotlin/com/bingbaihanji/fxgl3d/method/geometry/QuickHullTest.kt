package com.bingbaihanji.fxgl3d.method.geometry

import com.bingbaihanji.fxgl3d.method.geometry.QuickHull
import org.joml.Vector3f
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class QuickHullTest {

    @Test
    fun `coplanar points return empty 3d hull`() {
        val points = listOf(
            Vector3f(0f, 0f, 0f),
            Vector3f(1f, 0f, 0f),
            Vector3f(1f, 1f, 0f),
            Vector3f(0f, 1f, 0f),
            Vector3f(0.5f, 0.5f, 0f),
        )

        val (verts, indices) = QuickHull.convexHull(points)

        assertTrue(verts.isEmpty())
        assertTrue(indices.isEmpty())
    }

    @Test
    fun `tetrahedron returns four triangular faces`() {
        val points = listOf(
            Vector3f(0f, 0f, 0f),
            Vector3f(1f, 0f, 0f),
            Vector3f(0f, 1f, 0f),
            Vector3f(0f, 0f, 1f),
        )

        val (verts, indices) = QuickHull.convexHull(points)

        assertEquals(12, verts.size)
        assertEquals(12, indices.size)
    }
}
