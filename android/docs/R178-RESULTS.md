# R178 — results and exact remaining frontier

## Delivered systems

* Repaired real public formula reachability for BESSELK/BESSELY. Before the repair **every** public Bessel probe returned #NAME? despite private helpers and source gates claiming coverage.
* Replaced unstable factorial/cancelling K calculations and divergent Y tails with bounded quadrature, stable base-order recurrence, scaled K high-order recovery and least-term asymptotic summation. Explicit finite resource domain: x=[1e-300,1e12], nonnegative order truncated toward zero, <=1000; overflow/out-of-domain -> #NUM!. Existing J/I implementation is retained.
* Added an actual authenticated archive reader through BackupEngine, NotesBackupService, MainActivity and BackupScreen: sorted inventory, case-insensitive name filter, twelve-entry pages, exact UTF-8 sizes/line counts/SHA-256, bounded plain-text previews, escaped control/bidi formatting, surrogate-safe truncation and explicit Forget. Full authentication/validation precedes disclosure. No links, Markdown execution, clipboard, restore, note comparison or new permissions.
* Reader state is transient, not saved/restored. Forget/background/recreation/panel disposal drops references; generation checks reject a late async result after its session closed. Password field clears on stop. Managed-memory erasure is NOT guaranteed; the existing private decrypted ZIP staging remnant on process death remains a limitation. Background/late-result behavior is source-reviewed but not yet device-verified.
* Moved live lazy semantics bounds/config reads to the UI thread. Added a separate real-capture-then-20-edits device regression and a real MediaStore/adapter/reader/UI filter-preview-pagination-forget test. These tests do not pretend to exercise DocumentsUI selection or certify all lifecycle paths.
* Restored the narrow Office device inventory: the first R178 candidate accidentally added a method to a whole-class-selected fixture. The source gate correctly failed; the regression now has its own class in the full device suite. No expected-case waiver or tolerance loosening.

## Executed evidence

`verification/r178/bessel.json`: **684 numeric probes (672 distinct)** against mpmath 1.3.0 at 70 decimal digits, **654 finite references + 30 overflow refusals + 14 resource-domain refusals**, zero mismatches. Maximum measured relative error (1e-290 denominator floor) **8.300375217560446e-13**. Actual 106-production-source Kotlin/JVM compile with `-Werror`, zero warnings. JVM startup+execution time is recorded, NOT a benchmark or Android budget measurement. Source and harness SHA-256 pins bind the result. No JUnit or Android execution is inferred.

The wider high-order oracle experiment hit mpmath convergence failure at K_500(2000); it was **not** counted as a pass. The explicit 48-probe high-order subset (including K_1000(1000), representable despite base-order binary64 underflow) passed. This finite evidence is not a global analytic error bound.

Actual saved-note encrypted export/readback/verify/restore plus inspection/adversary workflow: **104 assertions passed**, real files/locks/JCA crypto, not Android. New attacks include wrong password, sorted/filter inventory, attempted public-list mutation, exact UTF-8 byte counts/digests, absent name, zero/excess preview bounds, empty note, bidi/NUL escaping, 6000-unit emoji input and surrogate-safe truncation. Saved notes unchanged by inspection; scratch directory empty after normal completion. Existing 80 workflow assertions were preserved, not replaced.

Actual BackupEngine/API35 compile with coroutines and repaired backend, `-Werror`: **PASS**. Compile-only Android jar is not a runtime or APK.

24 focused source/mutation/Office-inventory checks: **PASS**. `check_project.py --keep`, source inventory and 50-module source-pin census: **PASS**. An initial source test itself matched a comment containing rememberSaveable; repaired it to use the existing Kotlin code-only scanner and reran. After guard repair and pin refresh, full host discovery **3586 tests, 3143 passed / 443 skipped, 169.962 seconds, exit 0** on 1f6c4fa7. No skipped test is counted as an executed pass. It includes the actual 315-production-source/10-JVM-module compile (3 compiler warnings), 97 independent ZIP cases, and Python/OpenSSL↔JCA crypto interop. The deliberate R73 tamper-control prints a mismatch and is correctly rejected by its test; this does not turn the overall exit-0 run into a formula mismatch pass.

A final source-reviewed UI delta makes the entire inventory dialog scrollable for small/IME-reduced viewports and gives the filter an explicit Done-to-hide-IME action. Its corresponding test reveals pagination controls through the scroll ancestor. **32 affected source/pin/Office-inventory tests pass after this delta**, together with check_project --keep. The 3586-test full run belongs to the immediately preceding source state, not a new complete run after that small UI delta. The backend/numeric source hashes are unchanged.

## Important FAILED legacy audit — not hidden

`verification/r178/legacy-frontier.json`: **558 disagreements among 1,724 existing R120–R140 corpus rows**, executing the actual public FormulaEval entry point. The command exited **1** as intended. This is a consistency inventory, NOT 558 independently proven product defects: legacy expected values, arity/type/array contracts and generators themselves need independent review. It also only compares scalar/top-left cells; it is not the complete JUnit suite.

R121's expanded 270-row corpus matches. Other rounds have unresolved reachability, array handling, numeric/text/type and/or invalid-expectation problems. No tests were disabled and no legacy expected values were rewritten to make this report green. In particular optional DELTA semantics conflict with some later corpus rows. Do not change earlier good behavior merely to satisfy a correlated bad oracle.

One correction to the initial investigation: the old numeric Y0(2)=0.5103756726497453 was essentially correct; its comment 0.5103756676150117 was wrong. Both now use the independently computed 0.5103756726497451. K0(10)'s old 1.778006069145861e-5 was also wrong (but hidden by loose absolute tolerance); correct 1.778006231616765e-5. The invalid requirement that K0(10) and K0(11) be almost equal is replaced by each argument's own reference.

## Previous external frontier, honestly resolved only where observed

On f3a393fe, real SDK37 both-flavor APK assembly and host jobs passed. The API34 annotations show **all seven reported R176 diagnostic cases** and **all six R177 provider cases** PASS, including wrong password, malformed authenticated input, collision copies, file-scheme refusal, export/readback and no-write verification. The whole device job still FAILED on R54 SnapshotStateObserver cross-thread access; whole source/JVM job FAILED on Bessel tests. These old subset passes are not proof of R178 UI behavior.

The first R178 revision ee56e824 failed the source Office-selection gate; that concrete failure has been repaired by separating the new device class. On **1f6c4fa7**, external source contracts pass and **both actual SDK37 APKs assemble**, including the new Compose reader. Play: **47,676,107 bytes**, SHA-256 `3223362e22de7b8044626380a896d56ac5caca27055cf4d0de928ef6db01efc7`; Pro: **47,676,171 bytes**, SHA-256 `d144522c3a0c06ff52af40a1d2cf82b426f7db4e2b238d925cde5caeac01213f`. These are compressed debug APK bytes, not installed size/RSS or release acceptance. The subsequent real JVM job still **FAILS**, now explicitly reporting **R122PhiTest** failures (reachability/semantics), consistent with the separately exposed legacy frontier. No whole-suite success is inferred from the improved first failing class. Its annotations are preserved. The final scrolling/IME-only delta follows that build and is not included in those APK hashes; latest-candidate CI remains separately observable. External Actions logs/artifacts redirected to unreachable Azure hosts in this sandbox (EOF); annotations remain accessible. No unviewed screenshot is described as visually inspected. No new actual Android visual, physical-device, API37 runtime, Rabbit GUI, energy/RSS, anonymity or full fault-matrix acceptance is claimed.

## Full census / completion status

* Substantial testable module subsets: **50/50 (100%)**.
* Full Class A: **0/50 (0%)**; unfinished: **50/50 (100%)**.
* Requirement register: **231** rows — **221 partial/unverified, 6 not implemented, 3 excluded, 1 superseded, 0 verified complete**.
* Full Backup remains **BLOCKED by S7**. Read-only selected-archive inspection is separately consented; it is not a restore drill or a bypass.
* No statement that every original feature is complete, that missing original requirements were recovered, or that quantity/quality exceeds every earlier turn is supported.

## Reproduce

From repository root (preinstalled tool cache required; never installs dependencies silently):

```sh
python3 -m pip install --require-hashes --only-binary=:all: \
  --target .cache/r178/python -r android/tools/r178_verifiers_requirements.txt
PYTHONPATH=.cache/r178/python:android/tools python3 android/tools/run_r178_bessel.py \
  --report .cache/r178/bessel-rerun.json
# This second command intentionally FAILS while legacy disagreements remain:
PYTHONPATH=.cache/r178/python:android/tools python3 android/tools/run_r178_bessel.py \
  --report .cache/r178/bessel-rerun.json --legacy-report .cache/r178/legacy-rerun.json
cd android
PYTHONPATH=tools python3 -m unittest discover -s tools -p 'test_*.py' -v
python3 tools/check_project.py --keep
# Android SDK/Gradle and actual device required:
./gradlew :app:assembleProDebug :app:assemblePlayDebug :format:ooxml:test
./gradlew :app:pixel6Api34ProDebugAndroidTest
```

mpmath 1.3.0 is an independent host-only BSD-3-Clause verifier, never an APK dependency. Wheel SHA is pinned in tools/r178_verifiers_requirements.txt. Mathematical definitions were researched clean-room (DLMF 10.32.9/10.9.2/10.17; no external implementation copied). See https://github.com/mpmath/mpmath/tree/1.3.0 and https://github.com/androidx/androidx/tree/androidx-main/compose/ui/ui-test for independent verifier/thread-ownership research. Definitions/research are not execution evidence.

## PR / merge

Work continues on PR70, https://github.com/jyvplay/OSB/pull/70. R178 explicitly requests merge. The exact final merge outcome and current external check state must be confirmed with gh and posted on the PR; this document does not predeclare either success or a green whole suite. Normal merge only; no admin/protection bypass, auto-merge or hidden failed status.


## Closing disposition

R178's merge request is explicit even though full feature acceptance remains unmet. The PR has been warned about the real JVM failure and legacy disagreements. A normal `gh pr merge 70 --merge` will be attempted after the final evidence/source commit; protection refusal must remain a refusal. The PR comment/confirmed GitHub state, not this prospective sentence, is the authoritative merge outcome. This is a development merge, not a release-readiness endorsement. New device/visual results remain unclaimed until actually observed.
