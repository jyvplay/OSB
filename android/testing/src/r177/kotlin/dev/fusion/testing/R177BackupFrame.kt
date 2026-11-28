// SPDX-License-Identifier: Apache-2.0
package dev.fusion.testing

import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO

/** Real host protocol observation only. NOT an Android screenshot, UI mock or native layout test. */
object R177BackupFrame {
    @JvmStatic fun main(args: Array<String>) {
        val root = Path.of(args.single())
        val data = Files.readAllLines(root.resolve("observations.tsv")).associate {
            val pair = it.split('\t'); pair[0] to pair[1]
        }
        require(data["verified_without_writes"] == "true" && data["existing_note_preserved"] == "true")
        val image = BufferedImage(1200, 640, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g.color = Color(19, 25, 34); g.fillRect(0, 0, image.width, image.height)
            fun text(value: String, x: Int, y: Int, size: Int, color: Color = Color(230, 236, 244)) {
                g.font = Font("SansSerif", Font.PLAIN, size); g.color = color
                check(g.fontMetrics.stringWidth(value) <= image.width - x - 28) { "Host frame text overflow" }
                g.drawString(value, x, y)
            }
            text("R177  |  Actual encrypted-note workflow", 36, 56, 30)
            text("HOST EXECUTION RECORD — not an Android screenshot or native UI acceptance", 36, 94, 19, Color(255, 208, 116))
            g.color = Color(35, 48, 62); g.fillRoundRect(28, 122, 1144, 344, 20, 20)
            text("EXPORT + READBACK", 52, 166, 23, Color(132, 224, 196))
            text("${data["exported_notes"]} saved notes  •  ${data["sealed_bytes"]} encrypted bytes  •  FSB2 / AES-256-GCM", 52, 204, 22)
            text("Full encrypted-envelope SHA-256:", 52, 246, 18)
            g.font = Font("Monospaced", Font.PLAIN, 21); g.color = Color.WHITE
            val hash = requireNotNull(data["sha256"]); require(hash.matches(Regex("[0-9a-f]{64}")))
            g.drawString(hash, 52, 280)
            text("VERIFY   →   full decrypt + bounded archive validation; saved notes unchanged", 52, 330, 21)
            text("RESTORE →   ${data["restored_copies"]} new copies; original note still contains its old bytes", 52, 370, 21)
            text("${data["assertions"]} assertions  •  real files, OS locks, injected I/O failures and JCA", 52, 420, 20)
            text("Limits: 256 notes / 256 KiB each / 8 MiB total. No drafts, trash, locks or SAF trees.", 36, 508, 20)
            text("Atomic per note, not per batch. Failure may leave copies: inspect before retrying.", 36, 548, 20)
            text("No device/provider durability, anonymity, native accessibility or full-product claim.", 36, 588, 20, Color(255, 208, 116))
        } finally { g.dispose() }
        ImageIO.write(image, "png", root.resolve("backup-protocol.png").toFile())
        println("R177_HOST_FRAME_OK observations=actual android_ui=false")
    }
}
