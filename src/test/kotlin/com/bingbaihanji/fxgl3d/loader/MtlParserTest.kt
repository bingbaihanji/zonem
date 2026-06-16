package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.loader.internal.MtlParser
import com.bingbaihanji.fxgl3d.loader.internal.MtlTokenizer
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.*

class MtlParserTest {

    @Test
    fun `parses Kd Ks Ns d`() {
        val mtl = tempMtl("""
            newmtl TestMat
            Kd 0.8 0.5 0.2
            Ks 0.4 0.4 0.4
            Ns 64.0
            d 0.75
        """.trimIndent())
        val materials = MtlParser.parse(mtl)
        assertEquals(1, materials.size)
        val m = materials[0]
        assertEquals("TestMat", m.name)
        assertEquals(0.8f, m.diffuseColor.x)
        assertEquals(0.5f, m.diffuseColor.y)
        assertEquals(0.2f, m.diffuseColor.z)
        assertEquals(0.4f, m.specularColor.x)
        assertEquals(64f, m.shininess)
        assertEquals(0.75f, m.opacity)
    }

    @Test
    fun `parses Ke and illum`() {
        val mtl = tempMtl("""
            newmtl Glow
            Ke 1.0 0.5 0.0
            illum 3
        """.trimIndent())
        val materials = MtlParser.parse(mtl)
        assertEquals(1, materials.size)
        val m = materials[0]
        assertEquals(1.0f, m.emissiveFactor.x)
        assertEquals(0.5f, m.emissiveFactor.y)
        assertEquals(0.0f, m.emissiveFactor.z)
        assertEquals(3, m.illumModel)
    }

    @Test
    fun `parses map_Kd with relative path`() {
        val mtl = tempMtl("""
            newmtl Wood
            map_Kd wood_diffuse.png
        """.trimIndent())
        val materials = MtlParser.parse(mtl)
        val m = materials[0]
        assertNotNull(m.diffuseTexturePath)
        assertTrue(m.diffuseTexturePath!!.endsWith("wood_diffuse.png"))
    }

    @Test
    fun `extracts path skipping -bm option`() {
        val mtl = tempMtl("""
            newmtl Rusty
            map_Bump -bm 0.8 rust_normal.png
        """.trimIndent())
        val materials = MtlParser.parse(mtl)
        val m = materials[0]
        assertNotNull(m.normalTexturePath)
        assertTrue(m.normalTexturePath!!.endsWith("rust_normal.png"), "Expected path ending with rust_normal.png but got: ${m.normalTexturePath}")
        assertEquals(0.8f, m.normalBumpMultiplier)
    }

    @Test
    fun `extracts path skipping -clamp on`() {
        val mtl = tempMtl("""
            newmtl Ceramic
            map_Kd -clamp on ceramic_diff.png
        """.trimIndent())
        val materials = MtlParser.parse(mtl)
        val m = materials[0]
        assertNotNull(m.diffuseTexturePath)
        assertTrue(m.diffuseTexturePath!!.endsWith("ceramic_diff.png"), "Expected path ending with ceramic_diff.png but got: ${m.diffuseTexturePath}")
    }

    @Test
    fun `parses map_Bump map_Kn bump as normal`() {
        val mtl = tempMtl("""
            newmtl A
            map_Bump -bm 1.5 norm1.png
            newmtl B
            bump norm2.png
            newmtl C
            map_Kn norm3.png
        """.trimIndent())
        val materials = MtlParser.parse(mtl)
        assertEquals(3, materials.size)
        assertTrue(materials[0].normalTexturePath!!.endsWith("norm1.png"))
        assertEquals(1.5f, materials[0].normalBumpMultiplier)
        assertTrue(materials[1].normalTexturePath!!.endsWith("norm2.png"))
        assertTrue(materials[2].normalTexturePath!!.endsWith("norm3.png"))
    }

    @Test
    fun `parses Pr Pm map_Pr map_Pm`() {
        val mtl = tempMtl("""
            newmtl PBRMat
            Pr 0.3
            Pm 0.7
            map_Pr rough.png
            map_Pm metal.png
            map_Ao ao.png
        """.trimIndent())
        val materials = MtlParser.parse(mtl)
        val m = materials[0]
        assertEquals(0.3f, m.roughness)
        assertEquals(0.7f, m.metallic)
        assertNotNull(m.roughnessTexturePath)
        assertTrue(m.roughnessTexturePath!!.endsWith("rough.png"))
        assertNotNull(m.metallicTexturePath)
        assertTrue(m.metallicTexturePath!!.endsWith("metal.png"))
        assertNotNull(m.aoTexturePath)
        assertTrue(m.aoTexturePath!!.endsWith("ao.png"))
    }

    @Test
    fun `parses map_d as opacity texture`() {
        val mtl = tempMtl("""
            newmtl Glass
            map_d glass_opacity.png
        """.trimIndent())
        val materials = MtlParser.parse(mtl)
        val m = materials[0]
        assertNotNull(m.opacityTexturePath)
        assertTrue(m.opacityTexturePath!!.endsWith("glass_opacity.png"))
    }

    @Test
    fun `parses Tr converts to opacity`() {
        val mtl = tempMtl("""
            newmtl Transp
            Tr 0.3
        """.trimIndent())
        val materials = MtlParser.parse(mtl)
        val m = materials[0]
        assertEquals(0.7f, m.opacity, 1e-4f)
    }

    @Test
    fun `multiple newmtl blocks produce multiple materials`() {
        val mtl = tempMtl("""
            newmtl First
            Kd 1 0 0
            newmtl Second
            Kd 0 1 0
        """.trimIndent())
        val materials = MtlParser.parse(mtl)
        assertEquals(2, materials.size)
        assertEquals("First", materials[0].name)
        assertEquals("Second", materials[1].name)
        assertEquals(1f, materials[0].diffuseColor.x)
        assertEquals(0f, materials[1].diffuseColor.x)
    }

    @Test
    fun `missing MTL file produces empty list, no throw`() {
        val result = MtlParser.parse(File("/nonexistent/path.mtl"))
        assertTrue(result.isEmpty())
    }

    @Test
    fun `empty MTL produces empty list`() {
        val mtl = tempMtl("")
        val result = MtlParser.parse(mtl)
        assertTrue(result.isEmpty())
    }

    @Test
    fun `ignores comments and unknown keywords`() {
        val mtl = tempMtl("""
            # This is a comment
            newmtl Simple
            Kd 0.5 0.5 0.5
            someUnknownParam 42
        """.trimIndent())
        val materials = MtlParser.parse(mtl)
        assertEquals(1, materials.size)
    }

    @Test
    fun `parses map_Ke as emissive texture`() {
        val mtl = tempMtl("""
            newmtl Neon
            map_Ke neon_emit.png
        """.trimIndent())
        val materials = MtlParser.parse(mtl)
        val m = materials[0]
        assertNotNull(m.emissiveTexturePath)
        assertTrue(m.emissiveTexturePath!!.endsWith("neon_emit.png"))
    }

    @Test
    fun `parses map_Ns as shininess texture`() {
        val mtl = tempMtl("""
            newmtl Glossy
            map_Ns gloss_map.png
        """.trimIndent())
        val materials = MtlParser.parse(mtl)
        val m = materials[0]
        assertNotNull(m.shininessTexturePath)
        assertTrue(m.shininessTexturePath!!.endsWith("gloss_map.png"))
    }

    @Test
    fun `parses disp as displacement texture`() {
        val mtl = tempMtl("""
            newmtl Bumpy
            disp height.png
        """.trimIndent())
        val materials = MtlParser.parse(mtl)
        val m = materials[0]
        assertNotNull(m.displacementTexturePath)
        assertTrue(m.displacementTexturePath!!.endsWith("height.png"))
    }

    @Test
    fun `extractTexturePath skips -s -o -t options`() {
        val mtl = tempMtl("""
            newmtl Scaled
            map_Kd -s 1.0 2.0 1.0 -o 0.5 0.5 0.0 -t 0.1 0.0 0.0 scaled_diff.png
        """.trimIndent())
        val materials = MtlParser.parse(mtl)
        val m = materials[0]
        assertNotNull(m.diffuseTexturePath)
        assertTrue(m.diffuseTexturePath!!.endsWith("scaled_diff.png"),
            "Expected path ending with scaled_diff.png but got: ${m.diffuseTexturePath}")
    }

    // ---- Tokenizer unit tests ----

    @Test
    fun `tokenizer splits whitespace`() {
        val tokens = MtlTokenizer.split("  map_Kd  -s  1 2  file.png  ")
        assertEquals(5, tokens.size)
        assertEquals("map_Kd", tokens[0])
        assertEquals("-s", tokens[1])
        assertEquals("file.png", tokens[4])
    }

    @Test
    fun `tokenizer handles empty and single token`() {
        assertTrue(MtlTokenizer.split("   ").isEmpty())
        assertEquals(listOf("hello"), MtlTokenizer.split("hello"))
    }

    @Test
    fun `extractTexturePath with no options returns last token`() {
        val path = MtlTokenizer.extractTexturePath(listOf("texture.png"))
        assertEquals("texture.png", path)
    }

    @Test
    fun `extractTexturePath with empty list returns null`() {
        assertNull(MtlTokenizer.extractTexturePath(emptyList()))
    }

    @Test
    fun `extractBumpMultiplier finds -bm value`() {
        assertEquals(0.5f, MtlTokenizer.extractBumpMultiplier(listOf("-bm", "0.5")))
        assertEquals(1.0f, MtlTokenizer.extractBumpMultiplier(listOf("path.png")))
        assertEquals(1.0f, MtlTokenizer.extractBumpMultiplier(listOf("-bm", "bad")))
    }

    private fun tempMtl(content: String): File {
        val f = File.createTempFile("test_", ".mtl")
        f.writeText(content)
        f.deleteOnExit()
        return f
    }
}
