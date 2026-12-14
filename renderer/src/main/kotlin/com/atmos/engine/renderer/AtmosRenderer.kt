package com.atmos.engine.renderer

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.opengl.GLES30.*
import android.opengl.GLUtils
import com.atmos.engine.core.Backdrop
import com.atmos.engine.core.Scene
import com.atmos.engine.core.Quality
import com.atmos.engine.effects.atmosphericEffects
import com.atmos.engine.particles.INSTANCE_FLOATS
import com.atmos.engine.particles.MAX_PARTICLES
import com.atmos.engine.particles.ParticlePool
import com.atmos.engine.settings.RenderProfile
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

data class RenderStats(val fps: Float, val frameMs: Float, val particles: Int, val calls: Int,
                       val bytes: Long, val profile: String, val thermal: Int)

class AtmosRenderer(assets: AssetManager) {
    private val background = GlProgram(assets, "screen.vert", "background.frag")
    private val particle = GlProgram(assets, "particle.vert", "particle.frag")
    private val atmosphere = GlProgram(assets, "screen.vert", "atmosphere.frag")
    private val cached = GlProgram(assets, "screen.vert", "cached.frag")
    private val buffers = IntArray(1)
    private val vaos = IntArray(1)
    private val textures = IntArray(3)
    private val cachedBackground = IntArray(1)
    private val pools = arrayOfNulls<ParticlePool>(atmosphericEffects.size)
    private var photoWidth = 0
    private var photoHeight = 0
    private var ambient = 0xd4e5ff
    private var cacheWidth = 0
    private var cacheHeight = 0
    private var lastBackground: Backdrop? = null
    private var lastCacheAspect = 0f
    private var lastX = Float.MAX_VALUE
    private var lastY = Float.MAX_VALUE
    private var time = 0f
    private var physicsTime = 0f
    private var tickDebt = 0f
    private var push = 0f
    private var lastTouch = 0L
    var particles = 0
        private set
    var calls = 0
        private set
    val bytes get() = 512L * 256 * 4 * 4 / 3 + photoWidth.toLong() * photoHeight * 4 +
        cacheWidth.toLong() * cacheHeight * 4 + MAX_PARTICLES.toLong() * 4 *
        (INSTANCE_FLOATS + (INSTANCE_FLOATS + 11) * pools.count { it != null })

    init {
        glGenVertexArrays(1, vaos, 0)
        glBindVertexArray(vaos[0])
        glGenBuffers(1, buffers, 0)
        glBindBuffer(GL_ARRAY_BUFFER, buffers[0])
        glBufferData(GL_ARRAY_BUFFER, MAX_PARTICLES * INSTANCE_FLOATS * 4, null, GL_STREAM_DRAW)
        for (attribute in 0..2) {
            glEnableVertexAttribArray(attribute)
            glVertexAttribPointer(attribute, 4, GL_FLOAT, false, INSTANCE_FLOATS * 4, attribute * 16)
            glVertexAttribDivisor(attribute, 1)
        }
        glGenTextures(textures.size, textures, 0)
        glGenFramebuffers(1, cachedBackground, 0)
        val atlas = crystalAtlas()
        try { upload(textures[0], atlas, true) } finally { atlas.recycle() }
        glDisable(GL_DEPTH_TEST)
        glDisable(GL_CULL_FACE)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
    }

    fun photo(bitmap: Bitmap?, color: Int) {
        ambient = color
        photoWidth = bitmap?.width ?: 0
        photoHeight = bitmap?.height ?: 0
        if (bitmap != null) upload(textures[1], bitmap, false)
        else {
            glDeleteTextures(1, textures, 1)
            glGenTextures(1, textures, 1)
        }
    }

    private fun upload(id: Int, image: Bitmap, mip: Boolean) {
        glBindTexture(GL_TEXTURE_2D, id)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, if (mip) GL_LINEAR_MIPMAP_LINEAR else GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GL_TEXTURE_2D, 0, image, 0)
        if (mip) glGenerateMipmap(GL_TEXTURE_2D)
    }

    fun clearSnow() { pools[0]?.resetSnow() }

    fun draw(scene: Scene, profile: RenderProfile, width: Int, height: Int, dt: Float,
             tiltX: Float, tiltY: Float, touchX: Float, touchY: Float, touchId: Long) {
        time += dt
        tickDebt += dt
        val step = 1f / 60f
        val ticks = (tickDebt / step).toInt().coerceAtMost(4)
        tickDebt -= ticks * step
        if (touchId != lastTouch) { lastTouch = touchId; push = 9f * scene.touch }
        push *= exp(-dt * 5.4f)
        val aspect = width.toFloat() / height
        val x = tiltX * scene.particleTilt
        val y = tiltY * scene.particleTilt
        glViewport(0, 0, width, height)
        glBindVertexArray(vaos[0])
        glDisable(GL_BLEND)
        calls = 1
        if (photoHeight == 0) drawLandscape(scene, width, height, aspect, tiltX, tiltY, profile.quality)
        else drawBackground(scene, aspect, tiltX, tiltY, profile.quality)
        glEnable(GL_BLEND)
        particles = 0
        var remaining = (5800 * profile.particles).roundToInt()
        for (layer in scene.layers) {
            if (!layer.enabled || layer.intensity <= 0f) continue
            val effect = atmosphericEffects.getValue(layer.kind)
            val motion = effect.motion
            if (motion != null) {
                val count = min(remaining, (layer.count * layer.intensity * profile.particles).roundToInt().coerceAtMost(MAX_PARTICLES))
                if (count > 0) {
                    val pool = pools[layer.kind.ordinal] ?: ParticlePool(motion, 13219 + layer.kind.ordinal)
                        .also { pools[layer.kind.ordinal] = it }
                    pool.prepare(count, aspect, layer.depth)
                    for (i in 1..ticks) pool.update(layer, count, aspect, step, physicsTime + i * step, x, y, touchX, touchY, push)
                    pool.pack(layer, count, tickDebt)
                    glBufferSubData(GL_ARRAY_BUFFER, 0, count * INSTANCE_FLOATS * 4, pool.instances)
                    particle.use()
                    glBindTexture(GL_TEXTURE_2D, textures[0])
                    particle.int("atlas", 0)
                    particle.int("kind", effect.pass)
                    particle.v4("view", aspect, x, y, 0f)
                    particle.v4("optics", layer.focus, layer.nearBlur * profile.optics, scene.motionBlur * profile.optics, 0f)
                    particle.tint(layer.color, layer.opacity)
                    particle.v4("light", layer.brightness, layer.sparkle * (.46f + profile.optics * .54f), scene.temperature, profile.optics)
                    particle.v3("ambient", .78f + channel(ambient, 16) * .22f, .78f + channel(ambient, 8) * .22f,
                        .78f + channel(ambient, 0) * .22f)
                    particle.float("time", time)
                    glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, count)
                    remaining -= count
                    particles += count
                    calls++
                }
            }
            val mode = if (motion == null) effect.pass else effect.overlay
            val pool = pools[layer.kind.ordinal]
            val deposits = pool?.snowPeak ?: 0f
            if (mode == 0 || mode == 9 && (!layer.accumulate || deposits <= 0f)) continue
            atmosphere.use()
            atmosphere.int("mode", mode)
            atmosphere.tint(layer.color, layer.opacity * layer.intensity)
            atmosphere.v4("settings", layer.secondary, layer.speed, if (mode == 2) min(1f, layer.brightness) else layer.brightness, profile.optics)
            atmosphere.v4("world", time, aspect, x, y)
            if (mode == 9 && pool != null) atmosphere.floats("snowbank[0]", pool.snow)
            glDrawArrays(GL_TRIANGLES, 0, 3)
            calls++
        }
        physicsTime += ticks * step
    }

    private fun drawLandscape(scene: Scene, width: Int, height: Int, aspect: Float, x: Float, y: Float, quality: Quality) {
        val longerEdge = if (quality == Quality.ECO) 480 else 720
        val scale = min(1f, longerEdge.toFloat() / max(width, height))
        val w = (width * scale).roundToInt().coerceAtLeast(1)
        val h = (height * scale).roundToInt().coerceAtLeast(1)
        glBindFramebuffer(GL_FRAMEBUFFER, cachedBackground[0])
        if (w != cacheWidth || h != cacheHeight) {
            glBindTexture(GL_TEXTURE_2D, textures[2])
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, null)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, textures[2], 0)
            check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) { "Could not allocate background framebuffer" }
            cacheWidth = w; cacheHeight = h; lastBackground = null
        }
        val dx = x * scene.parallax
        val dy = y * scene.parallax
        if (scene.background != lastBackground || aspect != lastCacheAspect || abs(dx - lastX) > .007f || abs(dy - lastY) > .007f) {
            glViewport(0, 0, w, h)
            drawBackground(scene, aspect, x, y, quality)
            lastBackground = scene.background; lastCacheAspect = aspect; lastX = dx; lastY = dy
            calls++
        }
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glViewport(0, 0, width, height)
        cached.use()
        glBindTexture(GL_TEXTURE_2D, textures[2])
        cached.int("landscape", 0)
        glDrawArrays(GL_TRIANGLES, 0, 3)
    }

    private fun drawBackground(scene: Scene, aspect: Float, tiltX: Float, tiltY: Float, quality: Quality) {
        val b = scene.background
        val radians = b.rotation * (Math.PI / 180).toFloat()
        val c = cos(radians)
        val s = sin(radians)
        val source = if (photoHeight > 0) photoWidth.toFloat() / photoHeight else aspect
        val w = abs(c) * aspect + abs(s)
        val h = abs(s) * aspect + abs(c)
        val containWidth = abs(c) * source + abs(s)
        val containHeight = abs(s) * source + abs(c)
        val scale = if (b.fill) max(w / source, h) else min(aspect / containWidth, 1f / containHeight)
        val parallax = scene.parallax * .043f
        val overscan = if (b.fill) 1f + parallax * 3f else 1f
        val imageScale = scale * b.zoom * overscan
        var moveX = b.x * .58f + tiltX * parallax
        var moveY = b.y * .58f + tiltY * parallax
        if (b.fill) {
            val maxX = (source * imageScale - w).coerceAtLeast(0f) * .5f
            val maxY = (imageScale - h).coerceAtLeast(0f) * .5f
            val localX = (c * moveX * aspect + s * moveY).coerceIn(-maxX, maxX)
            val localY = (-s * moveX * aspect + c * moveY).coerceIn(-maxY, maxY)
            moveX = (c * localX - s * localY) / aspect
            moveY = s * localX + c * localY
        }
        background.use()
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, textures[1])
        background.int("image", 0)
        background.int("hasImage", if (photoHeight > 0) 1 else 0)
        background.float("aspect", aspect)
        background.v2("fit", aspect / (source * imageScale), 1f / imageScale)
        background.v2("offset", moveX, moveY)
        background.v2("rotation", c, s)
        background.v2("texel", 1f / max(1, photoWidth), 1f / max(1, photoHeight))
        background.v4("tone", b.brightness, b.contrast, b.saturation, b.dim)
        background.v4("grade", b.blur, b.temperature, b.vignette, if (quality == Quality.ECO) 0f else 1f)
        glDrawArrays(GL_TRIANGLES, 0, 3)
    }

    private fun GlProgram.tint(color: Int, opacity: Float) = v4("tint", channel(color, 16), channel(color, 8), channel(color, 0), opacity)
    private fun channel(color: Int, shift: Int) = (color shr shift and 255) / 255f

    fun close() {
        background.delete(); particle.delete(); atmosphere.delete(); cached.delete()
        glDeleteFramebuffers(1, cachedBackground, 0)
        glDeleteTextures(textures.size, textures, 0)
        glDeleteBuffers(1, buffers, 0)
        glDeleteVertexArrays(1, vaos, 0)
    }
}
