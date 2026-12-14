package com.atmos.engine.renderer

import android.content.res.AssetManager
import android.opengl.GLES30.*

internal class GlProgram(assets: AssetManager, vertex: String, fragment: String) {
    private val locations = HashMap<String, Int>()
    val id: Int

    init {
        val vs = shader(assets, vertex, GL_VERTEX_SHADER)
        val fs = try { shader(assets, fragment, GL_FRAGMENT_SHADER) } catch (error: Throwable) {
            glDeleteShader(vs)
            throw error
        }
        id = glCreateProgram()
        glAttachShader(id, vs)
        glAttachShader(id, fs)
        glLinkProgram(id)
        glDeleteShader(vs)
        glDeleteShader(fs)
        val status = IntArray(1)
        glGetProgramiv(id, GL_LINK_STATUS, status, 0)
        if (status[0] != GL_TRUE) {
            val log = glGetProgramInfoLog(id)
            glDeleteProgram(id)
            error("GL link ($vertex, $fragment): $log")
        }
    }

    private fun shader(assets: AssetManager, file: String, type: Int): Int {
        val result = glCreateShader(type)
        glShaderSource(result, assets.open("gl/$file").bufferedReader().use { it.readText() })
        glCompileShader(result)
        val status = IntArray(1)
        glGetShaderiv(result, GL_COMPILE_STATUS, status, 0)
        if (status[0] != GL_TRUE) {
            val log = glGetShaderInfoLog(result)
            glDeleteShader(result)
            error("GL compile ($file): $log")
        }
        return result
    }

    private fun loc(name: String) = locations.getOrPut(name) { glGetUniformLocation(id, name) }
    fun use() = glUseProgram(id)
    fun int(name: String, value: Int) = glUniform1i(loc(name), value)
    fun float(name: String, value: Float) = glUniform1f(loc(name), value)
    fun v2(name: String, x: Float, y: Float) = glUniform2f(loc(name), x, y)
    fun v3(name: String, x: Float, y: Float, z: Float) = glUniform3f(loc(name), x, y, z)
    fun v4(name: String, x: Float, y: Float, z: Float, w: Float) = glUniform4f(loc(name), x, y, z, w)
    fun floats(name: String, values: FloatArray) = glUniform1fv(loc(name), values.size, values, 0)
    fun delete() = glDeleteProgram(id)
}
