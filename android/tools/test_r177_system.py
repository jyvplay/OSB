#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Real JVM closure compilation, real encrypted saved-note workflow and independent ZIP/crypto corpus."""
import hashlib
import io
import json
import os
from pathlib import Path
import random
import struct
import subprocess
import sys
import tempfile
import unittest
import zipfile
from bootstrap_host_tools import environment

ROOT = Path(__file__).resolve().parents[1]
VERIFIERS = ROOT.parent / '.cache/r177/python'
if VERIFIERS.is_dir():
    sys.path.insert(0, str(VERIFIERS))
try:
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM
except ImportError:
    AESGCM = None


def archive(notes, version=2, extra=(), manifest=None, compression=zipfile.ZIP_DEFLATED):
    if manifest is None:
        if version == 1:
            manifest = f'fusion-backup v1\nfiles={len(notes) + len(extra)}\ncreated=123\n'.encode()
        else:
            manifest = ('fusion-backup v2\n' + ''.join(f'{k}\t{len(v)}\t{hashlib.sha256(v).hexdigest()}\n' for k, v in sorted(notes.items()))).encode()
    out = io.BytesIO()
    with zipfile.ZipFile(out, 'w', compression=compression) as z:
        z.writestr('fusion-manifest.txt', manifest)
        for name, value in notes.items():
            z.writestr('notes/' + name + '.md', value)
        for name, value in extra:
            z.writestr(name, value)
    return out.getvalue()


def fingerprint(notes):
    content = ''.join(k + ':' + v.hex() + '\n' for k, v in sorted(notes.items())).encode()
    return hashlib.sha256(content).hexdigest()


def independent_envelope(password, plain, version):
    salt = bytes(range(16))
    iv = bytes(range(16, 28))
    header = f'FSB{version}'.encode() + salt + iv
    key = hashlib.pbkdf2_hmac('sha256', password.encode(), salt, 600000 if version == 2 else 210000, 32)
    return header + AESGCM(key).encrypt(iv, plain, header if version == 2 else None)


class R177Execution(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cache = Path.home() / '.cache/fusion-host-r23'
        if not (cache / 'host-tools.json').is_file():
            raise unittest.SkipTest('host compiler missing; no execution claimed')
        cls.env = environment(cache)
        cls.temp = tempfile.TemporaryDirectory(prefix='r177-system-')
        cls.addClassCleanup(cls.temp.cleanup)
        cls.work = Path(cls.temp.name)
        cls.backend = [ROOT / x for x in [
            'core/security/src/main/java/dev/fusion/security/PasswordCrypto.kt',
            'core/model/src/main/kotlin/dev/fusion/model/PilotPolicy.kt',
            'core/hw/src/main/kotlin/dev/fusion/hw/CpuidParser.kt',
            'core/perf/src/main/kotlin/dev/fusion/perf/FrameBudgetMonitor.kt',
            'core/storage/src/main/kotlin/dev/fusion/storage/AtomicWriteJournal.kt',
            'core/files/src/main/kotlin/dev/fusion/files/RecallFolderDelineator.kt',
            'feature/accessibility/src/main/kotlin/dev/fusion/a11y/FocusTraversalAuditor.kt',
            'feature/browser/src/main/kotlin/dev/fusion/browser/model/CookieSameSiteValidator.kt',
            'testing/src/r177/kotlin/dev/fusion/testing/R177RepairChecks.kt',
            'feature/notes/src/main/kotlin/dev/fusion/notes/NoteFiles.kt',
            'feature/notes/src/main/kotlin/dev/fusion/notes/NoteLinks.kt',
            'format/native/src/main/kotlin/dev/fusion/native/FixedWidthParser.kt',
            'format/archive/src/main/kotlin/dev/fusion/archive/ArchiveIntegrityVerifier.kt',
            'feature/backup/src/main/kotlin/dev/fusion/backup/NotesBackupArchive.kt',
            'feature/backup/src/main/kotlin/dev/fusion/backup/BackupComparison.kt',
            'feature/backup/src/main/kotlin/dev/fusion/backup/NotesBackupService.kt',
            'testing/src/r177/kotlin/dev/fusion/testing/R177BackupChecks.kt']]
        proc = subprocess.run([cls.env['KOTLINC'], '-jvm-target', '17', '-Werror', '-d', str(cls.work / 'classes'),
                               *map(str, cls.backend)], env=cls.env, capture_output=True, text=True, timeout=120)
        if proc.returncode:
            raise AssertionError(proc.stdout + proc.stderr)
        cls.java = [str(Path(cls.env['JAVA_HOME']) / 'bin/java'), '-Xmx512m', '-cp',
                    str(cls.work / 'classes') + os.pathsep + str(cache / 'node_modules/kotlin-compiler/lib/kotlin-stdlib.jar'),
                    'dev.fusion.testing.R177BackupChecks']

    def probe(self, mode, path):
        p = subprocess.run(self.java + [mode, str(path)], env=self.env, capture_output=True, text=True, timeout=180)
        self.assertEqual(p.returncode, 0, p.stdout + p.stderr)
        return p.stdout

    def test_real_saved_note_export_verify_restore_and_adversaries(self):
        text = self.probe('workflow', self.work / 'workflow')
        self.assertIn('R177_BACKUP_WORKFLOW_OK', text)
        count = int(text.split('assertions=')[1].split()[0])
        self.assertGreaterEqual(count, 68)
        print(text.strip())

    def test_expanded_repair_apis_with_patch_specific_attacks(self):
        args = self.java[:-1] + ['dev.fusion.testing.R177RepairChecks', str(self.work / 'repairs')]
        p = subprocess.run(args, env=self.env, capture_output=True, text=True, timeout=60)
        self.assertEqual(p.returncode, 0, p.stdout + p.stderr)
        self.assertIn('R177_REPAIR_APIS_OK', p.stdout)
        print(p.stdout.strip())

    def test_modal_isolated_oracle_shortcut_detected_on_actual_baseline(self):
        # Compile the actual historical source, not an invented invalid snippet.
        path = 'android/format/native/src/main/kotlin/dev/fusion/native/FixedWidthParser.kt'
        old = subprocess.run(['git', 'show', '9007dff3ab11d612137bffc965ee16edc8de61e0:' + path],
                             cwd=ROOT, capture_output=True, text=True, check=True).stdout
        source = self.work / 'baseline-FixedWidthParser.kt'
        source.write_text(old)
        p = subprocess.run([self.env['KOTLINC'], '-jvm-target', '17', '-d', str(self.work / 'negative-classes'), str(source)],
                           env=self.env, capture_output=True, text=True, timeout=60)
        self.assertNotEqual(p.returncode, 0)
        self.assertIn('Accessor body expected', p.stderr)

    def test_independently_authored_zip_corpus(self):
        directory = self.work / 'archives'
        directory.mkdir()
        expected = {}
        def add(data, notes=None):
            name = '%03d.zip' % len(expected)
            (directory / name).write_bytes(data)
            expected[name] = 'REF' if notes is None else 'OK\t%d\t%d\t%s' % (len(notes), sum(map(len, notes.values())), fingerprint(notes))
        for compression in (zipfile.ZIP_STORED, zipfile.ZIP_DEFLATED):
            for notes in [{}, {'one': b''}, {'one': b'hello\n'}, {'界': 'α🦊\x00\n'.encode()},
                          {'big': b'x' * (256 * 1024)}, {f'n{i}': b'' for i in range(256)}]:
                add(archive(notes, compression=compression), notes)
        rng = random.Random(177)
        for _ in range(40):
            notes = {f'n{i}': ''.join(chr(rng.randrange(32, 127)) for _ in range(rng.randrange(100))).encode() for i in range(rng.randrange(1, 20))}
            add(archive(notes), notes)
        add(archive({'legacy': b'old'}, 1), {'legacy': b'old'})
        add(archive({'legacy': b'old'}, 1, extra=[('notes/.notes.lock', b'')]), {'legacy': b'old'})
        for name in ['../escape', 'a/b', '/root', '..', '.secret', 'a\\b', 'a:b', 'a\tB', 'a\x00b', 'x' * 65, '界' * 43]:
            add(archive({name: b'bad'}))
        for extra in [('notes/.notes.lock', b''), ('notes/secret.txt', b'x'), ('other.md', b'x'), ('notes/nested/a.md', b'x')]:
            add(archive({'ok': b'x'}, extra=[extra]))
        add(archive({'legacy': b'x'}, 1, extra=[('notes/.notes.lock', b'not empty')]))
        add(archive({'badutf8': b'\xff'}))
        add(archive({'big': b'x' * (256 * 1024 + 1)}))
        limit_notes = {f'n{i}': b'x' * (256 * 1024) for i in range(32)}
        add(archive(limit_notes), limit_notes)
        add(archive({f'n{i}': b'x' * (256 * 1024) for i in range(33)}))
        add(archive({f'n{i}': b'' for i in range(257)}))
        good = archive({'one': b'good'})
        for bad in [good[:-1], good + b'x', b'prefix' + good, b'', b'not zip', good + good]:
            add(bad)
        for manifest in [b'', b'fusion-backup v3\n', b'fusion-backup v2\none\t4\t' + b'0' * 64 + b'\n',
                         b'fusion-backup v2\nmissing\t0\t' + hashlib.sha256(b'').hexdigest().encode() + b'\n',
                         b'fusion-backup v1\nfiles=0\ncreated=123\n',
                         b'fusion-backup v2\none\t004\t' + hashlib.sha256(b'good').hexdigest().encode() + b'\n',
                         b'\xff', b'x' * (65536 + 1)]:
            add(archive({'one': b'good'}, manifest=manifest))
        duplicate = io.BytesIO()
        import warnings
        with warnings.catch_warnings():
            warnings.simplefilter('ignore', UserWarning)
            with zipfile.ZipFile(duplicate, 'w') as z:
                z.writestr('fusion-manifest.txt', b'fusion-backup v2\n')
                z.writestr('fusion-manifest.txt', b'fusion-backup v2\n')
        add(duplicate.getvalue())
        # Wrong EOCD counts and central bounds; recomputed encrypted envelopes would not help.
        for offset in [4, 6, 8, 10, 12, 16, 20]:
            bad = bytearray(good); bad[len(good) - 22 + offset] ^= 1; add(bytes(bad))
        lines = self.probe('archives', directory).splitlines()
        self.assertEqual(len(lines), len(expected))
        for line in lines:
            name, result = line.split('\t', 1)
            with self.subTest(archive=name):
                self.assertEqual(result, expected[name])
        self.assertEqual(list((directory / 'scratch').iterdir()), [])
        print('R177_ZIP_CORPUS_OK cases=%d valid=%d refused=%d' % (len(expected), sum(x != 'REF' for x in expected.values()), sum(x == 'REF' for x in expected.values())))

    @unittest.skipIf(AESGCM is None, 'cryptography verifier absent; cross-library crypto not executed')
    def test_python_openssl_and_jca_bidirectional_crypto(self):
        directory = self.work / 'crypto'; directory.mkdir()
        password = 'independent α🦊 password'
        plain = archive({'interop': 'actual independent bytes α'.encode()})
        (directory / 'password.txt').write_text(password)
        (directory / 'expected.plain').write_bytes(plain)
        for version in [1, 2]:
            (directory / f'fsb{version}.bin').write_bytes(independent_envelope(password, plain, version))
        self.probe('crypto', directory)
        for version in [1, 2]:
            self.assertEqual((directory / f'fsb{version}.plain').read_bytes(), plain)
        sealed = (directory / 'kotlin-fsb2.bin').read_bytes()
        self.assertEqual(sealed[:4], b'FSB2')
        key = hashlib.pbkdf2_hmac('sha256', password.encode(), sealed[4:20], 600000, 32)
        self.assertEqual(AESGCM(key).decrypt(sealed[20:32], sealed[32:], sealed[:32]), plain)
        self.assertNotEqual(sealed, (directory / 'fsb2.bin').read_bytes())
        print('R177_CRYPTO_INTEROP_OK Python/OpenSSL -> JCA FSB1+FSB2; JCA -> Python/OpenSSL FSB2')

    def test_complete_pure_jvm_module_source_union(self):
        modules = sorted(f.parent for f in ROOT.glob('**/build.gradle.kts') if f.parent != ROOT and f.parent.name != 'testing'
                         and 'alias(libs.plugins.kotlin.jvm)' in f.read_text())
        self.assertEqual(len(modules), 10)
        sources = sorted({p for m in modules for p in (m / 'src/main').rglob('*.kt')})
        self.assertGreaterEqual(len(sources), 315)
        # This gate must compile whole modules. The historical three unchecked CastV2Client
        # generic casts remain compiler warnings, not hidden by suppression or -nowarn.
        p = subprocess.run([self.env['KOTLINC'], '-jvm-target', '17', '-d', str(self.work / 'all-jvm'), *map(str, sources)],
                           env=self.env, capture_output=True, text=True, timeout=180)
        self.assertEqual(p.returncode, 0, p.stdout + p.stderr)
        self.assertNotIn('error:', p.stderr)
        print('R177_JVM_CLOSURE_OK modules=%d production_sources=%d warnings=%d' % (len(modules), len(sources), p.stderr.count('warning:')))


class R177BoundarySources(unittest.TestCase):
    def test_no_manual_verification_toggle_or_unbounded_backup_reads(self):
        screen = (ROOT / 'feature/backup/src/main/java/dev/fusion/backup/BackupScreen.kt').read_text()
        engine = (ROOT / 'feature/backup/src/main/java/dev/fusion/backup/BackupEngine.kt').read_text()
        self.assertNotIn('lastDrillVerified = !', screen)
        self.assertNotIn('Record dry-run restore drill', screen)
        self.assertIn('onVerify(pw)', screen)
        self.assertNotIn('readBytes()', engine)
        self.assertNotIn('copyTo(', engine)
        self.assertIn('CancellationException', engine)
        activity = (ROOT / 'app/src/main/java/dev/fusion/shell/MainActivity.kt').read_text()
        self.assertIn('backupEngine.inspect(uri, password)', activity)
        self.assertIn('service.inspect(password)', engine)
        service = (ROOT / 'feature/backup/src/main/kotlin/dev/fusion/backup/NotesBackupService.kt').read_text()
        inspect = service.split('fun inspect(password:')[1].split('@Synchronized')[0]
        self.assertIn('read(password, openInput)', inspect)
        self.assertNotIn('importCopies', inspect)
        self.assertNotIn('exportSaved', inspect)
        self.assertIn('onVerify =', activity)
        diagnostic = (ROOT / 'app/src/main/java/dev/fusion/shell/DiagnosticExportActivity.kt').read_text()
        self.assertNotIn('window.setHideOverlayWindows(true)', diagnostic)
        dispatch = diagnostic.split('override fun dispatchTouchEvent')[1].split('override fun onRetain')[0]
        self.assertIn('FLAG_WINDOW_IS_PARTIALLY_OBSCURED', dispatch)
        self.assertLess(dispatch.index('return false'), dispatch.index('super.dispatchTouchEvent'))
        read_only = activity.split('"backup-check" -> BackupScreen(')[1].split('"backup" -> BackupScreen(')[0]
        self.assertIn('writesAllowed = false', read_only)
        self.assertIn("onExport = { it.fill('\\u0000') }", read_only)
        self.assertIn("onRestore = { it.fill('\\u0000') }", read_only)


if __name__ == '__main__':
    unittest.main()
