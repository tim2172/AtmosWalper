package com.atmos.engine.app

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.atmos.engine.catalog.CatalogRepository
import com.atmos.engine.core.CatalogImage
import com.atmos.engine.core.Source
import com.atmos.engine.providers.catalogThumbnail
import com.atmos.engine.storage.ImageRecord
import kotlinx.coroutines.flow.first

private const val CATALOG_COLUMNS = 3
private const val PREFETCH_ITEMS = CATALOG_COLUMNS * 2

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun CatalogScreen(model: AtmosViewModel, open: (CatalogImage) -> Unit) {
    val groups by model.catalog.collectAsState()
    val screen by model.wallpaperSize.collectAsState()
    val aspect = screen?.let { it.width.toFloat() / it.height } ?: 0.5f
    var expanded by rememberSaveable { mutableStateOf<CatalogGroup?>(null) }
    androidx.activity.compose.BackHandler(expanded != null) { expanded = null }
    val shownGroups = expanded?.let(::listOf) ?: CatalogGroup.entries
    val scrollStates = rememberSaveableStateHolder()
    val refreshGroup = expanded ?: CatalogGroup.LATEST
    val refreshState = groups[refreshGroup]
    scrollStates.SaveableStateProvider(expanded?.name ?: "overview") {
        val gridState = rememberLazyGridState()
        val activeGroup = expanded
        if (activeGroup != null && refreshState != null && !refreshState.loading && refreshState.canLoadMore) {
            val imageCount = refreshState.items.size
            LaunchedEffect(activeGroup, refreshState.next, refreshState.failed, imageCount) {
                snapshotFlow {
                    // The header is at index 0; image indices run from 1 to imageCount.
                    val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
                    lastVisible != null && lastVisible >= imageCount - PREFETCH_ITEMS
                }.first { it }
                model.more(activeGroup)
            }
        }
        PullToRefreshBox(
            isRefreshing = refreshState?.let { it.refreshing && it.items.isNotEmpty() } == true,
            onRefresh = { model.refreshCatalog(refreshGroup) },
        ) {
            LazyVerticalGrid(GridCells.Fixed(CATALOG_COLUMNS), state = gridState,
                modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (group in shownGroups) {
                    val state = groups[group]
                    val images = state?.items.orEmpty()
                    item(key = group.name, span = { GridItemSpan(maxLineSpan) }) {
                        LaunchedEffect(screen, group) { model.loadCatalog(group, refreshStale = expanded == null) }
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (expanded != null) TextButton({ expanded = null }) { Text(tr("‹ Back", "‹ Назад")) }
                            Text(tr(group.en, group.ru), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                            if (expanded == null && (images.size > CATALOG_COLUMNS || state?.next?.isNotEmpty() == true)) {
                                TextButton({ expanded = group }) { Text(tr("All ›", "Все ›")) }
                            }
                        }
                    }
                    val visibleImages = if (expanded == null) images.take(CATALOG_COLUMNS) else images
                    items(visibleImages, key = { "${group.name}:${it.id}" }) { image ->
                        CatalogPreview(image, null, Modifier.fillMaxWidth().aspectRatio(aspect).clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer).clickable { open(image) }, ContentScale.Crop)
                    }
                    if (state == null || state.loading && (images.isEmpty() || expanded != null && !state.refreshing)) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(Modifier.fillMaxWidth().padding(14.dp), Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                            }
                        }
                    }
                    if (expanded != null && state != null && !state.loading && state.failed.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            TextButton({ model.more(group, retry = true) }, Modifier.fillMaxWidth()) {
                                Text(tr("Retry loading", "Повторить загрузку"))
                            }
                        }
                    } else if (expanded != null && state != null && !state.loading && state.next.isEmpty() && images.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(Modifier.fillMaxWidth().padding(14.dp), Alignment.Center) {
                                Text(tr("No more wallpapers", "Все обои загружены"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    if (state != null && !state.loading && images.isEmpty() && (expanded == null || state.next.isEmpty())) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            TextButton({ model.refreshCatalog(group) }) { Text(tr("Retry loading", "Повторить загрузку")) }
                        }
                    }
                }
            }
        }
    }
}

@Composable internal fun CatalogDetail(image: CatalogImage, model: AtmosViewModel, back: () -> Unit, use: () -> Unit) {
    val downloading by model.downloading.collectAsState()
    val favorites by model.favorites.collectAsState()
    val downloads by model.downloads.collectAsState()
    val isFavorite = favorites.any { CatalogRepository.identity(it.image()) == CatalogRepository.identity(image) }
    val local = model.localImage(downloads.firstOrNull { it.id == image.id }?.localFile)
    var fullscreen by rememberSaveable(image.id) { mutableStateOf(false) }
    val context = LocalContext.current
    LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { TextButton(back) { Text("‹  ${tr("Catalog", "Каталог")}") } }
        item {
            CatalogPreview(image, local, Modifier.fillMaxWidth().height(350.dp).clip(RoundedCornerShape(26.dp))
                .clickable { fullscreen = true })
        }
        item { Text(image.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold) }
        item {
            Button(onClick = { model.download(image, true, use) }, enabled = !downloading, modifier = Modifier.fillMaxWidth()) {
                if (downloading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                else Text(tr("Use as wallpaper background", "Выбрать фоном обоев"))
            }
        }
        item { Text(if (image.artist.isBlank()) tr("Author not specified", "Автор не указан") else "${tr("Author", "Автор")}: ${image.artist}") }
        item { Text("${tr("Source", "Источник")}: ${image.source.display}") }
        item {
            Text(if (image.source == Source.WALLHAVEN) tr("Rights remain with the original owners", "Права принадлежат авторам")
                else "${tr("License", "Лицензия")}: ${image.license}", style = MaterialTheme.typography.titleMedium)
        }
        item {
            TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(image.licenseUrl))) }) {
                Text(if (image.source == Source.WALLHAVEN) tr("Copyright information", "Об авторских правах")
                    else tr("Read license terms", "Открыть условия лицензии"))
            }
        }
        item { Text("${tr("Image size", "Размер изображения")}: ${image.width} × ${image.height}") }
        item { TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(image.landing))) }) {
            Text(tr("Open original source", "Открыть страницу оригинала"))
        } }
        item { HorizontalDivider() }
        if (local == null) item { androidx.compose.material3.FilledTonalButton(onClick = { model.download(image, false, use) }, enabled = !downloading, modifier = Modifier.fillMaxWidth()) { Text(tr("Save image", "Сохранить изображение")) } }
        item { TextButton(onClick = { model.favorite(image) }, modifier = Modifier.fillMaxWidth()) {
            Text(if (isFavorite) "♥  ${tr("Remove favorite", "Убрать из избранного")}" else "♡  ${tr("Add to favorites", "В избранное")}")
        } }
        item { Text(tr("Always check the source page for license and attribution terms.", "Проверяйте условия атрибуции и лицензии на странице источника."), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    if (fullscreen) androidx.compose.ui.window.Dialog({ fullscreen = false }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            CatalogPreview(image, local, Modifier.fillMaxSize())
            TextButton({ fullscreen = false }, Modifier.align(Alignment.TopStart).padding(16.dp)) { Text(tr("Close", "Закрыть")) }
        }
    }
}

@Composable internal fun FavoritesScreen(model: AtmosViewModel, open: (CatalogImage) -> Unit) {
    val favorites by model.favorites.collectAsState()
    val history by model.history.collectAsState()
    val downloads by model.downloads.collectAsState()
    var page by rememberSaveable { mutableIntStateOf(0) }
    val labels = listOf(tr("Favorites", "Избранное"), tr("History", "История"), tr("Downloads", "Загрузки"))
    val records = when (page) { 1 -> history; 2 -> downloads; else -> favorites }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text(tr("Favorites", "Избранное"), style = MaterialTheme.typography.headlineLarge) }
        item { androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(labels.size) { index -> FilterChip(page == index, { page = index }, label = { Text(labels[index]) }) }
        } }
        if (records.isEmpty()) item { Text(when (page) {
            1 -> tr("Viewed images will appear here.", "Здесь появятся просмотренные изображения.")
            2 -> tr("Downloaded images will appear here.", "Здесь появятся скачанные изображения.")
            else -> tr("Favorite images will appear here.", "Здесь появятся избранные изображения.")
        }) }
        items(records, key = { it.id }) { record -> ImageRow(record, model.localImage(record.localFile), open) }
    }
}

@Composable private fun ImageRow(record: ImageRecord, local: java.io.File?, open: (CatalogImage) -> Unit) {
    val image = remember(record) { record.image() }
    ElevatedCard(onClick = { open(image) }, Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(112.dp)) {
            CatalogPreview(image, local, Modifier.width(96.dp).fillMaxSize().clip(RoundedCornerShape(13.dp)))
            Column(Modifier.weight(1f).padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(record.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                Text("${record.source} · ${record.license}", maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                if (record.localFile != null) Text(tr("Downloaded", "Скачано"), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable private fun CatalogPreview(image: CatalogImage, local: java.io.File?, modifier: Modifier,
                                       scale: ContentScale = ContentScale.Fit) {
    val fast = remember(image) { catalogThumbnail(image) }
    var useFallback by remember(image.id, fast, local) { mutableStateOf(false) }
    val data = if (useFallback) image.thumbnail else local ?: fast
    Box(modifier) {
        AsyncImage(data, image.title, Modifier.matchParentSize(), contentScale = scale, onError = {
            if (image.thumbnail != image.original && (local != null || fast != image.thumbnail)) useFallback = true
        })
        if (image.source == Source.ESA_HUBBLE || image.source == Source.ESA_WEBB) {
            Text(image.artist, Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.72f)).padding(4.dp),
                color = Color.White, fontSize = 9.sp, lineHeight = 11.sp)
        }
    }
}

