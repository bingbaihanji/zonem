package com.bingbaihanji.fxgl3d.scene.project

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.assertEquals

class ProjectFileTest {

    @Test
    fun `load parses JSON correctly`(@TempDir tempDir: Path) {
        val file = tempDir.resolve("test.fx3d").toFile()
        file.writeText("""{"version":1,"camera":{"targetX":1.5,"targetY":2.0,"targetZ":3.0,"distance":5.0},"objects":[{"name":"Cube","path":"/models/cube.obj","visible":true,"posX":1.0,"posY":2.0,"posZ":3.0,"scaleX":2.0,"scaleY":2.0,"scaleZ":2.0}]}""")

        val loaded = ProjectFile.load(file.absolutePath)
        assertEquals(1, loaded.version)
        assertEquals(1.5f, loaded.camera.targetX)
        assertEquals(2.0f, loaded.camera.targetY)
        assertEquals(3.0f, loaded.camera.targetZ)
        assertEquals(5.0f, loaded.camera.distance)
        assertEquals(1, loaded.objects.size)
        assertEquals("Cube", loaded.objects[0].name)
        assertEquals("/models/cube.obj", loaded.objects[0].path)
        assertEquals(1.0f, loaded.objects[0].posX)
        assertEquals(2.0f, loaded.objects[0].posY)
        assertEquals(3.0f, loaded.objects[0].posZ)
        assertEquals(2.0f, loaded.objects[0].scaleX)
    }

    @Test
    fun `load empty objects list`(@TempDir tempDir: Path) {
        val file = tempDir.resolve("empty.fx3d").toFile()
        file.writeText("""{"version":1,"camera":{"targetX":0.0,"targetY":0.0,"targetZ":0.0,"distance":5.0},"objects":[]}""")

        val loaded = ProjectFile.load(file.absolutePath)
        assertEquals(1, loaded.version)
        assertEquals(0, loaded.objects.size)
    }
}
