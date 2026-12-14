package com.atmos.engine.wallpaper

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.service.wallpaper.WallpaperService
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.WindowManager
import com.atmos.engine.engine.RenderSession
import com.atmos.engine.presets.PresetStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class AtmosWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = AtmosWallpaper()

    private inner class AtmosWallpaper : Engine() {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private lateinit var session: RenderSession
        private var width = 1
        private var height = 1
        private var lastTouch = 0L

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            session = RenderSession(this@AtmosWallpaperService)
            setTouchEventsEnabled(true)
            val store = PresetStore(this@AtmosWallpaperService)
            scope.launch { (if (isPreview) store.installationPreview else store.active).collect(session::update) }
        }

        @Suppress("DEPRECATION")
        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            this.width = width.coerceAtLeast(1); this.height = height.coerceAtLeast(1)
            val display = if (android.os.Build.VERSION.SDK_INT >= 30) displayContext?.display
                else getSystemService(WindowManager::class.java).defaultDisplay
            session.attach(holder.surface, width, height, display)
        }

        override fun onVisibilityChanged(visible: Boolean) { session.show(visible) }
        override fun onSurfaceDestroyed(holder: SurfaceHolder) { session.detach(); super.onSurfaceDestroyed(holder) }
        override fun onDestroy() { scope.cancel(); session.close(); super.onDestroy() }

        override fun onTouchEvent(event: MotionEvent) {
            if (event.actionMasked == MotionEvent.ACTION_DOWN ||
                event.actionMasked == MotionEvent.ACTION_MOVE && event.eventTime - lastTouch > 50) {
                lastTouch = event.eventTime
                session.touch(event.x / width * 2f - 1f, 1f - event.y / height * 2f)
            }
        }
    }
}

fun wallpaperComponent(context: Context) = ComponentName(context, AtmosWallpaperService::class.java)

fun wallpaperIntent(context: Context) = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
    .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, wallpaperComponent(context))
