package com.bingbaihanji.fxgl3d.method.geometry

/** 网格连通分量分析。 */
object ConnectedComponents {

    /** 按连通分量拆分网格。 */
    fun splitByComponents(vertices: FloatArray, indices: IntArray): List<Pair<FloatArray, IntArray>> {
        val triCount = indices.size / 3
        if (triCount == 0) return emptyList()

        val edgeToFaces = HashMap<Long, MutableList<Int>>()
        for (fi in 0 until triCount) {
            val a = indices[fi * 3];
            val b = indices[fi * 3 + 1];
            val c = indices[fi * 3 + 2]
            edgeToFaces.getOrPut(edgeKey(a, b)) { ArrayList(2) }.add(fi)
            edgeToFaces.getOrPut(edgeKey(b, c)) { ArrayList(2) }.add(fi)
            edgeToFaces.getOrPut(edgeKey(c, a)) { ArrayList(2) }.add(fi)
        }

        val visited = BooleanArray(triCount)
        val components = ArrayList<Pair<FloatArray, IntArray>>()

        for (seed in 0 until triCount) {
            if (visited[seed]) continue
            val compTriangles = ArrayList<Int>()
            val queue = ArrayDeque<Int>()
            queue.add(seed); visited[seed] = true

            while (queue.isNotEmpty()) {
                val fi = queue.removeFirst()
                compTriangles.add(fi)
                val a = indices[fi * 3];
                val b = indices[fi * 3 + 1];
                val c = indices[fi * 3 + 2]
                for (key in arrayOf(edgeKey(a, b), edgeKey(b, c), edgeKey(c, a))) {
                    for (nbr in edgeToFaces[key] ?: continue) {
                        if (!visited[nbr]) {
                            visited[nbr] = true; queue.add(nbr)
                        }
                    }
                }
            }

            val oldToNew = HashMap<Int, Int>()
            val newVerts = ArrayList<Float>();
            val newIdx = ArrayList<Int>()
            for (fi in compTriangles) {
                for (k in 0..2) {
                    val oldIdx = indices[fi * 3 + k]
                    val newIdxVal = oldToNew.getOrPut(oldIdx) {
                        newVerts.add(vertices[oldIdx * 3])
                        newVerts.add(vertices[oldIdx * 3 + 1])
                        newVerts.add(vertices[oldIdx * 3 + 2])
                        newVerts.size / 3 - 1
                    }
                    newIdx.add(newIdxVal)
                }
            }
            components.add(newVerts.toFloatArray() to newIdx.toIntArray())
        }
        return components
    }

    private fun edgeKey(v0: Int, v1: Int): Long =
        if (v0 < v1) (v0.toLong() shl 32) or v1.toLong() else (v1.toLong() shl 32) or v0.toLong()
}
