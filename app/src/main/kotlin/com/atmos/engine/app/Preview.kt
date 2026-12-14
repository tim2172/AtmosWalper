package com.atmos.engine.app

import android.content.Context
import android.util.DisplayMetrics
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.atmos.engine.core.Scene
import com.atmos.engine.core.Source
import com.atmos.engine.engine.RenderSession
import com.atmos.engine.renderer.RenderStats
import java.util.Locale
import kotlin.math.min

@Composable fun LivePreview(
    scene: Scene, modifier: Modifier = Modifier, diagnostics: Boolean = false,
    onTransform: ((Float, Float, Float, Float) -> Unit)? = null,
    onGestureStart: () -> Unit = {}, onGestureEnd: () -> Unit = {},
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var stats by remember { mutableStateOf<RenderStats?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val view = remember(context) { AtmosSurface(context, { stats = it }, { error = it }) }
    val transform by rememberUpdatedState(onTransform)
    val start by rememberUpdatedState(onGestureStart)
    val end by rememberUpdatedState(onGestureEnd)

    DisposableEffect(view, owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) view.session.show(true)
            if (event == Lifecycle.Event.ON_PAUSE) view.session.show(false)
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            view.session.close()
        }
    }

    val configuration = LocalConfiguration.current
    @Suppress("DEPRECATION")
    val aspect = remember(context, configuration.orientation) {
        val metrics = DisplayMetrics()
        context.getSystemService(android.view.WindowManager::class.java).defaultDisplay.getRealMetrics(metrics)
        metrics.widthPixels.toFloat() / metrics.heightPixels.coerceAtLeast(1)
    }
    BoxWithConstraints(modifier.background(Color(0xff142334)), contentAlignment = Alignment.Center) {
        val previewWidth = min(maxWidth.value, maxHeight.value * aspect).dp
        val previewHeight = (previewWidth.value / aspect).dp
        Box(Modifier.size(previewWidth, previewHeight)) {
            AndroidView(factory = { view }, modifier = Modifier.fillMaxSize(), update = {
                it.scene = scene
                it.diagnostics = diagnostics
            })
            var input = Modifier.fillMaxSize().pointerInput(view) {
                detectTapGestures(onTap = { view.session.touch(it.x / size.width * 2f - 1f, 1f - it.y / size.height * 2f) })
            }
            if (onTransform != null) input = input.pointerInput(view) {
                try {
                    detectTransformGestures { _, pan, zoom, rotation ->
                        start()
                        transform?.invoke(pan.x / size.width, -pan.y / size.height, zoom, rotation)
                    }
                } finally { end() }
            }.pointerInput(view) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.none { it.pressed } && event.changes.any { it.previousPressed }) end()
                    }
                }
            }
            Box(input)
            scene.background.attribution?.let { credit ->
                if (credit.source == Source.ESA_HUBBLE.display || credit.source == Source.ESA_WEBB.display) {
                    Text(credit.artist, Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .background(Color.Black.copy(alpha = .72f)).padding(4.dp), color = Color.White,
                        style = MaterialTheme.typography.labelSmall)
                }
            }
            if (diagnostics) stats?.let {
                val text = String.format(Locale.getDefault(), tr("%.0f FPS  ·  %.1f ms  ·  %d GPU draws\n%d particles  ·  %.1f MB  ·  %s  ·  T%d",
                    "%.0f FPS  ·  %.1f мс  ·  %d вызовов GPU\n%d частиц  ·  %.1f МБ  ·  %s  ·  T%d"),
                    it.fps, it.frameMs, it.calls, it.particles, it.bytes / 1048576f, it.profile, it.thermal)
                Text(text, modifier = Modifier.align(Alignment.TopStart).padding(10.dp)
                    .background(Color.Black.copy(alpha = .72f)).padding(8.dp), color = Color.White,
                    style = MaterialTheme.typography.labelSmall)
            }
            error?.let {
                Text(if (diagnostics) it else tr("Live preview is unavailable on this device.", "Живой предпросмотр недоступен на этом устройстве."),
                    Modifier.align(Alignment.Center).padding(18.dp), color = Color.White)
            }
        }
    }
}

@android.annotation.SuppressLint("ViewConstructor") // Created by AndroidView with callbacks, never inflated from XML.
private class AtmosSurface(context: Context, stats: (RenderStats) -> Unit, error: (String) -> Unit) : SurfaceView(context), SurfaceHolder.Callback {
    val session = RenderSession(context, stats, error)
    var scene: Scene? = null
        set(value) {
            if (value != null && field != value) session.update(value)
            field = value
        }
    var diagnostics = false
        set(value) { if (field != value) session.diagnostics(value); field = value }

    init { holder.addCallback(this) }
    override fun surfaceCreated(holder: SurfaceHolder) = Unit
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) =
        session.attach(holder.surface, width, height, display)
    override fun surfaceDestroyed(holder: SurfaceHolder) = session.detach()
}
