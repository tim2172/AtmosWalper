package com.atmos.engine.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.app.WallpaperManager
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.atmos.engine.catalog.CatalogRepository
import com.atmos.engine.catalog.SourcePage
import com.atmos.engine.catalog.WallpaperSize
import com.atmos.engine.core.*
import com.atmos.engine.presets.PresetStore
import com.atmos.engine.providers.ProviderError
import com.atmos.engine.settings.Preferences
import com.atmos.engine.settings.UserSettings
import com.atmos.engine.storage.ImageFiles
import com.atmos.engine.storage.PresetRecord
import com.atmos.engine.wallpaper.wallpaperComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class CatalogState(
    val items: List<CatalogImage> = emptyList(), val loading: Boolean = false,
    val next: Map<Source, Int> = emptyMap(), val failed: Set<Source> = emptySet(),
    val refreshedAt: Long? = null, val refreshing: Boolean = false,
) {
    val canLoadMore: Boolean get() = next.keys.any { it !in failed }
}

data class Notice(val en: String, val ru: String)

@OptIn(kotlinx.coroutines.FlowPreview::class)
class AtmosViewModel(private val app: Application) : AndroidViewModel(app) {
    private val repository = CatalogRepository(app)
    private val files = ImageFiles(app)
    private val presets = PresetStore(app)
    private val settings = UserSettings(app)
    val preferences = settings.flow.stateIn(viewModelScope, SharingStarted.Eagerly, Preferences())
    val active = presets.active.stateIn(viewModelScope, SharingStarted.Eagerly, Scene())
    val saved = presets.saved.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val favorites = repository.favorites.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val history = repository.history.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val downloads = repository.downloads.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val draft = MutableStateFlow(Scene(layers = emptyList()))
    val undoAvailable = MutableStateFlow(false)
    val notices = MutableSharedFlow<Notice>(extraBufferCapacity = 8)
    val downloading = MutableStateFlow(false)
    val installed = MutableStateFlow(isInstalled())
    internal val catalog = MutableStateFlow<Map<CatalogGroup, CatalogState>>(emptyMap())
    private val screenSize = MutableStateFlow<WallpaperSize?>(null)
    internal val wallpaperSize = screenSize.asStateFlow()
    private val catalogJobs = mutableMapOf<CatalogGroup, Job>()
    private var draftWrite: Job? = null
    private val undo = ArrayDeque<Scene>()
    private var gesture = false
    private var ready = false
    private var finishingInstall = false

    init {
        viewModelScope.launch {
            val previous = presets.savedDraft.first()
            if (undo.isEmpty()) draft.value = previous
            ready = true
            draft.drop(1).debounce(240).collect(presets::saveDraft)
        }
    }

    fun change(transform: (Scene) -> Scene) {
        val previous = draft.value
        val value = transform(previous).validated()
        if (previous == value) return
        if (!gesture) remember(previous)
        draft.value = value
    }

    fun beginGesture() { if (!gesture) { gesture = true; remember(draft.value) } }
    fun endGesture() { if (gesture) { gesture = false; flushDraft() } }

    private fun remember(scene: Scene) {
        if (undo.lastOrNull() != scene) undo.addLast(scene)
        if (undo.size > 30) undo.removeFirst()
        undoAvailable.value = undo.isNotEmpty()
    }

    fun undo() {
        val value = undo.removeLastOrNull() ?: return
        draft.value = value
        undoAvailable.value = undo.isNotEmpty()
    }

    fun flushDraft() {
        if (!ready) return
        draftWrite?.cancel()
        draftWrite = viewModelScope.launch { presets.saveDraft(draft.value) }
    }

    fun importPhoto(uri: Uri, keepEffects: Boolean, open: () -> Unit) = perform {
        val file = files.import(uri)
        change {
            it.copy(background = Backdrop(file = file), layers = if (keepEffects) it.layers else emptyList())
        }
        flushDraft(); open()
    }

    @SuppressLint("MissingPermission") // Checked before reading; also handle vendor-specific restrictions.
    internal fun importCurrentWallpaper(screen: Int, requestAccess: () -> Unit, open: () -> Unit) = perform {
        val manager = WallpaperManager.getInstance(app)
        val which = withContext(Dispatchers.IO) {
            if (screen == WallpaperManager.FLAG_LOCK && manager.getWallpaperId(screen) < 0) {
                WallpaperManager.FLAG_SYSTEM
            } else screen
        }
        val info = withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT >= 34) manager.getWallpaperInfo(which)
            else if (which == WallpaperManager.FLAG_SYSTEM) manager.wallpaperInfo else null
        }
        val scene = when {
            info?.component == wallpaperComponent(app) -> presets.active.first()
            info != null -> {
                notify("Android can't import a frame from another live wallpaper. Choose the original photo.",
                    "Android не отдаёт кадр чужих живых обоев. Выбери исходное фото.")
                return@perform
            }
            else -> {
                val hasAccess = if (Build.VERSION.SDK_INT >= 33) Environment.isExternalStorageManager()
                else app.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
                if (!hasAccess) {
                    requestAccess()
                    return@perform
                }
                val file = try {
                    withContext(Dispatchers.IO) {
                        manager.getWallpaperFile(which)?.let { descriptor ->
                            ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { files.persist(it) }
                        }
                    }
                } catch (_: SecurityException) { null }
                if (file == null) {
                    notify("The system did not provide a wallpaper image. Choose the original photo.",
                        "Система не отдала изображение обоев. Выбери исходное фото.")
                    return@perform
                }
                Scene(background = Backdrop(file = file), layers = emptyList())
            }
        }
        change { scene }
        flushDraft()
        open()
    }

    fun addEffect(kind: EffectKind) = change { scene ->
        if (scene.layers.none { it.kind == kind }) scene.copy(layers = scene.layers + defaultLayer(kind))
        else scene.copy(layers = scene.layers.map { if (it.kind == kind) it.copy(enabled = true) else it })
    }

    fun editEffect(kind: EffectKind, edit: Layer.() -> Layer) = change { scene ->
        scene.copy(layers = scene.layers.map { if (it.kind == kind) it.edit() else it })
    }

    fun open(record: PresetRecord) { change { presets.scene(record) } }
    fun save(name: String, id: String?, onSaved: (PresetRecord) -> Unit) = perform {
        onSaved(presets.save(name, draft.value, id))
        notify("Preset saved", "Пресет сохранён")
    }
    fun duplicate(record: PresetRecord) = perform { presets.save("${record.name} · 2", presets.scene(record)) }
    fun delete(record: PresetRecord) = perform { presets.delete(record) }

    fun export(uri: Uri, name: String, include: Boolean) = perform {
        presets.export(uri, name, draft.value, include)
        notify("Preset exported", "Пресет экспортирован")
    }

    fun importPreset(uri: Uri, open: (PresetRecord) -> Unit) = perform {
        val (name, scene) = presets.import(uri)
        val record = presets.save(name, scene)
        change { scene }; flushDraft(); open(record)
        notify("Preset imported", "Пресет импортирован")
    }

    fun updatePreferences(value: Preferences) = perform {
        settings.update(value)
        if (!value.automation && !value.weather) presets.clearAutomation()
        WallpaperAutomation.schedule(app, value)
    }

    fun prepareInstall(open: () -> Unit) = perform {
        if (finishingInstall) return@perform
        val manager = WallpaperManager.getInstance(app)
        if (!manager.isWallpaperSupported || !manager.isSetWallpaperAllowed) {
            notify("Android does not allow live wallpaper installation on this device.", "Android не разрешает установку обоев на этом устройстве.")
            return@perform
        }
        finishingInstall = true
        try { presets.stage(draft.value, isInstalled()); open() }
        catch (error: Exception) { finishingInstall = false; presets.cancelStaged(); throw error }
    }

    fun installResult(ok: Boolean) = perform {
        try {
            var nowInstalled = isInstalled()
            if (ok && !nowInstalled) {
                delay(350)
                nowInstalled = isInstalled()
            }
            if (ok || presets.wasInstalledWhenStaged() == false && nowInstalled) {
                presets.applyStaged()
                if (nowInstalled) notify("Atmos Engine is active", "Обои Atmos Engine активны")
                else notify("Android returned from setup. Check the selected screen in system wallpaper settings.",
                    "Android завершил настройку. Проверьте выбранный экран в системных настройках обоев.")
            } else presets.cancelStaged()
        } finally {
            finishingInstall = false
            refreshInstalled()
        }
    }

    fun refreshInstalled() { installed.value = isInstalled() }
    private fun isInstalled(): Boolean {
        val manager = WallpaperManager.getInstance(app)
        val component = wallpaperComponent(app)
        return runCatching {
            manager.wallpaperInfo?.component == component ||
                Build.VERSION.SDK_INT >= 34 && manager.getWallpaperInfo(WallpaperManager.FLAG_LOCK)?.component == component
        }.getOrDefault(false)
    }

    fun updateWallpaperSize(size: WallpaperSize) {
        if (screenSize.value == size) return
        screenSize.value = size
        catalogJobs.values.forEach { it.cancel() }
        catalogJobs.clear()
        catalog.value = emptyMap()
    }

    internal fun loadCatalog(group: CatalogGroup, refreshStale: Boolean) {
        val state = catalog.value[group] ?: CatalogState()
        val lastRefresh = state.refreshedAt
        if (!state.loading && (lastRefresh == null || refreshStale && SystemClock.elapsedRealtime() - lastRefresh >= 10 * 60_000)) {
            fetch(group, state, refresh = true)
        }
    }

    internal fun refreshCatalog(group: CatalogGroup) {
        val state = catalog.value[group] ?: CatalogState()
        if (!state.loading) fetch(group, state, refresh = true)
    }

    internal fun more(group: CatalogGroup, retry: Boolean = false) {
        val state = catalog.value[group] ?: return
        val pages = if (retry) state.next.filterKeys { it in state.failed } else state.next.filterKeys { it !in state.failed }
        if (!state.loading && pages.isNotEmpty()) fetch(group, state, refresh = false, firstPages = pages)
    }

    private fun fetch(group: CatalogGroup, previous: CatalogState, refresh: Boolean,
                      firstPages: Map<Source, Int> = group.queries.mapValues { 1 }) {
        val screen = screenSize.value ?: return
        val existing = if (refresh) emptyList() else previous.items
        val refreshedAt = if (refresh) SystemClock.elapsedRealtime() else previous.refreshedAt
        val pending = previous.copy(loading = true, refreshing = refresh)
        catalog.value += group to pending
        catalogJobs[group] = viewModelScope.launch {
            try {
                val next = if (refresh) firstPages.toMutableMap() else previous.next.toMutableMap()
                val failed = if (refresh) mutableSetOf() else previous.failed.toMutableSet()
                var requested = firstPages
                var items = existing
                for (attempt in 1..3) {
                    val pages = mutableMapOf<Source, SourcePage>()
                    repository.search(group.queries, screen, requested).collect { result ->
                        pages[result.source] = result
                        val lists = group.queries.keys.mapNotNull { pages[it]?.items }
                        val newItems = (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { index ->
                            lists.mapNotNull { it.getOrNull(index) }
                        }
                        items = (existing + newItems).distinctBy(CatalogRepository::identity)
                        if (items.isNotEmpty()) catalog.value += group to pending.copy(items = items)
                    }
                    for ((source, page) in requested) {
                        val result = pages.getValue(source)
                        failed.remove(source)
                        when {
                            result.failed -> failed.add(source)
                            result.more -> next[source] = page + 1
                            else -> next.remove(source)
                        }
                    }
                    requested = next.filterKeys { it in requested && it !in failed }
                    if (items.size > existing.size || requested.isEmpty()) break
                }
                catalog.value += group to if (refresh && items.isEmpty() && previous.items.isNotEmpty()) {
                    previous.copy(loading = false, refreshedAt = refreshedAt)
                } else {
                    CatalogState(items = items, next = next, failed = failed, refreshedAt = refreshedAt)
                }
            } catch (error: CancellationException) { throw error }
            catch (_: Exception) {
                catalog.value += group to previous.copy(
                    loading = false, refreshing = false, refreshedAt = refreshedAt,
                    next = if (refresh && previous.items.isEmpty()) firstPages else previous.next,
                    failed = previous.failed + firstPages.keys,
                )
            }
        }
    }

    fun view(image: CatalogImage) = perform { repository.viewed(image) }
    fun localImage(key: String?) = files.find(key)
    fun favorite(image: CatalogImage) = perform { repository.favorite(image) }

    fun download(image: CatalogImage, use: Boolean, open: () -> Unit) = perform {
        if (downloading.value) return@perform
        downloading.value = true
        try {
            val path = repository.download(image)
            if (use) {
                change { it.copy(background = Backdrop(file = path, attribution = image.attribution), layers = emptyList()) }
                flushDraft(); open()
            } else notify("Image saved in Atmos Engine", "Изображение сохранено в Atmos Engine")
        } finally { downloading.value = false }
    }

    fun notify(en: String, ru: String) { notices.tryEmit(Notice(en, ru)) }

    private fun perform(action: suspend () -> Unit) = viewModelScope.launch {
        try { action() } catch (error: CancellationException) { throw error }
        catch (error: Exception) {
            if (error is ProviderError && error.waitSeconds != null) notify("Service limited requests. Retry in ${error.waitSeconds} s.",
                "Источник ограничил запросы. Повторите через ${error.waitSeconds} с.")
            else notify("Could not complete the action${error.message?.let { ": $it" }.orEmpty()}",
                "Не удалось выполнить действие${error.message?.let { ": $it" }.orEmpty()}")
        }
    }
}
