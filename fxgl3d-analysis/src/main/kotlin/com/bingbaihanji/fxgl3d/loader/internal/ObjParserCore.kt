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

    // 顶点数据（免装箱存储，大模型下比 ArrayList<Float> 省 4 倍以上内存）
    private val positions = FloatList(4096 * 3)
    private val normals = FloatList(4096 * 3)
    private val texCoords = FloatList(4096 * 2)

    // 部件 -> 材质 -> 面顶点引用（均按出现顺序）
    private val partGroups = linkedMapOf<String, PartGroup>()
    private var currentPartName = ""
    private var currentMaterial = "default"

    private class PartGroup {
        val materialFaces = linkedMapOf<String, FaceGroup>()
    }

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
        ensurePartExists(currentPartName)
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
                ensurePartExists(currentPartName)
            }

            line.length >= 7 && line.regionMatches(0, "mtllib ", 0, 7, true) -> {
                line.substring(7).trim().split(' ', '\t').forEach {
                    if (it.isNotBlank()) _mtllibFiles.add(it)
                }
            }

            line.startsWith("o ") || line.startsWith("g ") -> {
                val name = line.substring(2).trim()
                if (name.isNotEmpty()) currentPartName = name
                ensurePartExists(currentPartName)
            }
            // s 平滑组、l 线、p 点 等暂不处理
        }
    }

    private fun parseVec3Into(line: String, offset: Int, sink: FloatList) {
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

    private fun parseVec2Into(line: String, offset: Int, sink: FloatList) {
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
        val group = currentFaceGroup()

        // 一次性收集本面的所有顶点（数组按需倍增，支持任意边数的多边形）
        var pIdxs = IntArray(32)
        var tIdxs = IntArray(32)
        var nIdxs = IntArray(32)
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
            if (vCount >= pIdxs.size) {
                pIdxs = pIdxs.copyOf(pIdxs.size * 2)
                tIdxs = tIdxs.copyOf(tIdxs.size * 2)
                nIdxs = nIdxs.copyOf(nIdxs.size * 2)
            }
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

    private fun currentFaceGroup(): FaceGroup {
        val part = partGroups.getOrPut(currentPartName) { PartGroup() }
        return part.materialFaces.getOrPut(currentMaterial) { FaceGroup() }
    }

    private fun ensurePartExists(name: String) {
        partGroups.getOrPut(name) { PartGroup() }
    }

    /**
     * 用给定材质列表组装 Mesh。
     * 每个 (部件, 材质) 项 → 一个 Mesh，去重共享顶点。
     */
    fun assemble(materials: List<Material>): List<Mesh> {
        val matNameToIndex = materials.withIndex().associate { it.value.name to it.index }
        val result = mutableListOf<Mesh>()

        for ((partName, part) in partGroups) {
            for ((matName, group) in part.materialFaces) {
                if (group.posIdx.isEmpty()) continue
                val materialIndex = matNameToIndex[matName] ?: 0

                // 用 (pos, tex, norm) 三元组去重（data class 做 key，无位数上限与碰撞问题）
                val keyToVertexIndex = HashMap<VKey, Int>(group.posIdx.size / 2 + 1)
                val outVerts = ArrayList<Vertex>(group.posIdx.size / 2)
                val outIdx = ArrayList<Int>(group.posIdx.size)

                for (i in group.posIdx.indices) {
                    val pi = group.posIdx[i]
                    val ti = group.texIdx[i]
                    val ni = group.normIdx[i]
                    val key = VKey(pi, ti, ni)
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

                result.add(
                    Mesh(
                        vertices = outVerts,
                        indices = outIdx,
                        materialIndex = materialIndex,
                        partName = partName,
                    )
                )
            }
        }
        return result
    }

    /** 面顶点去重 key：位置/UV/法线索引三元组（-1 表示缺失） */
    private data class VKey(val p: Int, val t: Int, val n: Int)

    /** 免装箱的可扩容 Float 列表（大模型下显著降低堆占用） */
    private class FloatList(initialCapacity: Int) {
        private var data = FloatArray(initialCapacity)
        var size = 0
            private set

        fun add(v: Float) {
            if (size == data.size) data = data.copyOf(data.size * 2)
            data[size++] = v
        }

        operator fun get(i: Int): Float = data[i]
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
