package com.pdflab.app.core

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PreferencesStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun themeAndFavoritesPersistRoundTrip() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { File(tempFolder.root, "test_prefs.preferences_pb") }
        )
        val store = PreferencesStore(dataStore)

        assertEquals(ThemeMode.SYSTEM, store.themeMode.first())
        store.cycleThemeMode(ThemeMode.SYSTEM)
        assertEquals(ThemeMode.LIGHT, store.themeMode.first())
        store.cycleThemeMode(ThemeMode.LIGHT)
        assertEquals(ThemeMode.DARK, store.themeMode.first())

        store.toggleFavorite("pdf_merge")
        assertTrue("pdf_merge" in store.favoriteToolIds.first())
        store.toggleFavorite("pdf_merge")
        assertTrue(store.favoriteToolIds.first().isEmpty())
    }

    @Test
    fun lastReadPagePersistenceAndViewerTogglesRoundTrip() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { File(tempFolder.root, "viewer_prefs.preferences_pb") }
        )
        val store = PreferencesStore(dataStore)

        val keyA = PreferencesStore.documentKeyFor("content://docs/report_a.pdf")
        val keyB = PreferencesStore.documentKeyFor("content://docs/report_b.pdf")

        assertEquals(0, store.getLastReadPage(keyA))
        store.saveLastReadPage(keyA, 14)
        store.saveLastReadPage(keyB, 3)

        assertEquals(14, store.getLastReadPage(keyA))
        assertEquals(3, store.getLastReadPage(keyB))

        // Updating page overwrites cleanly
        store.saveLastReadPage(keyA, 22)
        assertEquals(22, store.getLastReadPage(keyA))

        // Viewer toggles persist
        assertEquals(false, store.viewerNightMode.first())
        assertEquals(false, store.viewerKeepScreenOn.first())
        store.setViewerNightMode(true)
        store.setViewerKeepScreenOn(true)
        assertEquals(true, store.viewerNightMode.first())
        assertEquals(true, store.viewerKeepScreenOn.first())
    }

    @Test
    fun scanExportPreferencesPersistRoundTrip() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { File(tempFolder.root, "scan_prefs.preferences_pb") }
        )
        val store = PreferencesStore(dataStore)

        // Verify clean defaults
        val defaults = store.scanExportPreferences.first()
        assertEquals(com.pdflab.app.engine.pdf.PdfPageSize.FIT_IMAGE, defaults.pageSize)
        assertEquals(com.pdflab.app.engine.pdf.ScanQualityPreset.HIGH, defaults.quality)
        assertEquals(com.pdflab.app.engine.pdf.ScanLayoutMode.SINGLE_PAGE, defaults.layoutMode)
        assertEquals(false, defaults.searchableOcr)

        // Save custom export preferences and verify round-trip
        val updated = ScanExportPreferences(
            pageSize = com.pdflab.app.engine.pdf.PdfPageSize.A4,
            quality = com.pdflab.app.engine.pdf.ScanQualityPreset.COMPACT,
            layoutMode = com.pdflab.app.engine.pdf.ScanLayoutMode.TWO_IN_ONE,
            searchableOcr = true
        )
        store.saveScanExportPreferences(updated)
        assertEquals(updated, store.scanExportPreferences.first())
    }
}
