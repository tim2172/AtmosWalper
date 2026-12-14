package com.atmos.engine.app

import android.Manifest
import android.app.Activity
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Point
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atmos.engine.catalog.WallpaperSize
import com.atmos.engine.core.*
import com.atmos.engine.settings.ThemeMode
import com.atmos.engine.storage.PresetRecord
import com.atmos.engine.wallpaper.wallpaperIntent

class MainActivity : ComponentActivity() {
    private val model by viewModels<AtmosViewModel>()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        updateWallpaperSize()
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        setContent { AtmosApp(model) }
    }
    override fun onResume() {
        super.onResume()
        updateWallpaperSize()
        model.refreshInstalled()
    }
    override fun onStop() { model.flushDraft(); super.onStop() }

    @Suppress("DEPRECATION")
    private fun updateWallpaperSize() {
        val size = if (Build.VERSION.SDK_INT >= 30) {
            val bounds = windowManager.maximumWindowMetrics.bounds
            Point(bounds.width(), bounds.height())
        } else {
            Point().also { windowManager.defaultDisplay.getRealSize(it) }
        }
        if (size.x > 0 && size.y > 0) {
            model.updateWallpaperSize(WallpaperSize(minOf(size.x, size.y), maxOf(size.x, size.y)))
        }
    }
}

private val night = darkColorScheme(primary = Color(0xffb2ceff), onPrimary = Color(0xff0b315c),
    primaryContainer = Color(0xff203c60), secondary = Color(0xffa5d7e5),
    background = Color(0xff101318), surface = Color(0xff101318), surfaceContainer = Color(0xff212832),
    surfaceContainerLow = Color(0xff191f28), onSurface = Color(0xffe4eaf4), onSurfaceVariant = Color(0xffbac5d5))
private val light = lightColorScheme(primary = Color(0xff254f83), secondary = Color(0xff376171),
    background = Color(0xfff7f9ff), surface = Color(0xfff7f9ff), surfaceContainer = Color(0xffe3eaf5))

@Composable private fun AtmosApp(model: AtmosViewModel) {
    val preferences by model.preferences.collectAsStateWithLifecycle()
    val draft by model.draft.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val theme = when (preferences.theme) {
        ThemeMode.DARK -> night
        ThemeMode.LIGHT -> light
        ThemeMode.AMOLED -> night.copy(background = Color.Black, surface = Color.Black, surfaceContainer = Color(0xff101215), surfaceContainerLow = Color(0xff090a0d))
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var editor by rememberSaveable { mutableStateOf(false) }
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    var previewEffect by rememberSaveable { mutableStateOf<EffectKind?>(null) }
    var presetId by rememberSaveable { mutableStateOf<String?>(null) }
    var presetName by rememberSaveable { mutableStateOf("Atmos") }
    var detail by remember { mutableStateOf<CatalogImage?>(null) }
    var chooseWallpaperScreen by rememberSaveable { mutableStateOf(false) }
    var askWallpaperAccess by rememberSaveable { mutableStateOf<Int?>(null) }
    var pendingWallpaperScreen by rememberSaveable { mutableStateOf<Int?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val russian = tr("en", "ru") == "ru"
    val screenState = rememberSaveableStateHolder()
    SideEffect {
        (context as? ComponentActivity)?.let { activity ->
            WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
                isAppearanceLightStatusBars = preferences.theme == ThemeMode.LIGHT && !fullscreen
                isAppearanceLightNavigationBars = preferences.theme == ThemeMode.LIGHT && !fullscreen
            }
        }
    }
    if (fullscreen) {
        DisposableEffect(context) {
            val activity = context as? ComponentActivity
            val controller = activity?.let { WindowCompat.getInsetsController(it.window, it.window.decorView) }
            val previousBehavior = controller?.systemBarsBehavior
            if (controller != null) {
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            }
            onDispose {
                if (controller != null && previousBehavior != null) {
                    controller.show(WindowInsetsCompat.Type.systemBars())
                    controller.systemBarsBehavior = previousBehavior
                }
            }
        }
    }
    val language by rememberUpdatedState(russian)
    LaunchedEffect(model) { model.notices.collect { snackbar.showSnackbar(if (language) it.ru else it.en) } }
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val replace = editor
        if (uri != null) model.importPhoto(uri, keepEffects = replace) {
            if (!replace) { presetId = null; presetName = "Atmos" }
            detail = null; editor = true
        }
    }
    val install = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        model.installResult(it.resultCode == Activity.RESULT_OK)
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.importPreset(uri) { record -> presetId = record.id; presetName = record.name; editor = true }
    }
    val json = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) model.export(uri, presetName, false)
    }
    val zip = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) model.export(uri, presetName, true)
    }
    val pickPhoto = { photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    val openEditor = { presetId = null; presetName = "Atmos"; editor = true }
    val importWallpaper: (Int) -> Unit = { screen ->
        model.importCurrentWallpaper(screen, requestAccess = { askWallpaperAccess = screen }, open = openEditor)
    }
    val wallpaperAccessResult: (Boolean) -> Unit = { granted ->
        val screen = pendingWallpaperScreen
        pendingWallpaperScreen = null
        if (granted && screen != null) importWallpaper(screen)
    }
    val allFilesAccess = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        wallpaperAccessResult(Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager())
    }
    val readImagesAccess = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), wallpaperAccessResult)
    val closeEditor = { screenState.removeState("editor"); editor = false }
    val openRecord: (PresetRecord) -> Unit = { presetId = it.id; presetName = it.name; model.open(it); editor = true }
    val openImage: (CatalogImage) -> Unit = { detail = it; model.view(it) }
    val installAction: () -> Unit = { model.prepareInstall { install.launch(wallpaperIntent(context)) } }
    val closePreview = { fullscreen = false; previewEffect = null }
    BackHandler(fullscreen || detail != null || editor || tab != 0) {
        when { fullscreen -> closePreview(); detail != null -> detail = null; editor -> closeEditor(); else -> tab = 0 }
    }

    MaterialTheme(colorScheme = theme) {
        if (fullscreen) {
            EditorPreview(model, draft, preferences.diagnostics, previewEffect, closePreview)
        } else Scaffold(snackbarHost = { SnackbarHost(snackbar) }, bottomBar = {
            if (!editor && detail == null) {
                val labels = listOf(tr("Home", "Главная"), tr("Catalog", "Каталог"),
                    tr("Favorites", "Избранное"), tr("Settings", "Настройки"))
                NavigationBar {
                    labels.forEachIndexed { i, label ->
                        NavigationBarItem(i == tab, { tab = i }, icon = { NavGlyph(i) }, label = { Text(label, maxLines = 1) },
                            alwaysShowLabel = true)
                    }
                }
            }
        }) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                val image = detail
                when {
                    image != null -> CatalogDetail(image, model, { detail = null }) {
                        detail = null
                        openEditor()
                    }
                    editor -> screenState.SaveableStateProvider("editor") {
                        Editor(model, draft, preferences.diagnostics, presetName, closeEditor, pickPhoto,
                            { fullscreen = true }, { effect -> previewEffect = effect; fullscreen = true }, installAction,
                            { name -> model.save(name, presetId) { record -> presetName = record.name; presetId = record.id } },
                            { include -> if (include) zip.launch("atmos-preset.zip") else json.launch("atmos-preset.json") })
                    }
                    tab == 0 -> Home(model, preferences.diagnostics, pickPhoto, { chooseWallpaperScreen = true },
                        openEditor, openRecord) { tab = 1 }
                    tab == 1 -> screenState.SaveableStateProvider("catalog") { CatalogScreen(model, openImage) }
                    tab == 2 -> FavoritesScreen(model, openImage)
                    else -> SettingsScreen(model, preferences, { import.launch(arrayOf("application/json", "application/zip", "application/octet-stream", "text/plain")) }, openRecord)
                }
            }
        }
        if (chooseWallpaperScreen) AlertDialog(
            onDismissRequest = { chooseWallpaperScreen = false },
            title = { Text(tr("Use current wallpaper", "Текущие обои")) },
            text = {
                Column {
                    DropdownMenuItem({ Text(tr("Home screen", "Главный экран")) }, {
                        chooseWallpaperScreen = false
                        importWallpaper(WallpaperManager.FLAG_SYSTEM)
                    })
                    DropdownMenuItem({ Text(tr("Lock screen", "Экран блокировки")) }, {
                        chooseWallpaperScreen = false
                        importWallpaper(WallpaperManager.FLAG_LOCK)
                    })
                }
            },
            confirmButton = { TextButton({ chooseWallpaperScreen = false }) { Text(tr("Cancel", "Отмена")) } },
        )
        askWallpaperAccess?.let { screen ->
            AlertDialog(
                onDismissRequest = { askWallpaperAccess = null },
                title = { Text(tr("Allow reading the current wallpaper", "Разрешить чтение текущих обоев")) },
                text = { Text(if (Build.VERSION.SDK_INT >= 33) tr(
                    "Android requires All files access to read the wallpaper. Atmos Engine uses it only to import the selected wallpaper. You can revoke it afterward.",
                    "Для чтения обоев Android требует «Доступ ко всем файлам». Atmos Engine использует его только для импорта выбранных обоев. После импорта доступ можно отключить.",
                ) else tr("Allow access to photos to import the wallpaper.", "Разреши доступ к фото, чтобы импортировать обои.")) },
                confirmButton = {
                    TextButton({
                        askWallpaperAccess = null
                        pendingWallpaperScreen = screen
                        if (Build.VERSION.SDK_INT >= 33) {
                            try {
                                allFilesAccess.launch(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                    Uri.fromParts("package", context.packageName, null)))
                            } catch (_: ActivityNotFoundException) {
                                pendingWallpaperScreen = null
                                model.notify("Permission settings are unavailable. Choose the original photo.",
                                    "Настройки доступа недоступны. Выбери исходное фото.")
                            }
                        } else readImagesAccess.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
                    }) { Text(tr("Continue", "Продолжить")) }
                },
                dismissButton = { TextButton({ askWallpaperAccess = null }) { Text(tr("Cancel", "Отмена")) } },
            )
        }
    }
}

@Composable private fun Home(model: AtmosViewModel, diagnostics: Boolean, pick: () -> Unit, current: () -> Unit, editor: () -> Unit,
                            open: (PresetRecord) -> Unit, catalog: () -> Unit) {
    val scene by model.active.collectAsStateWithLifecycle()
    val installed by model.installed.collectAsStateWithLifecycle()
    val saved by model.saved.collectAsStateWithLifecycle()
    val showPreview = rememberSaveable { mutableStateOf(false) }
    LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Text("Atmos Engine", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.SemiBold)
            Text(tr("Choose a photo, add effects, then set your wallpaper.", "Выберите фото, добавьте эффекты и установите обои."),
                style = MaterialTheme.typography.bodyMedium)
        }
        item { Button(pick, Modifier.fillMaxWidth()) { Text(tr("Choose photo", "Выбрать фото")) } }
        item { OutlinedButton(current, Modifier.fillMaxWidth()) { Text(tr("Use current wallpaper", "Текущие обои")) } }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(catalog, Modifier.weight(1f)) { Text(tr("Catalog", "Каталог")) }
                OutlinedButton(editor, Modifier.weight(1f)) { Text(tr("Open editor", "Редактор")) }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (installed) tr("Current live wallpaper", "Текущие живые обои") else tr("Quick preview", "Быстрый предпросмотр"),
                        Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { showPreview.value = !showPreview.value }) {
                        Text(if (showPreview.value) tr("Pause", "Пауза") else tr("Preview", "Просмотр"))
                    }
                }
                AnimatedVisibility(showPreview.value) {
                    LivePreview(scene, Modifier.fillMaxWidth().height(335.dp).clip(RoundedCornerShape(26.dp)), diagnostics)
                }
            }
        }
        if (saved.isNotEmpty()) item { Text(tr("Recent presets", "Недавние пресеты"), style = MaterialTheme.typography.titleLarge) }
        items(saved.take(5), key = { it.id }) { record ->
            ElevatedCard(onClick = { open(record) }, Modifier.fillMaxWidth()) { Text(record.name, Modifier.padding(16.dp)) }
        }
    }
}

