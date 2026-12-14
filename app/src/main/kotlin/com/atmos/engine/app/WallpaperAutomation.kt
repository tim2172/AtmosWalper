package com.atmos.engine.app

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.atmos.engine.core.Backdrop
import com.atmos.engine.core.EffectKind
import com.atmos.engine.core.Scene
import com.atmos.engine.core.defaultLayer
import com.atmos.engine.presets.PresetStore
import com.atmos.engine.providers.ImageNetwork
import com.atmos.engine.settings.Preferences
import com.atmos.engine.settings.UserSettings
import com.atmos.engine.storage.AtmosDatabase
import com.atmos.engine.storage.ImageFiles
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

class WallpaperAutomation(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val settings = UserSettings(applicationContext)
        val prefs = settings.flow.first()
        if (!prefs.automation && !prefs.weather) return Result.success()
        val store = PresetStore(applicationContext)
        val now = LocalDateTime.now()
        val day = if (prefs.dayHour <= prefs.nightHour) now.hour in prefs.dayHour until prefs.nightHour
            else now.hour >= prefs.dayHour || now.hour < prefs.nightHour
        val base = store.base.first()
        val active = store.active.first()
        val scheduled = if (prefs.automation) store.get(if (day) prefs.dayPreset else prefs.nightPreset) else null
        var next = scheduled ?: base
        if (prefs.automation && prefs.favoriteRotation) {
            val files = ImageFiles(applicationContext)
            val favorites = AtmosDatabase.get(applicationContext).dao().favorites().first()
                .filter { files.find(it.localFile) != null }
            val choices = favorites.filter { it.localFile != active.background.file }.ifEmpty { favorites }
            choices.randomOrNull()?.let { next = next.copy(background = Backdrop(file = it.localFile, attribution = it.image().attribution)) }
        }
        val season = when (now.monthValue) {
            12, 1, 2 -> EffectKind.SNOW
            3, 4, 5 -> EffectKind.SAKURA
            6, 7, 8 -> EffectKind.FIREFLIES
            else -> EffectKind.LEAVES
        }
        if (prefs.automation && prefs.seasonal) next = replaceWeather(next, season)
        var retry = false
        if (prefs.weather) {
            try { weather(prefs)?.let { next = replaceWeather(next, it) } }
            catch (error: CancellationException) { throw error }
            catch (_: Exception) { retry = true }
        }
        if (prefs.automation && prefs.dayIntensity) {
            next = next.copy(layers = next.layers.map { layer ->
                layer.copy(intensity = (layer.intensity * if (day) 1.10f else .66f).coerceAtMost(1f))
            })
        }
        if (next != active && settings.flow.first() == prefs) store.applyAutomation(base, next)
        return if (retry) Result.retry() else Result.success()
    }

    private suspend fun weather(prefs: Preferences): EffectKind? {
        val latitude = prefs.latitude.replace(',', '.').toDoubleOrNull()?.takeIf { it in -90.0..90.0 } ?: return null
        val longitude = prefs.longitude.replace(',', '.').toDoubleOrNull()?.takeIf { it in -180.0..180.0 } ?: return null
        val result = ImageNetwork.request("https://api.open-meteo.com/v1/forecast", mapOf(
            "latitude" to latitude.toString(), "longitude" to longitude.toString(), "current" to "weather_code",
        ))
        return when (result.getJSONObject("current").getInt("weather_code")) {
            45, 48 -> EffectKind.FOG
            in 51..67, 80, 81, 82 -> EffectKind.RAIN
            in 71..77, 85, 86 -> EffectKind.SNOW
            in 95..99 -> EffectKind.STORM
            else -> EffectKind.CLOUDS
        }
    }

    private fun replaceWeather(scene: Scene, kind: EffectKind): Scene {
        val original = scene.layers.firstOrNull { it.kind == kind }
        val layers = scene.layers.filterNot { it.kind in changingLayers }
        return scene.copy(layers = layers + (original ?: defaultLayer(kind)).copy(enabled = true))
    }

    companion object {
        private const val WORK = "atmos.wallpaper.automation"
        private val changingLayers = setOf(EffectKind.FOG, EffectKind.RAIN, EffectKind.SNOW, EffectKind.STORM,
            EffectKind.CLOUDS, EffectKind.SAKURA, EffectKind.FIREFLIES, EffectKind.LEAVES)

        fun schedule(context: Context, prefs: Preferences) {
            val manager = WorkManager.getInstance(context)
            if (!prefs.automation && !prefs.weather) { manager.cancelUniqueWork(WORK); return }
            val request = PeriodicWorkRequestBuilder<WallpaperAutomation>(30, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true)
                    .setRequiredNetworkType(if (prefs.weather && !prefs.automation) NetworkType.CONNECTED else NetworkType.NOT_REQUIRED).build())
                .build()
            manager.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}
