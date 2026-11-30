// SPDX-License-Identifier: Apache-2.0
package dev.fusion.shell

import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.fusion.backup.BackupEngine
import dev.fusion.notes.NoteFiles
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** AUTHORED ONLY until a real Android run proves otherwise. Uses actual MediaStore streams,
 * not a fake resolver; does not exercise DocumentsUI, lifecycle, or cloud providers.
 * A directory-scoped ContextWrapper isolates notes/cache from any user's existing app data.
 */
@RunWith(AndroidJUnit4::class)
class R177BackupProviderDeviceTest {
    private lateinit var context: Context
    private lateinit var directory: File
    private lateinit var notes: NoteFiles
    private lateinit var engine: BackupEngine
    private val uris = arrayListOf<Uri>()
    @Before fun setup() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        directory = File(app.cacheDir, "r177-provider-${java.util.UUID.randomUUID()}").apply { mkdirs() }
        context = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = File(directory, "files").apply { mkdirs() }
            override fun getCacheDir(): File = File(directory, "cache").apply { mkdirs() }
        }
        notes = NoteFiles(context.filesDir.resolve("notes").toPath())
        notes.save("original", "device provider note α", null)
        engine = BackupEngine(context)
    }
    private fun target(): Uri {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "r177-${java.util.UUID.randomUUID()}.fsb")
            put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        return requireNotNull(context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)).also { uris.add(it) }
    }
    @After fun cleanup() {
        for (uri in uris) context.contentResolver.delete(uri, null, null)
        // Only this test's fresh UUID directory, never production saved notes.
        directory.deleteRecursively()
    }
    @Test fun exportUsesRealProviderAndFullReadback() = runBlocking {
        val report = engine.export(target(), "device password".toCharArray()).getOrThrow()
        assertEquals(1, report.fileCount)
        assertEquals(64, report.sha256.length)
        assertTrue(report.sealedBytes > 48)
    }
    @Test fun verificationChangesNoSavedNotes() = runBlocking {
        val uri = target()
        engine.export(uri, "device password".toCharArray()).getOrThrow()
        val before = notes.exportSaved()
        val report = engine.verify(uri, "device password".toCharArray()).getOrThrow()
        assertEquals(1, report.fileCount)
        assertEquals(before, notes.exportSaved())
    }
    @Test fun restoreCollisionIsVisibleInNotesInventory() = runBlocking {
        val uri = target()
        engine.export(uri, "device password".toCharArray()).getOrThrow()
        assertEquals(1, engine.restore(uri, "device password".toCharArray()).getOrThrow())
        assertEquals(listOf("original", "original_restored_1"), notes.list())
        assertEquals(notes.load("original").text, notes.load("original_restored_1").text)
    }
    @Test fun wrongPasswordDoesNotPublishCopies() = runBlocking {
        val uri = target()
        engine.export(uri, "device password".toCharArray()).getOrThrow()
        assertTrue(engine.restore(uri, "wrong password".toCharArray()).isFailure)
        assertEquals(listOf("original"), notes.list())
    }
    @Test fun malformedAuthenticatedInputRefusesBeforeWriting() = runBlocking {
        val uri = target()
        val bytes = dev.fusion.security.PasswordCrypto.encrypt("device password".toCharArray(), "not zip".toByteArray())
        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
        assertTrue(engine.restore(uri, "device password".toCharArray()).isFailure)
        assertEquals(listOf("original"), notes.list())
    }
    @Test fun fileSchemeRejectedWithoutTouchingFile() = runBlocking {
        val external = File(directory, "not-provider.fsb")
        assertTrue(engine.export(Uri.fromFile(external), "device password".toCharArray()).isFailure)
        assertFalse(external.exists())
    }
}
