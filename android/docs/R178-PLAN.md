# R178 — executable reachability, numeric correctness, native evidence, archive inspection

## A. Quantified contract / resources

For each supplied formula in the finite committed corpus and the seeded independent differential run, execute the actual compiled FormulaEval public API, not private helpers. For finite Bessel results in the tested domain, require |error| <= max(2e-12*|reference|, 2e-13 for Y / 1e-290 for K); the committed JUnit corpus retains its stricter existing absolute-or-relative 1e-12 contract. Numeric overflow refuses. Explicit supported resource domain: finite x in [1e-300,1e12], nonnegative order truncated toward zero <=1000. Outside it #NUM!, without order-sized allocation or billions of iterations. This is a bounded binary64 implementation, NOT a proof for every real x or a full spreadsheet-compatibility certificate.

Native test actions must execute on an actual device to count as device evidence. No local SDK/device exists; external Actions is accessible through gh, but log/artifact transport may fail. A successful build is not a test pass. No timeout, failed gate, source-only check or skip is promoted to success. Original full application specification is not supplied anew; the existing 231-row register and 50-module census are the available scope, not a reconstruction of missing requirements.

H+: finite behavioral evidence plus all mandatory CI checks on the exact candidate, no known counterexample within the declared measured subset. H-: any reproducible wrong result, unsafe publication, unauthorized action, layout-thread failure or false acceptance. Boundary: absent devices, unreachable artifacts, unavailable original spec, unmeasured device/performance/energy/security properties stay unverified. Full Class A requires feature-wide acceptance, not one successful subset.

## B–D. Frontier and false-solution detector

Observed f3a393fe frontier: real SDK37 both-flavor assembly and host jobs passed; JVM Bessel cases failed; API34 R54 failed with SnapshotStateObserver cross-thread access. All reported R176 diagnostic and six R177 provider cases passed. Branch remains PR70; merge requested, never infer merge from a successful push.

Reject these shapes: (1) helper exists but public dispatch absent; (2) source test called runtime test; (3) correlated float generator called independent oracle; (4) wrong hardcoded reference; (5) equality demanded at distinct arguments; (6) divergent asymptotic tail summed; (7) factorial overflow; (8) negative fractional order silently truncates to zero; (9) huge order saturates Int then loops; (10) K underflows before high-order recurrence can recover it; (11) wrong Y odd-series sign; (12) sparse crossover coverage; (13) JUnit LFS pointer called a JAR; (14) APK assembly called suite success; (15) failed PixelCopy called visual acceptance; (16) live semantics node called immutable snapshot; (17) old CI revision attributed to new code; (18) metadata inspection called restore; (19) SHA fingerprint called authorship/durability; (20) module subset count called full Class A. Modal detector: require public-entry execution, independently sourced expected values, exact candidate identity and honest evidence-type labels.

## E–G. Distinct mechanisms / artifacts / falsifiers

1. Public dispatcher routing: FormulaEval and formula-entry probe. Established public reachability on host; Android execution pending. Delete dispatcher name: must fail.
2. Stable quadrature/scaled recurrence: bounded Gauss-Legendre integrals for K and crossover Y, least-term asymptotic for large Y. Actual product compile and 636 differential probes; not a formal global error bound. Attack tiny x, order>x, overflow and underflow-recovery.
3. Independent high-precision references: Decimal(100) corpus generator and external mpmath(70) cross-check. Distinct arithmetic/algorithm from product quadrature. Not universal independence for recurrence identities. Attack sign, crossover and known constants.
4. UI-thread evidence ownership: live bounds/config evaluation moved into runOnIdle; real capture-then-edit regression authored. No local device execution. Falsifier: actual device cross-thread failure or deadlock.
5. Authenticated selected-archive inspection: planned bounded metadata inventory and explicit forget, no note writes or new permissions. Must test actual service/SAF/UI paths separately. Falsifier: wrong password exposes old inventory, content leaks into saved state, or inspection changes saved files.
6. Release/evidence closure: source pin regeneration without removal, complete host discovery, external both-flavor/JVM/device results, explicit PR merge. No protection bypass or status waivers. Falsifier: any mandatory failure remains or final merge status is not MERGED.

## H–J. Repair loop and strongest artifact

Record attacks before/after, retain failures and rerun affected mechanisms. In particular initial public probes returned #NAME? for every Bessel call; after routing, the new asymptotic Y sign was exposed by mpmath and repaired. Tiny/large/high-order recurrence remains an explicit adversary, not merely nominal references. Exact results, remaining gaps, census and merge outcome belong in R178-RESULTS.md when observed. Do not promise every original feature is Class A or that this turn exceeds all earlier turns in quantity.
