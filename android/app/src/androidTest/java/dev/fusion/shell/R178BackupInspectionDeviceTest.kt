// SPDX-License-Identifier: Apache-2.0
package dev.fusion.shell

import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.fusion.backup.BackupEngine
import dev.fusion.backup.BackupInspection
import dev.fusion.backup.BackupScreen
import dev.fusion.notes.NoteFiles
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Actual provider + adapter + authenticated reader + Compose UI. Does NOT exercise DocumentsUI
 * selection or MainActivity's lifecycle/generation check. No device pass inferred from compilation. */
class R178BackupInspectionDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun hideIme() {
        compose.runOnUiThread {
            val ime = compose.activity.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
            ime.hideSoftInputFromWindow(compose.activity.window.decorView.windowToken, 0)
        }
        compose.waitForIdle()
    }

    @Test fun realProviderInspectionFiltersPreviewsAndForgetsWithoutSavedNoteWrites() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val dir = File(app.cacheDir, "r178-reader-${java.util.UUID.randomUUID()}").apply { mkdirs() }
        val isolated = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = File(dir, "files").apply { mkdirs() }
            override fun getCacheDir(): File = File(dir, "cache").apply { mkdirs() }
        }
        var uri: Uri? = null
        try {
            val notes = NoteFiles(isolated.filesDir.resolve("notes").toPath())
            repeat(14) { index -> notes.save("note${index.toString().padStart(2, '0')}",
                if (index == 0) "Actual provider α\n\u202ehidden\u0000" else "x".repeat(5000), null) }
            val before = notes.exportSaved()
            val target = requireNotNull(app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, "r178-${java.util.UUID.randomUUID()}.fsb")
                put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }))
            uri = target
            val engine = BackupEngine(isolated)
            engine.export(target, "reader password".toCharArray()).getOrThrow()
            val result = engine.inspect(target, "reader password".toCharArray()).getOrThrow()
            assertEquals(14, result.verification.fileCount)
            assertTrue(engine.inspect(target, "wrong password".toCharArray()).isFailure)
            compose.setContent {
                var inspection: BackupInspection? by remember { mutableStateOf(result) }
                BackupScreen("Actual selected test archive verified.",
                    onExport = { it.fill('\u0000'); fail("Read-only UI invoked export") },
                    onRestore = { it.fill('\u0000'); fail("Read-only UI invoked restore") },
                    onVerify = { it.fill('\u0000') }, writesAllowed = false,
                    inspection = inspection, onForgetInspection = { inspection = null })
            }
            compose.onNodeWithTag("backup-password").performScrollTo().performTextReplacement("reader password")
            hideIme()
            compose.onNodeWithTag("backup-export").assertIsNotEnabled()
            compose.onNodeWithTag("backup-restore").assertIsNotEnabled()
            compose.onNodeWithTag("backup-review").performScrollTo().performClick()
            compose.onNodeWithTag("backup-filter").performTextReplacement("NOTE00")
            compose.onNodeWithTag("backup-filter").performImeAction()
            hideIme()
            compose.onNodeWithTag("backup-entry-note00").performClick()
            compose.onNodeWithTag("backup-note-preview").assertTextContains("Actual provider α\n\\u202ehidden\\u0000")
            compose.onNodeWithTag("backup-entry-digest").assertTextContains(result.entries("note00").single().sha256, substring = true)
            compose.onNodeWithText("Back to inventory").performClick()
            compose.onNodeWithTag("backup-filter").performTextReplacement("no-such-name")
            compose.onNodeWithTag("backup-empty-filter").assertIsDisplayed()
            compose.onNodeWithTag("backup-filter").performTextReplacement("")
            compose.onNodeWithTag("backup-filter").performImeAction()
            hideIme()
            compose.onNodeWithText("Next").performScrollTo().performClick()
            compose.onNodeWithTag("backup-entry-note13").performScrollTo().performClick()
            compose.onNodeWithText("TRUNCATED preview:", substring = true).assertExists()
            compose.onNodeWithText("Back to inventory").performClick()
            compose.onNodeWithTag("backup-dialog-forget").performClick()
            compose.onNodeWithTag("backup-review").assertDoesNotExist()
            compose.onNodeWithTag("backup-note-preview").assertDoesNotExist()
            assertEquals(before, notes.exportSaved())
        } finally {
            uri?.let { app.contentResolver.delete(it, null, null) }
            dir.deleteRecursively() // test-owned UUID fixture only
        }
    }
}
