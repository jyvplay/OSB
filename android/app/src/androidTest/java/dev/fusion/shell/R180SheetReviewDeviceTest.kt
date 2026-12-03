// SPDX-License-Identifier: Apache-2.0
package dev.fusion.shell

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import dev.fusion.calc.SheetViewModel
import dev.fusion.ooxml.OfficeSheetDraft
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

/** Applied error inventory, protected navigation, exact unchanged revision on actual MainActivity. */
class R180SheetReviewDeviceTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(DisposableEmulatorRule()).around(compose)
    private fun model(): SheetViewModel {
        lateinit var vm: SheetViewModel
        compose.activityRule.scenario.onActivity { vm = ViewModelProvider(it)[SheetViewModel::class.java] }
        return vm
    }
    private fun click(tag: String) = compose.onNodeWithTag(tag).performScrollTo().performClick()
    @Test fun appliedErrorReviewDoesNotApplyPendingInputAndNavigationRequiresDecision() {
        compose.onNodeWithTag("shelf-spreadsheet").performScrollTo().performClick()
        compose.onNodeWithText("Enable for this session with test data").performScrollTo().performClick()
        compose.onNodeWithTag("window-actions-spreadsheet").performClick()
        compose.onNodeWithText("Maximize").performClick()
        val vm = model()
        compose.waitUntil(15000) { !vm.state.value.loading && !vm.state.value.busy }
        // Actual ViewModel Apply transition, not an injected precomputed display.
        compose.runOnIdle {
            vm.updateKind(OfficeSheetDraft.Kind.FORMULA); vm.updateInput("=1/0")
            vm.apply("A1", OfficeSheetDraft.Kind.FORMULA, "=1/0")
        }
        compose.waitUntil(15000) { !vm.state.value.busy && vm.state.value.data.draft.cells.size == 1 }
        val revision = vm.state.value.data.draft.revision
        compose.runOnIdle { vm.select("B1"); vm.updateInput("pending secret") }
        click("sheet-review-open")
        compose.onNodeWithTag("sheet-review-summary").assertTextContains("1 populated, 1 formulas, 1 errors", substring = true)
        compose.onNodeWithTag("sheet-review-query").performTextReplacement("pending secret")
        compose.onNodeWithTag("sheet-review-query").performImeAction()
        compose.onNodeWithTag("sheet-review-empty").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("sheet-review-query").performTextReplacement("#DIV/0!")
        compose.onNodeWithTag("sheet-review-query").performImeAction()
        click("sheet-review-A1")
        compose.onNodeWithText("Discard unapplied cell input?").assertExists()
        compose.onNodeWithText("Keep editing").performClick()
        assertEquals("B1", vm.state.value.selected)
        assertEquals("pending secret", vm.state.value.input)
        assertEquals(revision, vm.state.value.data.draft.revision)
        click("sheet-review-open")
        click("sheet-review-A1")
        compose.onNodeWithText("Discard and select").performClick()
        assertEquals("A1", vm.state.value.selected)
        assertEquals("=1/0", vm.state.value.input)
        assertFalse(vm.state.value.unapplied)
        assertEquals(revision, vm.state.value.data.draft.revision)
        compose.onNodeWithTag("sheet-review-open").performScrollTo()
        NativeVisualEvidence.capture(compose, compose.activity, "r24c-sheet-review-entry", listOf("sheet-review-open"))
    }
}
