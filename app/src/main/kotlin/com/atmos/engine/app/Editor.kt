package com.atmos.engine.app

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.atmos.engine.core.EffectKind
import com.atmos.engine.core.Layer
import com.atmos.engine.core.Scene
import com.atmos.engine.core.defaultLayer
import com.atmos.engine.effects.atmosphericEffects
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

private val availableEffects = listOf(EffectKind.SNOW, EffectKind.RAIN, EffectKind.SAKURA, EffectKind.LEAVES, EffectKind.AURORA)

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun Editor(
    model: AtmosViewModel, scene: Scene, diagnostics: Boolean, name: String, back: () -> Unit, photo: () -> Unit,
    fullscreen: () -> Unit, adjustEffect: (EffectKind) -> Unit, install: () -> Unit,
    save: (String) -> Unit, export: (Boolean) -> Unit,
) {
    val undoAvailable by model.undoAvailable.collectAsState()
    val choices = availableEffects.filter { kind -> scene.layers.none { it.kind == kind && it.enabled } }
    var addEffect by rememberSaveable { mutableStateOf(false) }
    var menu by rememberSaveable { mutableStateOf(false) }
    var savePrompt by rememberSaveable { mutableStateOf(false) }
    var exportPrompt by rememberSaveable { mutableStateOf(false) }
    var nameInput by rememberSaveable(name) { mutableStateOf(name) }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(tr("Wallpaper editor", "Редактор обоев")) },
            windowInsets = WindowInsets(0, 0, 0, 0),
            navigationIcon = { TextButton(back) { Text(tr("Back", "Назад")) } },
            actions = {
                Box {
                    TextButton({ menu = true }) { Text(tr("More", "Ещё")) }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text(tr("Undo", "Отменить")) }, { menu = false; model.undo() }, enabled = undoAvailable)
                        DropdownMenuItem({ Text(tr("Save preset", "Сохранить пресет")) }, { menu = false; savePrompt = true })
                        DropdownMenuItem({ Text(tr("Export preset", "Экспорт пресета")) }, {
                            menu = false
                            if (scene.background.file == null) export(false) else exportPrompt = true
                        })
                    }
                }
            },
        )
        Box(Modifier.weight(1.15f).fillMaxWidth()
            .padding(horizontal = 16.dp).clip(RoundedCornerShape(20.dp))) {
            LivePreview(scene, Modifier.fillMaxSize(), diagnostics,
                onTransform = if (scene.background.file == null) null else { panX, panY, zoom, rotation ->
                    model.change { current ->
                        val photo = current.background
                        current.copy(background = photo.copy(zoom = photo.zoom * zoom, x = photo.x + panX,
                            y = photo.y + panY, rotation = photo.rotation + rotation))
                    }
                }, onGestureStart = model::beginGesture, onGestureEnd = model::endGesture)
            FilledTonalButton(fullscreen, Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                Text(tr("Full screen", "На весь экран"))
            }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            state = rememberLazyListState(), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                FilledTonalButton(photo, Modifier.fillMaxWidth()) {
                    Text(if (scene.background.file == null) tr("Choose photo", "Выбрать фото") else tr("Change photo", "Заменить фото"))
                }
                if (scene.background.file != null) Text(tr("Drag or pinch the photo to frame it.",
                    "Перетащите фото или измените масштаб двумя пальцами."), style = MaterialTheme.typography.bodySmall)
            }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Effects", "Эффекты"), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton({ addEffect = true }, enabled = choices.isNotEmpty()) { Text(tr("+ Add effect", "+ Добавить эффект")) }
                }
                if (scene.layers.isEmpty()) Text(tr("Add snow, rain or another effect. You can combine them.",
                    "Добавьте снег, дождь или другой эффект. Их можно сочетать."), style = MaterialTheme.typography.bodySmall)
            }
            items(scene.layers, key = { it.kind.name }) { layer ->
                ElevatedCard(onClick = { adjustEffect(layer.kind) }, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(effectName(layer.kind), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        Text(if (layer.enabled) tr("Adjust ›", "Настроить ›") else tr("Off ›", "Выключен ›"),
                            color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
        Button(install, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(tr("Set wallpaper", "Установить обои"))
        }
    }
    if (addEffect && choices.isNotEmpty()) AlertDialog(
        onDismissRequest = { addEffect = false }, title = { Text(tr("Add effect", "Добавить эффект")) },
        text = {
            Column {
                choices.forEach { kind ->
                    DropdownMenuItem({ Text(effectName(kind)) }, {
                        model.addEffect(kind)
                        addEffect = false
                        adjustEffect(kind)
                    })
                }
            }
        },
        confirmButton = { TextButton({ addEffect = false }) { Text(tr("Cancel", "Отмена")) } },
    )
    if (savePrompt) AlertDialog(onDismissRequest = { savePrompt = false }, title = { Text(tr("Save preset", "Сохранить пресет")) },
        text = { OutlinedTextField(nameInput, { nameInput = it }, label = { Text(tr("Preset name", "Название пресета")) }, singleLine = true) },
        confirmButton = { Button({ save(nameInput.ifBlank { "Atmos" }); savePrompt = false }) { Text(tr("Save", "Сохранить")) } },
        dismissButton = { TextButton({ savePrompt = false }) { Text(tr("Cancel", "Отмена")) } })
    if (exportPrompt) AlertDialog(onDismissRequest = { exportPrompt = false }, title = { Text(tr("Export preset", "Экспорт пресета")) },
        text = { Text(tr("Include the photo in the ZIP? JSON contains settings only.", "Добавить фото в ZIP? JSON содержит только настройки.")) },
        confirmButton = { Button({ export(true); exportPrompt = false }) { Text(tr("Include image", "Добавить фото")) } },
        dismissButton = { TextButton({ export(false); exportPrompt = false }) { Text(tr("JSON only", "Только JSON")) } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun EditorPreview(
    model: AtmosViewModel, scene: Scene, diagnostics: Boolean, effect: EffectKind?, close: () -> Unit,
) {
    var showControls by rememberSaveable(effect) { mutableStateOf(true) }
    val layer = scene.layers.firstOrNull { it.kind == effect }
    DisposableEffect(model, effect) {
        onDispose { model.endGesture() }
    }

    Box(Modifier.fillMaxSize()) {
        LivePreview(scene, Modifier.fillMaxSize(), diagnostics)
        BoxWithConstraints(Modifier.fillMaxSize()
            .windowInsetsPadding(WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout))
            .padding(12.dp)) {
            if (effect == null) {
                FilledTonalButton(close, Modifier.align(Alignment.TopStart)) {
                    Text(tr("Close preview", "Закрыть просмотр"))
                }
            } else {
                val controlsMaxHeight = maxHeight * .45f
                Surface(
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = .80f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(effectName(effect), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            TextButton({ showControls = !showControls }) {
                                Text(if (showControls) tr("Hide", "Свернуть") else tr("Adjust", "Настроить"))
                            }
                            TextButton(close) { Text(tr("Done", "Готово")) }
                        }
                        if (showControls && layer != null) {
                            Column(Modifier.heightIn(max = controlsMaxHeight).verticalScroll(rememberScrollState())) {
                                if (!layer.enabled) TextButton({ model.editEffect(effect) { copy(enabled = true) } }) {
                                    Text(tr("Enable effect", "Включить эффект"))
                                }
                                EffectControls(model, layer)
                                TextButton({
                                    model.endGesture()
                                    model.change { it.copy(layers = it.layers.filterNot { item -> item.kind == effect }) }
                                    close()
                                }) { Text(tr("Remove effect", "Убрать эффект"), color = MaterialTheme.colorScheme.error) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun EffectControls(model: AtmosViewModel, layer: Layer) {
    val kind = layer.kind
    val particle = atmosphericEffects.getValue(kind).motion != null
    val update: (Layer.() -> Layer) -> Unit = { change -> model.beginGesture(); model.editEffect(kind, change) }
    val finish = model::endGesture
    ControlSlider(tr("Intensity", "Интенсивность"), layer.intensity, 0f..1f,
        "${(layer.intensity * 100).roundToInt()}%", finish) { value -> update { copy(intensity = value) } }
    ControlSlider(tr("Transparency", "Прозрачность"), 1f - layer.opacity, 0f..1f,
        "${((1f - layer.opacity) * 100).roundToInt()}%", finish) { value -> update { copy(opacity = 1f - value) } }
    if (particle) {
        val defaults = defaultLayer(kind)
        val scale = layer.maxSize / defaults.maxSize
        val range = ln(.008f / defaults.maxSize)..ln(.42f / defaults.maxSize)
        ControlSlider(tr("Size", "Размер"), ln(scale), range,
            "${(scale * 100).roundToInt()}%", finish) { value ->
            val factor = exp(value)
            update { copy(minSize = minSize / maxSize * defaults.maxSize * factor, maxSize = defaults.maxSize * factor) }
        }
        val drift = layer.wind * cos(layer.direction)
        val direction = when {
            abs(drift) < .05f -> tr("Straight", "Прямо")
            drift < 0f -> tr("Left", "Влево")
            else -> tr("Right", "Вправо")
        }
        ControlSlider(tr("Direction", "Направление"), drift, -2.4f..2.4f, direction, finish) { value ->
            update { copy(wind = if (abs(value) < .05f) 0f else abs(value), direction = if (value < 0f) PI.toFloat() else 0f) }
        }
    }
}

@Composable private fun ControlSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>,
                                      display: String, finish: () -> Unit, change: (Float) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(display, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value.coerceIn(range), change, valueRange = range, onValueChangeFinished = finish)
    }
}

@Composable private fun effectName(kind: EffectKind) = when (kind) {
    EffectKind.SNOW -> tr("Snow", "Снег")
    EffectKind.RAIN -> tr("Rain", "Дождь")
    EffectKind.FOG -> tr("Fog", "Туман")
    EffectKind.STORM -> tr("Thunderstorm", "Гроза")
    EffectKind.SAKURA -> tr("Sakura", "Сакура")
    EffectKind.LEAVES -> tr("Falling leaves", "Листопад")
    EffectKind.EMBERS -> tr("Embers and ash", "Искры и пепел")
    EffectKind.SPACE -> tr("Space", "Космос")
    EffectKind.FIREFLIES -> tr("Fireflies", "Светлячки")
    EffectKind.POLLEN -> tr("Pollen", "Пыльца")
    EffectKind.BUBBLES -> tr("Bubbles", "Пузырьки")
    EffectKind.SAND -> tr("Sandstorm", "Песчаная буря")
    EffectKind.AURORA -> tr("Aurora", "Северное сияние")
    EffectKind.LIGHTS -> tr("Floating lights", "Плавающие огни")
    EffectKind.CLOUDS -> tr("Clouds", "Облака")
    EffectKind.SUNRAYS -> tr("Sun rays", "Солнечные лучи")
}
