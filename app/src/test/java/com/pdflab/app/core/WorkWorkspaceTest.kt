package com.pdflab.app.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

class WorkWorkspaceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun streamingCopyPreservesBytesAndReportsProgress() = runTest {
        val workspace = WorkWorkspace(File(tempFolder.root, "work"))
        val payload = ByteArray(256 * 1024) { (it % 251).toByte() }
        val output = ByteArrayOutputStream()
        val progressValues = mutableListOf<Float>()

        val copied = workspace.copyStreamCancellable(
            input = ByteArrayInputStream(payload),
            output = output,
            totalBytes = payload.size.toLong(),
            onProgress = { progressValues += it }
        )

        assertEquals(payload.size.toLong(), copied)
        assertArrayEquals(payload, output.toByteArray())
        assertTrue(progressValues.isNotEmpty())
        assertEquals(1f, progressValues.last(), 0.001f)
    }

    @Test
    fun uniqueFileNeverOverwritesOriginal() {
        val workspace = WorkWorkspace(File(tempFolder.root, "work"))
        val jobDir = workspace.createJobDir("test")
        val first = workspace.uniqueFile(jobDir, "report.pdf")
        first.writeText("original")

        val second = workspace.uniqueFile(jobDir, "report.pdf")
        second.writeText("copy")

        assertEquals("report.pdf", first.name)
        assertEquals("report_1.pdf", second.name)
        assertEquals("original", first.readText())
    }

    @Test
    fun cleanupStaleJobsDeletesOnlyExpiredDirs() {
        val root = File(tempFolder.root, "work")
        val workspace = WorkWorkspace(root)
        val oldDir = workspace.createJobDir("old")
        val freshDir = workspace.createJobDir("fresh")
        val now = 1_700_000_000_000L
        oldDir.setLastModified(now - 2 * 24 * 60 * 60 * 1000L)
        freshDir.setLastModified(now - 60_000L)

        workspace.cleanupStaleJobs(maxAgeMs = 24 * 60 * 60 * 1000L, nowMs = now)

        assertFalse(oldDir.exists())
        assertTrue(freshDir.exists())
    }

    @Test
    fun streamingCopyHonorsCancellation() = runTest {
        val workspace = WorkWorkspace(File(tempFolder.root, "work"))
        val payload = ByteArray(512 * 1024) { 1 }
        var cancelled = false
        val job = launch {
            try {
                workspace.copyStreamCancellable(
                    input = ByteArrayInputStream(payload),
                    output = ByteArrayOutputStream(),
                    totalBytes = payload.size.toLong()
                ) {
                    cancel("User cancelled")
                }
            } catch (_: CancellationException) {
                cancelled = true
            }
        }
        job.join()
        assertTrue(cancelled)
    }

    @Test
    fun cancelledLongJobImmediatelyCleansUpWorkingDirectory() {
        val workspace = WorkWorkspace(File(tempFolder.root, "work"))
        val jobDir = workspace.createJobDir("pdf_compress")
        val tempArtifact = File(jobDir, "partial.tmp").apply { writeText("partial-bytes") }
        assertTrue(jobDir.exists() && tempArtifact.exists())

        val token = LongJobRegistry.register(
            task = { _ -> LongJobResult(tempArtifact.absolutePath, "out.pdf", "application/pdf") },
            jobDir = jobDir,
            workspace = workspace
        )

        LongJobRegistry.cancelAndCleanup(token)

        assertFalse("Job directory must be deleted immediately on cancel", jobDir.exists())
        assertFalse(tempArtifact.exists())
    }
}
