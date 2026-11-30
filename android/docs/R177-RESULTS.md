# R177 — bounded encrypted backup system and actual source-closure repairs

Baseline: R176 merged commit `9007dff3`; current branch `arena/015cfb00-osb`.
[Formal A–J model, counterexamples, portfolio and stopping rule](R177-PLAN.md).
This is a substantial **partial engineering result**, not the complete original app.

## Finish R176 follow-up first

Fetched GitHub check annotations for R176's final `2da091c` push. Both host jobs
passed. Android assembly failed in `format/native/FixedWidthParser.kt:35` on an
invalid `get =` accessor; it was not an emulator-runtime diagnosis. R177 repairs
the getter and adds an executable negative control compiling the actual historical
source from `9007dff3`, which must fail. No synthetic invalid snippet substitutes
for that baseline.

Instead of waiting for one new source error per Android CI run, the new gate compiles
**every main Kotlin source across all 10 pure-JVM production modules together**:
cast/airplay, cast/castv2, core/commands, documents, index, model, windowing,
format/archive, native, ooxml. **315 production sources now compile**. The compiler
reports three existing unchecked generic casts in CastV2Client; these warnings are
visible, not suppressed. This is not a whole-project `-Werror` pass. The new backup
backend and optional native adapter **do** separately compile with `-Werror`.

Actual additional errors repaired:

* ArchiveIntegrityVerifier used `.size` on Enumeration and read an uninitialized
  loop variable. Its expansion budget is now terminal and tested at exact limit /
  limit+1; corruption remains a per-entry integrity result, not authenticity.
* FormulaEval contained a financial helper declaration accidentally inserted inside
  a when expression, a Boolean in a numeric argument list, missing returns, wrong
  seasonal-index/list types, invalid Kotlin two-argument math calls, invalid nested
  Pair destructuring, missing Num casts, Int/Double mismatches and undefined
  redemption variables in per100face-value maturity-price routines. Compiler
  repairs retain all function dispatch branches; **no function was deleted**.
* Existing VDB/financial/ETS contracts include approximations/narrowings. Compilation
  and the finite differential do **not** establish Excel-complete correctness of
  all financial, forecast or special functions. Their device/full-feature gates
  remain open.

## Actual backup feature/system work

The old live backup path enumerated every file (including metadata), read provider
and ZIP contents without bounds, wrote restore entries while still parsing later
ones, generated collision names that NoteFiles rejects, truncated SHA-256 output,
and offered a UI toggle to mark an unexecuted restore drill verified. These were
actual implementation defects, not a missing Python oracle. The original full
Backup policy prevented end-user execution, and that protection remains intact.

**Pilot admission stays fail-closed:** full `backup` is still BLOCKED by S7.
Only the new `backup-check` ("Verify encrypted backup") route is consent-required
and reachable. It passes no-op export/restore callbacks and `writesAllowed=false`;
its provider callback checks that separate consent. The export/restore flows below
are implemented and host-tested but remain unavailable to pilot users until the
full write-side gates pass. This is not a hidden S7 bypass.

New end-to-end implementation:

1. **Snapshot/export:** NoteFiles takes the same cooperative OS lock as Notes save,
   lists only validated saved `.md` notes, checks strict UTF-8 and aggregate bounds.
   Draft recovery, trash, lock and temporary files never enter the snapshot.
2. **Portable encryption:** new FSB2 uses platform PBKDF2-HMAC-SHA256600000,
   AES256-GCM, random16byte salt/12byte IV,128bit tag, and authenticated32byte header.
   Exact valid password characters matter; no Unicode normalization. Legacy FSB1
   decrypt remains at210000iterations/no AAD. Existing good legacy v1 saved-note
   archives (including an empty legacy `.notes.lock`) are supported; metadata is
   never restored. Legacy invalid-name/unbounded archives deliberately refuse.
3. **Save/readback:** stage and encrypt before opening a destination, write/flush/
   close, then full bounded exact readback. Report full64hex-character encrypted
   envelope SHA256. Failure says not-confirmed and warns about partial documents;
   no automatic retry or deletion of a provider destination.
4. **Verify without restoring:** actual read-only decrypt + full ZIP/manifest/name/
   size/CRC/UTF-8/digest checks, no saved-note publication. This is a new live UI
   operation, not a Boolean toggle or a mocked drill. It is **not** a target-device
   restore certificate; monthly background drills remain unimplemented.
5. **Restore copies:** authenticate and validate every note before any publication;
   preflight total capacity/names, reserve incoming originals before allocating
   `_restored_N` suffixes, stage all files, force, then publish/readback per note
   while holding the cooperative lock. Copies are loadable/listable through Notes.
   Existing saved bytes are not intentionally overwritten. Whole-batch crash
   atomicity is not provided; failures can leave a prefix, with structured
   not-confirmed publication information. Never roll back by deleting saved notes.
6. **Android integration:** BackupEngine is a background SAF adapter to that same
   tested engine. MainActivity serializes picker/operation entry, clears caller
   password arrays in finally, rethrows coroutine cancellation, distinguishes real
   verify/export results and persists only an interrupted-operation uncertainty
   flag (never backup password/note/URI state). The Compose screen has bounded
   password input, disabled-busy operations, restore confirmation, scrolling/live
   status, explicit limits and provider/privacy warnings. A lost picker request
   refuses without reopening a document. Native lifecycle execution remains open.

Bounds: <=256 saved notes, <=256KiB/note, <=8MiB total UTF-8, ZIP <=8MiB+256KiB,
manifest <=64KiB; envelope overhead48bytes. Heap is bounded by multiple copies and
text objects, not constant-memory streaming. Target-device memory/crypto latency
has not been measured. This is not timeline/incremental/remote-folder backup.

**Privacy/resource caveats:** app-private notes remain plaintext; decompressed ZIP
validation temporarily uses a single fresh app-cache file, removed in finally.
Process death can leave that private cache remnant or staged note files. No secure
erasure guarantee in a managed runtime. There is no new runtime dependency,
permission, cloud transport, password escrow or durable URI grant. User-selected
providers may themselves upload encrypted documents. No same-UID hostile-writer,
compromised OS, password-strength, universal provider-timeout/durability or author-
authentication guarantee is claimed.

## Executed verification

Dedicated command:

```
cd android
python3 tools/bootstrap_host_tools.py install
python3 -m pip install --target ../.cache/r177/python -r tools/r177_verifiers_requirements.txt
python3 tools/run_r177_checks.py --require-external
```

Optional local compile/frame arguments: `--android-jar <pinned API35 jar>` and
`--artifacts <private evidence directory>`. The runner does not silently install
packages. The dedicated CI precondition fails if the external crypto verifier is
missing; general unittest discovery explicitly skips that one test if absent.

| Gate | Observed result | Exact limit |
|---|---|---|
| R177 focused gate | **7 tests PASS** | Finite host evidence, not Android |
| Actual backup/files/locks/streams + fail-closed policy | **80 named assertions PASS** | Includes malformed-GCM/ZIP, downgrade, no-overwrite, capacity, Unicode suffix, real OS lock and two-thread contention, injected I/O failures |
| Independently authored ZIP corpus | **97 cases PASS:55 valid /42 refused** | Generated by Python zipfile, consumed by actual Kotlin parser, not a Python mirror |
| Cross-library crypto | **PASS** Python/OpenSSL→JCA for FSB1 and FSB2; JCA→Python/OpenSSL FSB2 | Unicode/non-BMP password, fixed independent inputs; random JCA output separately decrypted |
| Repaired supplied-input APIs and Recall persistence | **30 assertions PASS after CI compatibility repair** | CPUID input parsing, frame monitor, focus auditor, journal and cookie name validation; not real hardware/browser/AX |
| Expanded API35 source audit | **1017 production sources compile;6 Compose sources explicitly excluded;64 warnings visible** | Selected Kotlin-root sources plus2Java-root helpers, not all Android/Java-root source sets or Gradle |
| Complete10module source union | **315 production sources compile;3 warnings** | Whole pure-JVM module source sets, not complete Android dependency graph |
| Historical formula corpus | **371 actual formulas match independent oracle** | Existing per-case oracle/tolerances, not all functions |
| Third-party Formualizer0.13.0 | **236 compared;16 declared differences;135 unsupported/not-representable;0 unexpected** | Not Excel/LibreOffice evidence; declared-difference cases are not silently counted as matching |
| Optional Android BackupEngine adapter | **API35 compile PASS with `-Werror`** | Real API stubs + coroutine library, not APK/resources/Compose/device acceptance |
| Original source pins | `check_project.py --keep` PASS | No historical fixture pin weakened; scope/permissions unchanged |
| Final full discovery | **3582 tests PASS,0failures/errors,443skips** | Skips remain unexecuted; intentional R73 mismatch print is a passing negative control |
| R146 differential preservation | **314cases/22lanes,W1–W4 PASS** | W3 initially lacked historical Git object in shallow checkout; fetching that exact commit restored the real control, not a code waiver |
| Six new MediaStore device tests | **AUTHORED, NOT COMPILED/RUN locally** | Actual provider tests, not mocks; do not exercise system picker/cloud/lifecycle/UI |

The first new host workflow run found a harness assertion-count threshold error
(64 vs an anticipated65); it was not counted as PASS. New derived attacks then
raised executed coverage. The first optional API compile incorrectly included the
host-only probe, whose Java11 Files helpers are absent from API35 stubs; the runner
now compiles only production sources for the Android adapter. Final dedicated
compile/frame rerun passes. No app Android API was replaced with fake stubs.

## Visual inspection

`verification/r177/backup-protocol.png` was produced from actual export/verify/
restore observations, opened and visually inspected. It is a **host execution
record, not an Android screenshot, UI design mock or simulated provider**. Actual
observed run:2saved notes,678encrypted bytes,2restored copies,80assertions; full
SHA256 matches `observations.tsv`. Text/digest/warnings are legible and within the
1200×640frame. No clipping observed in this host artifact. Native Compose font-
scale/touch/scroll/TalkBack/lifecycle/picker visuals remain unverified; no native
visual acceptance is inferred. The real encrypted test output isn't a user data
backup and is not bundled into production.

## Testable subsets and full completion (absolute + percentage)

Authoritative per-module SHA-bound ledger: `MODULE-TESTABILITY.md` and
`module-testability.json`; per-feature routes: `feature-register.json` /
`requirements.csv`. Source inventory/checks are not certificates of completion.

* **50/50 modules (100%) have substantial code with runnable checks for at least
  one subset;0/50 (0%) lack such an established subset.** This denominator was
  already saturated; R177 does not falsely claim a module-count increase.
* R177 directly adds an operational read-only backup verification route and
  upgrades the actual export/copy-restore backend into bounded authenticated,
  lock-cooperating tested workflows. These are deeper/new subflows within existing
  Notes/Backup/Security modules, not invented extra completed modules.
* **10/50 modules (20%)** now appear in this revision's whole-pure-JVM-module compile
  gate; that count is neither full feature coverage nor an A-grade percentage.
* **0/50 modules (0%) are verified full Class A;50/50 (100%) remain unfinished.**
* Original231requirements:221partial/unverified,6notimplemented,3excluded,
  1superseded,0verifiedcomplete. No status promoted on compile or test counts alone.

| Feature/module boundary | Substantial code testable? | Current strongest verifier | Still missing for full A |
|---|---|---|---|
| Saved-note encrypted export | Yes, host-testable; user route blocked | Actual host saved files + JCA + exact stream readback | Native providers/lifecycle/perf/AX |
| Full read-only backup verification | Yes, new consented route | Independent valid/hostile ZIPs + bidirectional crypto | Native picker/providers and real UI |
| Valid-name no-overwrite copy restore | Yes, host-testable; user route blocked | Real NoteFiles loader/inventory/locks, capacity/Unicode/collision tests | Device filesystem/crash matrix/UX reconciliation |
| Notes snapshot/import integration | Yes | Same real production API used by service and Notes | Existing original Notes feature gaps remain |
| Password envelope compatibility | Yes | OpenSSL/JCA FSB1+FSB2 cross-checks | Target-device latency/provider review; no memory-hard KDF claim |
| Pure-JVM10module build closure | Yes, compilation not full behavior | Real315source compiler run +371formula cases | Complete module function suites + Android calling graph |
| Full app Rabbit1/SDK37 runnable | **Not established** | Current PR CI must be observed | Complete assemble/install + native/device acceptance |

## Remaining blockers / next highest-information test

Full original product, all-A goal and Rabbit1 runnability remain **unachieved** until
all mandatory real gates pass. The largest uncertainty is the complete Android
source/resource/dependency graph, then the actual SAF/Notes/provider/lifecycle and
native visual/AX matrix. A remote check failure must be attributed to its observed
compiler/task output, never assumed to be emulator flakiness. Full-batch atomic
restore and persistent crash journal are not provided by this per-note design.

Next: current candidate `assemblePlayDebug assembleProDebug` on maintainedJDK17 /
SDK37 in Rabbit1/CI; then run `R177BackupProviderDeviceTest` and R176 diagnostic
instrumentation on a disposable API34+ device, manually exercise actual DocumentsUI,
local/cloud provider failures, rotation/process death and native large-font/AX
visuals. Any subsequent remote findings belong in the PR/final report, not an
unearned success claim in this document.

## Extended compile audit and follow-up repairs

A further real1015source API35 experiment (all main Kotlin-root files except6
explicit Compose files) reported real defects plus2omitted Java-root helpers.
Adding those helpers closes the selected1017source graph; the excluded-file/
additional-helper manifest is `tools/r177_compile_surface.json`. The dedicated
API35 gate now reproduces that graph and prints its warnings; no broad AndroidX
filter silently hides future files.

Repairs also cover `CpuidParser` signed extended-leaf keys/range matching/Char
comparison, `FrameBudgetMonitor` an uninitialized self-reference/nonexistent
average API and inconsistent streak calculation (now O(1) updates),
`AtomicWriteJournal` invalid Map removal plus duplicate-path detection,
`FocusTraversalAuditor` a missing data property and cross-call/nonfocusable-element
state leakage, `CookieSameSiteValidator` invalid Kotlin regex escapes, and Recall
manifest writes using an API35-compatible Files method. Each is compiled and gets
actual supplied-input/real-file smoke attacks; none is described as full hardware,
performance, browser, accessibility or Recall acceptance. The whole expanded graph
still has64compiler warnings and does **not** pass `-Werror` or a complete Gradle build.

The authoritative requirement denominator remains231 exactly as recorded above.
Compile breadth does not change that census.

## Reproduce the new read-only feature on a laptop (once the app builds)

1. Open `android/` in Rabbit1 using the project's declared JDK17/SDK37 toolchain;
   build/install a debug flavor on a disposable API34+ emulator/device. This step
   is **not established locally**, and current PR Android build status must be checked.
2. In the shell's module list select **Verify encrypted backup**, read the boundary
   and explicitly enable it for this session with test data. The full **Backup**
   entry must remain unavailable; verification's export/restore buttons are disabled.
3. Select an existing bounded FSB1/FSB2 saved-note archive and enter its exact
   password. A successful result reports count/size/version/full encrypted digest;
   saved Notes must not gain any copies.
4. Optional disposable fixture: `verification/r177/sample-notes.fsb`, generated by
   the real host workflow. Public fixture password: **`a valid password α`**.
   This contains only test text, is NOT a private/recovery secret, and must never be
   reused as a real backup password. Transfer a copy to the emulator's Downloads
   and select it via the system picker. Its SHA matches the inspected host frame.
5. Run the six authored `R177BackupProviderDeviceTest` cases for actual MediaStore
   behavior separately. They do not replace DocumentsUI/lifecycle/cloud/AX testing.

Final UI keyboard hardening requests a password keyboard with autocorrection off;
this is a platform request, not a guarantee against a malicious IME. The final
source-pin/native-inventory/backup-route checks were rerun after that UI-only edit;
no native Compose execution is implied.

## Remote CI observation on first R177 push (`443ed8ff`)

The dedicated host-contracts job succeeded. More importantly, full SDK37.0 Gradle
assembly **actually produced both debug APKs** (not just API stubs):

* Play:47,610,571compressed bytes,
  SHA256`3aa6ad9bed5f88666c5be01648e39f8a80fc1176071e8ad421efbaac628467fe`.
* Pro:47,610,635compressed bytes,
  SHA256`1fdfb2d9244afff9e70e5e444fa9485744161af52afb0accb8049ad040fc9437`.

The external [native job](https://github.com/jyvplay/OSB/actions/runs/46181592512)
then failed later, so it was **not** an all-green acceptance run. Its JVM phase
reported a crypto error-message compatibility assertion and two malformed test
sources:unqualified`math.pow` and unescaped`$C$5` interpolation. R177 repairs the
clear-error phrase while retaining validation, qualifies Math.pow and escapes the
literal spreadsheet reference. No test was removed or relaxed. The new actual
crypto/backup/repair-API rerun passes3tests,80workflow assertions and30repair-API
assertions including a new check of that diagnostic phrase. Newly enabled full
JUnit execution may still expose further mismatches; no universal green claim.

A real API34 managed-device run also occurred. Its annotations explicitly report
`R176DiagnosticExportDeviceTest.actualDownloadsProviderRoundTripAndIndependentArchiveReadback=PASS`,
then`defaultFieldsAreNotCollectedAndEmptyReviewStillRequiresApproval=FAIL` because
`setHideOverlayWindows` throws without HIDE_OVERLAY_WINDOWS. This is a concrete
Activity startup regression, not emulator flakiness. The instrumentation APK
compiled; no executed result for the new R177 provider tests was observed before
the failure. The other reported device-case passes are historical feature subsets,
not a complete current-product device gate.

Repair: remove that unsupported shell request rather than add a permission; keep
FLAG_SECURE and reject Android-marked fully/partially obscured MotionEvents before
view dispatch. This does **not** provide overlay suppression. Add an authored real-
MotionEvent flag rejection test (not an actual overlay-window test). Local R176
rerun passes15tests plus actual range/decimal/ZIP/workflow/geometry/search checks
and recompiles the repaired Activity against API35. Fresh device execution of the
patch is still pending. The privacy companion retains its separately declared
HIDE_OVERLAY_WINDOWS permission and behavior; no manifest permission was added.

To make successful builds inspectable without hiding subsequent test failures,
CI now uploads`fusion-native-debug` whenever the assembly step succeeded, even if
later test/lint steps fail. The overall job remains failed when a mandatory test
fails. Those debug APKs are experimental artifacts, not acceptance certificates.
The first run skipped its old success-only APK upload; do not claim a downloadable
APK artifact existed for that run. Latest push results must be read separately.

Fetched source/device annotations and local follow-up logs are preserved beside
the initial SHA-bound evidence. Initial3582test full discovery belongs to the first
candidate; affected source/crypto/Activity gates were rerun after these narrowly
scoped CI repairs. No full post-repair Gradle/device success is inferred.
