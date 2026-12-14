package com.atmos.engine.physics

import kotlin.math.floor

/** Smooth, spatially coherent airflow. Each axis samples a different part of the field. */
object Wind {
    fun sample(x: Float, y: Float, z: Float): Float {
        val ix = floor(x).toInt()
        val iy = floor(y).toInt()
        val iz = floor(z).toInt()
        val a = smooth(x - ix)
        val b = smooth(y - iy)
        val c = smooth(z - iz)
        val front = mix(mix(hash(ix, iy, iz), hash(ix + 1, iy, iz), a),
            mix(hash(ix, iy + 1, iz), hash(ix + 1, iy + 1, iz), a), b)
        val back = mix(mix(hash(ix, iy, iz + 1), hash(ix + 1, iy, iz + 1), a),
            mix(hash(ix, iy + 1, iz + 1), hash(ix + 1, iy + 1, iz + 1), a), b)
        return mix(front, back, c)
    }

    private fun hash(x: Int, y: Int, z: Int): Float {
        var n = x * 374761393 + y * 668265263 + z * 1442695041
        n = (n xor (n ushr 13)) * 1274126177
        return ((n xor (n ushr 16)) and 65535) / 32767.5f - 1f
    }

    private fun smooth(a: Float) = a * a * (3f - 2f * a)
    private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
}
