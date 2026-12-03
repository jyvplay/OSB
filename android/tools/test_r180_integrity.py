# SPDX-License-Identifier: Apache-2.0
"""Patch-specific mutation/source boundaries, explicitly not Android or mathematical proof."""
from pathlib import Path
import unittest
import check_r123_stat_test as stats
from kotlin_code_only import code_only
from test_r179_integrity import bad_unit_chains

ROOT = Path(__file__).resolve().parents[1]


def search_contract(source):
    code = code_only(source)
    return all(s in code for s in ['files.exportSaved()', 'text.indexOf(', 'MAX_QUERY', 'MAX_SNIPPET']) and not any(s in code for s in ['catch (', 'Files.write', 'Regex(', 'startsWith('])


def review_contract(source):
    code = code_only(source)
    return all(s in code for s in ['applied.draft.cells', 'applied.values.getValue(ref)', 'value is FormulaEval.CellValue.Err', '.sortedWith(']) and not any(s in code for s in ['OfficeSheetDraft.replace(', 'OfficeSheetDraft.restore(', 'Files.write', 'evaluateFormulaAsGrid('])


class R180Integrity(unittest.TestCase):
    def test_public_stats_guard_detects_modal_private_helper_shortcut(self):
        source = (ROOT / stats.SOURCE).read_text()
        spill = (ROOT / stats.SPILL).read_text()
        self.assertEqual([], stats.registered(source,spill))
        route = '"CHISQ.TEST", "F.TEST", "Z.TEST", "T.TEST", "SKEW.P" -> evalStatisticalTest(name, args, env)'
        self.assertIn(route,source)
        mutated = source.replace(route, '"NOT_A_FUNCTION" -> evalStatisticalTest(name, args, env)')
        self.assertTrue(any('missing from public dispatcher' in s for s in stats.registered(mutated,spill)))
        self.assertIn('private fun skewP(',mutated)  # Mere helper existence still looks plausible.

    def test_full_array_mode_is_a_dynamic_route_and_keeps_error_propagation(self):
        source = (ROOT / stats.SOURCE).read_text()
        dynamic = source.split('private fun tryEvalDynamicGridCall(')[1].split('private fun evalModeMultiple(')[0]
        self.assertIn('"MODE.MULT" -> evalModeMultiple(call.args, env)',dynamic)
        body = source.split('private fun evalModeMultiple(')[1].split('private fun evalEmbeddedSequenceOrTranspose(')[0]
        for required in ['collectNumericAggregate', 'if (most < 2)', 'normalizeNegZero(raw)', '.keys.map { listOf(CellValue.Num(it)) }']:
            self.assertIn(required,body)
        self.assertNotIn('.firstOrNull()',body)

    def test_real_search_has_one_explicit_snapshot_no_index_or_error_empty_fallback(self):
        source = (ROOT/'feature/notes/src/main/kotlin/dev/fusion/notes/NoteSearch.kt').read_text()
        self.assertTrue(search_contract(source))
        self.assertFalse(search_contract(source.replace('files.exportSaved()','emptyMap<String, String>()')))
        self.assertFalse(search_contract(source.replace('text.indexOf(', 'text.startsWith(')))
        self.assertEqual(1,source.count('files.exportSaved()'))

    def test_search_owner_refuses_late_publication_and_has_independent_single_flight(self):
        source = (ROOT/'feature/notes/src/main/java/dev/fusion/notes/NotesViewModel.kt').read_text()
        body = source.split('fun searchSaved(')[1].split('fun refreshLinks(')[0]
        for required in ['searchInFlight', '++searchGeneration', 'generation == searchGeneration', 'Dispatchers.IO', 'CancellationException', 'search = null']:
            self.assertIn(required,body)
        forget = source.split('fun forgetSearch()')[1].split('fun searchSaved(')[0]
        self.assertIn('searchGeneration++',forget)
        self.assertIn('search = null',forget)
        self.assertNotIn('searchInFlight = false',forget)
        # Saving invalidates before taking an async publication snapshot.
        save = source.split('fun save()')[1].split('private fun failure(')[0]
        self.assertIn('forgetSearch()',save)

    def test_review_mutations_detected_and_applied_only(self):
        source = (ROOT/'format/ooxml/src/main/kotlin/dev/fusion/ooxml/OfficeSheetReview.kt').read_text()
        self.assertTrue(review_contract(source))
        self.assertFalse(review_contract(source.replace('value is FormulaEval.CellValue.Err','false')))
        self.assertFalse(review_contract(source+'\nfun change() = OfficeSheetDraft.replace()'))

    def test_ui_protects_pending_edits_for_both_navigation_paths(self):
        notes = (ROOT/'feature/notes/src/main/java/dev/fusion/notes/NotesScreen.kt').read_text()
        sheet = (ROOT/'feature/calc/src/main/java/dev/fusion/calc/SheetScreen.kt').read_text()
        self.assertIn('model.request(NoteAction.Open(hit.name))',notes)
        self.assertNotIn('model.confirm()',notes.split('if (showSearch)')[1].split('state.pending?.let')[0])
        self.assertIn('selectCell(entry.address)',sheet)
        self.assertIn('unapplied -> pendingSelection = target',sheet)
        for text in [notes,sheet]:
            self.assertIn('SecureFlagPolicy.SecureOn',text)
            self.assertIn('Lifecycle.Event.ON_STOP',text)
        self.assertIn('model.forgetSearch()',notes)
        self.assertIn('Modifier.heightIn(min = 48.dp).testTag("notes-search-open")',notes)

    def test_new_device_methods_do_not_chain_unit_actions_or_expand_fixed_office_suite(self):
        for path in (ROOT/'app/src/androidTest/java/dev/fusion/shell').glob('R180*Test.kt'):
            self.assertFalse(bad_unit_chains(path.read_text()),path.name)
        notes_test=(ROOT/'app/src/androidTest/java/dev/fusion/shell/R180NotesSearchDeviceTest.kt').read_text()
        self.assertNotIn('click("notes-search-close")',notes_test)
        self.assertIn('onNodeWithTag("notes-search-close").assertIsDisplayed().performClick()',notes_test)
        workflow=(ROOT.parent/'.github/workflows/android-r54-office.yml').read_text()
        self.assertNotIn('R180',workflow)
        workflow=(ROOT.parent/'.github/workflows/android-r180.yml').read_text()
        self.assertIn('R180NotesSearchDeviceTest',workflow)
        self.assertIn('R180SheetReviewDeviceTest',workflow)
        self.assertNotIn('continue-on-error:',workflow)
        # A colon followed by whitespace inside an unquoted inline command breaks YAML.
        for line in workflow.splitlines():
            if 'run: ' in line and 'run: |' not in line and 'run: >' not in line:
                self.assertNotIn(': ',line.split('run: ',1)[1],line)

    def test_historical_numeric_assertions_use_real_tolerances(self):
        source=(ROOT/'format/ooxml/src/test/kotlin/dev/fusion/ooxml/R123StatTest.kt').read_text()
        self.assertIn('assertEquals(0.0, b2.value, TOL)',source)
        self.assertNotIn(',3,null)',source)
        self.assertIn('number("=Z.TEST({1,2,3,4,5},3,)"), 0.0)',source)


if __name__=='__main__':
    unittest.main()
