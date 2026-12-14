package com.atmos.engine.providers

import android.graphics.BitmapFactory
import android.text.Html
import com.atmos.engine.core.CatalogImage
import com.atmos.engine.core.Source
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import retrofit2.Retrofit
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.QueryMap
import retrofit2.http.Streaming
import retrofit2.http.Url

interface ImageProvider {
    val source: Source
    suspend fun search(query: String, category: String, page: Int): ProviderPage
    suspend fun search(query: String, category: String, page: Int, width: Int, height: Int): ProviderPage =
        search(query, category, page)
}

data class ProviderPage(val images: List<CatalogImage>, val more: Boolean)
class ProviderError(val status: Int, val waitSeconds: Long? = null) : IOException("HTTP $status")

interface ImageApi {
    @Streaming @GET suspend fun document(@Url url: String, @QueryMap query: Map<String, String>): retrofit2.Response<ResponseBody>
    @Streaming @GET suspend fun download(@Url url: String): retrofit2.Response<ResponseBody>
    @Streaming @GET suspend fun imageHeader(@Url url: String, @Header("Range") range: String): retrofit2.Response<ResponseBody>
}

object ImageNetwork {
    private val cooldowns = ConcurrentHashMap<String, Long>()
    val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS)
        .followSslRedirects(false)
        .addInterceptor { chain ->
            val request = chain.request()
            chain.proceed(request.newBuilder().header("User-Agent", "AtmosEngine/1.0 (Android live wallpaper catalog)").build())
        }.build()
    val api: ImageApi = Retrofit.Builder().baseUrl("https://commons.wikimedia.org/").client(client).build().create(ImageApi::class.java)
    internal val searchApi: ImageApi = Retrofit.Builder().baseUrl("https://commons.wikimedia.org/")
        .client(client.newBuilder().callTimeout(9, TimeUnit.SECONDS).build()).build().create(ImageApi::class.java)

    suspend fun request(url: String, query: Map<String, String>): JSONObject = JSONObject(document(url, query))

    internal suspend fun document(url: String, query: Map<String, String> = emptyMap()): String {
        val host = url.toHttpUrlOrNull()?.host.orEmpty()
        val cooldown = cooldowns[host] ?: 0L
        val now = System.currentTimeMillis()
        if (cooldown > now) throw ProviderError(429, (cooldown - now) / 1000 + 1)
        val response = searchApi.document(url, query)
        if (!response.isSuccessful) {
            response.errorBody()?.close()
            val retry = response.headers()["Retry-After"]?.toLongOrNull()?.coerceIn(1L, 86400L)
            if (response.code() == 429 || retry != null) cooldowns[host] = now + (retry ?: 60) * 1000L
            throw ProviderError(response.code(), retry)
        }
        return requireNotNull(response.body()).use { body ->
            withContext(Dispatchers.IO) {
                val input = body.source()
                if (input.request(2_097_153L)) throw IOException("Catalog document exceeds 2 MB")
                input.readString(body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8)
            }
        }
    }
}

internal suspend fun imageBounds(url: String): BitmapFactory.Options? {
    // Some archives publish scan sizes rather than the dimensions of their downloadable JPEGs.
    val headerBytes = 65_536L
    val response = ImageNetwork.searchApi.imageHeader(url, "bytes=0-${headerBytes - 1}")
    if (!response.isSuccessful) {
        response.errorBody()?.close()
        return null
    }
    return response.body()?.use { body ->
        withContext(Dispatchers.IO) {
            val buffer = Buffer()
            val input = body.source()
            while (buffer.size < headerBytes && input.read(buffer, headerBytes - buffer.size) != -1L) { }
            val bytes = buffer.readByteArray()
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            options.takeIf { it.outWidth > 0 && it.outHeight > 0 }
        }
    }
}

private const val PAGE = 24
private const val NASA_POLICY = "https://www.nasa.gov/nasa-brand-center/images-and-media/"

class WallhavenProvider : ImageProvider {
    override val source = Source.WALLHAVEN

    override suspend fun search(query: String, category: String, page: Int): ProviderPage =
        search(query, category, page, 0, 0)

    override suspend fun search(query: String, category: String, page: Int, width: Int, height: Int): ProviderPage {
        val parameters = mutableMapOf(
            "page" to "$page", "categories" to if (query == "anime") "010" else "111", "purity" to "100",
            "ratios" to "portrait", "sorting" to "date_added", "order" to "desc",
        )
        if (query.isNotBlank()) parameters["q"] = query
        if (width > 0 && height > 0) parameters["atleast"] = "${width}x${height}"
        val root = ImageNetwork.request("https://wallhaven.cc/api/v1/search", parameters)
        val images = root.optJSONArray("data").objects().mapNotNull { item ->
            if (item.optString("purity") != "sfw") return@mapNotNull null
            val id = item.text("id")
            val pageUrl = item.text("url")
            val thumbnail = item.optJSONObject("thumbs")?.text("large").orEmpty()
            if (thumbnail.https() == null) return@mapNotNull null
            // Wallhaven's API doesn't provide an author or a license for the image.
            catalog(id, "Wallhaven · $id", "", source, "Rights retained by original owners",
                "https://wallhaven.cc/about#Copyright", pageUrl, item.text("path"),
                item.optInt("dimension_x"), item.optInt("dimension_y"), thumbnail, category)
        }
        return ProviderPage(images, page < (root.optJSONObject("meta")?.optInt("last_page") ?: 0))
    }
}

class CommonsProvider : ImageProvider {
    override val source = Source.COMMONS
    override suspend fun search(query: String, category: String, page: Int): ProviderPage {
        val root = ImageNetwork.request("https://commons.wikimedia.org/w/api.php", mapOf(
            "action" to "query", "generator" to "search", "gsrnamespace" to "6", "gsrsearch" to "$query filetype:bitmap",
            "gsrlimit" to "$PAGE", "gsroffset" to "${(page - 1) * PAGE}", "prop" to "imageinfo", "iilimit" to "1",
            "iiprop" to "url|size|extmetadata", "iiurlwidth" to "500",
            "iiextmetadatafilter" to "License|LicenseShortName|LicenseUrl|Artist|Attribution|Restrictions|ObjectName",
            "format" to "json", "formatversion" to "2",
        ))
        if (root.has("error")) throw IOException(root.optJSONObject("error")?.optString("code") ?: "Commons API error")
        val items = root.optJSONObject("query")?.optJSONArray("pages").objects().sortedBy { it.optInt("index") }
        val images = items.mapNotNull { item ->
            val info = item.optJSONArray("imageinfo")?.optJSONObject(0) ?: return@mapNotNull null
            val meta = info.optJSONObject("extmetadata") ?: return@mapNotNull null
            fun field(key: String) = meta.optJSONObject(key)?.optString("value").orEmpty()
            val label = field("LicenseShortName")
            val licenseUrl = field("LicenseUrl").https() ?: creativeCommons(field("License"))
            val publicDomain = field("License").startsWith("pd") || label.equals("Public domain", true)
            if (!publicDomain && licenseUrl?.let(::allowedCreativeCommons) != true || field("Restrictions").isNotBlank()) return@mapNotNull null
            val title = field("ObjectName").plain().ifBlank { item.optString("title").removePrefix("File:") }
            val artist = field("Attribution").ifBlank { field("Artist") }.plain()
            catalog(item.optString("pageid"), title, artist, source, label.ifBlank { "Public domain" },
                licenseUrl ?: "https://creativecommons.org/publicdomain/mark/1.0/", info.optString("descriptionurl"),
                info.optString("url"), info.optInt("width"), info.optInt("height"), info.optString("thumburl"), category)
        }
        return ProviderPage(images, root.optJSONObject("continue")?.has("gsroffset") == true)
    }
}

class OpenverseProvider(override val source: Source = Source.OPENVERSE) : ImageProvider {
    override suspend fun search(query: String, category: String, page: Int): ProviderPage {
        if (page > 20) return ProviderPage(emptyList(), false)
        val parameters = mutableMapOf(
            "q" to query, "page" to "$page", "page_size" to "20", "license" to "cc0,pdm,by,by-sa",
            "aspect_ratio" to "tall", "size" to "large",
        )
        if (source == Source.RIJKSMUSEUM) parameters["source"] = "rijksmuseum"
        val root = ImageNetwork.request("https://api.openverse.org/v1/images/", parameters)
        val images = root.optJSONArray("results").objects().mapNotNull { item ->
            if (source == Source.RIJKSMUSEUM && item.optString("source") != "rijksmuseum") return@mapNotNull null
            val licenseUrl = item.optString("license_url").https()?.takeIf(::allowedCreativeCommons) ?: return@mapNotNull null
            val title = item.text("title").plain()
            val creator = item.text("creator").plain()
            val original = item.optString("url")
            val imageUrl = if (source == Source.RIJKSMUSEUM) rijksImage(original)?.toString() ?: original else original
            catalog(item.optString("id"), title, creator,
                source, listOf(item.optString("license").uppercase(Locale.ROOT), item.optString("license_version"))
                    .joinToString(" ").trim(), licenseUrl, item.optString("foreign_landing_url"), imageUrl,
                item.optInt("width"), item.optInt("height"), item.optString("thumbnail"), category)
        }
        return ProviderPage(images, page < minOf(root.optInt("page_count"), 20))
    }
}

class ClevelandProvider : ImageProvider {
    override val source = Source.CLEVELAND

    override suspend fun search(query: String, category: String, page: Int): ProviderPage {
        val root = ImageNetwork.request("https://openaccess-api.clevelandart.org/api/artworks/", mapOf(
            "q" to query, "cc0" to "1", "has_image" to "1", "limit" to "$PAGE", "skip" to "${(page - 1) * PAGE}",
        ))
        val images = root.optJSONArray("data").objects().mapNotNull { item ->
            if (item.optString("share_license_status") != "CC0") return@mapNotNull null
            val variants = item.optJSONObject("images") ?: return@mapNotNull null
            // The full museum scan is TIFF; the print JPEG is the largest Android-compatible copy.
            val print = variants.optJSONObject("print") ?: return@mapNotNull null
            val artist = item.optJSONArray("creators").objects().mapNotNull { it.text("description").takeIf(String::isNotBlank) }
                .joinToString().ifBlank { item.text("culture") }
            catalog(item.text("id"), item.text("title"), artist, source, "CC0 1.0",
                "https://creativecommons.org/publicdomain/zero/1.0/", item.text("url"), print.text("url"),
                print.optInt("width"), print.optInt("height"), variants.optJSONObject("web")?.text("url").orEmpty(), category)
        }
        return ProviderPage(images, page * PAGE < (root.optJSONObject("info")?.optInt("total") ?: 0))
    }
}

class NasaProvider : ImageProvider {
    override val source = Source.NASA
    override suspend fun search(query: String, category: String, page: Int): ProviderPage {
        val root = ImageNetwork.request("https://images-api.nasa.gov/search", mapOf(
            "q" to query, "media_type" to "image", "page" to "$page", "page_size" to "$PAGE",
        )).getJSONObject("collection")
        val images = root.optJSONArray("items").objects().mapNotNull { item ->
            val info = item.optJSONArray("data")?.optJSONObject(0) ?: return@mapNotNull null
            val explicitCreator = info.optString("secondary_creator").trim()
            val description = info.optString("description")
            val id = info.optString("nasa_id")
            val crewPhoto = id.startsWith("iss", ignoreCase = true) && info.optString("center") == "JSC" &&
                description.contains("International Space Station", ignoreCase = true) && description.contains("Expedition", ignoreCase = true)
            val creator = explicitCreator.ifBlank { if (crewPhoto) "NASA/JSC" else "" }
            // The API has no per-item license field. Keep explicit NASA-only credits and exclude flagged third-party material.
            if (!nasaCredit.matches(creator) || rightsNotice.containsMatchIn(description)) return@mapNotNull null
            if (!nasaId.matches(id)) return@mapNotNull null
            val links = item.optJSONArray("links").objects()
            val original = links.firstOrNull { it.optString("rel") == "canonical" } ?: return@mapNotNull null
            val thumbnail = links.firstOrNull { it.optString("rel") == "preview" }
            catalog(id, info.optString("title"), creator, source, "NASA media usage guidelines", NASA_POLICY,
                "https://images.nasa.gov/details/$id", original.optString("href"), original.optInt("width"),
                original.optInt("height"), thumbnail?.optString("href").orEmpty(), category)
        }
        return ProviderPage(images, page * PAGE < (root.optJSONObject("metadata")?.optInt("total_hits", 0) ?: 0))
    }

    private companion object {
        val nasaCredit = Regex("NASA(?:[ /-]+(?:GSFC|JSC|KSC|GRC|LARC|ARC|MSFC|HQ))?", RegexOption.IGNORE_CASE)
        val nasaId = Regex("[a-zA-Z0-9_.-]{1,100}")
        val rightsNotice = Regex("©|copyright|all rights reserved|courtesy of (?!NASA)|used with permission", RegexOption.IGNORE_CASE)
    }
}

internal fun catalog(id: String, title: String, artist: String, source: Source, license: String, licenseUrl: String,
                    landing: String, original: String, w: Int, h: Int, thumbnail: String, category: String): CatalogImage? {
    if (id.isBlank() || w <= 0 || h <= 0) return null
    val image = original.https() ?: return null
    val url = landing.https() ?: return null
    return CatalogImage("${source.name}:$id", title.ifBlank { id }, artist, source, license, licenseUrl,
        url, image, w, h, thumbnail.https() ?: image, category)
}

fun catalogThumbnail(image: CatalogImage): String {
    val original = image.original.toHttpUrlOrNull() ?: return image.thumbnail
    val parts = original.pathSegments
    if (original.host == "upload.wikimedia.org" && parts.size == 5 && parts.take(2) == listOf("wikipedia", "commons") &&
        parts.last().substringAfterLast('.').lowercase(Locale.ROOT) in setOf("jpg", "jpeg", "png", "webp") && image.width > 500) {
        val path = original.encodedPath.removePrefix("/wikipedia/commons/")
        return "https://upload.wikimedia.org/wikipedia/commons/thumb/$path/500px-${path.substringAfterLast('/')}"
    }
    if (image.source == Source.RIJKSMUSEUM || image.landing.toHttpUrlOrNull()?.host == "www.rijksmuseum.nl") {
        rijksImage(image.original)?.let { url ->
            val path = url.encodedPath
            if (path.endsWith("=s0")) return url.newBuilder().encodedPath(path.removeSuffix("=s0") + "=w500").build().toString()
        }
    }
    return image.thumbnail
}

private val rijksImageHost = Regex("lh[1-6]\\.(?:ggpht\\.com|googleusercontent\\.com)")
private fun rijksImage(url: String) = url.toHttpUrlOrNull()?.takeIf {
    rijksImageHost.matches(it.host) && it.username.isEmpty() && it.password.isEmpty()
}?.newBuilder()?.scheme("https")?.build()

internal fun JSONObject.text(key: String) = if (isNull(key)) "" else optString(key)
internal fun String.https(): String? = toHttpUrlOrNull()?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() }?.toString()
internal fun String.plain() = Html.fromHtml(this, Html.FROM_HTML_MODE_LEGACY).toString().trim()
internal fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull(::optJSONObject)
private fun creativeCommons(code: String): String? {
    val license = Regex("cc-(by(?:-sa)?)-(\\d\\.\\d)").matchEntire(code)
    if (license != null) return "https://creativecommons.org/licenses/${license.groupValues[1]}/${license.groupValues[2]}/"
    return if (code == "cc-zero" || code == "cc0") "https://creativecommons.org/publicdomain/zero/1.0/" else null
}

private fun allowedCreativeCommons(url: String): Boolean {
    val parsed = url.toHttpUrlOrNull() ?: return false
    return parsed.host == "creativecommons.org" &&
        (parsed.encodedPath.startsWith("/licenses/by/") || parsed.encodedPath.startsWith("/licenses/by-sa/") ||
            parsed.encodedPath.startsWith("/publicdomain/zero/") || parsed.encodedPath.startsWith("/publicdomain/mark/"))
}
