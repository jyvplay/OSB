// SPDX-License-Identifier: Apache-2.0
package dev.fusion.testing
import dev.fusion.ooxml.FormulaEval
import java.util.Base64
/** Actual public entry point. No private reflection, JUnit substitutes or platform stubs. */
object R178FormulaProbe {
    @JvmStatic fun main(args: Array<String>) {
        generateSequence(::readLine).forEach { formula ->
            try {
            val got = FormulaEval.evaluateFormulaAsGrid(formula, emptyMap())[0][0]
            println(if (got is FormulaEval.CellValue.Num) got.value.toString()
                else if (args.contains("--encoded")) "S:" + Base64.getEncoder().encodeToString(got.displayText().toByteArray())
                else got.displayText())
            } catch (error: Exception) {
                // Diagnostic mode must preserve per-formula exceptions, never silently omit rows.
                println("E:" + error.javaClass.simpleName)
            }
        }
    }
}
