package com.pdflab.app.core

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.pdflab.app.engine.pdf.PdfPageSize
import com.pdflab.app.engine.pdf.ScanLayoutMode
import com.pdflab.app.engine.pdf.ScanQualityPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.MessageDigest

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

data class ScanExportPreferences(
    val pageSize: PdfPageSize = PdfPageSize.FIT_IMAGE,
    val quality: ScanQualityPreset = ScanQualityPreset.HIGH,
    val layoutMode: ScanLayoutMode = ScanLayoutMode.SINGLE_PAGE,
    val searchableOcr: Boolean = false
)

private val Context.pdfLabDataStore: DataStore<Preferences> by preferencesDataStore(name = "pdflab_prefs")

class PreferencesStore(private val dataStore: DataStore<Preferences>) {

    constructor(context: Context) : this(context.applicationContext.pdfLabDataStore)

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val FAVORITE_TOOLS = stringSetPreferencesKey("favorite_tools")
        val PDF_LAST_PAGES = stringPreferencesKey("pdf_last_pages_v1")
        val VIEWER_NIGHT_MODE = booleanPreferencesKey("viewer_night_mode")
        val VIEWER_KEEP_SCREEN_ON = booleanPreferencesKey("viewer_keep_screen_on")
        val SCAN_PAGE_SIZE = stringPreferencesKey("scan_export_page_size")
        val SCAN_QUALITY = stringPreferencesKey("scan_export_quality")
        val SCAN_LAYOUT_MODE = stringPreferencesKey("scan_export_layout_mode")
        val SCAN_SEARCHABLE_OCR = booleanPreferencesKey("scan_export_searchable_ocr")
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

    val scanExportPreferences: Flow<ScanExportPreferences> = dataStore.data.map { prefs ->
        val pageSize = prefs[Keys.SCAN_PAGE_SIZE]?.let { raw ->
            runCatching { PdfPageSize.valueOf(raw) }.getOrNull()
        } ?: PdfPageSize.FIT_IMAGE
        val quality = prefs[Keys.SCAN_QUALITY]?.let { raw ->
            runCatching { ScanQualityPreset.valueOf(raw) }.getOrNull()
        } ?: ScanQualityPreset.HIGH
        val layoutMode = prefs[Keys.SCAN_LAYOUT_MODE]?.let { raw ->
            runCatching { ScanLayoutMode.valueOf(raw) }.getOrNull()
        } ?: ScanLayoutMode.SINGLE_PAGE
        val searchableOcr = prefs[Keys.SCAN_SEARCHABLE_OCR] ?: false
        ScanExportPreferences(
            pageSize = pageSize,
            quality = quality,
            layoutMode = layoutMode,
            searchableOcr = searchableOcr
        )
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

    suspend fun saveScanExportPreferences(exportPrefs: ScanExportPreferences) {
        dataStore.edit { prefs ->
            prefs[Keys.SCAN_PAGE_SIZE] = exportPrefs.pageSize.name
            prefs[Keys.SCAN_QUALITY] = exportPrefs.quality.name
            prefs[Keys.SCAN_LAYOUT_MODE] = exportPrefs.layoutMode.name
            prefs[Keys.SCAN_SEARCHABLE_OCR] = exportPrefs.searchableOcr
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
