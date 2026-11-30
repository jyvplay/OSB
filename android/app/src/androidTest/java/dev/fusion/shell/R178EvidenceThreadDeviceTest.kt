// SPDX-License-Identifier: Apache-2.0
package dev.fusion.shell
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test

/** Real committed-window capture followed by repeated real Compose editing. No device result inferred. */
class R178EvidenceThreadDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @Test fun actualCaptureDoesNotMoveLazySemanticsLayoutOntoInstrumentationThread() {
        compose.setContent {
            var text by remember { mutableStateOf("before capture") }
            Column {
                OutlinedTextField(text, { text = it }, Modifier.testTag("editable"))
                Button(onClick = {}, modifier = Modifier.size(120.dp, 48.dp).testTag("capture-target")) { Text("Target") }
            }
        }
        NativeVisualEvidence.capture(compose, compose.activity, "r24c-thread-regression", listOf("capture-target"))
        repeat(20) { index ->
            compose.onNodeWithTag("editable").performTextReplacement("after capture $index")
            compose.onNodeWithTag("editable").assertTextContains("after capture $index")
        }
    }

}
