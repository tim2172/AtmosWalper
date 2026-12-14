package com.atmos.engine.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.atmos.engine.settings.Preferences
import com.atmos.engine.settings.ThemeMode
import com.atmos.engine.storage.PresetRecord

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable internal fun SettingsScreen(model: AtmosViewModel, prefs: Preferences, import: () -> Unit, open: (PresetRecord) -> Unit) {
    val presets by model.saved.collectAsState()
    val uri = LocalUriHandler.current
    var delete by remember { mutableStateOf<PresetRecord?>(null) }
    var schedule by remember { mutableStateOf(false) }
    var location by remember { mutableStateOf(false) }
    LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        item { Text(tr("Settings", "Настройки"), style = MaterialTheme.typography.headlineLarge) }
        item {
            Eyebrow(tr("APPEARANCE", "ОФОРМЛЕНИЕ"))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.entries.forEach { theme ->
                    FilterChip(prefs.theme == theme, { model.updatePreferences(prefs.copy(theme = theme)) }, label = { Text(when(theme) {
                        ThemeMode.DARK -> tr("Dark", "Тёмная"); ThemeMode.LIGHT -> tr("Light", "Светлая"); ThemeMode.AMOLED -> "AMOLED"
                    }) })
                }
            }
        }
        item {
            Eyebrow(tr("PERFORMANCE", "ПРОИЗВОДИТЕЛЬНОСТЬ"))
            SettingToggle(tr("Save battery", "Экономия батареи"), prefs.economicalRendering) {
                model.updatePreferences(prefs.copy(economicalRendering = it))
            }
            Text(tr("Up to 30 FPS, lighter effects and no tilt response. Turn off for up to 120 FPS on supported displays.",
                "До 30 FPS, облегчённые эффекты и без реакции на наклон. Выключи для плавности до 120 FPS на поддерживаемом экране."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item { SettingToggle(tr("Render diagnostics", "Диагностика рендера"), prefs.diagnostics) { model.updatePreferences(prefs.copy(diagnostics = it)) } }
        item {
            Eyebrow(tr("PRESETS", "ПРЕСЕТЫ"))
            TextButton(import) { Text(tr("Import a preset (JSON or ZIP)", "Импорт пресета (JSON или ZIP)")) }
        }
        items(presets, key = { it.id }) { preset ->
            ElevatedCard(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { open(preset) }, modifier = Modifier.weight(1f)) { Text(preset.name, maxLines = 2) }
                    TextButton({ model.duplicate(preset) }) { Text(tr("Copy", "Копия")) }
                    TextButton({ delete = preset }) { Text(tr("Delete", "Удалить")) }
                }
            }
        }
        item { Eyebrow(tr("AUTOMATION", "АВТОМАТИЗАЦИЯ")) }
        item { SettingToggle(tr("Wallpaper automation", "Автоматическая смена обоев"), prefs.automation) { model.updatePreferences(prefs.copy(automation = it)) } }
        if (prefs.automation) {
            item { TextButton({ schedule = true }) { Text(tr("Set day and night schedules", "Дневное и ночное расписание")) } }
            item { SettingToggle(tr("Rotate among downloaded favorites", "Случайный фон из скачанного избранного"), prefs.favoriteRotation) { model.updatePreferences(prefs.copy(favoriteRotation = it)) } }
            item { SettingToggle(tr("Seasonal atmospheric effects", "Сезонные эффекты"), prefs.seasonal) { model.updatePreferences(prefs.copy(seasonal = it)) } }
            item { SettingToggle(tr("Vary intensity with time of day", "Менять интенсивность по времени суток"), prefs.dayIntensity) { model.updatePreferences(prefs.copy(dayIntensity = it)) } }
        }
        item { SettingToggle(tr("Real weather effects · Open-Meteo", "Эффекты по погоде · Open-Meteo"), prefs.weather) {
            if (it) location = true else model.updatePreferences(prefs.copy(weather = false))
        } }
        if (prefs.weather) item { TextButton({ location = true }) { Text(tr("Change weather location", "Изменить координаты погоды")) } }
        if (prefs.weather) item { TextButton({ uri.openUri("https://open-meteo.com/en/terms") }) {
            Text(tr("Weather data: Open-Meteo (CC BY 4.0)", "Данные о погоде: Open-Meteo (CC BY 4.0)"))
        } }
        if (prefs.automation || prefs.weather) item {
            Text(tr("Android schedules checks roughly every 30 minutes, subject to battery and background limits.",
                "Android проверяет условия примерно каждые 30 минут с учётом заряда и фоновых ограничений."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    delete?.let { preset ->
        AlertDialog(onDismissRequest = { delete = null }, title = { Text(tr("Delete preset?", "Удалить пресет?")) }, text = { Text(preset.name) },
            confirmButton = { Button({ model.delete(preset); delete = null }) { Text(tr("Delete", "Удалить")) } },
            dismissButton = { TextButton({ delete = null }) { Text(tr("Cancel", "Отмена")) } })
    }
    if (schedule) {
        var day by remember { mutableStateOf(prefs.dayPreset) }
        var night by remember { mutableStateOf(prefs.nightPreset) }
        var dayHour by remember { mutableStateOf(prefs.dayHour.toString()) }
        var nightHour by remember { mutableStateOf(prefs.nightHour.toString()) }
        val open = dayHour.toIntOrNull()?.takeIf { it in 0..23 }
        val close = nightHour.toIntOrNull()?.takeIf { it in 0..23 }
        AlertDialog(onDismissRequest = { schedule = false }, title = { Text(tr("Day/night schedule", "День и ночь")) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                PresetMenu(tr("Day preset", "Дневной пресет"), day, presets) { day = it }
                OutlinedTextField(dayHour, { dayHour = it.take(2) }, label = { Text(tr("Day starts (0–23)", "Начало дня (0–23)")) }, singleLine = true)
                PresetMenu(tr("Night preset", "Ночной пресет"), night, presets) { night = it }
                OutlinedTextField(nightHour, { nightHour = it.take(2) }, label = { Text(tr("Night starts (0–23)", "Начало ночи (0–23)")) }, singleLine = true)
            } }, confirmButton = { Button(onClick = {
                if (open != null && close != null) model.updatePreferences(prefs.copy(dayPreset = day, nightPreset = night, dayHour = open, nightHour = close)); schedule = false
            }, enabled = open != null && close != null && open != close) { Text(tr("Save", "Сохранить")) } },
            dismissButton = { TextButton({ schedule = false }) { Text(tr("Cancel", "Отмена")) } })
    }
    if (location) {
        var lat by remember { mutableStateOf(prefs.latitude) }
        var lon by remember { mutableStateOf(prefs.longitude) }
        val latitude = lat.replace(',', '.').toDoubleOrNull()?.takeIf { it in -90.0..90.0 }
        val longitude = lon.replace(',', '.').toDoubleOrNull()?.takeIf { it in -180.0..180.0 }
        AlertDialog(onDismissRequest = { location = false }, title = { Text(tr("Weather location", "Координаты для погоды")) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("The coordinates you enter are sent to Open-Meteo for weather lookups. Android location access is unnecessary.",
                    "Введённые координаты передаются Open-Meteo для прогноза. Разрешение Android на геолокацию не требуется."))
                OutlinedTextField(lat, { lat = it.take(18) }, label = { Text(tr("Latitude", "Широта")) }, singleLine = true)
                OutlinedTextField(lon, { lon = it.take(18) }, label = { Text(tr("Longitude", "Долгота")) }, singleLine = true)
            } }, confirmButton = { Button(onClick = {
                model.updatePreferences(prefs.copy(weather = true, latitude = latitude.toString(), longitude = longitude.toString())); location = false
            }, enabled = latitude != null && longitude != null) { Text(tr("Enable weather", "Включить погоду")) } },
            dismissButton = { TextButton({ location = false }) { Text(tr("Cancel", "Отмена")) } })
    }
}

@Composable private fun SettingToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked, onChange)
    }
}

@Composable private fun PresetMenu(label: String, id: String, presets: List<PresetRecord>, choose: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val current = presets.firstOrNull { it.id == id }?.name ?: tr("Current wallpaper", "Текущие обои")
    Column {
        TextButton({ expanded = true }) { Text("$label: $current") }
        DropdownMenu(expanded, { expanded = false }) {
            DropdownMenuItem(text = { Text(tr("Current wallpaper", "Текущие обои")) }, onClick = { choose(""); expanded = false })
            presets.forEach { preset -> DropdownMenuItem(text = { Text(preset.name) }, onClick = { choose(preset.id); expanded = false }) }
        }
    }
}
