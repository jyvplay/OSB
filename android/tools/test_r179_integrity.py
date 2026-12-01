# SPDX-License-Identifier: Apache-2.0
"""Patch-specific source/mutation checks; not a substitute for compiler/device results."""
from pathlib import Path
import re
import unittest
from kotlin_code_only import code_only
import check_r122_phi as phi_gate

ROOT = Path(__file__).resolve().parents[1]
TESTS = ROOT / 'app/src/androidTest/java/dev/fusion/shell'


def bad_unit_chains(source):
    # This pinned Compose API is Unit-returning. Newline/space/comment must not conceal a chain.
    # code_only preserves punctuation, not argument strings/comments; enough to expose the API shape.
    return bool(re.search(r'performTextReplacement\s*\([^()]*\)\s*\.\s*(?:performImeAction|assertTextContains|performClick)\s*\(', code_only(source)))


class R179SourceIntegrity(unittest.TestCase):
    def test_chain_detector_positive_and_adversarial_whitespace(self):
        self.assertTrue(bad_unit_chains('node.performTextReplacement("x").performImeAction()'))
        self.assertTrue(bad_unit_chains('node.performTextReplacement("x") /* units */\n . performImeAction()'))
        self.assertFalse(bad_unit_chains('node.performTextReplacement("x")\nnode.performImeAction()'))
        self.assertFalse(bad_unit_chains('// node.performTextReplacement("x").performImeAction()'))
        for file in TESTS.glob('R17[89]*Test.kt'):
            self.assertFalse(bad_unit_chains(file.read_text()), file.name)

    def test_phi_guard_requires_public_route_not_just_helper(self):
        source = (ROOT / phi_gate.SOURCE).read_text()
        spill = (ROOT / phi_gate.SPILL).read_text()
        self.assertEqual([], phi_gate.registered(source, spill))
        changed = source.replace('"ERFC.PRECISE", "PHI",', '"ERFC.PRECISE",')
        self.assertNotEqual(source, changed)
        self.assertTrue(any('PHI missing from public dispatcher' in f for f in phi_gate.registered(changed, spill)))
        self.assertEqual(1, source.count('"DELTA", "GESTEP" ->'))

    def test_r122_numeric_assertions_never_use_deprecated_two_double_overload(self):
        source = (ROOT / 'format/ooxml/src/test/kotlin/dev/fusion/ooxml/R122PhiTest.kt').read_text()
        checked = 0
        for line in source.splitlines():
            if not line.strip().startswith('assertEquals(') or ('number(' not in line and '.value' not in line):
                continue
            # Strip strings (including formula argument commas), then count top-level arguments.
            body = code_only(line).split('assertEquals(', 1)[1]
            depth, commas = 0, 0
            for c in body:
                if c == '(':
                    depth += 1
                elif c == ')':
                    if depth == 0:
                        break
                    depth -= 1
                elif c == ',' and depth == 0:
                    commas += 1
            self.assertEqual(2, commas, line)
            checked += 1
        self.assertGreaterEqual(checked, 20)

    def test_comparison_reads_snapshot_without_publish_or_provider_reopen(self):
        service = (ROOT / 'feature/backup/src/main/kotlin/dev/fusion/backup/NotesBackupService.kt').read_text()
        compare = service.split('fun compare(inspection:')[1].split('@Synchronized')[0]
        self.assertIn('inspection.compare(notes.exportSaved())', compare)
        for forbidden in ['importCopies', 'openInput', 'save(', 'restore(', 'catch']:
            self.assertNotIn(forbidden, compare)
        activity = (ROOT / 'app/src/main/java/dev/fusion/shell/MainActivity.kt').read_text()
        workflow = activity.split('private fun compareBackupWithSavedNotes()')[1].split('private var pdfUri')[0]
        self.assertIn('PilotPolicy.mayRun("backup-check"', workflow)
        self.assertIn('generation != backupInspectionGeneration', workflow)
        self.assertIn('backupInspection !== inspection', workflow)
        self.assertIn('Lifecycle.State.STARTED', workflow)
        self.assertLess(workflow.index('backupComparison = null'), workflow.index('backupEngine.compare(inspection)'))
        forget = activity.split('private fun forgetBackupInspection()')[1].split('private fun compareBackupWithSavedNotes()')[0]
        self.assertIn('backupComparison = null', forget)
        policy = (ROOT / 'core/model/src/main/kotlin/dev/fusion/model/PilotPolicy.kt').read_text()
        self.assertIn('PilotModule("backup", "Backup", PilotAccess.BLOCKED', policy)

    def test_comparison_uses_exact_full_content_not_prefix_or_hash_only(self):
        source = code_only((ROOT / 'feature/backup/src/main/kotlin/dev/fusion/backup/BackupComparison.kt').read_text())
        self.assertIn('a == b -> Status.IDENTICAL', source)
        for forbidden in ['take(4096)', 'preview(', 'startsWith(', 'hashCode()']:
            self.assertNotIn(forbidden, source)

    def test_guide_stages_without_applying_and_cannot_overwrite_pending_input(self):
        source = (ROOT / 'feature/calc/src/main/java/dev/fusion/calc/SheetViewModel.kt').read_text()
        workflow = source.split('fun stageFunctionExample(')[1].split('fun apply(')[0]
        self.assertIn('!ready() || state.value.unapplied', workflow)
        self.assertIn('inputKind = OfficeSheetDraft.Kind.FORMULA', workflow)
        for forbidden in ['OfficeSheetDraft.replace', 'transition(', 'checkpoints.trySend', 'push(undo']:
            self.assertNotIn(forbidden, workflow)
        source = (ROOT / 'format/ooxml/src/main/kotlin/dev/fusion/ooxml/OfficeSheetDraft.kt').read_text()
        self.assertIn('private val FUNCTIONS = FUNCTION_HELP.map { it.name }.toSet()', source)


if __name__ == '__main__':
    unittest.main()
