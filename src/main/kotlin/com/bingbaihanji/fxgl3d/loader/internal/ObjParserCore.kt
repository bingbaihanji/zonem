package com.bingbaihanji.fxgl3d.loader.internal

import com.bingbaihanji.fxgl3d.model.Material
import com.bingbaihanji.fxgl3d.model.Mesh
import com.bingbaihanji.fxgl3d.model.Vertex
import org.joml.Vector3f

/** OBJ 几何解析器。从文本中提取顶点/法线/UV/面，并按材质分组去重组装 Mesh。 */
class ObjParserCore {

    // ---- 解析结果 ----

    /** 所有引用的 mtllib 文件（按出现顺序，去重） */
    val mtllibFiles: List<String> get() = _mtllibFiles.toList()

    /** 所有 usemtl 出现过的材质名（按出现顺序，去重） */
    val referencedMaterialNames: List<String> get() = _referencedMaterials.toList()

    private val _mtllibFiles = linkedSetOf<String>()
    private val _referencedMaterials = linkedSetOf<String>()

    // 顶点数据
    private val positions = ArrayList<Float>(4096 * 3)
    private val normals = ArrayList<Float>(4096 * 3)
    private val texCoords = ArrayList<Float>(4096 * 2)

    // 材质 -> 该材质下的面顶点引用（按出现顺序）
    private val materialGroups = linkedMapOf<String, FaceGroup>()

    private var currentMaterial = "default"

    private class FaceGroup {
        val posIdx = ArrayList<Int>()
        val texIdx = ArrayList<Int>()  // -1 表示无
        val normIdx = ArrayList<Int>() // -1 表示无
    }

    fun parse(text: String) {
        var p = 0
        val n = text.length
        while (p < n) {
            // 跳过行首空白
            while (p < n && (text[p] == ' ' || text[p] == '\t' || text[p] == '\r')) p++
            if (p >= n) break

            // 找到行尾
            var lineEnd = p
            while (lineEnd < n && text[lineEnd] != '\n') lineEnd++
            val line = text.substring(p, lineEnd).trimEnd('\r')
            p = lineEnd + 1

            if (line.isEmpty() || line[0] == '#') continue
            handleLine(line)
        }
        ensureGroupExists(currentMaterial)
    }

    private fun handleLine(line: String) {
        when {
            line.startsWith("v ") -> parseVec3Into(line, 2, positions)
            line.startsWith("vn ") -> parseVec3Into(line, 3, normals)
            line.startsWith("vt ") -> parseVec2Into(line, 3, texCoords)
            line.startsWith("f ") -> parseFace(line)
            line.startsWith("usemtl ") -> {
                currentMaterial = line.substring(7).trim().ifBlank { "default" }
                _referencedMaterials.add(currentMaterial)
                ensureGroupExists(currentMaterial)
            }

            line.length >= 7 && line.regionMatches(0, "mtllib ", 0, 7, true) -> {
                line.substring(7).trim().split(' ', '\t').forEach {
                    if (it.isNotBlank()) _mtllibFiles.add(it)
                }
            }

            line.startsWith("g ") || line.startsWith("o ") -> {
                /* 分组名记录可选；本期不消费 */
            }
            // s 平滑组、l 线、p 点 等暂不处理
        }
    }

    private fun parseVec3Into(line: String, offset: Int, sink: ArrayList<Float>) {
        var i = offset
        val n = line.length
        var count = 0
        while (i < n && count < 3) {
            while (i < n && (line[i] == ' ' || line[i] == '\t')) i++
            if (i >= n) break
            val start = i
            while (i < n && line[i] != ' ' && line[i] != '\t') i++
            val v = line.substring(start, i).toFloatOrNull() ?: 0f
            sink.add(v); count++
        }
        // 不足 3 的补 0
        while (count < 3) {
            sink.add(0f); count++
        }
    }

    private fun parseVec2Into(line: String, offset: Int, sink: ArrayList<Float>) {
        var i = offset
        val n = line.length
        var count = 0
        while (i < n && count < 2) {
            while (i < n && (line[i] == ' ' || line[i] == '\t')) i++
            if (i >= n) break
            val start = i
            while (i < n && line[i] != ' ' && line[i] != '\t') i++
            val v = line.substring(start, i).toFloatOrNull() ?: 0f
            sink.add(v); count++
        }
        while (count < 2) {
            sink.add(0f); count++
        }
    }

    /** "f 1/2/3 4/5/6 7/8/9 ..." 扇形三角化 */
    private fun parseFace(line: String) {
        val group = materialGroups.getOrPut(currentMaterial) { FaceGroup() }

        // 一次性收集本面的所有顶点
        val pIdxs = IntArray(16);
        val tIdxs = IntArray(16);
        val nIdxs = IntArray(16)
        var vCount = 0

        var i = 2
        val n = line.length
        while (i < n) {
            while (i < n && (line[i] == ' ' || line[i] == '\t')) i++
            if (i >= n) break
            val start = i
            while (i < n && line[i] != ' ' && line[i] != '\t') i++
            val tok = line.substring(start, i)
            val (pi, ti, ni) = parseFaceToken(tok)
            if (vCount >= pIdxs.size) return  // 异常面，超过 16 顶点，直接放弃
            pIdxs[vCount] = pi; tIdxs[vCount] = ti; nIdxs[vCount] = ni
            vCount++
        }

        if (vCount < 3) return

        // 扇形三角化
        for (k in 1 until vCount - 1) {
            group.posIdx.add(pIdxs[0]); group.texIdx.add(tIdxs[0]); group.normIdx.add(nIdxs[0])
            group.posIdx.add(pIdxs[k]); group.texIdx.add(tIdxs[k]); group.normIdx.add(nIdxs[k])
            group.posIdx.add(pIdxs[k + 1]); group.texIdx.add(tIdxs[k + 1]); group.normIdx.add(nIdxs[k + 1])
        }
    }

    private fun parseFaceToken(tok: String): Triple<Int, Int, Int> {
        val s1 = tok.indexOf('/')
        if (s1 < 0) return Triple(resolvePos(tok.toInt()), -1, -1)

        val s2 = tok.indexOf('/', s1 + 1)
        val pi = resolvePos(tok.substring(0, s1).toInt())
        if (s2 < 0) {
            val t = tok.substring(s1 + 1)
            val ti = if (t.isEmpty()) -1 else resolveTex(t.toInt())
            return Triple(pi, ti, -1)
        }
        val tPart = tok.substring(s1 + 1, s2)
        val nPart = tok.substring(s2 + 1)
        val ti = if (tPart.isEmpty()) -1 else resolveTex(tPart.toInt())
        val ni = if (nPart.isEmpty()) -1 else resolveNorm(nPart.toInt())
        return Triple(pi, ti, ni)
    }

    private fun resolvePos(idx: Int): Int =
        if (idx > 0) idx - 1 else positions.size / 3 + idx

    private fun resolveTex(idx: Int): Int =
        if (idx > 0) idx - 1 else texCoords.size / 2 + idx

    private fun resolveNorm(idx: Int): Int =
        if (idx > 0) idx - 1 else normals.size / 3 + idx

    private fun ensureGroupExists(name: String) {
        materialGroups.getOrPut(name) { FaceGroup() }
    }

    /**
     * 用给定材质列表组装 Mesh。
     * 每个 materialGroups 项 → 一个 Mesh，去重共享顶点。
     */
    fun assemble(materials: List<Material>): List<Mesh> {
        val matNameToIndex = materials.withIndex().associate { it.value.name to it.index }
        val result = mutableListOf<Mesh>()

        for ((matName, group) in materialGroups) {
            if (group.posIdx.isEmpty()) continue
            val materialIndex = matNameToIndex[matName] ?: 0

            // 用 Long 编码的 (pos, tex, norm) 三元组去重
            // 22 位每段 → 4,194,304 上限，对 OBJ 已足够
            val keyToVertexIndex = HashMap<Long, Int>(group.posIdx.size / 2 + 1)
            val outVerts = ArrayList<Vertex>(group.posIdx.size / 2)
            val outIdx = ArrayList<Int>(group.posIdx.size)

            for (i in group.posIdx.indices) {
                val pi = group.posIdx[i]
                val ti = group.texIdx[i]
                val ni = group.normIdx[i]
                val key = encodeKey(pi, ti, ni)
                val existing = keyToVertexIndex[key]
                if (existing != null) {
                    outIdx.add(existing)
                } else {
                    val newIndex = outVerts.size
                    outVerts.add(makeVertex(pi, ti, ni))
                    keyToVertexIndex[key] = newIndex
                    outIdx.add(newIndex)
                }
            }

            result.add(Mesh(vertices = outVerts, indices = outIdx, materialIndex = materialIndex))
        }
        return result
    }

    private fun encodeKey(pi: Int, ti: Int, ni: Int): Long {
        // 用 22 位段（0..4194303 上限，含 -1 表示偏移 +1）
        val p = (pi + 1).toLong() and 0x3FFFFF
        val t = (ti + 1).toLong() and 0x3FFFFF
        val nm = (ni + 1).toLong() and 0x3FFFFF
        return (p shl 44) or (t shl 22) or nm
    }

    private fun makeVertex(pi: Int, ti: Int, ni: Int): Vertex {
        val pos = if (pi in 0 until positions.size / 3) {
            Vector3f(positions[pi * 3], positions[pi * 3 + 1], positions[pi * 3 + 2])
        } else Vector3f()
        val norm = if (ni >= 0 && ni < normals.size / 3) {
            Vector3f(normals[ni * 3], normals[ni * 3 + 1], normals[ni * 3 + 2])
        } else Vector3f(0f, 1f, 0f)
        val uv = if (ti >= 0 && ti < texCoords.size / 2) {
            floatArrayOf(texCoords[ti * 2], texCoords[ti * 2 + 1])
        } else floatArrayOf(0f, 0f)
        return Vertex(position = pos, normal = norm, texCoords = uv)
    }
}
