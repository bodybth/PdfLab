package com.pdflab.app.core

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.MessageDigest

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

private val Context.pdfLabDataStore: DataStore<Preferences> by preferencesDataStore(name = "pdflab_prefs")

class PreferencesStore(private val dataStore: DataStore<Preferences>) {

    constructor(context: Context) : this(context.applicationContext.pdfLabDataStore)

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val FAVORITE_TOOLS = stringSetPreferencesKey("favorite_tools")
        val PDF_LAST_PAGES = stringPreferencesKey("pdf_last_pages_v1")
        val VIEWER_NIGHT_MODE = booleanPreferencesKey("viewer_night_mode")
        val VIEWER_KEEP_SCREEN_ON = booleanPreferencesKey("viewer_keep_screen_on")
    }

    val themeMode: Flow<ThemeMode> = dataStore.data.map { prefs ->
        when (prefs[Keys.THEME_MODE]) {
            ThemeMode.LIGHT.name -> ThemeMode.LIGHT
            ThemeMode.DARK.name -> ThemeMode.DARK
            else -> ThemeMode.SYSTEM
        }
    }

    val favoriteToolIds: Flow<Set<String>> = dataStore.data.map { prefs ->
        prefs[Keys.FAVORITE_TOOLS].orEmpty()
    }

    val lastReadPages: Flow<Map<String, Int>> = dataStore.data.map { prefs ->
        decodePageMap(prefs[Keys.PDF_LAST_PAGES].orEmpty())
    }

    val viewerNightMode: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[Keys.VIEWER_NIGHT_MODE] ?: false
    }

    val viewerKeepScreenOn: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[Keys.VIEWER_KEEP_SCREEN_ON] ?: false
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.name
        }
    }

    suspend fun cycleThemeMode(current: ThemeMode) {
        val next = when (current) {
            ThemeMode.SYSTEM -> ThemeMode.LIGHT
            ThemeMode.LIGHT -> ThemeMode.DARK
            ThemeMode.DARK -> ThemeMode.SYSTEM
        }
        setThemeMode(next)
    }

    suspend fun toggleFavorite(toolId: String) {
        dataStore.edit { prefs ->
            val current = prefs[Keys.FAVORITE_TOOLS].orEmpty()
            prefs[Keys.FAVORITE_TOOLS] = if (toolId in current) {
                current - toolId
            } else {
                current + toolId
            }
        }
    }

    suspend fun saveLastReadPage(docKey: String, pageIndex: Int) {
        if (docKey.isBlank()) return
        val safePage = pageIndex.coerceAtLeast(0)
        dataStore.edit { prefs ->
            val map = LinkedHashMap(decodePageMap(prefs[Keys.PDF_LAST_PAGES].orEmpty()))
            // Refresh recency by removing and re-inserting at the end
            map.remove(docKey)
            map[docKey] = safePage
            while (map.size > MAX_REMEMBERED_DOCS) {
                val oldestKey = map.keys.firstOrNull() ?: break
                map.remove(oldestKey)
            }
            prefs[Keys.PDF_LAST_PAGES] = encodePageMap(map)
        }
    }

    suspend fun getLastReadPage(docKey: String): Int {
        if (docKey.isBlank()) return 0
        return lastReadPages.first()[docKey] ?: 0
    }

    suspend fun setViewerNightMode(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.VIEWER_NIGHT_MODE] = enabled
        }
    }

    suspend fun setViewerKeepScreenOn(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.VIEWER_KEEP_SCREEN_ON] = enabled
        }
    }

    companion object {
        private const val MAX_REMEMBERED_DOCS = 100

        /**
         * Stable short hash key for any document URI or local file path.
         */
        fun documentKeyFor(identifier: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(identifier.toByteArray(Charsets.UTF_8))
            return digest.take(12).joinToString("") { "%02x".format(it) }
        }

        private fun encodePageMap(map: Map<String, Int>): String =
            map.entries.joinToString("\n") { (k, v) -> "$k=$v" }

        private fun decodePageMap(raw: String): Map<String, Int> {
            if (raw.isBlank()) return emptyMap()
            val out = LinkedHashMap<String, Int>()
            for (line in raw.lineSequence()) {
                val idx = line.indexOf('=')
                if (idx <= 0 || idx >= line.lastIndex) continue
                val key = line.substring(0, idx)
                val page = line.substring(idx + 1).toIntOrNull() ?: continue
                if (page >= 0) out[key] = page
            }
            return out
        }
    }
}
