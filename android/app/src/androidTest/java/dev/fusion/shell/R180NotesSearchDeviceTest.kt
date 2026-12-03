// SPDX-License-Identifier: Apache-2.0
package dev.fusion.shell

import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import dev.fusion.notes.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import java.io.File
import java.util.UUID

/** Real shell/Notes owner + actual private files. Disposable AVD; no saved-note directory reset. */
class R180NotesSearchDeviceTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(DisposableEmulatorRule()).around(compose)
    private fun model(): NotesViewModel {
        lateinit var vm: NotesViewModel
        compose.activityRule.scenario.onActivity { vm = ViewModelProvider(it)[NotesViewModel::class.java] }
        return vm
    }
    private fun click(tag: String) = compose.onNodeWithTag(tag).performScrollTo().performClick()
    @Test fun fullTextSearchIsExplicitProtectsDraftAndForgetsLateResults() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "r180_" + UUID.randomUUID().toString().replace("-", "")
        val files = NoteFiles(File(context.filesDir, "notes").toPath())
        val saved = files.save(name, "p".repeat(6000) + " Needle180 🦊", null)
        try {
            compose.onNodeWithTag("shelf-notes").performScrollTo().performClick()
            compose.onNodeWithText("Enable for this session with test data").performScrollTo().performClick()
            compose.onNodeWithTag("window-actions-notes").performClick()
            compose.onNodeWithText("Maximize").performClick()
            val vm = model()
            compose.waitUntil(15000) { !vm.state.value.busy && !vm.state.value.recoveryBlocked }
            compose.runOnIdle { vm.edit("unsaved protected draft") }
            click("notes-search-open")
            compose.onNodeWithTag("notes-search-query").performTextReplacement("Needle180")
            compose.onNodeWithTag("notes-search-query").performImeAction()
            compose.onNodeWithTag("notes-search-hit-$name").assertDoesNotExist()
            click("notes-search-run")
            compose.waitUntil(15000) { vm.state.value.search != null && !vm.state.value.searchBusy }
            assertTrue(vm.state.value.search!!.page().any { it.name == name })
            click("notes-search-hit-$name")
            compose.onNodeWithText("Discard this memory draft?").assertExists()
            compose.onNodeWithText("Keep editing").performClick()
            assertEquals("unsaved protected draft", vm.state.value.text)
            assertEquals(saved, files.load(name))
            // Launch IO then invalidate in the same main-thread turn: no scheduler timing guess.
            compose.runOnIdle { vm.searchSaved("Needle180", false); vm.forgetSearch() }
            compose.waitUntil(15000) { !vm.state.value.searchBusy }
            assertNull(vm.state.value.search)
            assertEquals("", vm.state.value.searchStatus)
            click("notes-search-open")
            compose.onNodeWithTag("notes-search-query").performTextReplacement("Needle180")
            click("notes-search-run")
            compose.waitUntil(15000) { vm.state.value.search != null }
            compose.onNodeWithTag("notes-search-close").assertIsDisplayed().performClick()
            assertNull(vm.state.value.search)
            compose.onNodeWithTag("notes-search-open").performScrollTo()
            NativeVisualEvidence.capture(compose, compose.activity, "r24c-notes-search-entry", listOf("notes-search-open"))
        } finally {
            // Only this case's UUID saved note. Recovery is reset by the opted-in next case.
            File(context.filesDir, "notes/$name.md").delete()
        }
    }
}
