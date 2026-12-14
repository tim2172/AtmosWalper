package com.atmos.engine.providers

import com.atmos.engine.core.CatalogImage
import com.atmos.engine.core.Source
import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okhttp3.HttpUrl.Companion.toHttpUrl

class LibraryOfCongressProvider : ImageProvider {
    override val source = Source.LIBRARY_OF_CONGRESS

    override suspend fun search(query: String, category: String, page: Int): ProviderPage {
        val collection = "$SITE/free-to-use/$query/"
        val root = ImageNetwork.request(collection, mapOf("fo" to "json"))
        val items = root.optJSONObject("content")?.optJSONArray("components").objects()
            .flatMap { it.optJSONArray("masonry_gallery").objects() }
            .flatMap { it.optJSONArray("items").objects() }
            .distinctBy { it.text("link") }
        val offset = (page - 1) * PAGE_SIZE
        val images = coroutineScope {
            items.drop(offset).take(PAGE_SIZE).map { item ->
                async {
                    val (series, number) = resource.matchEntire(item.text("link"))?.destructured ?: return@async null
                    val folder = if (series == "cph") {
                        if (!cphNumber.matches(number)) return@async null
                        val prefix = number.take(2)
                        (1..3).joinToString(":") { digits -> prefix + number.drop(2).take(digits).padEnd(5, '0') }
                    } else {
                        if (!scanNumber.matches(number)) return@async null
                        number.dropLast(2) + "00"
                    }
                    val thumbnail = SITE.toHttpUrl().resolve(item.text("image"))?.takeIf {
                        it.host == "www.loc.gov" && it.encodedPath.startsWith("/static/portals/free-to-use/")
                    } ?: return@async null
                    val original = "$IIIF/master:pnp:$series:$folder:${number}u/full/!4000,4000/0/default.jpg"
                    val bounds = try { imageBounds(original) } catch (_: IOException) { null } ?: return@async null
                    catalog("$series.$number", item.text("title").plain(), "", source, "Free to Use and Reuse",
                        collection, "$SITE/resource/$series.$number/", original, bounds.outWidth, bounds.outHeight,
                        thumbnail.toString(), category)
                }
            }.awaitAll().filterNotNull()
        }
        return ProviderPage(images, offset + PAGE_SIZE < items.size)
    }

    private companion object {
        const val SITE = "https://www.loc.gov"
        const val IIIF = "https://tile.loc.gov/image-services/iiif"
        const val PAGE_SIZE = 6
        val resource = Regex("""/resource/(cph|ppmsca|jpd|ds)\.([\w]+)/""")
        val cphNumber = Regex("""\d[a-z]\d{5}""")
        val scanNumber = Regex("""\d{5}""")
    }
}

class PublicDomainReviewProvider : ImageProvider {
    override val source = Source.PUBLIC_DOMAIN_REVIEW

    override suspend fun search(query: String, category: String, page: Int): ProviderPage {
        val (author, plates) = when (query) {
            "alpine-architecture" -> "Bruno Taut" to Regex("""alpine-architecture-\d{5}\.jpg""")
            "book-of-flower-studies" -> "Master of Claude de France" to Regex("""DP-18128-\d{3}\.jpg""")
            else -> return ProviderPage(emptyList(), false)
        }
        val landing = "https://publicdomainreview.org/collection/$query/"
        val article = ImageNetwork.document(landing)
        if (!article.contains(">PD Worldwide</a>") || !article.contains(">No Additional Rights</a>")) {
            return ProviderPage(emptyList(), false)
        }
        val title = imageTitle.find(article)?.groupValues?.get(1)?.plain() ?: return ProviderPage(emptyList(), false)
        val images = asset.findAll(article).map { it.groupValues[1] }.distinct()
            .filter { it.substringBefore('/') == query && plates.matches(it.substringAfter('/')) }.toList()
        val offset = (page - 1) * PAGE_SIZE
        val results: List<CatalogImage> = coroutineScope {
            images.drop(offset).take(PAGE_SIZE).map { path ->
                async {
                    val original = "$CDN/collections/$path"
                    val bounds = try { imageBounds(original) } catch (_: IOException) { null } ?: return@async null
                    catalog(path, title, author, source, "Public domain",
                        "https://creativecommons.org/publicdomain/mark/1.0/", landing, original,
                        bounds.outWidth, bounds.outHeight, "$original?width=500", category)
                }
            }.awaitAll().filterNotNull()
        }
        return ProviderPage(results, offset + PAGE_SIZE < images.size)
    }

    private companion object {
        const val CDN = "https://pdr-assets.b-cdn.net"
        const val PAGE_SIZE = 8
        val imageTitle = Regex("""<meta[^>]+property="og:title"\s+content="([^"]+)"""")
        val asset = Regex("""https://pdr-assets\.b-cdn\.net/+collections/([\w./%+-]+\.(?:jpg|jpeg|png|webp))(?=["?\s,])""", RegexOption.IGNORE_CASE)
    }
}
