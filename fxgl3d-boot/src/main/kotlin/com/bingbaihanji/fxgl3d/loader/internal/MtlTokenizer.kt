package com.bingbaihanji.fxgl3d.loader.internal

object MtlTokenizer {
    /**
     * 把一行 MTL 切分为 token 列表，已去掉空白。
     * 不处理引号转义，与官方 MTL 规范保持一致。
     */
    fun split(line: String): List<String> {
        val out = ArrayList<String>(8)
        var i = 0
        val n = line.length
        while (i < n) {
            while (i < n && (line[i] == ' ' || line[i] == '\t')) i++
            if (i >= n) break
            val start = i
            while (i < n && line[i] != ' ' && line[i] != '\t') i++
            out.add(line.substring(start, i))
        }
        return out
    }

    /**
     * 从 map_* 行的 token 列表中提取文件路径。
     * 跳过 MTL 选项参数（以 '-' 开头的标志及其值）。
     *
     * 已知 MTL 选项及参数数量：
     *  -blendu on|off     (1 参)
     *  -blendv on|off     (1 参)
     *  -boost x           (1 参)
     *  -mm base gain      (2 参)
     *  -o u v w           (3 参，w 可选)
     *  -s u v w           (3 参，w 可选)
     *  -t u v w           (3 参，w 可选)
     *  -texres x          (1 参)
     *  -clamp on|off      (1 参)
     *  -bm x              (1 参)  -- 凹凸/法线缩放
     *  -imfchan r|g|b|m|l|z (1 参) -- 通道选择
     *  -type cube_top|...  (1 参) -- 反射贴图类型
     *
     * 文件名是最后一个不被吸入选项参数的非空 token。
     * 关键字本身（map_Kd 等）已在调用方剥离，传入的 tokens 不含关键字。
     */
    fun extractTexturePath(tokens: List<String>): String? {
        if (tokens.isEmpty()) return null
        var i = 0
        var lastPath: String? = null
        while (i < tokens.size) {
            val tok = tokens[i]
            if (tok.startsWith("-")) {
                val argc = when (tok.lowercase()) {
                    "-blendu", "-blendv", "-boost", "-texres", "-clamp",
                    "-bm", "-imfchan", "-type" -> 1

                    "-mm" -> 2
                    "-o", "-s", "-t" -> 3
                    else -> 1
                }
                i += 1 + argc
            } else {
                lastPath = tok
                i++
            }
        }
        return lastPath?.replace('\\', '/')
    }

    /** 解析 "-bm 0.8 path.png" 这类，返回 bumpMultiplier；若无返回 1.0f */
    fun extractBumpMultiplier(tokens: List<String>): Float {
        var i = 0
        while (i < tokens.size - 1) {
            if (tokens[i].equals("-bm", ignoreCase = true)) {
                return tokens[i + 1].toFloatOrNull() ?: 1.0f
            }
            i++
        }
        return 1.0f
    }
}
