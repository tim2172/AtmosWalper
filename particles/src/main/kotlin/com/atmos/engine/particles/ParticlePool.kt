package com.atmos.engine.particles

import com.atmos.engine.core.Layer
import com.atmos.engine.physics.Wind
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

const val INSTANCE_FLOATS = 12
const val MAX_PARTICLES = 3000
const val SNOW_BINS = 32

data class Motion(val gravity: Float, val drag: Float, val airflow: Float, val turn: Float)

class ParticlePool(private val motion: Motion, seed: Int) {
    private val random = Random(seed)
    private val x = FloatArray(MAX_PARTICLES)
    private val y = FloatArray(MAX_PARTICLES)
    private val z = FloatArray(MAX_PARTICLES)
    private val vx = FloatArray(MAX_PARTICLES)
    private val vy = FloatArray(MAX_PARTICLES)
    private val vz = FloatArray(MAX_PARTICLES)
    private val rx = FloatArray(MAX_PARTICLES)
    private val ry = FloatArray(MAX_PARTICLES)
    private val rz = FloatArray(MAX_PARTICLES)
    private val size = FloatArray(MAX_PARTICLES)
    private val type = FloatArray(MAX_PARTICLES)
    private val next = IntArray(MAX_PARTICLES)
    private val bands = IntArray(12)
    private var initialized = 0
    val snow = FloatArray(SNOW_BINS)
    var snowPeak = 0f
        private set
    val instances = ByteBuffer.allocateDirect(MAX_PARTICLES * INSTANCE_FLOATS * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()

    fun resetSnow() { snow.fill(0f); snowPeak = 0f }

    fun prepare(count: Int, aspect: Float, depth: Float) {
        while (initialized < count) {
            spawn(initialized, aspect, depth, true)
            initialized++
        }
    }

    fun update(layer: Layer, count: Int, aspect: Float, dt: Float, time: Float,
               tiltX: Float, tiltY: Float, touchX: Float, touchY: Float, impulse: Float) {
        val gust = 1f + Wind.sample(time * (.08f + layer.gustFrequency * .88f), .41f, 2.8f) * layer.gusts * 1.9f
        val windX = cos(layer.direction) * layer.wind * gust
        val windZ = sin(layer.direction) * layer.wind * gust
        val drag = motion.drag
        val flow = layer.turbulence * motion.airflow
        val spin = layer.spin * motion.turn * dt
        for (i in 0 until count) {
            val halfH = .62f * z[i] + .3f
            val halfW = halfH * aspect + .4f
            val t = time * .37f
            val mass = .55f + size[i] * .85f
            val noiseX = Wind.sample(x[i] * .55f + t, y[i] * .58f, z[i] * .48f)
            val noiseY = Wind.sample(x[i] * .44f, y[i] * .56f + t, z[i] * .52f + 11f)
            val noiseZ = Wind.sample(x[i] * .42f, y[i] * .56f + 9f, z[i] * .48f + t)
            val touchDx = x[i] - touchX * z[i] * aspect * .55f
            val touchDy = y[i] - touchY * z[i] * .55f
            val push = impulse / (1f + (touchDx * touchDx + touchDy * touchDy) * 3f)
            vx[i] += (windX + noiseX * flow + tiltX + touchDx * push - vx[i] * drag) * dt / mass
            vy[i] += (motion.gravity * layer.speed * mass + noiseY * flow * .48f + tiltY * .4f + touchDy * push - vy[i] * drag) * dt
            vz[i] += (windZ * .45f + noiseZ * flow - vz[i] * drag - push * .25f) * dt
            x[i] += vx[i] * dt
            y[i] += vy[i] * dt
            z[i] += vz[i] * dt
            rx[i] += (.42f + size[i] + noiseY * .66f) * spin
            ry[i] += (.61f + type[i] * .10f + noiseX) * spin
            rz[i] += (.41f + noiseZ - size[i] * .76f) * spin
            val projectedX = .5f + x[i] * .915f / (z[i] * aspect)
            val catchSnow = layer.accumulate && projectedX in 0f..1f && y[i] < -z[i] * .545f
            if (catchSnow || y[i] < -halfH) {
                if (catchSnow) deposit(projectedX, size[i])
                spawn(i, aspect, layer.depth, false)
            } else if (y[i] > halfH || z[i] < .68f || z[i] > 2f + layer.depth * 9f) {
                spawn(i, aspect, layer.depth, false)
            } else if (abs(x[i]) > halfW * 1.17f) {
                x[i] = if (x[i] < 0f) halfW * 1.12f else -halfW * 1.12f
            }
        }
    }

    private fun deposit(x: Float, mass: Float) {
        val bin = (x * SNOW_BINS).toInt().coerceIn(0, SNOW_BINS - 1)
        val amount = .007f + mass * .012f
        for (j in (bin - 2).coerceAtLeast(0)..(bin + 2).coerceAtMost(SNOW_BINS - 1)) {
            val height = (snow[j] + amount / (1f + abs(j - bin))).coerceAtMost(1f)
            snow[j] = height
            if (height > snowPeak) snowPeak = height
        }
    }

    fun pack(layer: Layer, count: Int, interpolation: Float) {
        instances.clear()
        // Depth bands draw back to front, keeping transparent crystals in one instanced batch.
        val scale = 12f / (2f + layer.depth * 9f - .68f)
        bands.fill(-1)
        for (i in count - 1 downTo 0) {
            val band = ((z[i] - .68f) * scale).toInt().coerceIn(0, 11)
            next[i] = bands[band]
            bands[band] = i
        }
        for (band in 11 downTo 0) {
            var i = bands[band]
            while (i >= 0) {
                val radius = layer.minSize + (layer.maxSize - layer.minSize) * size[i] * size[i]
                val form = if (layer.variant == 0) type[i] else (layer.variant - 1).toFloat()
                instances.put(x[i] + vx[i] * interpolation).put(y[i] + vy[i] * interpolation)
                    .put(z[i] + vz[i] * interpolation).put(radius)
                instances.put(rx[i]).put(ry[i]).put(rz[i]).put(form)
                instances.put(vx[i]).put(vy[i]).put(vz[i]).put(size[i])
                i = next[i]
            }
        }
        instances.flip()
    }

    private fun spawn(i: Int, aspect: Float, depth: Float, initial: Boolean) {
        z[i] = .8f + random.nextFloat() * (1.1f + depth * 8.7f)
        val halfHeight = .62f * z[i] + .3f
        x[i] = (random.nextFloat() * 2f - 1f) * (halfHeight * aspect + .3f)
        y[i] = if (initial || abs(motion.gravity) < .12f) (random.nextFloat() * 2f - 1f) * halfHeight
            else if (motion.gravity > 0f) -halfHeight * .99f else halfHeight * .99f
        size[i] = random.nextFloat()
        type[i] = random.nextInt(8).toFloat()
        vx[i] = 0f
        vy[i] = motion.gravity * (.35f + size[i] * .35f) / motion.drag
        vz[i] = 0f
        rx[i] = random.nextFloat() * 6.28f
        ry[i] = random.nextFloat() * 6.28f
        rz[i] = random.nextFloat() * 6.28f
    }
}
