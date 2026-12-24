package com.pdflab.app.core

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RecentsStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun recordPersistEvictRemoveAndClearRecents() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { File(tempFolder.root, "recents.preferences_pb") }
        )
        val outputsDir = File(tempFolder.root, "outputs")
        val store = RecentsStore(dataStore = dataStore, outputsDir = outputsDir, maxItems = 3)

        val srcDir = File(tempFolder.root, "src").apply { mkdirs() }
        val f1 = File(srcDir, "one.pdf").apply { writeText("PDF-1") }
        val f2 = File(srcDir, "تقرير|نهائي.pdf").apply { writeText("PDF-2-ARABIC") }
        val f3 = File(srcDir, "three.png").apply { writeText("PNG-3") }
        val f4 = File(srcDir, "four.zip").apply { writeText("ZIP-4") }

        val r1 = store.recordOutput("pdf_merge", f1, "one.pdf", "application/pdf", nowMs = 100L)
        val r2 = store.recordOutput("pdf_sign", f2, "تقرير|نهائي.pdf", "application/pdf", nowMs = 200L)
        val r3 = store.recordOutput("img_convert", f3, "three.png", "image/png", nowMs = 300L)
        assertNotNull(r1)
        assertNotNull(r2)
        assertNotNull(r3)

        // Delete original source files — persisted copies in outputsDir must survive
        f1.delete()
        f2.delete()
        f3.delete()

        val listBeforeEvict = store.recentFiles.first()
        assertEquals(3, listBeforeEvict.size)
        assertEquals("three.png", listBeforeEvict[0].displayName)
        assertEquals("تقرير|نهائي.pdf", listBeforeEvict[1].displayName)
        assertEquals("one.pdf", listBeforeEvict[2].displayName)
        assertTrue(File(r1!!.filePath).isFile)

        // Adding a 4th item evicts the oldest (r1) and deletes its persisted copy
        store.recordOutput("conv_zip_create", f4, "four.zip", "application/zip", nowMs = 400L)
        val listAfterEvict = store.recentFiles.first()
        assertEquals(3, listAfterEvict.size)
        assertEquals("four.zip", listAfterEvict[0].displayName)
        assertFalse("Oldest evicted recent file should be deleted from disk", File(r1.filePath).exists())

        // Manually removing an entry deletes its persisted file
        store.remove(r2!!.id)
        assertFalse(File(r2.filePath).exists())
        assertEquals(2, store.recentFiles.first().size)

        // If a persisted file disappears externally, Flow filters it out cleanly
        assertTrue(File(r3!!.filePath).delete())
        assertEquals(1, store.recentFiles.first().size)

        // Clear all removes everything
        store.clearAll()
        assertTrue(store.recentFiles.first().isEmpty())
        assertTrue(outputsDir.listFiles().orEmpty().isEmpty())
    }
}
