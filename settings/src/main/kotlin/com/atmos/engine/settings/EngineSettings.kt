package com.atmos.engine.settings

import android.content.Context
import android.os.BatteryManager
import android.os.PowerManager
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.atmos.engine.core.Quality
import kotlinx.coroutines.flow.map
import kotlin.math.min

private val Context.settingsStore by preferencesDataStore("atmos_settings")

enum class ThemeMode { DARK, LIGHT, AMOLED }

data class Preferences(
    val theme: ThemeMode = ThemeMode.DARK, val diagnostics: Boolean = false,
    val automation: Boolean = false, val favoriteRotation: Boolean = false,
    val dayPreset: String = "", val nightPreset: String = "", val dayHour: Int = 7, val nightHour: Int = 19,
    val seasonal: Boolean = false, val dayIntensity: Boolean = false,
    val weather: Boolean = false, val latitude: String = "", val longitude: String = "",
    val economicalRendering: Boolean = true,
)

class UserSettings(context: Context) {
    private val store = context.applicationContext.settingsStore
    private val theme = stringPreferencesKey("theme")
    private val diagnostics = booleanPreferencesKey("diagnostics")
    private val automation = booleanPreferencesKey("automation")
    private val favoriteRotation = booleanPreferencesKey("favorites_rotation")
    private val day = stringPreferencesKey("day_preset")
    private val night = stringPreferencesKey("night_preset")
    private val morning = intPreferencesKey("day_hour")
    private val evening = intPreferencesKey("night_hour")
    private val seasonal = booleanPreferencesKey("seasonal")
    private val dayIntensity = booleanPreferencesKey("day_intensity")
    private val weather = booleanPreferencesKey("weather")
    private val latitude = stringPreferencesKey("latitude")
    private val longitude = stringPreferencesKey("longitude")
    private val economicalRendering = booleanPreferencesKey("economical_rendering")
    val flow = store.data.map {
        Preferences(runCatching { ThemeMode.valueOf(it[theme].orEmpty()) }.getOrDefault(ThemeMode.DARK),
            it[diagnostics] ?: false, it[automation] ?: false, it[favoriteRotation] ?: false,
            it[day].orEmpty(), it[night].orEmpty(), it[morning] ?: 7, it[evening] ?: 19,
            it[seasonal] ?: false, it[dayIntensity] ?: false, it[weather] ?: false,
            it[latitude].orEmpty(), it[longitude].orEmpty(), it[economicalRendering] ?: true)
    }

    suspend fun update(value: Preferences) { store.edit {
        it[theme] = value.theme.name; it[diagnostics] = value.diagnostics; it[automation] = value.automation
        it[favoriteRotation] = value.favoriteRotation; it[day] = value.dayPreset; it[night] = value.nightPreset
        it[morning] = value.dayHour; it[evening] = value.nightHour; it[seasonal] = value.seasonal
        it[dayIntensity] = value.dayIntensity; it[weather] = value.weather
        it[latitude] = value.latitude; it[longitude] = value.longitude
        it[economicalRendering] = value.economicalRendering
    } }
}

data class RenderProfile(val quality: Quality, val fps: Int, val particles: Float, val optics: Float)

class Performance(context: Context) {
    private val power = context.getSystemService(PowerManager::class.java)
    private val battery = context.getSystemService(BatteryManager::class.java)
    var thermal: Int = 0
        private set
    private var lowPower = false
    private var average = 0f
    private var adaptive = Quality.BALANCED
    private var checks = 0

    fun sampleEnvironment(displayHz: Int) {
        thermal = power.currentThermalStatus
        val charge = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        lowPower = power.isPowerSaveMode || charge in 0..18 || thermal >= PowerManager.THERMAL_STATUS_MODERATE
        if (lowPower) {
            adaptive = Quality.ECO
            checks = 0
        } else if (average > 11f && adaptive == Quality.ULTRA) {
            adaptive = Quality.BALANCED
            checks = 0
        } else if (average > 19f) {
            adaptive = Quality.ECO
            checks = 0
        } else if (++checks >= 4) {
            if (adaptive == Quality.ECO && average < 14f) adaptive = Quality.BALANCED
            else if (adaptive == Quality.BALANCED && displayHz >= 90 && average in .01f..6f) adaptive = Quality.ULTRA
            checks = 0
        }
    }

    fun frame(milliseconds: Float) { average = if (average == 0f) milliseconds else average * .94f + milliseconds * .06f }

    fun profile(requested: Quality, fps: Int, refresh: Int, economical: Boolean): RenderProfile {
        val effective = when {
            economical || lowPower -> Quality.ECO
            requested == Quality.ADAPTIVE -> adaptive
            else -> requested
        }
        val target = when (effective) { Quality.ECO -> 30; Quality.ULTRA -> 120; else -> 60 }
        val capped = min(min(target, refresh), if (fps == 0) target else fps).coerceAtLeast(15)
        return when (effective) {
            Quality.ECO -> RenderProfile(effective, capped, .40f, 0f)
            Quality.ULTRA -> RenderProfile(effective, capped, 1.22f, 1f)
            else -> RenderProfile(effective, capped, .77f, .63f)
        }
    }
}
