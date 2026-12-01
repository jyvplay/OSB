// SPDX-License-Identifier: Apache-2.0
package dev.fusion.shell

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

/** Actual shell route, ViewModel staging, calculation and local recovery, disposable AVD only. */
class R179SheetFunctionGuideDeviceTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(DisposableEmulatorRule()).around(compose)

    @Test fun guideStagesDensityExampleWithoutApplyingAndPreservesPendingEdits() {
        compose.waitUntil(15000) { compose.onAllNodes(hasTestTag("shelf-spreadsheet") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("shelf-spreadsheet").performScrollTo().performClick()
        compose.onNodeWithText("Enable for this session with test data").performScrollTo().performClick()
        compose.onNodeWithTag("window-actions-spreadsheet").performClick()
        compose.onNodeWithText("Maximize").performClick()
        compose.waitUntil(15000) { compose.onAllNodes(hasTestTag("sheet-function-guide") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("sheet-function-guide").performScrollTo().performClick()
        compose.onNodeWithTag("sheet-function-search").performTextReplacement("density")
        compose.onNodeWithTag("sheet-function-search").performImeAction()
        NativeVisualEvidence.captureDialogDisplay(compose, compose.activity, "r179-sheet-guide", "sheet-function-search", listOf("sheet-function-close"))
        compose.onNodeWithTag("sheet-function-PHI").performScrollTo().performClick()
        compose.onNodeWithTag("sheet-input").performScrollTo().assertTextContains("=PHI(0)")
        compose.onNodeWithText("Unapplied cell input").assertExists()
        compose.onNodeWithTag("sheet-function-guide").performScrollTo().performClick()
        compose.onNodeWithTag("sheet-function-search").performTextReplacement("DELTA")
        compose.onNodeWithTag("sheet-function-search").performImeAction()
        compose.onNodeWithTag("sheet-function-DELTA").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Close guide").performClick()
        compose.onNodeWithTag("sheet-input").performScrollTo().assertTextContains("=PHI(0)")
        compose.onNodeWithTag("sheet-apply").performScrollTo().performClick()
        compose.waitUntil(15000) {
            compose.onAllNodes(hasTestTag("sheet-selected-value") and hasText("0.398942", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.activityRule.scenario.recreate()
        compose.onNodeWithText("Enable for this session with test data").performScrollTo().performClick()
        compose.waitUntil(15000) { compose.onAllNodes(hasTestTag("sheet-input") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("sheet-input").performScrollTo().assertTextContains("=PHI(0)")
        compose.onNodeWithTag("sheet-selected-value").assertTextContains("0.398942", substring = true)
    }
}
