package com.atmos.engine.engine

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.opengl.EGL14.EGL_BAD_NATIVE_WINDOW
import android.opengl.EGL14.EGL_BAD_SURFACE
import android.opengl.EGL14.EGL_SUCCESS
import android.opengl.GLES30.GL_MAX_TEXTURE_SIZE
import android.opengl.GLES30.glGetIntegerv
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.Surface
import com.atmos.engine.core.Scene
import com.atmos.engine.core.validated
import com.atmos.engine.renderer.AtmosRenderer
import com.atmos.engine.renderer.RenderStats
import com.atmos.engine.sensors.Tilt
import com.atmos.engine.settings.Performance
import com.atmos.engine.settings.RenderProfile
import com.atmos.engine.settings.UserSettings
import com.atmos.engine.storage.ImageFiles
import java.util.concurrent.CountDownLatch
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class RenderSession(
    context: Context,
    private val onStats: (RenderStats) -> Unit = {},
    private val onError: (String) -> Unit = {},
) {
    private val app = context.applicationContext
    private val thread = HandlerThread("Atmos-GL").apply { start() }
    private val handler = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val files = ImageFiles(app)
    private val performance = Performance(app)
    private val power = app.getSystemService(PowerManager::class.java)
    private val tilt = Tilt(app, handler)
    private var surface: Surface? = null
    private var egl: EglWindow? = null
    private var renderer: AtmosRenderer? = null
    private var width = 0
    private var height = 0
    private var refresh = 60
    private var scene = Scene()
    private var visible = false
    private var interactive = power.isInteractive
    private var economical = true
    private var diagnostics = false
    @Volatile private var closed = false
    private var previous = 0L
    private var environmentAt = 0L
    private var reportAt = 0L
    private var frameCount = 0
    private var frameSum = 0f
    private var touchX = 0f
    private var touchY = 0f
    private var touchId = 0L
    private var imageEpoch = 0
    private var textureLimit = 2048
    private var retries = 0
    private var profile: RenderProfile? = null
    private var frameDeadline = 0.0
    private var frameRateHint = 0
    private val frame = Runnable { render() }
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            handler.post { interactive = intent.action == Intent.ACTION_SCREEN_ON; wake() }
        }
    }

    init {
        val filter = IntentFilter().apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF) }
        if (android.os.Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else app.registerReceiver(receiver, filter)
        io.launch {
            UserSettings(app).flow.map { it.economicalRendering }.distinctUntilChanged().collect { enabled ->
                post {
                    if (economical != enabled) {
                        economical = enabled
                        profile = null
                        wake()
                    }
                }
            }
        }
    }

    fun attach(target: Surface, w: Int, h: Int, display: Display?) {
        val hz = display?.let {
            val mode = it.mode
            it.supportedModes.filter { candidate -> candidate.physicalWidth == mode.physicalWidth && candidate.physicalHeight == mode.physicalHeight }
                .maxOfOrNull { candidate -> candidate.refreshRate } ?: it.refreshRate
        } ?: 60f
        post {
            if (surface !== target) {
                releaseGl()
                frameRateHint = 0
            }
            surface = target; width = w; height = h; refresh = hz.roundToInt().coerceIn(24, 240)
            retries = 0; profile = null; frameDeadline = 0.0
            wake()
        }
    }

    fun detach() {
        if (closed) return
        val detached = CountDownLatch(1)
        if (handler.post {
                try { surface = null; frameRateHint = 0; wake(); releaseGl() }
                finally { detached.countDown() }
            }) detached.await()
    }
    fun show(value: Boolean) = post { visible = value; wake() }
    fun diagnostics(value: Boolean) = post { diagnostics = value; reportAt = 0; frameCount = 0; frameSum = 0f }
    fun recalibrate() = post { tilt.calibrate() }
    fun clearSnow() = post { renderer?.clearSnow() }
    fun touch(x: Float, y: Float) = post { touchX = x; touchY = y; touchId++ }

    fun update(value: Scene) = post {
        val old = scene
        scene = value.validated()
        if (old.background.file != scene.background.file && renderer != null) loadPhoto()
        if (old.quality != scene.quality || old.fps != scene.fps) profile = null
        wake()
    }

    private fun post(action: () -> Unit) { if (!closed) handler.post { if (!closed) action() } }
    private fun ready() = !closed && visible && interactive && width > 0 && height > 0 && surface?.isValid == true
    private fun updateFrameRateHint(fps: Int) {
        if (fps == frameRateHint || android.os.Build.VERSION.SDK_INT < 30) return
        frameRateHint = fps
        runCatching { surface?.setFrameRate(fps.toFloat(), Surface.FRAME_RATE_COMPATIBILITY_DEFAULT) }
    }

    private fun wake() {
        val running = ready()
        tilt.setRunning(running && !economical && (scene.parallax > 0f ||
            scene.particleTilt > 0f && scene.layers.any { it.enabled && it.intensity > 0f }))
        if (!running) {
            handler.removeCallbacks(frame)
            updateFrameRateHint(0)
            profile = null
            previous = 0; frameDeadline = 0.0
            reportAt = 0; frameCount = 0; frameSum = 0f
        } else if (!handler.hasCallbacks(frame)) handler.post(frame)
    }

    private fun render() {
        if (!ready()) { wake(); return }
        val start = System.nanoTime()
        try {
            if (renderer == null) createGl()
            val now = SystemClock.uptimeMillis()
            if (profile == null || now >= environmentAt) {
                performance.sampleEnvironment(refresh)
                val next = performance.profile(scene.quality, scene.fps, refresh, economical)
                if (profile?.fps != next.fps) frameDeadline = 0.0
                profile = next
                environmentAt = now + 2000
            }
            val target = checkNotNull(profile)
            updateFrameRateHint(target.fps)
            val dt = if (previous == 0L) 1f / target.fps else ((start - previous) * 1e-9f).coerceIn(.001f, .065f)
            previous = start
            val current = checkNotNull(renderer)
            current.draw(scene, target, width, height, dt, tilt.x, tilt.y, touchX, touchY, touchId)
            val swap = checkNotNull(egl).swap()
            if (swap != EGL_SUCCESS) {
                releaseGl()
                if (ready() && retries++ < 3) handler.postDelayed(frame,
                    if (swap == EGL_BAD_SURFACE || swap == EGL_BAD_NATIVE_WINDOW) 80 else 160)
                else { tilt.setRunning(false); updateFrameRateHint(0) }
                return
            }
            retries = 0
            val end = System.nanoTime()
            val cost = (end - start) * 1e-6f
            performance.frame(cost)
            if (diagnostics) report(now, cost, current, target)
            val period = 1e9 / target.fps
            if (frameDeadline == 0.0 || end - frameDeadline >= period * 2) frameDeadline = start.toDouble()
            frameDeadline += period
            handler.postDelayed(frame, ((frameDeadline - end) / 1e6).roundToInt().coerceAtLeast(0).toLong())
        } catch (error: Exception) {
            releaseGl()
            Log.e("AtmosEngine", "Rendering failed", error)
            if (retries++ < 2 && ready()) handler.postDelayed(frame, 500)
            else {
                tilt.setRunning(false)
                updateFrameRateHint(0)
                main.post { if (!closed) onError(error.message.orEmpty()) }
            }
        }
    }

    private fun report(now: Long, cost: Float, renderer: AtmosRenderer, target: RenderProfile) {
        frameCount++; frameSum += cost
        if (reportAt == 0L) reportAt = now
        if (now - reportAt >= 700) {
            val stats = RenderStats(frameCount * 1000f / (now - reportAt), frameSum / frameCount,
                renderer.particles, renderer.calls, renderer.bytes, target.quality.name, performance.thermal)
            main.post { if (!closed) onStats(stats) }
            reportAt = now; frameCount = 0; frameSum = 0f
        }
    }

    private fun createGl() {
        check(app.getSystemService(ActivityManager::class.java).deviceConfigurationInfo.reqGlEsVersion >= 0x30000) { "OpenGL ES 3.0 is required" }
        egl = EglWindow(checkNotNull(surface))
        val limit = IntArray(1)
        glGetIntegerv(GL_MAX_TEXTURE_SIZE, limit, 0)
        check(limit[0] >= 512) { "Unsupported GL texture size: ${limit[0]}" }
        textureLimit = limit[0].coerceAtMost(4096)
        renderer = AtmosRenderer(app.assets)
        loadPhoto()
    }

    private fun loadPhoto() {
        val epoch = ++imageEpoch
        val key = scene.background.file
        if (key == null) { renderer?.photo(null, 0xd4e5ff); return }
        val limit = textureLimit
        io.launch {
            val image = runCatching { files.find(key)?.let { files.decode(it, limit) } }.getOrNull()
            val ambient = image?.let(::ambient) ?: 0xd4e5ff
            if (closed || !handler.post {
                    try { if (!closed && epoch == imageEpoch) renderer?.photo(image, ambient) }
                    finally { image?.recycle() }
                }) image?.recycle()
        }
    }

    private fun ambient(image: Bitmap): Int {
        var r = 0; var g = 0; var b = 0
        for (i in 0 until 64) {
            val pixel = image.getPixel((i % 8) * image.width / 8, (i / 8) * image.height / 8)
            r += pixel shr 16 and 255; g += pixel shr 8 and 255; b += pixel and 255
        }
        return (r / 64 shl 16) or (g / 64 shl 8) or (b / 64)
    }

    private fun releaseGl() {
        imageEpoch++
        try { renderer?.close() } finally { renderer = null; egl?.close(); egl = null }
    }

    fun close() {
        if (closed) return
        closed = true
        app.unregisterReceiver(receiver)
        io.cancel()
        handler.post { wake(); releaseGl(); thread.quitSafely() }
    }
}
