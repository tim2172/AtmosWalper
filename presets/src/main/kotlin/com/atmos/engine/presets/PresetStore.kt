package com.atmos.engine.presets

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.atmos.engine.core.Scene
import com.atmos.engine.core.sceneJson
import com.atmos.engine.core.validated
import com.atmos.engine.storage.AtmosDatabase
import com.atmos.engine.storage.ImageFiles
import com.atmos.engine.storage.PresetRecord
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

private val Context.sceneStore by preferencesDataStore("atmos_scenes")

class PresetStore(context: Context) {
    private val app = context.applicationContext
    private val files = ImageFiles(app)
    private val store = app.sceneStore
    private val dao = AtmosDatabase.get(app).dao()
    private val live = stringPreferencesKey("live")
    private val automated = stringPreferencesKey("automated_scene")
    private val candidate = stringPreferencesKey("installation_preview")
    private val wasInstalled = booleanPreferencesKey("installation_previous")
    private val draft = stringPreferencesKey("draft")
    val base = store.data.map { decode(it[live]) ?: Scene() }
    val active = store.data.map { decode(it[automated]) ?: decode(it[live]) ?: Scene() }
    val installationPreview = store.data.map { decode(it[candidate]) ?: decode(it[automated]) ?: decode(it[live]) ?: Scene() }
    val savedDraft = store.data.map { decode(it[draft]) ?: decode(it[live]) ?: Scene(layers = emptyList()) }
    val saved = dao.presets()

    suspend fun stage(scene: Scene, previous: Boolean) { store.edit { it[candidate] = encode(scene); it[wasInstalled] = previous } }
    suspend fun wasInstalledWhenStaged() = store.data.first()[wasInstalled]
    suspend fun applyStaged() { store.edit { preferences ->
        preferences[candidate]?.let {
            preferences[live] = it
            preferences.remove(automated)
        }
        preferences.remove(candidate)
        preferences.remove(wasInstalled)
    } }
    suspend fun cancelStaged() { store.edit { it.remove(candidate); it.remove(wasInstalled) } }
    suspend fun applyAutomation(baseScene: Scene, scene: Scene) { store.edit {
        if ((decode(it[live]) ?: Scene()) == baseScene && it[candidate] == null) it[automated] = encode(scene)
    } }
    suspend fun clearAutomation() { store.edit { it.remove(automated) } }
    suspend fun saveDraft(scene: Scene) { store.edit { it[draft] = encode(scene) } }

    suspend fun save(name: String, scene: Scene, id: String? = null): PresetRecord {
        val record = PresetRecord(id ?: UUID.randomUUID().toString(), name.trim().ifBlank { "Atmos" }.take(96), encode(scene), System.currentTimeMillis())
        dao.save(record)
        return record
    }
    suspend fun delete(record: PresetRecord) = dao.delete(record.id)
    suspend fun get(id: String) = dao.preset(id)?.let(::scene)
    fun scene(record: PresetRecord) = decode(record.scene) ?: Scene()

    suspend fun export(uri: Uri, name: String, scene: Scene, includeImage: Boolean) = withContext(Dispatchers.IO) {
        val photo = if (includeImage) files.find(scene.background.file) else null
        val portable = scene.copy(background = scene.background.copy(file = null, depthMap = null, surfaceMask = null))
        val manifest = buildJsonObject {
            put("version", 1)
            put("name", name.take(96))
            put("scene", sceneJson.encodeToJsonElement(Scene.serializer(), portable))
            if (photo != null) put("asset", "background.image")
        }.toString().toByteArray(Charsets.UTF_8)
        requireNotNull(app.contentResolver.openOutputStream(uri, "wt")).use { output ->
            if (includeImage) ZipOutputStream(output.buffered()).use { archive ->
                archive.putNextEntry(ZipEntry("preset.json")); archive.write(manifest); archive.closeEntry()
                if (photo != null) {
                    archive.putNextEntry(ZipEntry("background.image"))
                    photo.inputStream().use { it.copyTo(archive) }
                    archive.closeEntry()
                }
            } else output.write(manifest)
        }
    }

    suspend fun import(uri: Uri): Pair<String, Scene> = withContext(Dispatchers.IO) {
        requireNotNull(app.contentResolver.openInputStream(uri)).buffered().use { input ->
            input.mark(4)
            val zip = input.read() == 'P'.code && input.read() == 'K'.code
            input.reset()
            if (!zip) return@withContext parse(input.readManifest()).let { it.first to it.second }
            ZipInputStream(input).use { archive ->
                require(archive.nextEntry?.name == "preset.json") { "Missing preset.json" }
                val (name, scene, hasPhoto) = parse(archive.readManifest())
                archive.closeEntry()
                val image = if (hasPhoto) {
                    require(archive.nextEntry?.name == "background.image") { "Missing background.image" }
                    files.persist(archive)
                } else null
                name to scene.copy(background = scene.background.copy(file = image))
            }
        }
    }

    private fun parse(data: String): Triple<String, Scene, Boolean> {
        val root = sceneJson.parseToJsonElement(data).jsonObject
        require(root["version"]?.jsonPrimitive?.intOrNull == 1) { "Unsupported preset version" }
        val scene = sceneJson.decodeFromJsonElement(Scene.serializer(), requireNotNull(root["scene"])).validated()
        return Triple(root["name"]?.jsonPrimitive?.content?.take(96) ?: "Atmos",
            scene.copy(background = scene.background.copy(file = null, depthMap = null, surfaceMask = null)),
            root["asset"] == JsonPrimitive("background.image"))
    }

    private fun java.io.InputStream.readManifest(): String {
        val result = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val size = read(buffer)
            if (size < 0) break
            require(result.size() + size <= 256 * 1024) { "Preset exceeds 256 KB" }
            result.write(buffer, 0, size)
        }
        return result.toString(Charsets.UTF_8.name())
    }

    private fun encode(scene: Scene) = sceneJson.encodeToString(Scene.serializer(), scene.validated())
    private fun decode(value: String?): Scene? = value?.let {
        runCatching { sceneJson.decodeFromString(Scene.serializer(), it).validated() }.getOrNull()
    }
}
