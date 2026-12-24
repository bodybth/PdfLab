package com.pdflab.app.core

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class RecentFileItem(
    val id: String,
    val toolId: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val filePath: String,
    val createdAtMs: Long
)

private val Context.recentsDataStore: DataStore<Preferences> by preferencesDataStore(name = "pdflab_recents")

/**
 * Persists recent tool outputs in app-private filesDir/outputs/ (whitelisted in FileProvider)
 * with bounded retention so recent files remain openable and shareable after cache cleanup.
 */
class RecentsStore(
    private val dataStore: DataStore<Preferences>,
    private val outputsDir: File,
    private val maxItems: Int = DEFAULT_MAX_ITEMS
) {

    constructor(context: Context) : this(
        dataStore = context.applicationContext.recentsDataStore,
        outputsDir = File(context.applicationContext.filesDir, "outputs")
    )

    private object Keys {
        val RECENT_ENTRIES = stringPreferencesKey("recent_entries_v1")
    }

    val recentFiles: Flow<List<RecentFileItem>> = dataStore.data.map { prefs ->
        decodeEntries(prefs[Keys.RECENT_ENTRIES].orEmpty())
            .filter { entry -> File(entry.filePath).isFile }
    }

    suspend fun recordOutput(
        toolId: String,
        sourceFile: File,
        displayName: String,
        mimeType: String,
        nowMs: Long = System.currentTimeMillis()
    ): RecentFileItem? = withContext(Dispatchers.IO) {
        if (!sourceFile.isFile || sourceFile.length() <= 0L) return@withContext null
        outputsDir.mkdirs()

        val id = UUID.randomUUID().toString().replace("-", "").take(10)
        val safeName = sanitizeFileName(displayName.ifBlank { sourceFile.name })
        val persistedFile = File(outputsDir, "${id}_$safeName")

        sourceFile.inputStream().use { input ->
            persistedFile.outputStream().use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        }

        val entry = RecentFileItem(
            id = id,
            toolId = toolId,
            displayName = displayName.ifBlank { sourceFile.name },
            mimeType = mimeType.ifBlank { "application/octet-stream" },
            sizeBytes = persistedFile.length(),
            filePath = persistedFile.absolutePath,
            createdAtMs = nowMs
        )

        val evictedPaths = mutableListOf<String>()
        dataStore.edit { prefs ->
            val existing = decodeEntries(prefs[Keys.RECENT_ENTRIES].orEmpty())
                .filter { File(it.filePath).isFile }
            val updated = (listOf(entry) + existing)
            val kept = updated.take(maxItems)
            if (updated.size > maxItems) {
                updated.drop(maxItems).forEach { evictedPaths += it.filePath }
            }
            prefs[Keys.RECENT_ENTRIES] = encodeEntries(kept)
        }

        evictedPaths.forEach { path ->
            runCatching { File(path).delete() }
        }

        entry
    }

    suspend fun remove(id: String) = withContext(Dispatchers.IO) {
        var removedPath: String? = null
        dataStore.edit { prefs ->
            val existing = decodeEntries(prefs[Keys.RECENT_ENTRIES].orEmpty())
            removedPath = existing.firstOrNull { it.id == id }?.filePath
            val kept = existing.filterNot { it.id == id }
            prefs[Keys.RECENT_ENTRIES] = encodeEntries(kept)
        }
        removedPath?.let { path ->
            runCatching { File(path).delete() }
        }
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        dataStore.edit { prefs ->
            prefs[Keys.RECENT_ENTRIES] = ""
        }
        outputsDir.listFiles()?.forEach { file ->
            runCatching { file.delete() }
        }
    }

    companion object {
        const val DEFAULT_MAX_ITEMS = 20

        internal fun sanitizeFileName(name: String): String {
            val cleaned = name.replace(Regex("""[/\\:*?"<>|\r\n]+"""), "_").trim('.', ' ')
            return cleaned.ifBlank { "output" }.take(80)
        }

        internal fun encodeEntries(items: List<RecentFileItem>): String {
            return items.joinToString("\n") { item ->
                listOf(
                    escapeField(item.id),
                    escapeField(item.toolId),
                    escapeField(item.displayName),
                    escapeField(item.mimeType),
                    item.sizeBytes.toString(),
                    escapeField(item.filePath),
                    item.createdAtMs.toString()
                ).joinToString("|")
            }
        }

        internal fun decodeEntries(raw: String): List<RecentFileItem> {
            if (raw.isBlank()) return emptyList()
            return raw.lineSequence()
                .filter { it.isNotBlank() }
                .mapNotNull { line ->
                    val parts = splitEscaped(line)
                    if (parts.size != 7) return@mapNotNull null
                    val size = parts[4].toLongOrNull() ?: return@mapNotNull null
                    val created = parts[6].toLongOrNull() ?: 0L
                    RecentFileItem(
                        id = parts[0],
                        toolId = parts[1],
                        displayName = parts[2],
                        mimeType = parts[3],
                        sizeBytes = size,
                        filePath = parts[5],
                        createdAtMs = created
                    )
                }
                .toList()
        }

        private fun escapeField(value: String): String {
            val sb = StringBuilder(value.length)
            for (ch in value) {
                when (ch) {
                    '\\' -> sb.append("\\\\")
                    '|' -> sb.append("\\p")
                    '\n' -> sb.append("\\n")
                    '\r' -> sb.append("\\r")
                    else -> sb.append(ch)
                }
            }
            return sb.toString()
        }

        private fun splitEscaped(line: String): List<String> {
            val result = mutableListOf<String>()
            val current = StringBuilder()
            var escaped = false
            for (ch in line) {
                if (escaped) {
                    when (ch) {
                        '\\' -> current.append('\\')
                        'p' -> current.append('|')
                        'n' -> current.append('\n')
                        'r' -> current.append('\r')
                        else -> current.append(ch)
                    }
                    escaped = false
                } else {
                    when (ch) {
                        '\\' -> escaped = true
                        '|' -> {
                            result += current.toString()
                            current.clear()
                        }
                        else -> current.append(ch)
                    }
                }
            }
            result += current.toString()
            return result
        }
    }
}
