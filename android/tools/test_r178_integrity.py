# SPDX-License-Identifier: Apache-2.0
"""Source/mutation checks only. Executable JVM and Android evidence are separate."""
import unittest
from pathlib import Path
import check_r121_bessel as gate
import run_r178_bessel as runner

ROOT = Path(__file__).resolve().parents[1]


class R178SourceControls(unittest.TestCase):
    def test_public_entry_guard_rejects_private_branch_only(self):
        source = (ROOT / gate.SOURCE).read_text()
        spill = (ROOT / gate.SPILL).read_text()
        self.assertEqual([], gate.registered(source, spill))
        # A real source mutation, not a claimed product/device execution.
        changed = source.replace('"BESSELJ", "BESSELI", "BESSELK", "BESSELY", "ERF.PRECISE"',
                                 '"BESSELJ", "BESSELI", "ERF.PRECISE"')
        self.assertNotEqual(source, changed)
        self.assertEqual(1, changed.count('"BESSELK", "BESSELY" ->'))
        found = gate.registered(changed, spill)
        self.assertEqual(2, sum('public formula dispatcher' in item for item in found), found)

    def test_differential_schedule_covers_underflow_recovery_and_crossovers(self):
        rows = runner.vectors()
        self.assertEqual(684, len(rows))
        self.assertEqual(672, len(set(rows)))
        for item in [('BESSELK', 1000., 1000), ('BESSELK', 746., 500), ('BESSELY', 31.999, 0), ('BESSELY', 32., 0), ('BESSELY', 8.001, 20), ('BESSELK', 1e-300, 1)]:
            self.assertIn(item, rows)

    def test_transient_reader_does_not_expand_restore_policy(self):
        policy = (ROOT / 'core/model/src/main/kotlin/dev/fusion/model/PilotPolicy.kt').read_text()
        self.assertIn('PilotModule("backup", "Backup", PilotAccess.BLOCKED', policy)
        source = (ROOT / 'app/src/main/java/dev/fusion/shell/MainActivity.kt').read_text()
        self.assertIn('generation == backupInspectionGeneration', source)
        stop = source[source.index('override fun onStop()'):source.index('override fun onStop()') + 180]
        self.assertIn('forgetBackupInspection()', stop)
        self.assertNotIn('backupInspection', source[source.index('override fun onSaveInstanceState'):source.index('override fun onDestroy')])
        screen = (ROOT / 'feature/backup/src/main/java/dev/fusion/backup/BackupScreen.kt').read_text()
        self.assertIn('Lifecycle.Event.ON_STOP', screen)
        self.assertIn('onDispose { lifecycleOwner.lifecycle.removeObserver(observer); onForgetInspection() }', screen)
        from kotlin_code_only import code_only
        self.assertNotIn('rememberSaveable', code_only(screen))

    def test_new_device_cases_do_not_expand_fixed_office_selection(self):
        # The Office job intentionally selects a fixed inventory. Regression cases run in
        # the full managed-device job, not by silently expanding that narrower evidence gate.
        from check_r115_office_cases import violations
        found, summary = violations(ROOT)
        self.assertEqual([], found)
        self.assertEqual(37, summary['selected'])
        for name in ['R178EvidenceThreadDeviceTest.kt', 'R178BackupInspectionDeviceTest.kt']:
            self.assertTrue((ROOT / 'app/src/androidTest/java/dev/fusion/shell' / name).is_file())


if __name__ == '__main__':
    unittest.main()
