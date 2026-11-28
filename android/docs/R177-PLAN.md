# R177 research/engineering contract (A–J)

Baseline: merged R176 `9007dff3`. Work stays on `arena/015cfb00-osb`.
Goal remains the complete original v2/v2.1 specification, not another renamed
kernel portfolio. This revision repairs actual build closure and replaces the
unsafe saved-note backup system. It cannot honestly certify every original feature.
[Observed results](R177-RESULTS.md).

## Runtime honesty

Actually available/used: Git, authenticated GitHub CLI/REST; Python 3.11 unittest,
zipfile, hashlib/PBKDF2; Kotlin 2.2.21; disposable host JRE17.0.9; JCA AES/GCM,
PBKDF2, SecureRandom; real local files/OS file locks/threads; injected real stream
exceptions; Java2D/ImageIO; compile-only Android API35 stubs. Host verifiers:
cryptography46.0.3 (OpenSSL backend) and formualizer0.13.0 (independent Rust formula
engine). They are test dependencies only, not Android application dependencies.

No independent agents, human expert reviewer, theorem prover, simulator, database,
Android Studio GUI, local maintained JDK/Gradle/SDK installation, emulator or physical
device is available. GitHub CI is an external experimental build system; only its
actually observed outputs are evidence. An Android test file is not execution.
Concurrent regression/verification processes are ordinary processes, not agents.
Explicit broken stream fixtures are injected I/O faults, never simulated providers.

## A. Formal model

Objects: a trusted app-private NoteFiles root with <=256 saved notes, each <=256KiB
strict UTF-8, names following NoteFiles.validateName; cooperative writers sharing
`.notes.lock`; a saved-only snapshot of <=8MiB UTF-8; versioned bounded ZIP plaintext;
FSB1/FSB2 authenticated encrypted envelopes; explicit passwords and selected
content-provider input/output streams. Drafts, trash, settings, locks, temporary
files and external SAF trees are not notes and must not enter this backup.

Information/access: callers hold exact password characters (8..1024 UTF-16 units
at service boundary, valid surrogate pairs, no normalization), choose documents
through SAF, explicitly request export/verify/restore. There is no network client,
new permission, remote escrow, durable URI grant or ambient folder enumeration.
The shell's existing INTERNET permission and a provider's own network access remain;
local-only storage requires choosing a trusted local provider. A malicious provider
may block or discard acknowledgements. Same-UID arbitrary writers, compromised OS,
filesystem ancestors and hostile crypto providers are outside the cooperative-root
model; the root leaf and note leaves are checked without following symlinks.

Resource: input encrypted bytes <=8MiB+256KiB+48; expanded notes <=8MiB, <=256 notes,
manifest <=64KiB, each note <=256KiB. These are binary bytes (KiB=1024, MiB=1048576).
FSB2 fixed PBKDF2-HMAC-SHA256 600000 iterations, key256bits, random salt128bits and
IV96bits, GCM tag128bits; fixed32byte header is AAD. No attacker-supplied iteration
count. FSB1 decrypt compatibility uses its historical210000 iterations/no AAD.
These are operational choices, not a proof of password strength or optimal latency.
Peak heap is O(8MiB + note strings + archive buffers), not constant-memory streaming;
multiple copies and Java UTF-16 may multiply the byte limit. No target-device RAM,
throughput or latency bound has been measured.

Quantifier order for contract P: for every admitted source snapshot S and every
cooperating destination inventory D, if all provider/filesystem operations complete
according to their documented interfaces, export success implies output close and
full bounded byte-for-byte readback equality; verify success implies full tag and
archive validation and zero saved-note publications; restore validates every input
note before any publication, never intentionally overwrites a member of D, and
returns names accepted by the Notes inventory/loader. Known invalid input or
capacity failure must precede saved-note publication. For every I/O failure after
publication begins, the contract is **not** all-or-nothing: report not-confirmed,
preserve published copies, never silently delete them/automatically retry. Process
death may lose the in-memory receipt and leave a prefix; reconciliation is required.

Test success: all finite mandatory named cases execute against production and
match the independent fixture expectations, source pins pass, compiler exits are
checked, and missing external verifiers fail the dedicated gate rather than a green
skip. Exact integer/byte/string comparison; formula differential uses its existing
per-case tolerances, not a widened new tolerance. Test count, assertion count,
source count and completed feature count are separate units.

Adjacent non-solutions: saved-only backup != timeline/incremental backup or folder
sync; plaintext notes != at-rest encrypted Notes; checksum != author authentication;
password encryption != recovery or resistance to every password guess; bounded
ZIP inspection != general ZIP extraction; per-note atomic rename != atomic batch;
provider readback != cloud durability; compiler success != device runtime; host
frame != Android screenshot; a non-mutating decrypt check != a target-device restore
drill; library comparison != agreement with Excel on unsupported functions.

## B. Outcome space and threshold before committing

* H+: complete Android product with all mandatory original-spec/build/device/AX/
  privacy/performance gates. Not established here; no promotion by line count.
* H−: universal atomicity across arbitrary content providers and all note files is
  impossible with this chosen interface. Counterexample: interruption between two
  independently renamed notes leaves a prefix; an acknowledging provider can later
  discard bytes. No finite readback transcript distinguishes delayed deletion.
* H∂: P holds subject to cooperating writers and completing OS/provider operations;
  the finite host corpus and compile boundaries can substantiate this narrower claim.

Commit threshold: new bounded workflow/corpus/cross-library tests pass, 10-module
source union compiles, prior source pins are reviewed/refreshed without weakening
them, affected preservation gates pass, and the result explicitly records unrun
native verification. Open a PR, do not silently merge it. Failure of whole Android
assembly remains a blocker, not waived by the narrower host threshold.

## C. Retrieved frontier / hypotheses, not borrowed code

Consulted during R177:

* [OWASP cryptographic storage](https://github.com/OWASP/CheatSheetSeries/blob/master/cheatsheets/Cryptographic_Storage_Cheat_Sheet.md): threat-model first,
  minimize sensitive storage, use established AES and secure modes. Guidance is not
  a theorem proving this protocol; platform JCA supplies crypto, no homemade cipher.
* [OWASP password storage](https://github.com/OWASP/CheatSheetSeries/blob/master/cheatsheets/Password_Storage_Cheat_Sheet.md): Argon2id/scrypt are preferred
  memory-hard options; when PBKDF2 is chosen the SHA256 recommendation is600000.
  Work factors require target-system benchmarking. R177 keeps platform PBKDF2 for
  lightweight/no-new-runtime-dependency compatibility; it does not claim FIPS
  validation, memory hardness or best-possible password protection.
* [OWASP file upload](https://github.com/OWASP/CheatSheetSeries/blob/master/cheatsheets/File_Upload_Cheat_Sheet.md): allowlisted type/names, bounded sizes,
  distrust supplied content type, defend against overwrite and decompression bombs.
  The web server/auth/CSRF portions are not imported into an offline Android model.
* [Android ActionOpenDocument sample](https://github.com/android/storage-samples/tree/main/ActionOpenDocument): user-mediated access without broad storage
  permission. Archived2025; old sample is not API37/provider acceptance evidence.

Only documentation was read; no external implementation was copied/renamed into the
app. New source is Apache-2.0. No native library/runtime dependency was added.
cryptography is Apache-2.0 OR BSD-3-Clause, formualizer MIT, and their test-only
versions are recorded in requirements. SDK stub mirror provenance is the same
explicit compile-only Sable/android-platforms blob/hash as R176. It is not a local
SDK install, authenticated upstream distribution or Android runtime.

Open interface: native Activity/Compose build closure, picker/lifecycle/provider
behavior, target filesystem atomic rename/locks/force semantics, device crypto
performance, UI/AX layout. No retrieved result closes these interfaces for our app.
No exhaustive best-known-literature claim is made from these limited sources.

## D. Negative space (modal shortcut and detection)

Modal shortcut: bless Python kernels and compile files individually. It misses
invalid Kotlin getters, enumeration APIs, heterogeneous numeric lists, and function
declarations inserted inside a when expression. R177's whole-module source-union
compile fails on the actual baseline and detects this shortcut reproducibly.

Additional invalid result shapes and their discriminators:

1. File.isFile export leaks lock/temp files → saved-only locked snapshot fixture.
2. Unbounded provider read → bounded read test includes limit+1/non-progress.
3. Header size accepted without complete tag → truncated envelope refuses.
4. Work factor taken from attacker → fixed version policy, unknown version refusal.
5. Increase FSB1 iterations and break old backups → independent FSB1 fixture.
6. New version unauthenticated/downgrade → FSB2 AAD + valid-magic downgrade attack.
7. Only same-library encrypt/decrypt proves interop → OpenSSL↔JCA bidirectional test.
8. Wrong password publishes a prefix → unchanged saved inventory attack.
9. Authenticated malicious ZIP bypasses checks → valid-GCM invalid-ZIP attack.
10. Prefix validation misses ../, slashes or invalid names → independent ZIP corpus.
11. Small ZIP expands huge → per-note/total expanded limit including boundary fixture.
12. CRC/manifest digest trusted rather than computed → independently wrong manifest.
13. Duplicate entries become last-writer-wins → duplicate ZIP/manifest controls.
14. Restore suffix contains spaces/parentheses Notes rejects → load/list every copy.
15. Suffix steals another incoming original → a + a_restored_1 reserved-name attack.
16. Capacity checked one note at a time → 255+2 batch preflight preserves inventory.
17. A late invalid note follows a published good one → whole-batch UTF-8/name preflight.
18. Ignore concurrent Notes owner → actual held lock + two-thread contention.
19. Symlink root accepted as app data → actual symbolic-link refusal fixture.
20. Output close failure described as success → injected real close exception.
21. Readback callback called after failed close → callback-open counter remains zero.
22. Verification status can be set by a toggle → remove manual toggle; source gate.
23. Typing password proves migration complete → checklist uses observed export only.
24. Read-only verification called target restore drill → separate labels, no drill record.
25. UI disabled state alone serializes I/O → synchronized service + note OS lock.
26. Silent catch of coroutine cancellation → rethrow CancellationException.
27. Fake native screenshot → host image label and unrun native visual gate.
28. Only first 32 hex chars reported as SHA256 → complete64character digest.
29. Successful tag proves trusted author → explicit no-author/non-anonymity boundary.
30. Restore rollback deletes somebody's newer note → no deletion rollback; prefix receipt.

## E/F/G. Six independent mechanisms, concrete artifacts and A(C)

| Candidate / construction | Executable artifact / established part | A(C), specific strongest cheap attacker | Unresolved interface; gap |
|---|---|---|---|
| C1 source-closure type checking | Entire10pure-JVM modules compile together, plus historical371formula execution | Hide invalid declaration in a sibling source file; union catches it | Android dependency/resources/Compose graph; local integration gap |
| C2 lock-scoped saved snapshot | NoteFiles.exportSaved; real byte/lock fixtures exclude hidden metadata and preserve snapshot consistency among cooperating writers | Concurrent writer or symlink root; held-lock and contention tests | Arbitrary same-UID writer/ancestor replacement; outside trusted-root model |
| C3 authenticated portable versioned envelope | PasswordCrypto FSB2; legacy FSB1; OpenSSL↔JCA artifacts | Valid magic downgrade, tamper header/tag, Unicode password mismatch | Password entropy, RNG/provider correctness and device latency; external assumptions |
| C4 complete bounded archive validation | NotesBackupArchive; Python-generated valid/hostile corpus and temporary-file cleanup | Correct GCM around a path/UTF-8/bomb/duplicate ZIP; refuse before publication | Deliberate bounded subset, not arbitrary ZIP canonicalization; local narrowing |
| C5 staged no-overwrite batch publisher | NoteFiles.importCopies; reserve names, preflight capacity, force staging, per-note readback | Suffix steals incoming name;255+2capacity; invalid last note; actual writer contention | Whole-batch power-loss atomicity not provided; stronger requirement needs different store architecture |
| C6 observed I/O/UI workflow | NotesBackupService + SAF adapter + actual Verify action + authored real-provider tests | Write/close/readback failure, lost picker request, manual false verification | Native lifecycle/cloud provider/AX behavior; requires actual Android run |

The mechanisms are not six renamed kernels: compiler acceptance, cooperative OS
locking, AEAD, bounded parsing, staged filesystem publication and user-mediated
I/O have different failure modes. No test is attributed to an independent agent;
independent fixture implementations were written by the same assistant. The external
crypto/formula engines provide third-party implementation diversity, not expert review.

## H. Verification boundaries

Dedicated `run_r177_checks.py --require-external` compiles actual production source,
executes actual JVM/OS/JCA workflows, compares independently authored ZIP fixtures,
performs bidirectional cross-library crypto and reruns R73's canonical/third-engine
formula comparisons. Missing cryptography is an explicit skip in general discovery,
but a hard precondition failure in dedicated CI. No silent package installation.

Optional API35 compile checks actual BackupEngine references against API stubs and
the real coroutine library; it does not compile Compose, app resources or manifest
merge. Six actual MediaStore instrumentation tests are authored for Android; they
are not a fake provider or a local execution claim. Local regression logs and source
SHA bindings are preserved with results. The host PNG is generated only from actual
workflow observations and is never substituted for native screenshot acceptance.

## I. Repairs get new attackers, not inherited trust

Getter/archive/numeric/when-expression repair → compile complete source closure and
rerun371formulas. Envelope repair → independent legacy/new vectors and downgrade
attack. Restore naming repair → incoming-reservation and long Unicode names.
Capacity/prevalidation repair → reject late invalid note and over-capacity batch
before any publication. UI honesty repair → prohibit manual verifier toggle and
wire actual worker result; native acceptance remains open. Every changed source
binding is re-reviewed; no source gate or test is deleted to manufacture green.

## J. Stopping rule

Only report H∂ if mandatory local gates pass. Open PR even though H+ is not proven,
with exact observed remote check status. Do not declare full Rabbit1 runnability,
complete original spec, theoretical optimality or all-module Class A. Highest-
information next test is the current complete Android build, followed by the new
real-provider tests plus actual DocumentsUI/native visual/AX/lifecycle runs. Known
financial/ETS approximation contracts are not certified by a successful compiler.

## Integration refinement discovered during review

The original full Backup module is BLOCKED by S7, so merely wiring a BackupScreen
button would not create a usable feature. Preserve that guard. A separate
`backup-check` CONSENT_REQUIRED policy entry permits only selected-file verification;
its screen disables writes and receives no-op export/restore callbacks. Full backup
callbacks still require the original blocked policy. Four actual JVM admission
assertions and a source route check target bypasses. Read-only verification is the
new reachable feature; encrypted export/copy restore is a host-tested subsystem
behind the original safety gate, not an enabled unverified write feature.

Expanded compile proof artifact: explicit6Compose-source exclusions and2Java-root
helpers in `r177_compile_surface.json`;1017production files type-check against real
API35 stubs with64warnings visible. This supersedes neither the10complete-pure-JVM-
module graph nor full Android/Compose/Java-root Gradle acceptance. Patch-specific
real API checks cover six additional owners and29assertions; hardware/AX/browser
runtime remains outside those supplied-input checks.

## External verification changed the known boundary

The first PR push did assemble both real SDK37 APKs. CI then exposed malformed
JUnit test sources and a crypto error-message compatibility regression. A real
API34 Activity launch exposed missing overlay-hide permission; one independent
Downloads-provider case passed. Repair the unsupported call without permission
expansion, retain secure-window policy, and add pre-dispatch obscured-touch
rejection. This replaces the earlier unknown runtime boundary with an observed
failure plus a locally API-compiled repair, not a successful device claim. Full
Backup stays blocked by S7, with only read-only verification admitted.
