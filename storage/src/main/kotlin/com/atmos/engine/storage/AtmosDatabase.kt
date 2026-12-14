package com.atmos.engine.storage

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.withTransaction
import com.atmos.engine.core.CatalogImage
import com.atmos.engine.core.Source
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "images", indices = [Index("favorite"), Index("viewedAt")])
data class ImageRecord(
    @PrimaryKey val id: String, val title: String, val artist: String, val source: String,
    val license: String, val licenseUrl: String, val landing: String, val original: String,
    val width: Int, val height: Int, val thumbnail: String, val category: String,
    val favorite: Boolean = false, val viewedAt: Long = 0, val localFile: String? = null,
) {
    fun image(): CatalogImage {
        val provider = Source.valueOf(source)
        val creator = if (provider == Source.OPENVERSE && artist == "null") "" else artist
        val imageTitle = if (provider == Source.OPENVERSE && title == "null") id.substringAfter(':') else title
        return CatalogImage(id, imageTitle, creator, provider, license, licenseUrl,
            landing, original, width, height, thumbnail, category)
    }

    companion object {
        fun from(image: CatalogImage) = ImageRecord(image.id, image.title, image.artist, image.source.name,
            image.license, image.licenseUrl, image.landing, image.original, image.width, image.height,
            image.thumbnail, image.category)
    }
}

@Entity(tableName = "catalog_pages", primaryKeys = ["request", "page", "position"])
data class CatalogSlot(val request: String, val page: Int, val position: Int, val imageId: String, val storedAt: Long)

@Entity(tableName = "presets")
data class PresetRecord(@PrimaryKey val id: String, val name: String, val scene: String, val updatedAt: Long)

@Dao interface AtmosDao {
    @Query("SELECT * FROM images WHERE favorite = 1 ORDER BY viewedAt DESC, title")
    fun favorites(): Flow<List<ImageRecord>>
    @Query("SELECT * FROM images WHERE favorite = 1")
    suspend fun favoriteRecords(): List<ImageRecord>
    @Query("SELECT * FROM images WHERE viewedAt > 0 ORDER BY viewedAt DESC LIMIT 120")
    fun history(): Flow<List<ImageRecord>>
    @Query("SELECT * FROM images WHERE localFile IS NOT NULL ORDER BY viewedAt DESC, title")
    fun downloads(): Flow<List<ImageRecord>>
    @Query("SELECT * FROM images WHERE id = :id") suspend fun image(id: String): ImageRecord?
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun add(image: ImageRecord)
    @Query("UPDATE images SET favorite = NOT favorite WHERE id = :id") suspend fun toggle(id: String)
    @Query("UPDATE images SET viewedAt = :time WHERE id = :id") suspend fun viewed(id: String, time: Long)
    @Query("UPDATE images SET localFile = :file WHERE id = :id") suspend fun downloaded(id: String, file: String)
    @Query("SELECT images.* FROM catalog_pages JOIN images ON images.id = catalog_pages.imageId WHERE request = :request AND page = :page ORDER BY position")
    suspend fun cached(request: String, page: Int): List<ImageRecord>
    @Query("DELETE FROM catalog_pages WHERE request = :request AND page = :page") suspend fun clearPage(request: String, page: Int)
    @Query("DELETE FROM catalog_pages WHERE storedAt < :time") suspend fun expire(time: Long)
    @Query("DELETE FROM images WHERE favorite = 0 AND localFile IS NULL AND id NOT IN (SELECT imageId FROM catalog_pages) AND id NOT IN (SELECT id FROM images WHERE viewedAt > 0 ORDER BY viewedAt DESC LIMIT 120)")
    suspend fun trimImages()
    @Insert suspend fun addSlots(slots: List<CatalogSlot>)
    @Query("SELECT * FROM presets ORDER BY updatedAt DESC") fun presets(): Flow<List<PresetRecord>>
    @Query("SELECT * FROM presets WHERE id = :id") suspend fun preset(id: String): PresetRecord?
    @Upsert suspend fun save(preset: PresetRecord)
    @Query("DELETE FROM presets WHERE id = :id") suspend fun delete(id: String)
}

@Database(entities = [ImageRecord::class, CatalogSlot::class, PresetRecord::class], version = 1, exportSchema = false)
abstract class AtmosDatabase : RoomDatabase() {
    abstract fun dao(): AtmosDao

    suspend fun writePage(request: String, page: Int, images: List<CatalogImage>) = withTransaction {
        val dao = dao()
        val now = System.currentTimeMillis()
        images.forEach { dao.add(ImageRecord.from(it)) }
        dao.clearPage(request, page)
        dao.addSlots(images.mapIndexed { position, image -> CatalogSlot(request, page, position, image.id, now) })
        dao.expire(now - 14L * 24 * 60 * 60 * 1000)
        dao.trimImages()
    }

    companion object {
        @Volatile private var instance: AtmosDatabase? = null
        fun get(context: Context): AtmosDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AtmosDatabase::class.java, "atmos.db")
                .build().also { instance = it }
        }
    }
}
