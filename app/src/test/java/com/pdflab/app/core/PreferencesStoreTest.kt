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
}
