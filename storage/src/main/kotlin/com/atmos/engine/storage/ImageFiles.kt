package com.atmos.engine.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.AtomicFile
import com.atmos.engine.core.isImageKey
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ImageFiles(context: Context) {
    private val resolver = context.applicationContext.contentResolver
    private val folder = File(context.applicationContext.filesDir, "wallpaper_images").apply { mkdirs() }

    fun find(key: String?): File? = key?.takeIf(::isImageKey)?.let { File(folder, it) }?.takeIf { it.isFile }

    suspend fun import(uri: Uri): String = withContext(Dispatchers.IO) {
        requireNotNull(resolver.openInputStream(uri)) { "Unable to open image" }.use { persist(it) }
    }

    suspend fun persist(input: InputStream): String = withContext(Dispatchers.IO) {
        val temporary = File.createTempFile("image-", ".part", folder)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            temporary.outputStream().buffered().use { output ->
                val buffer = ByteArray(65536)
                var size = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    size += read
                    require(size <= 120L * 1024 * 1024) { "Image exceeds 120 MB" }
                    digest.update(buffer, 0, read)
                    output.write(buffer, 0, read)
                }
                require(size > 0) { "Empty image" }
            }
            val key = digest.digest().joinToString("") { "%02x".format(it) } + ".image"
            val destination = File(folder, key)
            if (!destination.exists()) {
                val sample = decode(temporary, 96)
                sample.recycle()
                synchronized(lock) {
                    if (!destination.exists() && !temporary.renameTo(destination)) {
                        val atomic = AtomicFile(destination)
                        val output = atomic.startWrite()
                        try {
                            temporary.inputStream().use { it.copyTo(output) }
                            atomic.finishWrite(output)
                        } catch (error: Throwable) {
                            atomic.failWrite(output)
                            throw error
                        }
                    }
                }
            }
            key
        } finally { temporary.delete() }
    }

    fun decode(file: File, limit: Int): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
        val size = info.size
        val edge = max(size.width, size.height)
        if (edge > limit) {
            val scale = limit.toFloat() / edge
            decoder.setTargetSize((size.width * scale).roundToInt().coerceAtLeast(1), (size.height * scale).roundToInt().coerceAtLeast(1))
        }
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }
    private companion object { val lock = Any() }
}
