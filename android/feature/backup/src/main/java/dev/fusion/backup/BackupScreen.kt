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
) {
    var password by remember { mutableStateOf("") }
    var confirmRestore by remember { mutableStateOf(false) }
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
        if (!writesAllowed) Text("Full Backup export/restore remains blocked by S7. This consented panel only verifies an existing selected archive; saved Notes cannot be exported or restored here.")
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
                modifier = Modifier.testTag("backup-verify")) { Text("Verify without restoring") }
            OutlinedButton(onClick = { confirmRestore = true }, enabled = valid && writesAllowed,
                modifier = Modifier.testTag("backup-restore")) { Text("Restore copies…") }
        }
        if (busy) CircularProgressIndicator(Modifier.testTag("backup-busy"))
        Text(status, Modifier.testTag("backup-status").semantics { liveRegion = LiveRegionMode.Polite })
        Text("Verification decrypts and validates every note without changing saved notes. It proves neither future device compatibility nor provider durability. Restore authenticates and validates all input before publishing; existing names use _restored_N copies. Publication is atomic per note, NOT per archive. An I/O error or process death may leave some copies; inspect before retrying.")
        Text("Restore-drill health: ${drillHealth.grade}. No full target-device restore drill is recorded. ${migrationChecklist.count { it.completed }}/${migrationChecklist.size} migration observations in this session; not a completion certificate.", style = MaterialTheme.typography.labelSmall)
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
