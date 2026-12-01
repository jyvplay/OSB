// SPDX-License-Identifier: Apache-2.0
package dev.fusion.shell

import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.fusion.backup.*
import dev.fusion.notes.NoteFiles
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Real MediaStore encrypted round-trip -> inspect -> explicit saved-note comparison -> actual UI.
 * Not DocumentsUI selection, MainActivity lifecycle coverage or a target-device restore drill. */
class R179BackupComparisonDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @Test fun explicitComparisonShowsAllFourPartitionsAndForgetsReport() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val dir = File(app.cacheDir, "r179-comparison-${java.util.UUID.randomUUID()}").apply { mkdirs() }
        val ctx = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = File(dir, "files").apply { mkdirs() }
            override fun getCacheDir(): File = File(dir, "cache").apply { mkdirs() }
        }
        val target = requireNotNull(app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "r179-${java.util.UUID.randomUUID()}.fsb")
            put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }))
        try {
            val notes = NoteFiles(ctx.filesDir.resolve("notes").toPath())
            notes.save("identical", "same α", null)
            val changed = notes.save("changed", "one", null)
            val removed = notes.save("archived", "archive only", null)
            val engine = BackupEngine(ctx)
            engine.export(target, "comparison password".toCharArray()).getOrThrow()
            val inspected = engine.inspect(target, "comparison password".toCharArray()).getOrThrow()
            notes.save("changed", "two", changed.revision)
            notes.delete("archived", removed.revision)
            notes.save("local", "device only", null)
            val before = notes.exportSaved()
            compose.setContent {
                var inspection: BackupInspection? by remember { mutableStateOf(inspected) }
                var comparison: BackupComparison? by remember { mutableStateOf(null) }
                var busy by remember { mutableStateOf(false) }
                val scope = rememberCoroutineScope()
                BackupScreen("Actual isolated test archive verified.", onExport = { it.fill('\u0000'); fail("No export in read-only UI") },
                    onRestore = { it.fill('\u0000'); fail("No restore in read-only UI") }, writesAllowed = false,
                    inspection = inspection, comparison = comparison, busy = busy,
                    onForgetInspection = { inspection = null; comparison = null },
                    onCompareSaved = {
                        assertFalse(busy); busy = true
                        scope.launch { try { comparison = engine.compare(inspected).getOrThrow() } finally { busy = false } }
                    })
            }
            compose.onNodeWithTag("backup-comparison-summary").assertDoesNotExist()
            compose.onNodeWithTag("backup-compare").performScrollTo().performClick()
            compose.waitUntil(15000) { compose.onAllNodesWithTag("backup-comparison-summary").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("backup-comparison-summary").assertTextContains("1 identical, 1 different, 1 archive-only, 1 device-only", substring = true)
            compose.onNodeWithTag("backup-comparison-open").performScrollTo().performClick()
            compose.onNodeWithTag("backup-comparison-filter").performTextReplacement("changed")
            compose.onNodeWithTag("backup-comparison-filter").performImeAction()
            compose.onNodeWithTag("backup-comparison-changed").performScrollTo().assertTextContains("Different", substring = true)
            compose.onNodeWithTag("backup-comparison-category").performScrollTo().performClick() // identical only
            compose.onNodeWithTag("backup-comparison-empty").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Close comparison").performClick()
            compose.onNodeWithTag("backup-forget").performScrollTo().performClick()
            compose.onNodeWithTag("backup-comparison-summary").assertDoesNotExist()
            compose.onNodeWithTag("backup-review").assertDoesNotExist()
            assertEquals(before, notes.exportSaved())
        } finally {
            app.contentResolver.delete(target, null, null)
            dir.deleteRecursively() // only this test's fresh fixture
        }
    }
}
