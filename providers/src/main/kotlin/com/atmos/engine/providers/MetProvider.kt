package com.atmos.engine.providers

import com.atmos.engine.core.CatalogImage
import com.atmos.engine.core.Source
import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class MetProvider : ImageProvider {
    override val source = Source.MET

    override suspend fun search(query: String, category: String, page: Int): ProviderPage {
        val offset = (page - 1) * PAGE_SIZE
        val result = ImageNetwork.request("$API/v1.1/search", mapOf(
            "q" to query, "hasImages" to "true", "isPublicDomain" to "true",
            "offset" to "$offset", "limit" to "$PAGE_SIZE",
        ))
        val ids = result.optJSONArray("objectIDs")
        val items = (0 until (ids?.length() ?: 0)).mapNotNull { index -> ids?.optInt(index)?.takeIf { it > 0 } }
        val images = items.chunked(4).flatMap { batch ->
            coroutineScope { batch.map { id -> async { artwork(id, category) } }.awaitAll().filterNotNull() }
        }
        return ProviderPage(images, items.isNotEmpty() && offset + items.size < result.optInt("total"))
    }

    private suspend fun artwork(id: Int, category: String): CatalogImage? = try {
        val item = ImageNetwork.request("$API/v1/objects/$id", emptyMap())
        val original = imageUrl(item.optString("primaryImage"))
        val thumbnail = imageUrl(item.optString("primaryImageSmall"))
        if (!item.optBoolean("isPublicDomain") || original == null || thumbnail == null) null
        else imageBounds(original)?.let { size ->
            CatalogImage("${source.name}:$id", item.optString("title").ifBlank { "$id" },
                item.optString("artistDisplayName"), source, "CC0 1.0", "https://creativecommons.org/publicdomain/zero/1.0/",
                "https://www.metmuseum.org/art/collection/search/$id", original, size.outWidth, size.outHeight, thumbnail, category)
        }
    } catch (_: IOException) {
        null
    }

    private fun imageUrl(value: String) = value.toHttpUrlOrNull()?.takeIf {
        it.isHttps && it.host == "images.metmuseum.org" && it.username.isEmpty() && it.password.isEmpty()
    }?.toString()

    private companion object {
        const val API = "https://collectionapi.metmuseum.org/public/collection"
        const val PAGE_SIZE = 12
    }
}
