package com.bingbaihanji.fxgl3d.view.renderer

import com.bingbaihanji.fxgl3d.util.Disposable
import org.lwjgl.opengl.GL30.*
import org.lwjgl.opengl.GL32
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

/** 着色器编译异常，包含编译阶段与日志信息。 */
class ShaderCompileException(stage: String, log: String) :
    RuntimeException("Shader compile error ($stage): $log")

/** 封装的 OpenGL 着色器程序，提供 uniform 设置快捷方法。 */
class ShaderProgram private constructor(val id: Int) : Disposable {
    companion object {
        /** 通过 program ID 创建 ShaderProgram 实例的工厂方法。 */
        fun create(id: Int): ShaderProgram = ShaderProgram(id)
    }

    private val uniformCache = ConcurrentHashMap<String, Int>()

    /** 绑定此着色器程序为当前使用。 */
    fun use() = glUseProgram(id)

    /** 获取 uniform 位置（使用缓存避免重复查询）。 */
    fun getUniform(name: String): Int =
        uniformCache.getOrPut(name) { glGetUniformLocation(id, name) }

    /** 设置 int 类型 uniform。 */
    fun setInt(name: String, value: Int) {
        glUniform1i(getUniform(name), value)
    }

    /** 设置 float 类型 uniform。 */
    fun setFloat(name: String, value: Float) {
        glUniform1f(getUniform(name), value)
    }

    /** 设置 vec3 类型 uniform。 */
    fun setVec3(name: String, x: Float, y: Float, z: Float) {
        glUniform3f(getUniform(name), x, y, z)
    }

    /** 设置 vec4 类型 uniform。 */
    fun setVec4(name: String, x: Float, y: Float, z: Float, w: Float) {
        glUniform4f(getUniform(name), x, y, z, w)
    }

    /** 设置 mat4 类型 uniform。 */
    fun setMat4(name: String, value: FloatArray) {
        glUniformMatrix4fv(getUniform(name), false, value)
    }

    /** 设置 vec4 数组类型 uniform（索引风格命名），复用 base location 避免逐元素字符串拼接 */
    fun setVec4Array(name: String, values: FloatArray) {
        val count = values.size / 4
        if (count == 0) return
        val baseLoc = getUniform("$name[0]")
        for (i in 0 until count) {
            val off = i * 4
            glUniform4f(baseLoc + i, values[off], values[off + 1], values[off + 2], values[off + 3])
        }
    }

    /** 删除着色器程序释放 GPU 资源。 */
    override fun dispose() {
        glDeleteProgram(id)
    }
}

/** 着色器管理器，负责加载、缓存与重载着色器程序。 */
object ShaderManager {
    private val cache = ConcurrentHashMap<String, ShaderProgram>()

    /** 获取（或加载并缓存）指定名称的着色器程序。 */
    fun get(name: String): ShaderProgram = cache.getOrPut(name) { load(name) }

    /** 重新加载指定名称的着色器程序（销毁旧缓存并重新编译）。 */
    fun reload(name: String): ShaderProgram {
        cache[name]?.dispose()
        cache.remove(name)
        return load(name)
    }

    /** 热重载所有已缓存的着色器程序（按 F5 触发的运行时重载入口）。 */
    fun reloadAll() {
        cache.values.forEach { it.dispose() }
        cache.clear()
    }

    private fun load(name: String): ShaderProgram {
        val vertSrc = readResource("/shaders/$name.vert")
        val fragSrc = readResource("/shaders/$name.frag")
        val geomSrc = try {
            readResource("/shaders/$name.geom")
        } catch (_: Exception) {
            null
        }
        return compileProgram(vertSrc, fragSrc, geomSrc)
    }

    private fun readResource(path: String): String {
        val stream: InputStream = javaClass.getResourceAsStream(path)
            ?: throw IllegalArgumentException("Shader not found: $path")
        return stream.bufferedReader().use { it.readText() }
    }

    private fun compileProgram(vertSrc: String, fragSrc: String, geomSrc: String?): ShaderProgram {
        val vertShader = compileShader(GL_VERTEX_SHADER, vertSrc)
        val fragShader = compileShader(GL_FRAGMENT_SHADER, fragSrc)
        val geomShader = geomSrc?.let { compileShader(GL32.GL_GEOMETRY_SHADER, it) }

        val program = glCreateProgram()
        glAttachShader(program, vertShader)
        glAttachShader(program, fragShader)
        geomShader?.let { glAttachShader(program, it) }
        glLinkProgram(program)

        checkLinkError(program)
        glDeleteShader(vertShader)
        glDeleteShader(fragShader)
        geomShader?.let { glDeleteShader(it) }

        return ShaderProgram.create(program)
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = glCreateShader(type)
        glShaderSource(shader, source)
        glCompileShader(shader)
        if (glGetShaderi(shader, GL_COMPILE_STATUS) == GL_FALSE) {
            val log = glGetShaderInfoLog(shader)
            glDeleteShader(shader)
            val stage = when (type) {
                GL_VERTEX_SHADER -> "VERTEX"
                GL_FRAGMENT_SHADER -> "FRAGMENT"
                GL32.GL_GEOMETRY_SHADER -> "GEOMETRY"
                else -> "UNKNOWN"
            }
            throw ShaderCompileException(stage, log)
        }
        return shader
    }

    private fun checkLinkError(program: Int) {
        if (glGetProgrami(program, GL_LINK_STATUS) == GL_FALSE) {
            val log = glGetProgramInfoLog(program)
            glDeleteProgram(program)
            throw RuntimeException("Shader link error: $log")
        }
    }

    /** 释放所有缓存的着色器程序并清空缓存。 */
    fun dispose() {
        cache.values.forEach { it.dispose() }
        cache.clear()
    }
}
