// SPDX-License-Identifier: Apache-2.0
package dev.fusion.backup

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/** Actual operations only. Password is transient (not rememberSaveable), cleared on launch.
 * No toggle can mark an unexecuted restore drill as verified. Session observations are not history.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BackupScreen(
    status: String,
    onExport: (CharArray) -> Unit,
    onRestore: (CharArray) -> Unit,
    onVerify: ((CharArray) -> Unit)? = null,
    busy: Boolean = false,
    writesAllowed: Boolean = true,
    lastExportEpochMs: Long? = null,
    inspection: BackupInspection? = null,
    onForgetInspection: () -> Unit = {},
    comparison: BackupComparison? = null,
    onCompareSaved: (() -> Unit)? = null,
) {
    var password by remember { mutableStateOf("") }
    var confirmRestore by remember { mutableStateOf(false) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) { password = ""; confirmRestore = false }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer); onForgetInspection() }
    }
    val valid = password.length in 8..1024 && !busy
    // Full target-device restore remains unobserved. Do not manufacture a healthy grade
    // from merely typing a password or toggling a Boolean.
    val drillHealth = BackupHealthDrillScheduler.evaluateHealth(System.currentTimeMillis(), lastExportEpochMs, null)
    val migrationChecklist = BackupHealthDrillScheduler.buildNewDeviceChecklist(
        encryptedNotesExported = lastExportEpochMs != null,
        configBundleExported = false,
        userHoldsRecoverySharesOffline = false,
        restoreDrillPassedOnTarget = false,
    )
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (writesAllowed) "Encrypted saved-note backup" else "Read-only encrypted backup verification", style = MaterialTheme.typography.titleMedium)
        if (!writesAllowed) Text("Full Backup export/restore remains blocked by S7. This consented panel only verifies and optionally reads an existing selected archive; saved Notes cannot be exported or restored here.")
        Text("Saved Markdown notes only. Excludes unsaved drafts, recovery, trash, locks, settings and SAF folders. Notes remain plaintext inside the app.")
        Text("Up to 256 notes, 256 KiB each, 8 MiB total UTF-8. New files: FSB2, PBKDF2-HMAC-SHA256 (600,000 iterations), AES-256-GCM. Legacy FSB1 imports remain supported.")
        Text("A destination provider may upload your encrypted file. Choose a trusted local provider for local-only storage. No password escrow or recovery; losing the password loses access.")
        OutlinedTextField(
            value = password,
            onValueChange = { if (it.length <= 1024) password = it },
            label = { Text("Password (8–1024 UTF-16 units)") },
            enabled = !busy,
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth().testTag("backup-password")
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { val pw = password.toCharArray(); password = ""; onExport(pw) }, enabled = valid && writesAllowed,
                modifier = Modifier.testTag("backup-export")) { Text("Export + readback") }
            if (onVerify != null) OutlinedButton(onClick = { val pw = password.toCharArray(); password = ""; onVerify(pw) }, enabled = valid,
                modifier = Modifier.testTag("backup-verify")) { Text("Verify selected archive") }
            OutlinedButton(onClick = { confirmRestore = true }, enabled = valid && writesAllowed,
                modifier = Modifier.testTag("backup-restore")) { Text("Restore copies…") }
        }
        if (busy) CircularProgressIndicator(Modifier.testTag("backup-busy"))
        Text(status, Modifier.testTag("backup-status").semantics { liveRegion = LiveRegionMode.Polite })
        if (inspection != null) {
            BackupInspectionPanel(inspection, onForgetInspection)
            if (onCompareSaved != null) OutlinedButton(onClick = onCompareSaved, enabled = !busy,
                modifier = Modifier.fillMaxWidth().testTag("backup-compare")) { Text("Compare with saved Notes (read only)") }
            Text("Compare explicitly reads your current saved Notes as one locked snapshot; excludes unsaved drafts, trash and recovery. It compares exact whole note text, not preview prefixes. No notes are changed. A report is only a point-in-time observation, not a restore plan or backup-health certificate.")
            if (comparison != null && comparison.archiveSha256 == inspection.verification.sha256) BackupComparisonPanel(comparison)
        }
        Text("Verification decrypts and validates every note without changing saved notes. It proves neither future device compatibility nor provider durability. Restore authenticates and validates all input before publishing; existing names use _restored_N copies. Publication is atomic per note, NOT per archive. An I/O error or process death may leave some copies; inspect before retrying.")
        Text("Restore-drill health: ${drillHealth.grade}. No full target-device restore drill is recorded. ${migrationChecklist.count { it.completed }}/${migrationChecklist.size} migration observations in this session; not a completion certificate.", style = MaterialTheme.typography.labelSmall)
        Text("After verification, explicitly open the authenticated inventory and bounded plain-text previews. These are selected-archive contents, NOT your current saved Notes. No Markdown rendering, links, imports or clipboard actions. Contents are dropped on Forget, leaving the panel, backgrounding or recreation; managed-memory erasure is not guaranteed.")
        Text("Password fields are cleared on launch and not persisted. Managed-runtime copies cannot be guaranteed erased. Unconfirmed provider documents and private cache remnants after process death may need manual cleanup.", style = MaterialTheme.typography.labelSmall)
    }
    if (confirmRestore && writesAllowed) AlertDialog(
        onDismissRequest = { confirmRestore = false },
        title = { Text("Restore saved-note copies?") },
        text = { Text("Choose an encrypted backup next. After authentication and complete validation, copies are added to saved Notes without overwriting existing notes. This is not an all-or-nothing batch. On failure, inspect saved Notes before retrying. Unsaved drafts and trash are unchanged.") },
        confirmButton = { TextButton(enabled = valid, onClick = { confirmRestore = false; val pw = password.toCharArray(); password = ""; onRestore(pw) }) { Text("Choose backup to restore") } },
        dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text("Cancel") } }
    )
}

/** Selected-archive reader, never an editor or a restore approval surface. */
@Composable
private fun BackupInspectionPanel(inspection: BackupInspection, onForget: () -> Unit) {
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    var reviewing by remember(inspection) { mutableStateOf(false) }
    var query by remember(inspection) { mutableStateOf("") }
    var page by remember(inspection) { mutableIntStateOf(0) }
    var selected by remember(inspection) { mutableStateOf<String?>(null) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { reviewing = true }, modifier = Modifier.weight(1f).testTag("backup-review")) { Text("Review contents…") }
        OutlinedButton(onClick = onForget, modifier = Modifier.weight(1f).testTag("backup-forget")) { Text("Forget contents") }
    }
    if (reviewing) {
        val entries = remember(inspection, query) { inspection.entries(query) }
        val pages = maxOf(1, (entries.size + 11) / 12)
        AlertDialog(
            properties = androidx.compose.ui.window.DialogProperties(securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn),
            onDismissRequest = { reviewing = false; selected = null },
            title = { Text("Authenticated archive inventory") },
            text = {
                Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${inspection.verification.fileCount} notes in selected archive. This is not a saved-Notes inventory or proof of authorship. Previewing never restores a note.")
                    OutlinedTextField(query, { if (it.length <= 128) { query = it; page = 0 } }, singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { keyboard?.hide() }),
                        label = { Text("Filter note names") }, modifier = Modifier.fillMaxWidth().testTag("backup-filter"))
                    Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (entries.isEmpty()) Text("No matching note names.", Modifier.testTag("backup-empty-filter"))
                        entries.drop(page * 12).take(12).forEach { entry ->
                            OutlinedButton(onClick = { keyboard?.hide(); selected = entry.name }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("backup-entry-${entry.name}")) {
                                Text("${entry.name}.md — ${entry.utf8Bytes} UTF-8 bytes; ${entry.lines} lines")
                            }
                        }
                    }
                    Text("${entries.size} match(es); page ${page + 1}/$pages. Tap a name for bounded plain text and its full SHA-256.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { page-- }, enabled = page > 0, modifier = Modifier.weight(1f)) { Text("Previous") }
                        OutlinedButton(onClick = { page++ }, enabled = page + 1 < pages, modifier = Modifier.weight(1f)) { Text("Next") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { reviewing = false; selected = null }) { Text("Close inventory") } },
            dismissButton = { TextButton(onClick = onForget, modifier = Modifier.testTag("backup-dialog-forget")) { Text("Forget contents") } }
        )
    }
    val name = selected
    if (reviewing && name != null) {
        val entry = remember(inspection, name) { inspection.entries().single { it.name == name } }
        val preview = remember(inspection, name) { inspection.preview(name) }
        AlertDialog(
            properties = androidx.compose.ui.window.DialogProperties(securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn),
            onDismissRequest = { selected = null },
            title = { Text("$name.md — read only") },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${entry.utf8Bytes} UTF-8 bytes; SHA-256: ${entry.sha256}", Modifier.testTag("backup-entry-digest"))
                    Text(if (preview.truncated) "TRUNCATED preview: first 4096 UTF-16 units or fewer of ${preview.originalUtf16Units}. The remainder was validated but is not displayed."
                        else "Complete note text. Control/bidi formatting characters are shown as literal Unicode escapes.")
                    Text(preview.display.ifEmpty { "(Empty note)" }, Modifier.testTag("backup-note-preview"), fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                }
            },
            confirmButton = { TextButton(onClick = { selected = null }) { Text("Back to inventory") } }
        )
    }
}

@Composable
private fun BackupComparisonPanel(report: BackupComparison) {
    var open by remember(report) { mutableStateOf(false) }
    var query by remember(report) { mutableStateOf("") }
    var filter by remember(report) { mutableStateOf<BackupComparison.Status?>(null) }
    var page by remember(report) { mutableIntStateOf(0) }
    Text("Captured comparison: ${report.identical} identical, ${report.different} different, ${report.archiveOnly} archive-only, ${report.deviceOnly} device-only.",
        Modifier.testTag("backup-comparison-summary"))
    OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth().testTag("backup-comparison-open")) { Text("Review comparison…") }
    if (open) {
        val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
        val entries = remember(report, query, filter) { report.entries(query, filter) }
        val pages = maxOf(1, (entries.size + 7) / 8)
        AlertDialog(
            properties = androidx.compose.ui.window.DialogProperties(securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn),
            onDismissRequest = { open = false },
            title = { Text("Archive vs saved Notes snapshot") },
            text = {
                Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Read only. Later edits are NOT reflected; compare again for a new snapshot. Archive-only means absent from saved Notes, NOT deleted or safe to restore. Device-only means absent from this archive, NOT unbacked everywhere.")
                    Text("Archive SHA-256: ${report.archiveSha256}\nSaved snapshot SHA-256: ${report.savedSnapshotSha256}", style = MaterialTheme.typography.labelSmall)
                    OutlinedTextField(query, { if (it.length <= 128) { query = it; page = 0 } }, singleLine = true,
                        label = { Text("Filter compared names") }, modifier = Modifier.fillMaxWidth().testTag("backup-comparison-filter"),
                        keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { keyboard?.hide() }))
                    Text("Category: ${filter?.let(::comparisonLabel) ?: "All"}")
                    OutlinedButton(onClick = {
                        filter = when (filter) {
                            null -> BackupComparison.Status.IDENTICAL
                            BackupComparison.Status.IDENTICAL -> BackupComparison.Status.DIFFERENT
                            BackupComparison.Status.DIFFERENT -> BackupComparison.Status.ARCHIVE_ONLY
                            BackupComparison.Status.ARCHIVE_ONLY -> BackupComparison.Status.DEVICE_ONLY
                            BackupComparison.Status.DEVICE_ONLY -> null
                        }; page = 0
                    }, modifier = Modifier.fillMaxWidth().testTag("backup-comparison-category")) { Text("Change category") }
                    if (entries.isEmpty()) Text("No matching compared names.", Modifier.testTag("backup-comparison-empty"))
                    entries.drop(page * 8).take(8).forEach { entry ->
                        Text("${entry.name}.md — ${comparisonLabel(entry.status)}", Modifier.testTag("backup-comparison-${entry.name}"), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        Text("Archive: ${entry.archive?.let { "${it.utf8Bytes} bytes; SHA-256 ${it.sha256}" } ?: "absent"}\nSaved: ${entry.saved?.let { "${it.utf8Bytes} bytes; SHA-256 ${it.sha256}" } ?: "absent"}", style = MaterialTheme.typography.labelSmall)
                        HorizontalDivider()
                    }
                    Text("${entries.size} matching names; page ${page + 1}/$pages.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { page-- }, enabled = page > 0, modifier = Modifier.weight(1f)) { Text("Previous") }
                        OutlinedButton(onClick = { page++ }, enabled = page + 1 < pages, modifier = Modifier.weight(1f)) { Text("Next") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { open = false }) { Text("Close comparison") } }
        )
    }
}

private fun comparisonLabel(status: BackupComparison.Status): String = when (status) {
    BackupComparison.Status.IDENTICAL -> "Identical"
    BackupComparison.Status.DIFFERENT -> "Different"
    BackupComparison.Status.ARCHIVE_ONLY -> "Archive only"
    BackupComparison.Status.DEVICE_ONLY -> "Device only"
}
