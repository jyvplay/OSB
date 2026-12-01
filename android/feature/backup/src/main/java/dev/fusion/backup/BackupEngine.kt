// SPDX-License-Identifier: Apache-2.0
package dev.fusion.backup

import android.content.Context
import android.net.Uri
import dev.fusion.notes.NoteFiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** SAF adapter only; archive/crypto/filesystem policy executes in NotesBackupService.
 * No new permissions, no persisted URI grants, no automatic retry, no remote transport.
 * A user-selected provider may itself upload data. Password ownership stays with caller.
 */
class BackupEngine(context: Context) {
    private val app = context.applicationContext
    private val service by lazy {
        NotesBackupService(NoteFiles(app.filesDir.resolve("notes").toPath()), app.cacheDir.resolve("backup-validation").toPath())
    }
    private fun content(uri: Uri) { require(uri.scheme == "content") { "Choose a content-provider document" } }
    private suspend fun <T> io(action: () -> T): Result<T> = withContext(Dispatchers.IO) {
        try { Result.success(action()) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { Result.failure(error) }
    }
    suspend fun export(target: Uri, password: CharArray): Result<BackupReport> = io {
        content(target)
        service.export(password,
            { requireNotNull(app.contentResolver.openOutputStream(target, "wt")) { "Output unavailable" } },
            { requireNotNull(app.contentResolver.openInputStream(target)) { "Readback unavailable" } })
    }
    suspend fun verify(source: Uri, password: CharArray): Result<BackupVerification> = io {
        content(source)
        service.verify(password) { requireNotNull(app.contentResolver.openInputStream(source)) { "Input unavailable" } }
    }
    suspend fun inspect(source: Uri, password: CharArray): Result<BackupInspection> = io {
        content(source)
        service.inspect(password) { requireNotNull(app.contentResolver.openInputStream(source)) { "Input unavailable" } }
    }
    suspend fun compare(inspection: BackupInspection): Result<BackupComparison> = io { service.compare(inspection) }
    suspend fun restore(source: Uri, password: CharArray): Result<Int> = io {
        content(source)
        service.restore(password) { requireNotNull(app.contentResolver.openInputStream(source)) { "Input unavailable" } }.importedNames.size
    }
}
