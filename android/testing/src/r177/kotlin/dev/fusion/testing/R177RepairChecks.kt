// SPDX-License-Identifier: Apache-2.0
package dev.fusion.testing

import dev.fusion.hw.CpuidParser
import dev.fusion.perf.FrameBudgetMonitor
import dev.fusion.storage.AtomicWriteJournal
import dev.fusion.a11y.FocusTraversalAuditor
import dev.fusion.browser.model.CookieSameSiteValidator
import dev.fusion.files.RecallFolderDelineator as Recall
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.abs

/** Actual supplied-input APIs plus real Recall persistence; no hardware/browser/AX runtime claim. */
object R177RepairChecks {
    @JvmStatic fun main(args: Array<String>) {
        var count = 0
        fun yes(value: Boolean) { check(value); count++ }
        fun refuses(action: () -> Unit) { try { action() } catch (_: IllegalArgumentException) { count++; return }; error("Expected refusal") }
        val malformed = try {
            dev.fusion.security.PasswordCrypto.decrypt("pw".toCharArray(), "not a backup".toByteArray())
            error("Expected BadContainer")
        } catch (e: dev.fusion.security.PasswordCrypto.BadContainer) { e }
        yes(malformed.message?.contains("Fusion backup") == true)
        val cpu = CpuidParser.empty()
        cpu.record(0, 0, 1, 0x756e6547, 0x6c65746e, 0x49656e69)
        yes(cpu.vendorString() == "GenuineIntel")
        for (leaf in 0x80000002.toInt()..0x80000004.toInt()) cpu.record(leaf, 0, if (leaf == 0x80000002.toInt()) 0x20555043 else 0, 0, 0, 0)
        yes(cpu.brandString() == "CPU")
        cpu.record(1, 0, Int.MIN_VALUE, 1, 0, -1)
        yes(cpu.featureFlag(1, 0, 31) && cpu.featureFlag(1, 0, 32) && cpu.featureFlag(1, 0, 127))
        yes(!cpu.featureFlag(1, 0, 33) && !cpu.featureFlag(1, 0, 128) && !cpu.featureFlag(1, 0, -1))
        val frames = FrameBudgetMonitor.empty(16.0)
        yes(frames.status().averageMs == 0.0)
        frames.frame(20.0); frames.frame(10.0)
        val third = frames.frame(20.0)
        yes(third.consecutiveOverBudget == 1 && third.overBudgetCount == 2 && abs(third.averageMs - 50.0 / 3) < 1e-12)
        repeat(101) { frames.frame(20.0) }
        yes(frames.status().consecutiveOverBudget == 100 && frames.status().thermalThrottleAdvised)
        yes(frames.frame(0.0).consecutiveOverBudget == 0)
        frames.reset(); yes(frames.frameCount() == 0 && frames.status().overBudgetCount == 0)
        refuses { frames.frame(Double.NaN) }; refuses { FrameBudgetMonitor.empty(Double.POSITIVE_INFINITY) }
        val focus = FocusTraversalAuditor.empty()
        focus.addElement("one", 1, true); focus.addElement("two", 2, true); focus.addElement("decor", 0, false)
        yes(focus.audit(listOf("one", "two")).valid)
        val bad = focus.audit(listOf("two", "decor", "one"))
        yes(!bad.valid && bad.outOfOrderJumps == listOf("two" to "one") && bad.violations.size == 1)
        yes(focus.audit(listOf("one", "two")).valid) // Audits cannot inherit previous traversal state.
        yes(!focus.audit(listOf("missing")).valid)
        val journal = AtomicWriteJournal.empty()
        val one = journal.record("one", "WRITE", "0".repeat(64))
        val two = journal.record("two", "WRITE", "1".repeat(64))
        refuses { journal.record("one", "WRITE", "0".repeat(64)) }
        yes(journal.commit(one) && journal.rollback(two))
        yes(journal.clearResolved() && journal.pendingCount() == 0 && !journal.clearResolved())
        val cookies = CookieSameSiteValidator.empty()
        yes(cookies.validate("session", "value", null, "Strict", true).valid)
        yes(!cookies.validate("session", "value", null, "None", false).valid)
        for (name in listOf("a b", "a\u0000b", "a\u007fb", "a\\b", "a\"b", "a;b")) refuses { cookies.validate(name, "v", null, null, false) }
        val root = Path.of(args.single()).resolve("recall")
        val metadata = Recall.ViewedMediaMetadata("https://example.org/page", "Title", "https://example.org/media", Recall.MediaKind.IMAGE, "sample.png")
        val payload = "actual opaque media bytes".toByteArray()
        val first = Recall.saveToDisk(root, Recall.DelineationMode.BY_URL_NAME, metadata, payload)
        yes(Files.readAllBytes(root.resolve(first.relativeFilePath)).contentEquals(payload))
        val second = Recall.saveToDisk(root, Recall.DelineationMode.BY_URL_NAME, metadata, payload)
        yes(second.deduplicatedHit && second.viewCount == 2)
        yes(Recall.readManifestEntries(root.resolve(Recall.MANIFEST_FILENAME)).single().viewCount == 2)
        println("R177_REPAIR_APIS_OK assertions=$count hardware_browser_AX_runtime=false")
    }
}
