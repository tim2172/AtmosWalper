package com.atmos.engine.catalog

import android.content.Context
import androidx.room.withTransaction
import com.atmos.engine.core.CatalogImage
import com.atmos.engine.core.Source
import com.atmos.engine.providers.ClevelandProvider
import com.atmos.engine.providers.CommonsProvider
import com.atmos.engine.providers.ImageNetwork
import com.atmos.engine.providers.LibraryOfCongressProvider
import com.atmos.engine.providers.MetProvider
import com.atmos.engine.providers.NasaProvider
import com.atmos.engine.providers.OpenverseProvider
import com.atmos.engine.providers.ProviderError
import com.atmos.engine.providers.PublicDomainReviewProvider
import com.atmos.engine.providers.WallhavenProvider
import com.atmos.engine.storage.AtmosDatabase
import com.atmos.engine.storage.ImageFiles
import com.atmos.engine.storage.ImageRecord
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class WallpaperSize(val width: Int, val height: Int) {
    fun retainedFraction(image: CatalogImage): Double {
        val across = image.width.toLong() * height
        val down = image.height.toLong() * width
        return minOf(across, down).toDouble() / maxOf(across, down)
    }

    fun fits(image: CatalogImage) = image.width >= width && image.height >= height &&
        image.height > image.width && retainedFraction(image) >= 0.55
}

data class SourcePage(
    val source: Source, val items: List<CatalogImage>, val more: Boolean, val failed: Boolean = false,
)

class CatalogRepository(context: Context) {
    private val database = AtmosDatabase.get(context)
    private val dao = database.dao()
    private val files = ImageFiles(context)
    private val providers = listOf(CommonsProvider(), OpenverseProvider(), NasaProvider(),
        ClevelandProvider(), OpenverseProvider(Source.RIJKSMUSEUM), WallhavenProvider(), MetProvider(),
        LibraryOfCongressProvider(), PublicDomainReviewProvider())
    private val searchSlots = Semaphore(6)
    val favorites = dao.favorites()
    val history = dao.history()
    val downloads = dao.downloads()

    fun search(queries: Map<Source, String>, screen: WallpaperSize, pages: Map<Source, Int>) = channelFlow {
        fun matching(images: List<CatalogImage>) = images.filter(screen::fits).distinctBy(::identity)

        for (provider in providers) {
            val source = provider.source
            val query = queries[source] ?: continue
            val page = pages[source] ?: continue
            launch(Dispatchers.IO) {
                val baseKey = "${source.name}||$query"
                val oldKey = if (source == Source.WALLHAVEN) "$baseKey|${screen.width}x${screen.height}" else baseKey
                val key = when (source) {
                    Source.OPENVERSE -> "$oldKey|tall-large"
                    Source.WALLHAVEN -> "$oldKey|newest"
                    else -> oldKey
                }
                var cacheKey = key
                var records = dao.cached(key, page)
                if (records.isEmpty() && key != oldKey) {
                    cacheKey = oldKey
                    records = dao.cached(oldKey, page)
                }
                val cached = matching(records.map(ImageRecord::image))
                if (cached.isNotEmpty()) send(SourcePage(source, cached, more = false))

                val result = try {
                    searchSlots.withPermit { provider.search(query, query, page, screen.width, screen.height) }
                } catch (error: CancellationException) { throw error }
                catch (_: Exception) {
                    val moreCached = dao.cached(cacheKey, page + 1).isNotEmpty()
                    send(SourcePage(source, cached, moreCached, failed = !moreCached))
                    return@launch
                }
                send(SourcePage(source, matching(result.images), result.more))
                database.writePage(key, page, result.images)
            }
        }
    }

    suspend fun viewed(image: CatalogImage) = database.withTransaction {
        dao.add(ImageRecord.from(image)); dao.viewed(image.id, System.currentTimeMillis())
    }

    suspend fun favorite(image: CatalogImage) = database.withTransaction {
        val same = dao.favoriteRecords().filter { identity(it.image()) == identity(image) }
        if (same.isEmpty()) { dao.add(ImageRecord.from(image)); dao.toggle(image.id) }
        else same.forEach { dao.toggle(it.id) }
    }

    suspend fun download(image: CatalogImage): String {
        val cached = dao.image(image.id)?.localFile
        if (cached != null && files.find(cached) != null) return cached
        val response = ImageNetwork.api.download(image.original)
        if (!response.isSuccessful) {
            response.errorBody()?.close()
            throw ProviderError(response.code())
        }
        val body = response.body() ?: throw IOException("Missing image")
        val key = body.use { files.persist(it.byteStream()) }
        database.withTransaction { dao.add(ImageRecord.from(image)); dao.downloaded(image.id, key) }
        return key
    }

    companion object {
        fun identity(image: CatalogImage): String {
            val parsed = image.original.toHttpUrlOrNull()
            if (parsed?.host == "upload.wikimedia.org" || parsed?.host == "thumb.wikimedia.org") {
                val segments = parsed.pathSegments
                val name = if ("thumb" in segments && segments.size > 1) segments[segments.lastIndex - 1] else segments.last()
                return "commons:${name.lowercase()}"
            }
            return parsed?.newBuilder()?.query(null)?.fragment(null)?.build()?.toString() ?: image.id
        }
    }
}
