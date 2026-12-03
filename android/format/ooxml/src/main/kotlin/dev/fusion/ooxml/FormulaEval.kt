// SPDX-License-Identifier: Apache-2.0
package dev.fusion.ooxml

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Clean-room SpreadsheetML reactive dependency-DAG formula engine over [ColLetters],
 * [SheetRange], and [CellErr] (`ECMA-376 Part 1 §18.17`).
 *
 * Advances `:format:ooxml` beyond `DecimalSheet` (`<=256` arithmetic-only cells, no strings,
 * no booleans, no error propagation, no ranges beyond `SUM`) into a typed spreadsheet kernel:
 * - Values: [CellValue.Empty], [CellValue.Num], [CellValue.Text], [CellValue.Bool], [CellValue.Err].
 * - Operators: `= <> < <= > >=`, `&`, `+ -`, `* /`, `^`, unary `+/-`, postfix `%`.
 * - Cell & rectangular range references (`A1`, `$B$2`, `A1:C10`) with `$` anchoring accepted.
 * - 19 pure functions: `SUM`, `AVERAGE`, `MIN`, `MAX`, `COUNT`, `COUNTA`, `IF` (lazy),
 *   `IFERROR` (lazy), `AND`, `OR`, `NOT`, `ABS`, `ROUND`, `MOD`, `INT`, `LEN`, `CONCAT`,
 *   `INDEX`, `MATCH` (exact `match_type = 0`).
 * - Topological evaluation refusing circular dependencies with an explicit witness cycle, plus
 *   [dirtyDependents] for incremental reactive recalculation when upstream cells change.
 */
object FormulaEval {
    const val SCOPE =
        "Typed single-sheet DAG formula engine (300 pure functions R53 expanding 260 pure functions R52 expanding 215 pure functions expanding 168 pure functions R50, 130 pure functions R49, 95 pure functions R48, 61 pure functions R47, and 35 pure functions R46 baselines: HANKEL/TOEPLITZ/VANDERMONDE/KRONECKER/CONVOLVE1D/PARETOGRID + COMPLEX/IMREAL/IMAGINARY/IMABS/IMARGUMENT/IMCONJUGATE/IMSUM/IMSUB/IMPRODUCT/IMDIV/IMPOWER/IMSQRT/IMEXP/IMLN/IMSIN/IMCOS + COUPDAYS/COUPDAYBS/COUPDAYSNC/COUPNUM/COUPPCD/COUPNCD/DURATION/MDURATION + BETA.DIST/TDIST.2T/TDIST.RT/F.DIST.RT/FISHER/FISHERINV/STANDARDIZE/CONFIDENCE.T/HARMEAN/TRIMMEAN/DEVSQ/AVEDEV/SERIESSUM/MULTINOMIAL + OUTERPRODUCT/CUMSUM/DIFFARRAY/MOVINGAVERAGE/ZSCOREGRID/DIAGONAL + WEIBULL.DIST/HYPGEOM.DIST/NEGBINOM.DIST/LOGNORM.DIST/LOGNORM.INV/GAMMA/GAMMA.DIST/CHISQ.DIST/CHISQ.DIST.RT/BESSELJ/BESSELI/BESSELK/BESSELY/ERF.PRECISE/ERFC.PRECISE/PHI/DELTA/GESTEP/CHISQ.TEST/F.TEST/Z.TEST/T.TEST/SKEW.P + TBILLEQ/TBILLPRICE/TBILLYIELD/DISC/INTRATE/RECEIVED/PRICEDISC/YIELDDISC + PERMUTATIONA/SEC/CSC/COT/SECH/CSCH/COTH/ACOT/ACOTH/OCT2BIN/OCT2HEX/HEX2OCT/BIN2OCT/TEXTBEFORE/TEXTAFTER/ENCODEURL/UNICHAR/UNICODE + EXPAND/TRIMRANGE/GROUPBY/PIVOTBY/LINEST/LOGEST/FLATTEN + NORM.S.DIST/NORM.S.INV/NORM.DIST/POISSON.DIST/BINOM.DIST/EXPON.DIST/CONFIDENCE.NORM/XNPV/XIRR/ACCRINT/ACCRINTM/GEOMEAN/SKEW/KURT/RSQ/STEYX/COVARIANCE.P/COVARIANCE.S + SLN/SYD/DDB/MIRR/IPMT/PPMT/CUMIPMT/CUMPRINC/EFFECT/NOMINAL + BASE/DECIMAL/ROMAN/ARABIC/COMBINA/FACTDOUBLE/QUOTIENT/MROUND/SQRTPI/DEGREES/RADIANS/ISOWEEKNUM/ADDRESS/PERCENTOF/ARRAYTOTEXT/VALUETOTEXT + matrix MMULT/MINVERSE/MDETERM/MUNIT + FREQUENCY/TREND/GROWTH + lexical LAMBDA closures + ISOMITTED + HOFs + dynamic array shapers, ranges, CellErr propagation, cycle refusal, dirty-dependent closure); volatile NOW/RAND/INDIRECT and single-sheet 3D refs refused. R116 exposes the trigonometry the reciprocal kernels already used internally: SIN/COS/TAN/ASIN/ACOS/ATAN/ATAN2/SINH/COSH/TANH/ASINH/ACOSH/ATANH + PI. R127 adds DOLLAR/FIXED currency and fixed-decimal text formatting, TIMEVALUE text-to-time serial, COLUMN/ROW cell-reference lookup, and COLUMNS/ROWS array dimension queries. R128 adds T (text or empty) and N (number or zero) value conversion functions. R129 adds SHEET/SHEETS sheet reference functions (single-sheet engine always returns 1). R130 adds DAVERAGE/DCOUNT/DCOUNTA/DGET/DMAX/DMIN/DPRODUCT/DSTDEV/DSTDEVP/DSUM/DVAR/DVARP database aggregation functions with header-based field resolution and criteria-range filtering (AND across columns, OR across criteria rows). R132 adds IMCSC/IMSEC/IMSECH/IMSINH/IMTAN complex trigonometric/hyperbolic functions operating on complex numbers in x+yi or x+yj format. R131 adds AMORDEGRC/AMORLINC French amortization, DB fixed-declining depreciation, ISPMT interest payment, PRICE/PRICEMAT bond price, YIELD/YIELDMAT bond yield functions. R133 adds IMCOSH/IMCOT/IMCOTH complex hyperbolic functions (cosh/cot/coth of complex numbers), VDB variable-declining-balance depreciation, and ODDFPRICE/ODDFYIELD/ODDLPRICE/ODDLYIELD odd-coupon-period bond price/yield functions. R134 adds FORECAST.ETS/FORECAST.ETS.CONFINT/FORECAST.ETS.SEASONALITY/FORECAST.ETS.STAT exponential triple-smoothing (Holt-Winters) forecasting functions. R135 adds CONCATENATE legacy text-concatenation alias for CONCAT. R136 adds TEXTSPLIT text-splitting into a dynamic array with optional row delimiter, ignore-empty, case-insensitive match mode, and pad-with value. R137 adds HYPERLINK(link_location, [friendly_name]) — returns the friendly name when given, otherwise the link location text. R138 adds IMCSCH/IMLOG2/IMLOG10 complex functions (cosecant, base-2 and base-10 logarithm of complex numbers). R139 adds AREAS(reference) — returns the number of areas in a reference (always 1 in the single-sheet engine). R140 adds CEILING.PRECISE/FLOOR.PRECISE/ISO.CEILING (precision rounding away/toward zero) and MODE.MULT (all most-frequent values)."

    const val MAX_CELLS = 16_384
    const val MAX_RANGE_CELLS = 16_384L
    const val MAX_FORMULA_CHARS = 4_096
    const val MAX_AST_DEPTH = 64
    const val MAX_LAMBDA_CALL_DEPTH = 32

    private val VOLATILE_OR_DYNAMIC = setOf(
        "NOW", "TODAY", "RAND", "RANDBETWEEN", "INDIRECT", "OFFSET", "CELL", "INFO",
    )

    sealed interface CellValue {
        data object Empty : CellValue
        data class Num(val value: Double) : CellValue {
            init {
                require(value.isFinite()) { "non-finite spreadsheet number $value" }
            }
        }
        data class Text(val value: String) : CellValue
        data class Bool(val value: Boolean) : CellValue
        data class Err(val error: CellErr.Err) : CellValue

        fun displayText(): String = when (this) {
            Empty -> ""
            is Num -> formatCanonicalNumber(value)
            is Text -> value
            is Bool -> if (value) "TRUE" else "FALSE"
            is Err -> error.literal
        }
    }

    sealed interface CellInput {
        data object Blank : CellInput
        data class NumberLiteral(val value: Double) : CellInput {
            init {
                require(value.isFinite()) { "non-finite number literal $value" }
            }
        }
        data class TextLiteral(val value: String) : CellInput
        data class BoolLiteral(val value: Boolean) : CellInput
        data class ErrorLiteral(val error: CellErr.Err) : CellInput
        data class Formula(val expression: String) : CellInput {
            val body: String = expression.trim().removePrefix("=").trim()
            init {
                require(body.isNotEmpty() && body.length <= MAX_FORMULA_CHARS) {
                    "formula length outside 1..$MAX_FORMULA_CHARS"
                }
            }
        }
    }

    data class EvaluatedSheet(
        val values: Map<String, CellValue>,
        val evaluationOrder: List<String>,
        val dependencies: Map<String, Set<String>>,
    )

    fun evaluateSheet(cells: Map<String, CellInput>): EvaluatedSheet = evaluateSheet(cells, materializeFormulaResults = true)

    // SpillSheetEngine uses a temporary cell to evaluate a subexpression, not an actual
    // output cell. Preserve the intermediate Empty value in that private probe context.
    internal fun evaluateSheetForSubexpression(cells: Map<String, CellInput>): EvaluatedSheet =
        evaluateSheet(cells, materializeFormulaResults = false)

    private fun evaluateSheet(cells: Map<String, CellInput>, materializeFormulaResults: Boolean): EvaluatedSheet {
        require(cells.size <= MAX_CELLS) { "sheet exceeds $MAX_CELLS populated cells" }
        val canonicalInputs = LinkedHashMap<String, CellInput>(cells.size)
        for ((rawRef, inp) in cells) {
            val norm = canonicalCellRef(rawRef)
            require(norm !in canonicalInputs) { "duplicate cell reference '$rawRef' -> '$norm'" }
            canonicalInputs[norm] = inp
        }

        val parsedAsts = LinkedHashMap<String, Expr>()
        val deps = LinkedHashMap<String, Set<String>>()
        for ((ref, inp) in canonicalInputs) {
            if (inp is CellInput.Formula) {
                val ast = Parser(inp.body).parseFull()
                parsedAsts[ref] = ast
                val d = LinkedHashSet<String>()
                collectDeps(ast, d)
                deps[ref] = d
            } else {
                deps[ref] = emptySet()
            }
        }

        val formulaTexts = LinkedHashMap<String, String>()
        for ((ref, inp) in canonicalInputs) {
            if (inp is CellInput.Formula) formulaTexts[ref] = "=" + inp.body
        }
        val state = runtimeState.get()
        val priorFormulaTexts = state.formulaTexts
        state.formulaTexts = formulaTexts
        try {
        val order = topoSort(canonicalInputs.keys, deps)
        val evaluated = LinkedHashMap<String, CellValue>(canonicalInputs.size)
        for (ref in order) {
            val inp = canonicalInputs[ref]!!
            evaluated[ref] = when (inp) {
                CellInput.Blank -> CellValue.Empty
                is CellInput.NumberLiteral -> CellValue.Num(normalizeNegZero(inp.value))
                is CellInput.TextLiteral -> CellValue.Text(inp.value)
                is CellInput.BoolLiteral -> CellValue.Bool(inp.value)
                is CellInput.ErrorLiteral -> CellValue.Err(inp.error)
                is CellInput.Formula -> {
                    // An empty reference can remain empty *inside* an expression (for example,
                    // a range aggregate ignores an empty source). Once a scalar formula result
                    // is stored in a cell, however, Excel-style evaluation exposes that result as
                    // numeric zero rather than an unoccupied cell. Do not conflate this with a
                    // formula returning explicit empty text, which remains a counted text value.
                    val result = evalExpr(parsedAsts[ref]!!, evaluated)
                    if (materializeFormulaResults && result == CellValue.Empty) CellValue.Num(0.0) else result
                }
            }
        }
        return EvaluatedSheet(evaluated, order, deps)
        } finally {
            state.formulaTexts = priorFormulaTexts
        }
    }

    /**
     * Returns all transitive downstream formula cells affected by mutating [changedRefs],
     * ordered topologically so an incremental recalculator visits every dependency once.
     */
    fun dirtyDependents(dependencies: Map<String, Set<String>>, changedRefs: Set<String>): List<String> {
        val reverse = HashMap<String, MutableList<String>>()
        for ((cell, upstreams) in dependencies) {
            for (u in upstreams) reverse.getOrPut(u) { ArrayList() }.add(cell)
        }
        val dirty = LinkedHashSet<String>()
        val queue = ArrayDeque<String>()
        for (raw in changedRefs) {
            val norm = canonicalCellRef(raw)
            queue.addLast(norm)
        }
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            for (down in reverse[cur].orEmpty()) {
                if (dirty.add(down)) queue.addLast(down)
            }
        }
        if (dirty.isEmpty()) return emptyList()
        val subDeps = dirty.associateWith { cell -> dependencies[cell].orEmpty().intersect(dirty) }
        return topoSort(dirty, subDeps)
    }

    fun canonicalCellRef(raw: String): String =
        SheetRange.parseCell(raw.trim().replace("$", "")).toA1()

    fun formatCanonicalNumber(v: Double): String {
        val clean = normalizeNegZero(v)
        val asLong = clean.toLong()
        return if (clean == asLong.toDouble() && abs(clean) < 1e15) {
            asLong.toString()
        } else {
            clean.toString()
        }
    }

    private fun normalizeNegZero(v: Double): Double = if (v == 0.0) 0.0 else v

    // ---- AST & Parser ------------------------------------------------------

    private sealed interface Expr {
        data object OmittedArg : Expr
        data class NumLit(val v: Double) : Expr
        data class StrLit(val v: String) : Expr
        data class BoolLit(val v: Boolean) : Expr
        data class ErrLit(val e: CellErr.Err) : Expr
        data class CellRef(val a1: String) : Expr
        data class SymbolRef(val ident: String) : Expr
        data class RangeRef(val range: SheetRange.Range) : Expr
        data class ArrayLit(val rows: List<List<Expr>>) : Expr
        data class Unary(val op: Char, val arg: Expr) : Expr
        data class Percent(val arg: Expr) : Expr
        data class Binary(val op: String, val left: Expr, val right: Expr) : Expr
        data class Call(val name: String, val args: List<Expr>) : Expr
        data class Invoke(val callee: Expr, val args: List<Expr>) : Expr
    }

    private sealed interface RichBinding {
        data object Omitted : RichBinding
        data class Grid(val rows: List<List<CellValue>>) : RichBinding
        data class Closure(
            val params: List<String>,
            val body: Expr,
            val capturedEnv: Map<String, CellValue>,
            val capturedRich: Map<String, RichBinding>,
        ) : RichBinding
    }

    private class EvalRuntimeState {
        var richScopes: Map<String, RichBinding> = emptyMap()
        var lambdaDepth: Int = 0
        var formulaTexts: Map<String, String> = emptyMap()
    }

    private val runtimeState = ThreadLocal.withInitial { EvalRuntimeState() }

    /**
     * Evaluates an arbitrary spreadsheet formula (including `LET`, `LAMBDA`, `MAP`, `SCAN`,
     * `BYROW`, `BYCOL`, `MAKEARRAY`, `VSTACK`, `HSTACK`, `TAKE`, `DROP`, `TOCOL`, `TOROW`,
     * `CHOOSECOLS`, `CHOOSEROWS`, `WRAPROWS`, `WRAPCOLS`) to its full 2D grid representation
     * for [SpillSheetEngine].
     */
    fun evaluateFormulaAsGrid(formulaExpression: String, env: Map<String, CellValue>): List<List<CellValue>> {
        val body = formulaExpression.trim().removePrefix("=").trim()
        require(body.isNotEmpty() && body.length <= MAX_FORMULA_CHARS) { "formula length outside 1..$MAX_FORMULA_CHARS" }
        val ast = Parser(body).parseFull()
        val rt = runtimeState.get()
        val prevRich = rt.richScopes
        val prevDepth = rt.lambdaDepth
        rt.richScopes = emptyMap()
        rt.lambdaDepth = 0
        return try {
            exprTo2DGrid(ast, env) ?: listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
        } finally {
            rt.richScopes = prevRich
            rt.lambdaDepth = prevDepth
        }
    }

    private fun normalizeFnName(raw: String): String {
        var u = raw.uppercase()
        if (u.startsWith("_XLFN._XLWS.")) u = u.removePrefix("_XLFN._XLWS.")
        else if (u.startsWith("_XLFN.")) u = u.removePrefix("_XLFN.")
        return u
    }

    private fun normalizeVarName(raw: String): String =
        raw.uppercase().removePrefix("_XLPM.")

    private fun exprParamName(e: Expr): String? = when (e) {
        is Expr.SymbolRef -> normalizeVarName(e.ident)
        is Expr.CellRef -> normalizeVarName(e.a1)
        else -> null
    }

    private fun collectDeps(e: Expr, out: MutableSet<String>, boundVars: Set<String> = emptySet()) {
        when (e) {
            is Expr.CellRef -> if (normalizeVarName(e.a1) !in boundVars) out.add(e.a1)
            is Expr.SymbolRef -> {}
            is Expr.RangeRef -> {
                require(e.range.cells <= MAX_RANGE_CELLS) {
                    "range ${e.range.toA1()} spans ${e.range.cells} cells (max $MAX_RANGE_CELLS)"
                }
                for (r in e.range.top.row..e.range.bottom.row) {
                    for (c in e.range.top.col..e.range.bottom.col) {
                        out.add(SheetRange.Cell(c, r).toA1())
                    }
                }
            }
            is Expr.ArrayLit -> e.rows.forEach { row -> row.forEach { collectDeps(it, out, boundVars) } }
            is Expr.Unary -> collectDeps(e.arg, out, boundVars)
            is Expr.Percent -> collectDeps(e.arg, out, boundVars)
            is Expr.Binary -> { collectDeps(e.left, out, boundVars); collectDeps(e.right, out, boundVars) }
            is Expr.Call -> {
                val fnNorm = normalizeFnName(e.name)
                if (fnNorm == "LET" && e.args.size >= 3 && e.args.size % 2 == 1) {
                    val scoped = HashSet(boundVars)
                    var i = 0
                    while (i < e.args.size - 1) {
                        collectDeps(e.args[i + 1], out, scoped)
                        exprParamName(e.args[i])?.let { scoped.add(it) }
                        i += 2
                    }
                    collectDeps(e.args.last(), out, scoped)
                } else if (fnNorm == "LAMBDA" && e.args.size >= 1) {
                    val scoped = HashSet(boundVars)
                    for (i in 0 until e.args.size - 1) {
                        exprParamName(e.args[i])?.let { scoped.add(it) }
                    }
                    collectDeps(e.args.last(), out, scoped)
                } else {
                    e.args.forEach { collectDeps(it, out, boundVars) }
                }
            }
            is Expr.Invoke -> {
                collectDeps(e.callee, out, boundVars)
                e.args.forEach { collectDeps(it, out, boundVars) }
            }
            else -> {}
        }
    }

    private fun topoSort(nodes: Set<String>, deps: Map<String, Set<String>>): List<String> {
        val state = HashMap<String, Int>(nodes.size) // 0=unvisited, 1=visiting, 2=done
        val stack = ArrayList<String>()
        val order = ArrayList<String>(nodes.size)

        fun dfs(u: String) {
            state[u] = 1
            stack.add(u)
            val upstreams = deps[u].orEmpty().sorted()
            for (v in upstreams) {
                if (v !in nodes) continue
                when (state[v] ?: 0) {
                    1 -> {
                        val idx = stack.indexOf(v)
                        val cycle = (stack.subList(idx, stack.size) + v).joinToString(" -> ")
                        throw IllegalArgumentException("circular formula dependency: $cycle")
                    }
                    0 -> dfs(v)
                }
            }
            stack.removeAt(stack.size - 1)
            state[u] = 2
            order.add(u)
        }

        for (n in nodes.sorted()) {
            if ((state[n] ?: 0) == 0) dfs(n)
        }
        return order
    }

    // ---- Evaluation --------------------------------------------------------

    private fun evalExpr(e: Expr, env: Map<String, CellValue>): CellValue = when (e) {
        Expr.OmittedArg -> CellValue.Empty
        is Expr.NumLit -> CellValue.Num(normalizeNegZero(e.v))
        is Expr.StrLit -> CellValue.Text(e.v)
        is Expr.BoolLit -> CellValue.Bool(e.v)
        is Expr.ErrLit -> CellValue.Err(e.e)
        is Expr.CellRef -> {
            val vKey = normalizeVarName(e.a1)
            when (val rb = runtimeState.get().richScopes[vKey]) {
                RichBinding.Omitted -> CellValue.Empty
                is RichBinding.Grid -> if (rb.rows.size == 1 && rb.rows[0].size == 1) rb.rows[0][0] else CellValue.Err(CellErr.Err.VALUE)
                is RichBinding.Closure -> CellValue.Err(CellErr.Err.VALUE)
                null -> env["\u0000LET:$vKey"] ?: env[e.a1] ?: CellValue.Empty
            }
        }
        is Expr.SymbolRef -> {
            val vKey = normalizeVarName(e.ident)
            when (val rb = runtimeState.get().richScopes[vKey]) {
                RichBinding.Omitted -> CellValue.Empty
                is RichBinding.Grid -> if (rb.rows.size == 1 && rb.rows[0].size == 1) rb.rows[0][0] else CellValue.Err(CellErr.Err.VALUE)
                is RichBinding.Closure -> CellValue.Err(CellErr.Err.VALUE)
                null -> env["\u0000LET:$vKey"] ?: CellValue.Err(CellErr.Err.NAME)
            }
        }
        is Expr.RangeRef -> CellValue.Err(CellErr.Err.VALUE) // bare range in scalar context -> #VALUE!
        is Expr.ArrayLit -> if (e.rows.size == 1 && e.rows[0].size == 1) evalExpr(e.rows[0][0], env) else CellValue.Err(CellErr.Err.VALUE)
        is Expr.Unary -> {
            val v = evalScalarAsNum(evalExpr(e.arg, env))
            if (v is CellValue.Err) v else {
                val n = (v as CellValue.Num).value
                CellValue.Num(normalizeNegZero(if (e.op == '-') -n else n))
            }
        }
        is Expr.Percent -> {
            val v = evalScalarAsNum(evalExpr(e.arg, env))
            if (v is CellValue.Err) v else {
                val r = (v as CellValue.Num).value / 100.0
                if (!r.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(r))
            }
        }
        is Expr.Binary -> evalBinary(e.op, evalExpr(e.left, env), evalExpr(e.right, env))
        is Expr.Call -> evalCall(e.name, e.args, env)
        is Expr.Invoke -> evalInvoke(e.callee, e.args, env)
    }

    private fun evalScalarAsNum(v: CellValue): CellValue = when (v) {
        is CellValue.Err -> v
        is CellValue.Num -> v
        CellValue.Empty -> CellValue.Num(0.0)
        is CellValue.Bool -> CellValue.Num(if (v.value) 1.0 else 0.0)
        is CellValue.Text -> v.value.trim().toDoubleOrNull()?.takeIf { it.isFinite() }
            ?.let { CellValue.Num(normalizeNegZero(it)) }
            ?: CellValue.Err(CellErr.Err.VALUE)
    }

    private fun evalAsString(v: CellValue): CellValue = when (v) {
        is CellValue.Err -> v
        else -> CellValue.Text(v.displayText())
    }

    private fun evalAsBool(v: CellValue): CellValue = when (v) {
        is CellValue.Err -> v
        is CellValue.Bool -> v
        is CellValue.Num -> CellValue.Bool(v.value != 0.0)
        CellValue.Empty -> CellValue.Bool(false)
        is CellValue.Text -> when (v.value.trim().uppercase()) {
            "TRUE" -> CellValue.Bool(true)
            "FALSE" -> CellValue.Bool(false)
            else -> CellValue.Err(CellErr.Err.VALUE)
        }
    }

    private fun evalBinary(op: String, left: CellValue, right: CellValue): CellValue {
        if (left is CellValue.Err) return left
        if (right is CellValue.Err) return right
        if (op == "&") {
            val ls = (evalAsString(left) as CellValue.Text).value
            val rs = (evalAsString(right) as CellValue.Text).value
            return CellValue.Text(ls + rs)
        }
        if (op in setOf("=", "<>", "<", "<=", ">", ">=")) {
            val cmp = compareSpreadsheetValues(left, right)
            val ans = when (op) {
                "=" -> cmp == 0
                "<>" -> cmp != 0
                "<" -> cmp < 0
                "<=" -> cmp <= 0
                ">" -> cmp > 0
                ">=" -> cmp >= 0
                else -> error("unreachable")
            }
            return CellValue.Bool(ans)
        }
        val ln = evalScalarAsNum(left)
        if (ln is CellValue.Err) return ln
        val rn = evalScalarAsNum(right)
        if (rn is CellValue.Err) return rn
        val a = (ln as CellValue.Num).value
        val b = (rn as CellValue.Num).value
        val res = when (op) {
            "+" -> a + b
            "-" -> a - b
            "*" -> a * b
            "/" -> {
                if (b == 0.0) return CellValue.Err(CellErr.Err.DIV0)
                a / b
            }
            "^" -> a.pow(b)
            else -> error("unknown binary operator '$op'")
        }
        return if (!res.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(res))
    }

    /** ECMA-376 type rank ordering: Number < Text < Boolean (case-insensitive text comparison). */
    private fun compareSpreadsheetValues(a: CellValue, b: CellValue): Int {
        fun normEmpty(v: CellValue, peer: CellValue): CellValue = if (v != CellValue.Empty) v else when (peer) {
            is CellValue.Text -> CellValue.Text("")
            is CellValue.Bool -> CellValue.Bool(false)
            else -> CellValue.Num(0.0)
        }
        val lhs = normEmpty(a, b)
        val rhs = normEmpty(b, a)
        fun rank(v: CellValue): Int = when (v) {
            is CellValue.Num -> 1
            is CellValue.Text -> 2
            is CellValue.Bool -> 3
            else -> 0
        }
        val rl = rank(lhs)
        val rr = rank(rhs)
        if (rl != rr) return rl.compareTo(rr)
        return when (lhs) {
            is CellValue.Num -> lhs.value.compareTo((rhs as CellValue.Num).value)
            is CellValue.Text -> lhs.value.lowercase().compareTo((rhs as CellValue.Text).value.lowercase())
            is CellValue.Bool -> lhs.value.compareTo((rhs as CellValue.Bool).value)
            else -> 0
        }
    }

    private fun flattenArgValues(args: List<Expr>, env: Map<String, CellValue>): List<Pair<CellValue, Boolean>> {
        // Pair(value, fromRangeOrRef) because in Excel SUM("5") coerces direct arg "5" -> 5, while SUM(A1:A2) ignores text/bool cells in ranges!
        val out = ArrayList<Pair<CellValue, Boolean>>()
        for (arg in args) {
            when (arg) {
                is Expr.RangeRef -> {
                    for (r in arg.range.top.row..arg.range.bottom.row) {
                        for (c in arg.range.top.col..arg.range.bottom.col) {
                            val v = env[SheetRange.Cell(c, r).toA1()] ?: CellValue.Empty
                            out.add(v to true)
                        }
                    }
                }
                is Expr.CellRef -> {
                    val vKey = normalizeVarName(arg.a1)
                    val rb = runtimeState.get().richScopes[vKey]
                    if (rb is RichBinding.Grid) {
                        for (row in rb.rows) for (item in row) out.add(item to true)
                    } else {
                        out.add((env["\u0000LET:$vKey"] ?: env[arg.a1] ?: CellValue.Empty) to true)
                    }
                }
                is Expr.SymbolRef -> {
                    val vKey = normalizeVarName(arg.ident)
                    val rb = runtimeState.get().richScopes[vKey]
                    if (rb is RichBinding.Grid) {
                        for (row in rb.rows) for (item in row) out.add(item to true)
                    } else {
                        out.add(evalExpr(arg, env) to false)
                    }
                }
                is Expr.ArrayLit -> {
                    for (row in arg.rows) {
                        for (item in row) out.add(evalExpr(item, env) to true)
                    }
                }
                is Expr.Call -> {
                    val maybeGrid = tryEvalDynamicGridCall(arg, env)
                    if (maybeGrid != null) {
                        for (row in maybeGrid) for (item in row) out.add(item to true)
                    } else {
                        out.add(evalExpr(arg, env) to false)
                    }
                }
                else -> out.add(evalExpr(arg, env) to false)
            }
        }
        return out
    }

    private fun collectNumericAggregate(args: List<Expr>, env: Map<String, CellValue>): Result<List<Double>> {
        if (args.isEmpty()) return Result.failure(CellErrorSignal(CellErr.Err.VALUE))
        val nums = ArrayList<Double>()
        for ((v, fromRef) in flattenArgValues(args, env)) {
            when (v) {
                is CellValue.Err -> return Result.failure(CellErrorSignal(v.error))
                is CellValue.Num -> nums.add(v.value)
                CellValue.Empty -> {}
                is CellValue.Bool -> if (!fromRef) nums.add(if (v.value) 1.0 else 0.0)
                is CellValue.Text -> if (!fromRef) {
                    val parsed = v.value.trim().toDoubleOrNull()?.takeIf { it.isFinite() }
                        ?: return Result.failure(CellErrorSignal(CellErr.Err.VALUE))
                    nums.add(parsed)
                }
            }
        }
        return Result.success(nums)
    }

    private class CellErrorSignal(val err: CellErr.Err) : RuntimeException(null, null, false, false)

    private fun evalCall(rawName: String, args: List<Expr>, env: Map<String, CellValue>): CellValue {
        val name = normalizeFnName(rawName)
        require(name !in VOLATILE_OR_DYNAMIC) {
            "volatile or dynamic-reference function '$name' is refused in deterministic scope"
        }
        return when (name) {
            in ESSENTIAL_NAMES -> evalEssential(name, args, env)
            "SUM" -> {
                val res = collectNumericAggregate(args, env)
                res.fold(
                    onSuccess = { nums ->
                        val s = nums.sum()
                        if (!s.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(s))
                    },
                    onFailure = { CellValue.Err((it as CellErrorSignal).err) },
                )
            }
            "SUBTOTAL" -> {
                if (args.size < 2) return CellValue.Err(CellErr.Err.VALUE)
                val codeVal = evalScalarAsNum(evalExpr(args[0], env))
                if (codeVal is CellValue.Err) return codeVal
                val rawCode = (codeVal as CellValue.Num).value.toInt()
                val baseCode = if (rawCode in 101..111) rawCode - 100 else rawCode
                val rest = args.drop(1)
                when (baseCode) {
                    1 -> evalCall("AVERAGE", rest, env)
                    2 -> evalCall("COUNT", rest, env)
                    3 -> evalCall("COUNTA", rest, env)
                    4 -> evalCall("MAX", rest, env)
                    5 -> evalCall("MIN", rest, env)
                    6 -> {
                        val res = collectNumericAggregate(rest, env)
                        res.fold(
                            onSuccess = { nums ->
                                val p = if (nums.isEmpty()) 0.0 else nums.fold(1.0) { acc, x -> acc * x }
                                if (!p.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(p))
                            },
                            onFailure = { CellValue.Err((it as CellErrorSignal).err) },
                        )
                    }
                    7 -> evalCall("STDEV", rest, env)
                    9 -> evalCall("SUM", rest, env)
                    else -> CellValue.Err(CellErr.Err.VALUE)
                }
            }
            "AVERAGE" -> {
                val res = collectNumericAggregate(args, env)
                res.fold(
                    onSuccess = { nums ->
                        if (nums.isEmpty()) CellValue.Err(CellErr.Err.DIV0)
                        else CellValue.Num(normalizeNegZero(nums.sum() / nums.size))
                    },
                    onFailure = { CellValue.Err((it as CellErrorSignal).err) },
                )
            }
            "MIN" -> {
                val res = collectNumericAggregate(args, env)
                res.fold(
                    onSuccess = { nums -> CellValue.Num(normalizeNegZero(nums.minOrNull() ?: 0.0)) },
                    onFailure = { CellValue.Err((it as CellErrorSignal).err) },
                )
            }
            "MAX" -> {
                val res = collectNumericAggregate(args, env)
                res.fold(
                    onSuccess = { nums -> CellValue.Num(normalizeNegZero(nums.maxOrNull() ?: 0.0)) },
                    onFailure = { CellValue.Err((it as CellErrorSignal).err) },
                )
            }
            "COUNT" -> {
                if (args.isEmpty()) return CellValue.Err(CellErr.Err.VALUE)
                var count = 0
                for ((v, fromRef) in flattenArgValues(args, env)) {
                    when (v) {
                        is CellValue.Num -> count++
                        is CellValue.Bool -> if (!fromRef) count++
                        is CellValue.Text -> if (!fromRef && v.value.trim().toDoubleOrNull()?.isFinite() == true) count++
                        else -> {} // COUNT does NOT error on error cells per ECMA-376!
                    }
                }
                CellValue.Num(count.toDouble())
            }
            "COUNTA" -> {
                if (args.isEmpty()) return CellValue.Err(CellErr.Err.VALUE)
                val count = flattenArgValues(args, env).count { (v, _) -> v != CellValue.Empty }
                CellValue.Num(count.toDouble())
            }
            "IF" -> {
                if (args.size !in 2..3) return CellValue.Err(CellErr.Err.VALUE)
                val cond = evalAsBool(evalExpr(args[0], env))
                if (cond is CellValue.Err) return cond
                if ((cond as CellValue.Bool).value) {
                    val t = evalExpr(args[1], env)
                    if (t == CellValue.Empty) CellValue.Num(0.0) else t
                } else if (args.size == 3) {
                    val f = evalExpr(args[2], env)
                    if (f == CellValue.Empty) CellValue.Num(0.0) else f
                } else {
                    CellValue.Bool(false)
                }
            }
            "IFERROR" -> {
                if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
                val primary = evalExpr(args[0], env)
                if (primary is CellValue.Err) evalExpr(args[1], env) else primary
            }
            "AND", "OR" -> {
                if (args.isEmpty()) return CellValue.Err(CellErr.Err.VALUE)
                val bools = ArrayList<Boolean>()
                for ((v, fromRef) in flattenArgValues(args, env)) {
                    when (v) {
                        is CellValue.Err -> return v
                        is CellValue.Bool -> bools.add(v.value)
                        is CellValue.Num -> bools.add(v.value != 0.0)
                        CellValue.Empty -> {}
                        is CellValue.Text -> if (!fromRef) {
                            val b = evalAsBool(v)
                            if (b is CellValue.Err) return b
                            bools.add((b as CellValue.Bool).value)
                        }
                    }
                }
                if (bools.isEmpty()) CellValue.Err(CellErr.Err.VALUE)
                else CellValue.Bool(if (name == "AND") bools.all { it } else bools.any { it })
            }
            "NOT" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                val b = evalAsBool(evalExpr(args[0], env))
                if (b is CellValue.Err) b else CellValue.Bool(!(b as CellValue.Bool).value)
            }
            "ABS" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                val n = evalScalarAsNum(evalExpr(args[0], env))
                if (n is CellValue.Err) n else CellValue.Num(abs((n as CellValue.Num).value))
            }
            "INT" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                val n = evalScalarAsNum(evalExpr(args[0], env))
                if (n is CellValue.Err) n else CellValue.Num(normalizeNegZero(floor((n as CellValue.Num).value)))
            }
            "ROUND" -> {
                if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
                val x = evalScalarAsNum(evalExpr(args[0], env))
                if (x is CellValue.Err) return x
                val d = evalScalarAsNum(evalExpr(args[1], env))
                if (d is CellValue.Err) return d
                val digits = (d as CellValue.Num).value
                val v = (x as CellValue.Num).value
                // Round the canonical decimal representation of this finite binary64 value,
                // halfway away from zero. Never clamp the requested digits to a different scale
                // or multiply by 10^digits in binary, which can overflow or perturb decimal ties.
                // Every finite double has fewer than 400 integer/fraction decimal positions in
                // its canonical representation; avoid allocating an arbitrary requested scale.
                if (digits >= 400.0) return CellValue.Num(normalizeNegZero(v))
                if (digits <= -400.0) return CellValue.Num(0.0)
                val out = BigDecimal.valueOf(v).setScale(digits.toInt(), RoundingMode.HALF_UP).toDouble()
                if (!out.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(out))
            }
            "MOD" -> {
                if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
                val n = evalScalarAsNum(evalExpr(args[0], env))
                if (n is CellValue.Err) return n
                val d = evalScalarAsNum(evalExpr(args[1], env))
                if (d is CellValue.Err) return d
                val num = (n as CellValue.Num).value
                val div = (d as CellValue.Num).value
                if (div == 0.0) return CellValue.Err(CellErr.Err.DIV0)
                val res = num - div * floor(num / div)
                if (!res.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(res))
            }
            "LEN" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                val s = evalAsString(evalExpr(args[0], env))
                if (s is CellValue.Err) s else CellValue.Num((s as CellValue.Text).value.length.toDouble())
            }
            "CONCAT", "CONCATENATE" -> {
                val sb = StringBuilder()
                for ((v, _) in flattenArgValues(args, env)) {
                    if (v is CellValue.Err) return v
                    sb.append(v.displayText())
                }
                CellValue.Text(sb.toString())
            }
            "INDEX" -> {
                if (args.size !in 2..3) return CellValue.Err(CellErr.Err.VALUE)
                val rVal = evalScalarAsNum(evalExpr(args[1], env))
                if (rVal is CellValue.Err) return rVal
                val rowIdx = (rVal as CellValue.Num).value.toInt()
                val colIdx = if (args.size == 3) {
                    val cVal = evalScalarAsNum(evalExpr(args[2], env))
                    if (cVal is CellValue.Err) return cVal
                    (cVal as CellValue.Num).value.toInt()
                } else 1
                when (val first = args[0]) {
                    is Expr.ArrayLit -> {
                        val h = first.rows.size
                        val w = first.rows.firstOrNull()?.size ?: 0
                        if (h == 1 && args.size == 2) {
                            if (rowIdx !in 1..w) return CellValue.Err(CellErr.Err.REF)
                            evalExpr(first.rows[0][rowIdx - 1], env)
                        } else {
                            if (rowIdx !in 1..h || colIdx !in 1..w) return CellValue.Err(CellErr.Err.REF)
                            evalExpr(first.rows[rowIdx - 1][colIdx - 1], env)
                        }
                    }
                    else -> {
                        val range = when (first) {
                            is Expr.RangeRef -> first.range
                            is Expr.CellRef -> {
                                val vKey = normalizeVarName(first.a1)
                                if (runtimeState.get().richScopes[vKey] is RichBinding.Grid) null
                                else SheetRange.parse(first.a1)
                            }
                            else -> null
                        }
                        if (range != null) {
                            if (rowIdx !in 1..range.height || colIdx !in 1..range.width) {
                                return CellValue.Err(CellErr.Err.REF)
                            }
                            val target = SheetRange.Cell(range.top.col + colIdx - 1, range.top.row + rowIdx - 1).toA1()
                            val found = env[target] ?: CellValue.Empty
                            if (found == CellValue.Empty) CellValue.Num(0.0) else found
                        } else {
                            val grid = exprTo2DGrid(first, env) ?: return CellValue.Err(CellErr.Err.VALUE)
                            val h = grid.size
                            val w = grid.firstOrNull()?.size ?: 0
                            if (h == 1 && args.size == 2) {
                                if (rowIdx !in 1..w) return CellValue.Err(CellErr.Err.REF)
                                val found = grid[0][rowIdx - 1]
                                if (found == CellValue.Empty) CellValue.Num(0.0) else found
                            } else {
                                if (rowIdx !in 1..h || colIdx !in 1..w) return CellValue.Err(CellErr.Err.REF)
                                val found = grid[rowIdx - 1][colIdx - 1]
                                if (found == CellValue.Empty) CellValue.Num(0.0) else found
                            }
                        }
                    }
                }
            }
            "MATCH" -> {
                if (args.size !in 2..3) return CellValue.Err(CellErr.Err.VALUE)
                val needle = evalExpr(args[0], env)
                if (needle is CellValue.Err) return needle
                val matchType = if (args.size == 3) {
                    val mVal = evalScalarAsNum(evalExpr(args[2], env))
                    if (mVal is CellValue.Err) return mVal
                    (mVal as CellValue.Num).value.toInt()
                } else 0
                require(matchType == 0) { "MATCH approximate match_type=$matchType is out of scope (only exact match_type=0 supported)" }
                val vec = exprTo1DVector(args[1], env) ?: return CellValue.Err(CellErr.Err.NA)
                for (i in vec.indices) {
                    val cellVal = vec[i]
                    if (cellVal !is CellValue.Err && cellVal != CellValue.Empty && compareSpreadsheetValues(needle, cellVal) == 0) {
                        return CellValue.Num((i + 1).toDouble())
                    }
                }
                CellValue.Err(CellErr.Err.NA)
            }
            "IFNA" -> {
                if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
                val primary = evalExpr(args[0], env)
                if (primary is CellValue.Err && primary.error == CellErr.Err.NA) evalExpr(args[1], env) else primary
            }
            "ISBLANK" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                val v = when (val a = args[0]) {
                    is Expr.CellRef -> env[a.a1] ?: CellValue.Empty
                    else -> evalExpr(a, env)
                }
                CellValue.Bool(v == CellValue.Empty)
            }
            "ISNUMBER" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                CellValue.Bool(evalExpr(args[0], env) is CellValue.Num)
            }
            "ISTEXT" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                CellValue.Bool(evalExpr(args[0], env) is CellValue.Text)
            }
            "ISERROR" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                CellValue.Bool(evalExpr(args[0], env) is CellValue.Err)
            }
            "MEDIAN" -> {
                val res = collectNumericAggregate(args, env)
                res.fold(
                    onSuccess = { nums ->
                        if (nums.isEmpty()) CellValue.Err(CellErr.Err.NUM)
                        else {
                            val sorted = nums.sorted()
                            val mid = sorted.size / 2
                            val m = if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
                            CellValue.Num(normalizeNegZero(m))
                        }
                    },
                    onFailure = { CellValue.Err((it as CellErrorSignal).err) },
                )
            }
            "STDEV" -> {
                val res = collectNumericAggregate(args, env)
                res.fold(
                    onSuccess = { nums ->
                        if (nums.size < 2) CellValue.Err(CellErr.Err.DIV0)
                        else {
                            val mean = nums.sum() / nums.size
                            val sq = nums.sumOf { (it - mean) * (it - mean) }
                            CellValue.Num(normalizeNegZero(kotlin.math.sqrt(sq / (nums.size - 1))))
                        }
                    },
                    onFailure = { CellValue.Err((it as CellErrorSignal).err) },
                )
            }
            "TRIM" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                val v = evalExpr(args[0], env)
                if (v is CellValue.Err) return v
                CellValue.Text(v.displayText().trim().replace(Regex(" +"), " "))
            }
            "LOWER" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                val v = evalExpr(args[0], env)
                if (v is CellValue.Err) return v
                CellValue.Text(v.displayText().lowercase())
            }
            "UPPER" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                val v = evalExpr(args[0], env)
                if (v is CellValue.Err) return v
                CellValue.Text(v.displayText().uppercase())
            }
            "LEFT" -> {
                if (args.size !in 1..2) return CellValue.Err(CellErr.Err.VALUE)
                val v = evalExpr(args[0], env)
                if (v is CellValue.Err) return v
                val count = if (args.size == 2) {
                    val n = evalScalarAsNum(evalExpr(args[1], env))
                    if (n is CellValue.Err) return n
                    (n as CellValue.Num).value.toInt()
                } else 1
                if (count < 0) return CellValue.Err(CellErr.Err.VALUE)
                val s = v.displayText()
                CellValue.Text(s.substring(0, count.coerceAtMost(s.length)))
            }
            "RIGHT" -> {
                if (args.size !in 1..2) return CellValue.Err(CellErr.Err.VALUE)
                val v = evalExpr(args[0], env)
                if (v is CellValue.Err) return v
                val count = if (args.size == 2) {
                    val n = evalScalarAsNum(evalExpr(args[1], env))
                    if (n is CellValue.Err) return n
                    (n as CellValue.Num).value.toInt()
                } else 1
                if (count < 0) return CellValue.Err(CellErr.Err.VALUE)
                val s = v.displayText()
                CellValue.Text(s.substring((s.length - count).coerceAtLeast(0)))
            }
            "MID" -> {
                if (args.size != 3) return CellValue.Err(CellErr.Err.VALUE)
                val v = evalExpr(args[0], env)
                if (v is CellValue.Err) return v
                val startNum = evalScalarAsNum(evalExpr(args[1], env))
                if (startNum is CellValue.Err) return startNum
                val lenNum = evalScalarAsNum(evalExpr(args[2], env))
                if (lenNum is CellValue.Err) return lenNum
                val start1 = (startNum as CellValue.Num).value.toInt()
                val count = (lenNum as CellValue.Num).value.toInt()
                if (start1 < 1 || count < 0) return CellValue.Err(CellErr.Err.VALUE)
                val s = v.displayText()
                val idx0 = (start1 - 1).coerceAtMost(s.length)
                val end0 = (idx0 + count).coerceAtMost(s.length)
                CellValue.Text(s.substring(idx0, end0))
            }
            "VLOOKUP" -> {
                if (args.size !in 3..4) return CellValue.Err(CellErr.Err.VALUE)
                val needle = evalExpr(args[0], env)
                if (needle is CellValue.Err) return needle
                val table = when (val t = args[1]) {
                    is Expr.RangeRef -> t.range
                    is Expr.CellRef -> SheetRange.parse(t.a1)
                    else -> return CellValue.Err(CellErr.Err.VALUE)
                }
                val colNum = evalScalarAsNum(evalExpr(args[2], env))
                if (colNum is CellValue.Err) return colNum
                val colIdx = (colNum as CellValue.Num).value.toInt()
                if (colIdx < 1) return CellValue.Err(CellErr.Err.VALUE)
                if (colIdx > table.width) return CellValue.Err(CellErr.Err.REF)
                val approx = if (args.size == 4) {
                    val b = evalExpr(args[3], env)
                    if (b is CellValue.Err) return b
                    when (b) {
                        is CellValue.Bool -> b.value
                        is CellValue.Num -> b.value != 0.0
                        else -> return CellValue.Err(CellErr.Err.VALUE)
                    }
                } else true
                require(!approx) { "VLOOKUP approximate range_lookup=TRUE is out of scope (pass FALSE/0 for exact match)" }
                for (r in table.top.row..table.bottom.row) {
                    val keyCell = env[SheetRange.Cell(table.top.col, r).toA1()] ?: CellValue.Empty
                    if (keyCell !is CellValue.Err && keyCell != CellValue.Empty && compareSpreadsheetValues(needle, keyCell) == 0) {
                        val hit = env[SheetRange.Cell(table.top.col + colIdx - 1, r).toA1()] ?: CellValue.Empty
                        return if (hit == CellValue.Empty) CellValue.Num(0.0) else hit
                    }
                }
                CellValue.Err(CellErr.Err.NA)
            }
            "COUNTIF", "SUMIF" -> {
                val expectedArgs = if (name == "COUNTIF") 2..2 else 2..3
                if (args.size !in expectedArgs) return CellValue.Err(CellErr.Err.VALUE)
                val critRange = when (val r0 = args[0]) {
                    is Expr.RangeRef -> r0.range
                    is Expr.CellRef -> SheetRange.parse(r0.a1)
                    else -> return CellValue.Err(CellErr.Err.VALUE)
                }
                val critRaw = evalExpr(args[1], env)
                if (critRaw is CellValue.Err) return critRaw
                val sumRange = if (name == "SUMIF" && args.size == 3) {
                    when (val r2 = args[2]) {
                        is Expr.RangeRef -> r2.range
                        is Expr.CellRef -> SheetRange.parse(r2.a1)
                        else -> return CellValue.Err(CellErr.Err.VALUE)
                    }
                } else critRange
                if (name == "SUMIF" && (sumRange.width != critRange.width || sumRange.height != critRange.height)) {
                    return CellValue.Err(CellErr.Err.VALUE)
                }
                var count = 0
                var sum = 0.0
                for (dr in 0 until critRange.height) {
                    for (dc in 0 until critRange.width) {
                        val cv = env[SheetRange.Cell(critRange.top.col + dc, critRange.top.row + dr).toA1()] ?: CellValue.Empty
                        if (matchesCriteria(cv, critRaw)) {
                            count++
                            if (name == "SUMIF") {
                                val sv = env[SheetRange.Cell(sumRange.top.col + dc, sumRange.top.row + dr).toA1()] ?: CellValue.Empty
                                if (sv is CellValue.Err) return sv
                                if (sv is CellValue.Num) sum += sv.value
                            }
                        }
                    }
                }
                if (name == "COUNTIF") CellValue.Num(count.toDouble())
                else if (!sum.isFinite()) CellValue.Err(CellErr.Err.NUM)
                else CellValue.Num(normalizeNegZero(sum))
            }
            "AVERAGEIF" -> {
                if (args.size !in 2..3) return CellValue.Err(CellErr.Err.VALUE)
                val critRange = exprToRange(args[0]) ?: return CellValue.Err(CellErr.Err.VALUE)
                val critRaw = evalExpr(args[1], env)
                if (critRaw is CellValue.Err) return critRaw
                val avgRange = if (args.size == 3) exprToRange(args[2]) ?: return CellValue.Err(CellErr.Err.VALUE) else critRange
                if (avgRange.width != critRange.width || avgRange.height != critRange.height) return CellValue.Err(CellErr.Err.VALUE)
                var count = 0
                var sum = 0.0
                for (dr in 0 until critRange.height) {
                    for (dc in 0 until critRange.width) {
                        val cv = env[SheetRange.Cell(critRange.top.col + dc, critRange.top.row + dr).toA1()] ?: CellValue.Empty
                        if (matchesCriteria(cv, critRaw)) {
                            val av = env[SheetRange.Cell(avgRange.top.col + dc, avgRange.top.row + dr).toA1()] ?: CellValue.Empty
                            if (av is CellValue.Err) return av
                            if (av is CellValue.Num) {
                                sum += av.value
                                count++
                            }
                        }
                    }
                }
                if (count == 0) CellValue.Err(CellErr.Err.DIV0)
                else CellValue.Num(normalizeNegZero(sum / count))
            }
            "COUNTIFS", "SUMIFS", "AVERAGEIFS" -> evalMultiCriteriaIfs(name, args, env)
            "XLOOKUP" -> evalXlookup(args, env)
            "XMATCH" -> evalXmatch(args, env)
            "HLOOKUP" -> evalHlookup(args, env)
            "CHOOSE" -> {
                if (args.size < 2) return CellValue.Err(CellErr.Err.VALUE)
                val idxVal = evalScalarAsNum(evalExpr(args[0], env))
                if (idxVal is CellValue.Err) return idxVal
                val idx = (idxVal as CellValue.Num).value.toInt()
                if (idx < 1 || idx >= args.size) CellValue.Err(CellErr.Err.VALUE) else evalExpr(args[idx], env)
            }
            "IFS" -> {
                if (args.size < 2 || args.size % 2 != 0) return CellValue.Err(CellErr.Err.VALUE)
                var i = 0
                while (i < args.size) {
                    val c = evalAsBool(evalExpr(args[i], env))
                    if (c is CellValue.Err) return c
                    if ((c as CellValue.Bool).value) return evalExpr(args[i + 1], env)
                    i += 2
                }
                CellValue.Err(CellErr.Err.NA)
            }
            "SWITCH" -> {
                if (args.size < 3) return CellValue.Err(CellErr.Err.VALUE)
                val target = evalExpr(args[0], env)
                if (target is CellValue.Err) return target
                var i = 1
                while (i + 1 < args.size) {
                    val cand = evalExpr(args[i], env)
                    if (cand is CellValue.Err) return cand
                    if (compareSpreadsheetValues(target, cand) == 0) return evalExpr(args[i + 1], env)
                    i += 2
                }
                if (i < args.size) evalExpr(args[i], env) else CellValue.Err(CellErr.Err.NA)
            }
            "XOR" -> {
                if (args.isEmpty()) return CellValue.Err(CellErr.Err.VALUE)
                var sawBool = false
                var parity = false
                for ((v, fromRef) in flattenArgValues(args, env)) {
                    when (v) {
                        is CellValue.Err -> return v
                        is CellValue.Bool -> { sawBool = true; if (v.value) parity = !parity }
                        is CellValue.Num -> { sawBool = true; if (v.value != 0.0) parity = !parity }
                        CellValue.Empty -> {}
                        is CellValue.Text -> if (!fromRef) return CellValue.Err(CellErr.Err.VALUE)
                    }
                }
                if (!sawBool) CellValue.Err(CellErr.Err.VALUE) else CellValue.Bool(parity)
            }
            "TEXTJOIN" -> {
                if (args.size < 3) return CellValue.Err(CellErr.Err.VALUE)
                val delimVal = evalExpr(args[0], env)
                if (delimVal is CellValue.Err) return delimVal
                val ignoreVal = evalAsBool(evalExpr(args[1], env))
                if (ignoreVal is CellValue.Err) return ignoreVal
                val ignoreEmpty = (ignoreVal as CellValue.Bool).value
                val parts = ArrayList<String>()
                for ((v, _) in flattenArgValues(args.subList(2, args.size), env)) {
                    if (v is CellValue.Err) return v
                    val txt = v.displayText()
                    if (!ignoreEmpty || txt.isNotEmpty()) parts.add(txt)
                }
                CellValue.Text(parts.joinToString(delimVal.displayText()))
            }
            "SUBSTITUTE" -> {
                if (args.size !in 3..4) return CellValue.Err(CellErr.Err.VALUE)
                val srcVal = evalExpr(args[0], env); if (srcVal is CellValue.Err) return srcVal
                val oldVal = evalExpr(args[1], env); if (oldVal is CellValue.Err) return oldVal
                val newVal = evalExpr(args[2], env); if (newVal is CellValue.Err) return newVal
                val text = srcVal.displayText()
                val oldStr = oldVal.displayText()
                val newStr = newVal.displayText()
                if (oldStr.isEmpty()) return CellValue.Text(text)
                if (args.size == 3) return CellValue.Text(text.replace(oldStr, newStr))
                val instNum = evalScalarAsNum(evalExpr(args[3], env))
                if (instNum is CellValue.Err) return instNum
                val targetOcc = (instNum as CellValue.Num).value.toInt()
                if (targetOcc < 1) return CellValue.Err(CellErr.Err.VALUE)
                var occ = 0
                var idx = 0
                val sb = StringBuilder()
                while (idx <= text.length) {
                    val hit = text.indexOf(oldStr, idx)
                    if (hit < 0) {
                        sb.append(text.substring(idx))
                        break
                    }
                    occ++
                    sb.append(text, idx, hit)
                    sb.append(if (occ == targetOcc) newStr else oldStr)
                    idx = hit + oldStr.length
                }
                CellValue.Text(sb.toString())
            }
            "FIND" -> {
                if (args.size !in 2..3) return CellValue.Err(CellErr.Err.VALUE)
                val needle = evalExpr(args[0], env); if (needle is CellValue.Err) return needle
                val hay = evalExpr(args[1], env); if (hay is CellValue.Err) return hay
                val startOne = if (args.size == 3) {
                    val st = evalScalarAsNum(evalExpr(args[2], env))
                    if (st is CellValue.Err) return st
                    (st as CellValue.Num).value.toInt()
                } else 1
                val hayStr = hay.displayText()
                if (startOne < 1 || startOne > hayStr.length + 1) return CellValue.Err(CellErr.Err.VALUE)
                val hit = hayStr.indexOf(needle.displayText(), startOne - 1)
                if (hit < 0) CellValue.Err(CellErr.Err.VALUE) else CellValue.Num((hit + 1).toDouble())
            }
            "PROPER" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                val v = evalExpr(args[0], env); if (v is CellValue.Err) return v
                val s = v.displayText()
                val out = buildString(s.length) {
                    var capNext = true
                    for (ch in s) {
                        if (ch.isLetter()) {
                            append(if (capNext) ch.uppercaseChar() else ch.lowercaseChar())
                            capNext = false
                        } else {
                            append(ch)
                            capNext = true
                        }
                    }
                }
                CellValue.Text(out)
            }
            "EXACT" -> {
                if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
                val a = evalExpr(args[0], env); if (a is CellValue.Err) return a
                val b = evalExpr(args[1], env); if (b is CellValue.Err) return b
                CellValue.Bool(a.displayText() == b.displayText())
            }
            "CEILING", "FLOOR" -> {
                if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
                val xVal = evalScalarAsNum(evalExpr(args[0], env)); if (xVal is CellValue.Err) return xVal
                val sVal = evalScalarAsNum(evalExpr(args[1], env)); if (sVal is CellValue.Err) return sVal
                val x = (xVal as CellValue.Num).value
                val sig = (sVal as CellValue.Num).value
                if (sig == 0.0) return if (x == 0.0) CellValue.Num(0.0) else CellValue.Err(CellErr.Err.DIV0)
                if ((x > 0.0 && sig < 0.0) || (x < 0.0 && sig < 0.0 && name == "FLOOR" && false)) {
                    if (x > 0.0 && sig < 0.0) return CellValue.Err(CellErr.Err.NUM)
                }
                val q = x / sig
                val res = (if (name == "CEILING") ceil(q) else floor(q)) * sig
                if (!res.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(res))
            }
            "CEILING.PRECISE", "FLOOR.PRECISE", "ISO.CEILING" -> {
                if (args.size < 1 || args.size > 2) return CellValue.Err(CellErr.Err.VALUE)
                val xVal = evalScalarAsNum(evalExpr(args[0], env)); if (xVal is CellValue.Err) return xVal
                val x = (xVal as CellValue.Num).value
                val sig = if (args.size == 2) {
                    val sVal = evalScalarAsNum(evalExpr(args[1], env)); if (sVal is CellValue.Err) return sVal
                    abs((sVal as CellValue.Num).value)
                } else 1.0
                if (sig == 0.0 || x == 0.0) return CellValue.Num(0.0)
                // Decimal canonical binary64 strings avoid spurious ceil(0.14/0.01)=15
                // and quotient overflow for a representable result (1e300/1e-300).
                val value = java.math.BigDecimal.valueOf(x)
                val step = java.math.BigDecimal.valueOf(sig)
                val direction = if (name == "FLOOR.PRECISE") java.math.RoundingMode.FLOOR else java.math.RoundingMode.CEILING
                val res = value.divide(step, 0, direction).multiply(step).toDouble()
                if (!res.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(res))
            }

            "SIGN" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                val xVal = evalScalarAsNum(evalExpr(args[0], env)); if (xVal is CellValue.Err) return xVal
                val v = (xVal as CellValue.Num).value
                CellValue.Num(if (v == 0.0) 0.0 else sign(v))
            }
            "LN", "LOG10", "EXP" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                val xVal = evalScalarAsNum(evalExpr(args[0], env)); if (xVal is CellValue.Err) return xVal
                val v = (xVal as CellValue.Num).value
                if (name != "EXP" && v <= 0.0) return CellValue.Err(CellErr.Err.NUM)
                val res = when (name) {
                    "LN" -> ln(v)
                    "LOG10" -> log10(v)
                    else -> exp(v)
                }
                if (!res.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(res))
            }
            "NPV" -> {
                if (args.size < 2) return CellValue.Err(CellErr.Err.VALUE)
                val rVal = evalScalarAsNum(evalExpr(args[0], env)); if (rVal is CellValue.Err) return rVal
                val rate = (rVal as CellValue.Num).value
                if (rate <= -1.0) return CellValue.Err(CellErr.Err.DIV0)
                val flows = collectNumericAggregate(args.subList(1, args.size), env)
                flows.fold(
                    onSuccess = { nums ->
                        var total = 0.0
                        for (i in nums.indices) total += nums[i] / (1.0 + rate).pow(i + 1)
                        if (!total.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(total))
                    },
                    onFailure = { CellValue.Err((it as CellErrorSignal).err) },
                )
            }
            "PMT", "PV", "FV" -> evalFinancialTvm(name, args, env)
            "LET" -> evalLet(args, env)
            "SUMPRODUCT" -> evalSumproduct(args, env)
            "PERCENTILE", "QUARTILE", "PERCENTILE.INC", "PERCENTILE.EXC",
            "QUARTILE.INC", "QUARTILE.EXC" -> evalPercentileOrQuartile(name, args, env)
            "AVERAGEA", "MAXA", "MINA", "VARA", "VARPA", "STDEVA", "STDEVPA" -> evalAggregateA(name, args, env)
            // R119: legacy statistical aliases delegate to the modern kernels they rename.
            "VAR" -> evalEssential("VAR.S", args, env)
            "VARP" -> evalEssential("VAR.P", args, env)
            "STDEVP" -> evalEssential("STDEV.P", args, env)
            "MODE" -> evalEssential("MODE.SNGL", args, env)
            "COVARIANCE" -> evalR51ScalarFunction("COVARIANCE.P", args, env)
            "FORECAST", "FORECAST.LINEAR" -> evalForecast(args, env)
            "FORECAST.ETS", "FORECAST.ETS.CONFINT", "FORECAST.ETS.SEASONALITY", "FORECAST.ETS.STAT" -> evalForecastEts(name, args, env)
            // R120: modern distribution names delegate to the kernels they rename; inverses bisect the CDFs.
            "T.DIST.2T" -> evalR53ScalarFunction("TDIST.2T", args, env)
            "T.DIST.RT" -> evalR53ScalarFunction("TDIST.RT", args, env)
            "F.DIST" -> evalR53ScalarFunction("F.DIST.RT", args, env)
            "T.DIST" -> evalTDist(args, env)
            "GAMMALN.PRECISE" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                val xVal = evalScalarAsNum(evalExpr(args[0], env)); if (xVal is CellValue.Err) return xVal
                val x = (xVal as CellValue.Num).value
                if (x <= 0.0) return CellValue.Err(CellErr.Err.NUM)
                val res = lanczosLnGamma(x)
                if (!res.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(res))
            }
            "T.INV", "T.INV.2T", "CHISQ.INV", "CHISQ.INV.RT", "F.INV", "F.INV.RT",
            "BETA.INV", "GAMMA.INV" -> evalDistInverse(name, args, env)
            "CORREL", "SLOPE", "INTERCEPT" -> evalLinearStats(name, args, env)
            "IRR" -> evalIrr(args, env)
            "RATE" -> evalRate(args, env)
            "NPER" -> evalNper(args, env)
            "DATE", "YEAR", "MONTH", "DAY", "EDATE", "EOMONTH", "DATEDIF", "WEEKDAY", "NETWORKDAYS" ->
                evalDateFunction(name, args, env)
            "CLEAN", "CODE", "CHAR", "NUMBERVALUE", "REGEXMATCH", "REGEXEXTRACT", "REGEXREPLACE" ->
                evalTextR48Function(name, args, env)
            "ISERR" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                val v = evalExpr(args[0], env)
                CellValue.Bool(v is CellValue.Err && v.error != CellErr.Err.NA)
            }
            "ISLOGICAL" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                CellValue.Bool(evalExpr(args[0], env) is CellValue.Bool)
            }
            "EVEN", "ODD", "FACT", "COMBIN", "SQRT", "POWER" -> evalMathR48Function(name, args, env)
            "LAMBDA" -> CellValue.Err(CellErr.Err.VALUE) // Uninvoked bare LAMBDA in a scalar cell -> #VALUE!/#CALC!
            "ISOMITTED" -> evalIsOmitted(args)
            "REDUCE" -> evalReduce(args, env)
            "MAP", "SCAN", "BYROW", "BYCOL", "MAKEARRAY",
            "CHOOSECOLS", "CHOOSEROWS", "TAKE", "DROP", "HSTACK", "VSTACK",
            "TOCOL", "TOROW", "WRAPROWS", "WRAPCOLS" -> {
                val g = evalArrayOrHofGrid(name, args, env)
                if (g.size == 1 && g[0].size == 1) g[0][0] else g.firstOrNull()?.firstOrNull() ?: CellValue.Err(CellErr.Err.VALUE)
            }
            "SUMSQ", "SUMX2MY2", "SUMX2PY2", "SUMXMY2", "HARMEAN", "TRIMMEAN",
            "DEVSQ", "AVEDEV", "LARGE", "SMALL", "FISHER", "FISHERINV",
            "STANDARDIZE", "PERMUT", "PDURATION", "RRI", "DOLLARDE" -> evalR49ScalarFunction(name, args, env)
            "MMULT", "MINVERSE", "MUNIT", "FREQUENCY", "TREND", "GROWTH" -> {
                val g = evalR50MatrixGrid(name, args, env)
                if (g.size == 1 && g[0].size == 1) g[0][0] else g.firstOrNull()?.firstOrNull() ?: CellValue.Err(CellErr.Err.VALUE)
            }
            "MDETERM", "RANK", "RANK.EQ", "RANK.AVG", "PERCENTRANK", "PERCENTRANK.INC", "PERCENTRANK.EXC",
            "BITAND", "BITOR", "BITXOR", "BITLSHIFT", "BITRSHIFT",
            "DEC2BIN", "DEC2HEX", "DEC2OCT", "BIN2DEC", "HEX2DEC", "OCT2DEC", "BIN2HEX", "HEX2BIN",
            "DELTA", "GESTEP", "CONVERT",
            "ERF", "ERFC", "GAMMALN", "SERIESSUM", "MULTINOMIAL", "GCD", "LCM", "WORKDAY", "DOLLARFR" ->
                evalR50ScalarFunction(name, args, env)
            "EXPAND", "TRIMRANGE", "GROUPBY", "PIVOTBY", "LINEST", "LOGEST", "FLATTEN" -> {
                val g = evalR51Grid(name, args, env)
                if (g.size == 1 && g[0].size == 1) g[0][0] else g.firstOrNull()?.firstOrNull() ?: CellValue.Err(CellErr.Err.VALUE)
            }
            "PERCENTOF", "ARRAYTOTEXT", "VALUETOTEXT",
            "GEOMEAN", "SKEW", "KURT", "RSQ", "STEYX", "COVARIANCE.P", "COVARIANCE.S",
            "NORM.S.DIST", "NORM.S.INV", "NORM.DIST", "POISSON.DIST", "BINOM.DIST", "EXPON.DIST", "CONFIDENCE.NORM",
            "SLN", "SYD", "DDB", "MIRR", "IPMT", "PPMT", "CUMIPMT", "CUMPRINC", "EFFECT", "NOMINAL",
            "BASE", "DECIMAL", "ROMAN", "ARABIC", "COMBINA", "FACTDOUBLE", "QUOTIENT", "MROUND",
            "SQRTPI", "DEGREES", "RADIANS", "ISOWEEKNUM", "ADDRESS" ->
                evalR51ScalarFunction(name, args, env)
            "OUTERPRODUCT", "CUMSUM", "DIFFARRAY", "MOVINGAVERAGE", "ZSCOREGRID", "DIAGONAL" -> {
                val g = evalR52Grid(name, args, env)
                if (g.size == 1 && g[0].size == 1) g[0][0] else g.firstOrNull()?.firstOrNull() ?: CellValue.Err(CellErr.Err.VALUE)
            }
            "CHISQ.TEST", "F.TEST", "Z.TEST", "T.TEST", "SKEW.P" -> evalStatisticalTest(name, args, env)
            "MODE.MULT" -> evalModeMultiple(args, env).first().first()
            "WEIBULL.DIST", "HYPGEOM.DIST", "NEGBINOM.DIST", "LOGNORM.DIST", "LOGNORM.INV",
            "GAMMA", "GAMMA.DIST", "CHISQ.DIST", "CHISQ.DIST.RT",
            "BESSELJ", "BESSELI", "BESSELK", "BESSELY", "ERF.PRECISE", "ERFC.PRECISE", "PHI",
            "TBILLEQ", "TBILLPRICE", "TBILLYIELD", "DISC", "INTRATE", "RECEIVED", "PRICEDISC", "YIELDDISC",
            "PERMUTATIONA", "SEC", "CSC", "COT", "SECH", "CSCH", "COTH", "ACOT", "ACOTH",
            "OCT2BIN", "OCT2HEX", "HEX2OCT", "BIN2OCT",
            "TEXTBEFORE", "TEXTAFTER", "ENCODEURL", "UNICHAR", "UNICODE" ->
                evalR52ScalarFunction(name, args, env)
            "HANKEL", "TOEPLITZ", "VANDERMONDE", "KRONECKER", "CONVOLVE1D", "PARETOGRID" -> {
                val g = evalR53Grid(name, args, env)
                if (g.size == 1 && g[0].size == 1) g[0][0] else g.firstOrNull()?.firstOrNull() ?: CellValue.Err(CellErr.Err.VALUE)
            }
            "COMPLEX", "IMREAL", "IMAGINARY", "IMABS", "IMARGUMENT", "IMCONJUGATE",
            "IMSUM", "IMSUB", "IMPRODUCT", "IMDIV", "IMPOWER", "IMSQRT", "IMEXP", "IMLN", "IMSIN", "IMCOS",
            "COUPDAYS", "COUPDAYBS", "COUPDAYSNC", "COUPNUM", "COUPPCD", "COUPNCD", "DURATION", "MDURATION",
            "BETA.DIST", "TDIST.2T", "TDIST.RT", "F.DIST.RT",
            "FISHER", "FISHERINV", "STANDARDIZE", "CONFIDENCE.T",
            "HARMEAN", "TRIMMEAN", "DEVSQ", "AVEDEV", "SERIESSUM", "MULTINOMIAL" ->
                evalR53ScalarFunction(name, args, env)
            "DAVERAGE", "DCOUNT", "DCOUNTA", "DGET", "DMAX", "DMIN", "DPRODUCT",
            "DSTDEV", "DSTDEVP", "DSUM", "DVAR", "DVARP" -> evalDatabaseFunction(name, args, env)
            "SIN", "COS", "TAN", "ASIN", "ACOS", "ATAN", "ATAN2", "SINH", "COSH", "TANH",
            "ASINH", "ACOSH", "ATANH", "PI" -> evalR116TrigFunction(name, args, env)
            else -> {
                val lexicalClosure = runtimeState.get().richScopes[normalizeVarName(rawName)]
                if (lexicalClosure is RichBinding.Closure) {
                    invokeClosureScalar(lexicalClosure, args, env)
                } else {
                    CellValue.Err(CellErr.Err.NAME)
                }
            }
        }
    }

    private fun exprToRange(e: Expr): SheetRange.Range? = when (e) {
        is Expr.RangeRef -> e.range
        is Expr.CellRef -> SheetRange.parse(e.a1)
        else -> null
    }

    /** Coerces a 1D range, inline 1D array literal `{1,2,3}` / `{1;2;3}` (IronCalc PR #7), or 1-cell ref into a 1D vector. */
    private fun exprTo1DVector(e: Expr, env: Map<String, CellValue>): List<CellValue>? = when (e) {
        is Expr.RangeRef -> {
            val r = e.range
            if (r.width > 1 && r.height > 1) null
            else {
                val out = ArrayList<CellValue>((r.width * r.height))
                for (row in r.top.row..r.bottom.row) {
                    for (col in r.top.col..r.bottom.col) {
                        out.add(env[SheetRange.Cell(col, row).toA1()] ?: CellValue.Empty)
                    }
                }
                out
            }
        }
        is Expr.ArrayLit -> {
            if (e.rows.size == 1) e.rows[0].map { evalExpr(it, env) }
            else if (e.rows.all { it.size == 1 }) e.rows.map { evalExpr(it[0], env) }
            else null
        }
        is Expr.CellRef -> {
            val vKey = normalizeVarName(e.a1)
            val rb = runtimeState.get().richScopes[vKey]
            if (rb is RichBinding.Grid) {
                if (rb.rows.size == 1) rb.rows[0]
                else if (rb.rows.all { it.size == 1 }) rb.rows.map { it[0] }
                else null
            } else {
                listOf(env["\u0000LET:$vKey"] ?: env[e.a1] ?: CellValue.Empty)
            }
        }
        is Expr.SymbolRef -> {
            val vKey = normalizeVarName(e.ident)
            val rb = runtimeState.get().richScopes[vKey]
            if (rb is RichBinding.Grid) {
                if (rb.rows.size == 1) rb.rows[0]
                else if (rb.rows.all { it.size == 1 }) rb.rows.map { it[0] }
                else null
            } else {
                listOf(evalExpr(e, env))
            }
        }
        is Expr.Call -> {
            val g = tryEvalDynamicGridCall(e, env)
            if (g != null) {
                if (g.size == 1) g[0]
                else if (g.all { it.size == 1 }) g.map { it[0] }
                else null
            } else {
                listOf(evalExpr(e, env))
            }
        }
        else -> listOf(evalExpr(e, env))
    }

    private fun evalLet(args: List<Expr>, env: Map<String, CellValue>): CellValue {
        val g = evalLetGrid(args, env)
        return if (g.size == 1 && g[0].size == 1) g[0][0] else g.firstOrNull()?.firstOrNull() ?: CellValue.Err(CellErr.Err.VALUE)
    }

    private fun evalLetGrid(args: List<Expr>, env: Map<String, CellValue>): List<List<CellValue>> {
        if (args.size < 3 || args.size % 2 == 0) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
        val rt = runtimeState.get()
        val prevRich = rt.richScopes
        val scopedCells = HashMap(env)
        val scopedRich = HashMap(prevRich)
        try {
            var i = 0
            while (i < args.size - 1) {
                val pname = exprParamName(args[i]) ?: return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                rt.richScopes = scopedRich
                val boundExpr = args[i + 1]
                val closure = tryBuildLambdaClosure(boundExpr, scopedCells, scopedRich)
                if (closure != null) {
                    scopedRich[pname] = closure
                    scopedCells.remove("\u0000LET:$pname")
                } else {
                    val maybeGrid = tryEvalDynamicGridExpr(boundExpr, scopedCells)
                    if (maybeGrid != null && (maybeGrid.size > 1 || (maybeGrid.firstOrNull()?.size ?: 0) > 1)) {
                        scopedRich[pname] = RichBinding.Grid(maybeGrid)
                        scopedCells.remove("\u0000LET:$pname")
                    } else {
                        val pval = if (maybeGrid != null && maybeGrid.isNotEmpty() && maybeGrid[0].isNotEmpty()) {
                            maybeGrid[0][0]
                        } else {
                            evalExpr(boundExpr, scopedCells)
                        }
                        if (pval is CellValue.Err) return listOf(listOf(pval))
                        scopedRich.remove(pname)
                        scopedCells["\u0000LET:$pname"] = pval
                    }
                }
                i += 2
            }
            rt.richScopes = scopedRich
            return exprTo2DGrid(args.last(), scopedCells) ?: listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
        } finally {
            rt.richScopes = prevRich
        }
    }

    private fun exprTo2DGrid(e: Expr, env: Map<String, CellValue>): List<List<CellValue>>? = when (e) {
        is Expr.RangeRef -> {
            val r = e.range
            (r.top.row..r.bottom.row).map { row ->
                (r.top.col..r.bottom.col).map { col -> env[SheetRange.Cell(col, row).toA1()] ?: CellValue.Empty }
            }
        }
        is Expr.ArrayLit -> e.rows.map { row -> row.map { evalExpr(it, env) } }
        is Expr.CellRef -> {
            val vKey = normalizeVarName(e.a1)
            val rb = runtimeState.get().richScopes[vKey]
            if (rb is RichBinding.Grid) rb.rows
            else listOf(listOf(env["\u0000LET:$vKey"] ?: env[e.a1] ?: CellValue.Empty))
        }
        is Expr.SymbolRef -> {
            val vKey = normalizeVarName(e.ident)
            val rb = runtimeState.get().richScopes[vKey]
            if (rb is RichBinding.Grid) rb.rows
            else listOf(listOf(evalExpr(e, env)))
        }
        is Expr.Call -> tryEvalDynamicGridCall(e, env) ?: listOf(listOf(evalExpr(e, env)))
        is Expr.Invoke -> evalInvokeGrid(e.callee, e.args, env)
        else -> listOf(listOf(evalExpr(e, env)))
    }

    private fun tryEvalDynamicGridExpr(e: Expr, env: Map<String, CellValue>): List<List<CellValue>>? = when (e) {
        is Expr.RangeRef, is Expr.ArrayLit -> exprTo2DGrid(e, env)
        is Expr.Binary -> broadcastGrid(e, env)
        is Expr.Call -> tryEvalDynamicGridCall(e, env)
        is Expr.Invoke -> evalInvokeGrid(e.callee, e.args, env)
        else -> null
    }

    /**
     * Elementwise operator application for dynamic-array arguments, e.g. the include mask of
     * FILTER(A1:A6, A1:A6 > 20). Scalars broadcast against a single row or column; mismatched
     * shapes yield a single #VALUE! cell rather than a silent truncation.
     */
    private fun broadcastGrid(e: Expr.Binary, env: Map<String, CellValue>): List<List<CellValue>>? {
        val left = tryEvalDynamicGridExpr(e.left, env) ?: listOf(listOf(evalExpr(e.left, env)))
        val right = tryEvalDynamicGridExpr(e.right, env) ?: listOf(listOf(evalExpr(e.right, env)))
        if (left.isEmpty() || right.isEmpty() || left[0].isEmpty() || right[0].isEmpty()) {
            return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
        }
        val rowsCompatible = left.size == 1 || right.size == 1 || left.size == right.size
        val colsCompatible = left[0].size == 1 || right[0].size == 1 || left[0].size == right[0].size
        if (!rowsCompatible || !colsCompatible) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
        val rows = maxOf(left.size, right.size)
        val cols = maxOf(left[0].size, right[0].size)
        return List(rows) { r ->
            List(cols) { c ->
                val l = left[if (left.size == 1) 0 else r][if (left[0].size == 1) 0 else c]
                val rr = right[if (right.size == 1) 0 else r][if (right[0].size == 1) 0 else c]
                evalBinary(e.op, l, rr)
            }
        }
    }

    private fun tryEvalDynamicGridCall(call: Expr.Call, env: Map<String, CellValue>): List<List<CellValue>>? {
        val name = normalizeFnName(call.name)
        return when (name) {
            "MODE.MULT" -> evalModeMultiple(call.args, env)
            "LET" -> evalLetGrid(call.args, env)
            "MAP", "SCAN", "BYROW", "BYCOL", "MAKEARRAY",
            "CHOOSECOLS", "CHOOSEROWS", "TAKE", "DROP", "HSTACK", "VSTACK",
            "TOCOL", "TOROW", "WRAPROWS", "WRAPCOLS" -> evalArrayOrHofGrid(name, call.args, env)
            "MMULT", "MINVERSE", "MUNIT", "FREQUENCY", "TREND", "GROWTH" -> evalR50MatrixGrid(name, call.args, env)
            "EXPAND", "TRIMRANGE", "GROUPBY", "PIVOTBY", "LINEST", "LOGEST", "FLATTEN" -> evalR51Grid(name, call.args, env)
            "OUTERPRODUCT", "CUMSUM", "DIFFARRAY", "MOVINGAVERAGE", "ZSCOREGRID", "DIAGONAL" -> evalR52Grid(name, call.args, env)
            "HANKEL", "TOEPLITZ", "VANDERMONDE", "KRONECKER", "CONVOLVE1D", "PARETOGRID" -> evalR53Grid(name, call.args, env)
            "SEQUENCE", "TRANSPOSE" -> evalEmbeddedSequenceOrTranspose(name, call.args, env)
            "SORT", "SORTBY", "UNIQUE", "FILTER" -> evalR73Grid(name, call.args, env)
            else -> {
                val lexicalClosure = runtimeState.get().richScopes[normalizeVarName(call.name)]
                if (lexicalClosure is RichBinding.Closure) invokeClosureGrid(lexicalClosure, call.args, env)
                else null
            }
        }
    }

    private fun evalModeMultiple(args: List<Expr>, env: Map<String, CellValue>): List<List<CellValue>> {
        fun error(e: CellErr.Err) = listOf(listOf(CellValue.Err(e)))
        if (args.isEmpty()) return error(CellErr.Err.NA)
        val collected = collectNumericAggregate(args, env)
        val failed = collected.exceptionOrNull()
        if (failed != null) return error((failed as CellErrorSignal).err)
        val counts = LinkedHashMap<Double, Int>()
        for (raw in collected.getOrThrow()) {
            val value = normalizeNegZero(raw)
            counts[value] = (counts[value] ?: 0) + 1
        }
        val most = counts.values.maxOrNull() ?: 0
        if (most < 2) return error(CellErr.Err.NA)
        // Stable first-occurrence order, full vertical array, not just a scalar facade.
        return counts.filterValues { it == most }.keys.map { listOf(CellValue.Num(it)) }
    }

    private fun evalEmbeddedSequenceOrTranspose(name: String, args: List<Expr>, env: Map<String, CellValue>): List<List<CellValue>> {
        if (name == "TRANSPOSE") {
            if (args.size != 1) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
            val src = exprTo2DGrid(args[0], env) ?: return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
            val h = src.size; val w = src.firstOrNull()?.size ?: 0
            if (h == 0 || w == 0) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
            return List(w) { c -> List(h) { r -> src[r][c] } }
        }
        // SEQUENCE(rows, [cols], [start], [step])
        if (args.size !in 1..4) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
        val rV = evalScalarAsNum(evalExpr(args[0], env)); if (rV is CellValue.Err) return listOf(listOf(rV))
        val rows = (rV as CellValue.Num).value.toInt()
        val cols = if (args.size >= 2 && args[1] != Expr.OmittedArg) {
            val cV = evalScalarAsNum(evalExpr(args[1], env)); if (cV is CellValue.Err) return listOf(listOf(cV))
            (cV as CellValue.Num).value.toInt()
        } else 1
        val start = if (args.size >= 3 && args[2] != Expr.OmittedArg) {
            val sV = evalScalarAsNum(evalExpr(args[2], env)); if (sV is CellValue.Err) return listOf(listOf(sV))
            (sV as CellValue.Num).value
        } else 1.0
        val step = if (args.size >= 4 && args[3] != Expr.OmittedArg) {
            val stV = evalScalarAsNum(evalExpr(args[3], env)); if (stV is CellValue.Err) return listOf(listOf(stV))
            (stV as CellValue.Num).value
        } else 1.0
        if (rows < 1 || cols < 1 || rows.toLong() * cols > 4_096L) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
        var cur = start
        return List(rows) { List(cols) { val out = CellValue.Num(normalizeNegZero(cur)); cur += step; out } }
    }

    private fun tryBuildLambdaClosure(
        e: Expr,
        env: Map<String, CellValue>,
        rich: Map<String, RichBinding>,
    ): RichBinding.Closure? {
        if (e is Expr.Call && normalizeFnName(e.name) == "LAMBDA") {
            require(e.args.size >= 1) { "LAMBDA requires at least a body expression" }
            val params = ArrayList<String>(e.args.size - 1)
            for (i in 0 until e.args.size - 1) {
                val pn = exprParamName(e.args[i])
                    ?: throw IllegalArgumentException("invalid LAMBDA parameter #${i + 1}")
                require(pn !in params) { "duplicate LAMBDA parameter '$pn'" }
                params.add(pn)
            }
            return RichBinding.Closure(params, e.args.last(), HashMap(env), HashMap(rich))
        }
        if (e is Expr.Call) {
            val boundClosure = rich[normalizeVarName(e.name)] as? RichBinding.Closure ?: return null
            if (e.args.size > boundClosure.params.size) return null
            val rt = runtimeState.get()
            if (rt.lambdaDepth >= MAX_LAMBDA_CALL_DEPTH) return null
            val prevRich = rt.richScopes
            val callCells = HashMap(boundClosure.capturedEnv)
            val callRich = HashMap(boundClosure.capturedRich)
            rt.lambdaDepth++
            return try {
                bindClosureArgs(boundClosure, e.args, env, rich, callCells, callRich)
                tryBuildLambdaClosure(boundClosure.body, callCells, callRich)
            } finally {
                rt.lambdaDepth--
                rt.richScopes = prevRich
            }
        }
        if (e is Expr.SymbolRef) return rich[normalizeVarName(e.ident)] as? RichBinding.Closure
        if (e is Expr.CellRef) return rich[normalizeVarName(e.a1)] as? RichBinding.Closure
        if (e is Expr.Invoke) {
            val outer = tryBuildLambdaClosure(e.callee, env, rich) ?: return null
            // Support curried LAMBDA returning another LAMBDA: `LAMBDA(a, LAMBDA(b, a + b))(10)`!
            if (e.args.size > outer.params.size) return null
            val rt = runtimeState.get()
            if (rt.lambdaDepth >= MAX_LAMBDA_CALL_DEPTH) return null
            val prevRich = rt.richScopes
            val callCells = HashMap(outer.capturedEnv)
            val callRich = HashMap(outer.capturedRich)
            rt.lambdaDepth++
            return try {
                bindClosureArgs(outer, e.args, env, rich, callCells, callRich)
                tryBuildLambdaClosure(outer.body, callCells, callRich)
            } finally {
                rt.lambdaDepth--
                rt.richScopes = prevRich
            }
        }
        return null
    }

    private fun bindClosureArgs(
        closure: RichBinding.Closure,
        callArgs: List<Expr>,
        callerEnv: Map<String, CellValue>,
        callerRich: Map<String, RichBinding>,
        targetCells: MutableMap<String, CellValue>,
        targetRich: MutableMap<String, RichBinding>,
    ) {
        val rt = runtimeState.get()
        for ((idx, pname) in closure.params.withIndex()) {
            val argExpr = callArgs.getOrNull(idx) ?: Expr.OmittedArg
            if (argExpr == Expr.OmittedArg) {
                targetRich[pname] = RichBinding.Omitted
                targetCells.remove("\u0000LET:$pname")
                continue
            }
            rt.richScopes = callerRich
            val subClosure = tryBuildLambdaClosure(argExpr, callerEnv, callerRich)
            if (subClosure != null) {
                targetRich[pname] = subClosure
                targetCells.remove("\u0000LET:$pname")
                continue
            }
            val maybeGrid = tryEvalDynamicGridExpr(argExpr, callerEnv)
            if (maybeGrid != null && (maybeGrid.size > 1 || (maybeGrid.firstOrNull()?.size ?: 0) > 1)) {
                targetRich[pname] = RichBinding.Grid(maybeGrid)
                targetCells.remove("\u0000LET:$pname")
            } else {
                val sv = if (maybeGrid != null && maybeGrid.isNotEmpty() && maybeGrid[0].isNotEmpty()) {
                    maybeGrid[0][0]
                } else {
                    evalExpr(argExpr, callerEnv)
                }
                targetRich.remove(pname)
                targetCells["\u0000LET:$pname"] = sv
            }
        }
    }

    private fun evalInvoke(callee: Expr, args: List<Expr>, env: Map<String, CellValue>): CellValue {
        val g = evalInvokeGrid(callee, args, env)
        return if (g.size == 1 && g[0].size == 1) g[0][0] else g.firstOrNull()?.firstOrNull() ?: CellValue.Err(CellErr.Err.VALUE)
    }

    private fun evalInvokeGrid(callee: Expr, args: List<Expr>, env: Map<String, CellValue>): List<List<CellValue>> {
        val rt = runtimeState.get()
        val closure = tryBuildLambdaClosure(callee, env, rt.richScopes)
            ?: return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
        return invokeClosureGrid(closure, args, env)
    }

    private fun invokeClosureScalar(
        closure: RichBinding.Closure,
        args: List<Expr>,
        callerEnv: Map<String, CellValue>,
    ): CellValue {
        val g = invokeClosureGrid(closure, args, callerEnv)
        return if (g.size == 1 && g[0].size == 1) g[0][0] else g.firstOrNull()?.firstOrNull() ?: CellValue.Err(CellErr.Err.VALUE)
    }

    private fun invokeClosureGrid(
        closure: RichBinding.Closure,
        args: List<Expr>,
        callerEnv: Map<String, CellValue>,
    ): List<List<CellValue>> {
        if (args.size > closure.params.size) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
        val rt = runtimeState.get()
        if (rt.lambdaDepth >= MAX_LAMBDA_CALL_DEPTH) {
            return listOf(listOf(CellValue.Err(CellErr.Err.NUM)))
        }
        val prevRich = rt.richScopes
        val callCells = HashMap(closure.capturedEnv)
        val callRich = HashMap(closure.capturedRich)
        bindClosureArgs(closure, args, callerEnv, prevRich, callCells, callRich)
        rt.richScopes = callRich
        rt.lambdaDepth++
        return try {
            exprTo2DGrid(closure.body, callCells) ?: listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
        } finally {
            rt.lambdaDepth--
            rt.richScopes = prevRich
        }
    }

    private fun applyClosureValues(
        closure: RichBinding.Closure,
        boundValues: List<Any>, // CellValue or List<List<CellValue>>
    ): List<List<CellValue>> {
        if (boundValues.size > closure.params.size) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
        val rt = runtimeState.get()
        if (rt.lambdaDepth >= MAX_LAMBDA_CALL_DEPTH) return listOf(listOf(CellValue.Err(CellErr.Err.NUM)))
        val prevRich = rt.richScopes
        val callCells = HashMap(closure.capturedEnv)
        val callRich = HashMap(closure.capturedRich)
        for ((idx, pname) in closure.params.withIndex()) {
            val bv = boundValues.getOrNull(idx)
            when (bv) {
                null -> {
                    callRich[pname] = RichBinding.Omitted
                    callCells.remove("\u0000LET:$pname")
                }
                is CellValue -> {
                    callRich.remove(pname)
                    callCells["\u0000LET:$pname"] = bv
                }
                is List<*> -> {
                    @Suppress("UNCHECKED_CAST")
                    callRich[pname] = RichBinding.Grid(bv as List<List<CellValue>>)
                    callCells.remove("\u0000LET:$pname")
                }
            }
        }
        rt.richScopes = callRich
        rt.lambdaDepth++
        return try {
            exprTo2DGrid(closure.body, callCells) ?: listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
        } finally {
            rt.lambdaDepth--
            rt.richScopes = prevRich
        }
    }

    private fun evalIsOmitted(args: List<Expr>): CellValue {
        if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
        val a = args[0]
        if (a == Expr.OmittedArg) return CellValue.Bool(true)
        val pname = exprParamName(a) ?: return CellValue.Bool(false)
        return CellValue.Bool(runtimeState.get().richScopes[pname] === RichBinding.Omitted)
    }

    private fun evalReduce(args: List<Expr>, env: Map<String, CellValue>): CellValue {
        val g = evalReduceOrScanGrid("REDUCE", args, env)
        return if (g.size == 1 && g[0].size == 1) g[0][0] else g.firstOrNull()?.firstOrNull() ?: CellValue.Err(CellErr.Err.VALUE)
    }

    private fun evalReduceOrScanGrid(name: String, args: List<Expr>, env: Map<String, CellValue>): List<List<CellValue>> {
        if (args.size !in 2..3) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
        val hasInit = args.size == 3 && args[0] != Expr.OmittedArg
        val arrExpr = if (args.size == 3) args[1] else args[0]
        val fnExpr = if (args.size == 3) args[2] else args[1]
        val closure = tryBuildLambdaClosure(fnExpr, env, runtimeState.get().richScopes)
            ?: return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
        if (closure.params.size < 2) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
        val src = exprTo2DGrid(arrExpr, env) ?: return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
        val h = src.size; val w = src.firstOrNull()?.size ?: 0
        if (h == 0 || w == 0) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))

        var accGrid: List<List<CellValue>>? = if (hasInit) {
            exprTo2DGrid(args[0], env) ?: listOf(listOf(CellValue.Empty))
        } else null

        if (name == "REDUCE") {
            for (r in 0 until h) {
                for (c in 0 until w) {
                    val elem = src[r][c]
                    if (accGrid == null) {
                        accGrid = listOf(listOf(elem))
                    } else {
                        val accArg: Any = if (accGrid.size == 1 && accGrid[0].size == 1) accGrid[0][0] else accGrid
                        accGrid = applyClosureValues(closure, listOf(accArg, elem))
                    }
                }
            }
            return accGrid ?: listOf(listOf(CellValue.Empty))
        } else {
            // SCAN emits an h x w grid of running accumulator scalars!
            var accScalar: CellValue = if (accGrid != null) accGrid[0][0] else CellValue.Empty
            var first = !hasInit
            return List(h) { r ->
                List(w) { c ->
                    val elem = src[r][c]
                    accScalar = if (first) {
                        first = false
                        elem
                    } else {
                        applyClosureValues(closure, listOf(accScalar, elem))[0][0]
                    }
                    accScalar
                }
            }
        }
    }

    private fun evalArrayOrHofGrid(name: String, args: List<Expr>, env: Map<String, CellValue>): List<List<CellValue>> {
        val rt = runtimeState.get()
        return when (name) {
            "SCAN" -> evalReduceOrScanGrid("SCAN", args, env)
            "MAP" -> {
                if (args.size < 2) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                val closure = tryBuildLambdaClosure(args.last(), env, rt.richScopes)
                    ?: return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                val arrs = args.dropLast(1).map {
                    exprTo2DGrid(it, env) ?: return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                }
                if (closure.params.size != arrs.size) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                val h = arrs[0].size; val w = arrs[0].firstOrNull()?.size ?: 0
                if (h == 0 || w == 0 || arrs.any { it.size != h || it[0].size != w }) {
                    return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                }
                List(h) { r ->
                    List(w) { c ->
                        val cellArgs = arrs.map { it[r][c] }
                        applyClosureValues(closure, cellArgs)[0][0]
                    }
                }
            }
            "BYROW" -> {
                if (args.size != 2) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                val src = exprTo2DGrid(args[0], env) ?: return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                val closure = tryBuildLambdaClosure(args[1], env, rt.richScopes)
                    ?: return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                if (closure.params.size != 1) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                List(src.size) { r ->
                    val rowSlice = listOf(src[r])
                    val res = applyClosureValues(closure, listOf(rowSlice))
                    // Excel BYROW rule: each LAMBDA application must return a 1x1 scalar (else #VALUE!/#CALC!)
                    val sv = if (res.size == 1 && res[0].size == 1) res[0][0] else CellValue.Err(CellErr.Err.VALUE)
                    listOf(sv)
                }
            }
            "BYCOL" -> {
                if (args.size != 2) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                val src = exprTo2DGrid(args[0], env) ?: return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                val closure = tryBuildLambdaClosure(args[1], env, rt.richScopes)
                    ?: return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                if (closure.params.size != 1) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                val h = src.size; val w = src.firstOrNull()?.size ?: 0
                listOf(
                    List(w) { c ->
                        val colSlice = List(h) { r -> listOf(src[r][c]) }
                        val res = applyClosureValues(closure, listOf(colSlice))
                        if (res.size == 1 && res[0].size == 1) res[0][0] else CellValue.Err(CellErr.Err.VALUE)
                    },
                )
            }
            "MAKEARRAY" -> {
                if (args.size != 3) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                val rV = evalScalarAsNum(evalExpr(args[0], env)); if (rV is CellValue.Err) return listOf(listOf(rV))
                val cV = evalScalarAsNum(evalExpr(args[1], env)); if (cV is CellValue.Err) return listOf(listOf(cV))
                val rows = (rV as CellValue.Num).value.toInt()
                val cols = (cV as CellValue.Num).value.toInt()
                if (rows < 1 || cols < 1 || rows.toLong() * cols > 4_096L) {
                    return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                }
                val closure = tryBuildLambdaClosure(args[2], env, rt.richScopes)
                    ?: return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                if (closure.params.size != 2) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                List(rows) { r ->
                    List(cols) { c ->
                        applyClosureValues(
                            closure,
                            listOf(CellValue.Num((r + 1).toDouble()), CellValue.Num((c + 1).toDouble())),
                        )[0][0]
                    }
                }
            }
            "VSTACK" -> {
                if (args.isEmpty()) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                val grids = args.map { exprTo2DGrid(it, env) ?: return listOf(listOf(CellValue.Err(CellErr.Err.VALUE))) }
                val maxW = grids.maxOf { it.firstOrNull()?.size ?: 0 }.coerceAtLeast(1)
                val out = ArrayList<List<CellValue>>()
                for (g in grids) {
                    for (row in g) {
                        out.add(List(maxW) { c -> if (c < row.size) row[c] else CellValue.Err(CellErr.Err.NA) })
                    }
                }
                out
            }
            "HSTACK" -> {
                if (args.isEmpty()) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                val grids = args.map { exprTo2DGrid(it, env) ?: return listOf(listOf(CellValue.Err(CellErr.Err.VALUE))) }
                val maxH = grids.maxOf { it.size }.coerceAtLeast(1)
                List(maxH) { r ->
                    val rowOut = ArrayList<CellValue>()
                    for (g in grids) {
                        val gw = g.firstOrNull()?.size ?: 1
                        if (r < g.size) rowOut.addAll(g[r])
                        else repeat(gw) { rowOut.add(CellValue.Err(CellErr.Err.NA)) }
                    }
                    rowOut
                }
            }
            "TAKE", "DROP" -> {
                if (args.size !in 2..3) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                val src = exprTo2DGrid(args[0], env) ?: return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                val h = src.size; val w = src.firstOrNull()?.size ?: 0
                if (h == 0 || w == 0) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                // Per Excel 365 & rustsheet #1608: an omitted row/col count keeps EVERY row/col!
                val rowArgOmitted = args[1] == Expr.OmittedArg
                val colArgOmitted = args.size < 3 || args[2] == Expr.OmittedArg
                val rCnt = if (rowArgOmitted) null else {
                    val v = evalScalarAsNum(evalExpr(args[1], env)); if (v is CellValue.Err) return listOf(listOf(v))
                    (v as CellValue.Num).value.toInt()
                }
                val cCnt = if (colArgOmitted) null else {
                    val v = evalScalarAsNum(evalExpr(args[2], env)); if (v is CellValue.Err) return listOf(listOf(v))
                    (v as CellValue.Num).value.toInt()
                }
                val rowIndices = sliceIndices(h, rCnt, isTake = name == "TAKE")
                val colIndices = sliceIndices(w, cCnt, isTake = name == "TAKE")
                if (rowIndices.isEmpty() || colIndices.isEmpty()) {
                    return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                }
                rowIndices.map { r -> colIndices.map { c -> src[r][c] } }
            }
            "CHOOSECOLS", "CHOOSEROWS" -> {
                if (args.size < 2) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                val src = exprTo2DGrid(args[0], env) ?: return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                val h = src.size; val w = src.firstOrNull()?.size ?: 0
                val limit = if (name == "CHOOSECOLS") w else h
                val picked = ArrayList<Int>()
                for (i in 1 until args.size) {
                    val vec = exprTo1DVector(args[i], env) ?: return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                    for (item in vec) {
                        val nv = evalScalarAsNum(item); if (nv is CellValue.Err) return listOf(listOf(nv))
                        val rawIdx = (nv as CellValue.Num).value.toInt()
                        if (rawIdx == 0 || abs(rawIdx) > limit) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                        picked.add(if (rawIdx > 0) rawIdx - 1 else limit + rawIdx)
                    }
                }
                if (picked.isEmpty()) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                if (name == "CHOOSECOLS") src.map { row -> picked.map { c -> row[c] } }
                else picked.map { r -> src[r] }
            }
            "TOCOL", "TOROW" -> {
                if (args.size !in 1..3) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                val src = exprTo2DGrid(args[0], env) ?: return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                val ignore = if (args.size >= 2 && args[1] != Expr.OmittedArg) {
                    val v = evalScalarAsNum(evalExpr(args[1], env)); if (v is CellValue.Err) return listOf(listOf(v))
                    (v as CellValue.Num).value.toInt()
                } else 0 // 0=keep all, 1=ignore blanks, 2=ignore errors, 3=ignore blanks & errors
                val scanByCol = if (args.size >= 3 && args[2] != Expr.OmittedArg) {
                    val b = evalAsBool(evalExpr(args[2], env)); if (b is CellValue.Err) return listOf(listOf(b))
                    (b as CellValue.Bool).value
                } else false
                val h = src.size; val w = src.firstOrNull()?.size ?: 0
                val flat = ArrayList<CellValue>(h * w)
                if (scanByCol) {
                    for (c in 0 until w) for (r in 0 until h) flat.add(src[r][c])
                } else {
                    for (r in 0 until h) for (c in 0 until w) flat.add(src[r][c])
                }
                val filtered = flat.filter { v ->
                    val dropBlank = (ignore == 1 || ignore == 3) && (v == CellValue.Empty || (v is CellValue.Text && v.value.isEmpty()))
                    val dropErr = (ignore == 2 || ignore == 3) && (v is CellValue.Err)
                    (!dropBlank) && (!dropErr)
                }
                if (filtered.isEmpty()) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                if (name == "TOCOL") filtered.map { listOf(it) } else listOf(filtered)
            }
            "WRAPROWS", "WRAPCOLS" -> {
                if (args.size !in 2..3) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                val vec = exprTo1DVector(args[0], env) ?: return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                val cntV = evalScalarAsNum(evalExpr(args[1], env)); if (cntV is CellValue.Err) return listOf(listOf(cntV))
                val wrapCount = (cntV as CellValue.Num).value.toInt()
                if (wrapCount < 1 || vec.isEmpty()) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                val pad = if (args.size == 3 && args[2] != Expr.OmittedArg) evalExpr(args[2], env) else CellValue.Err(CellErr.Err.NA)
                val chunks = (vec.size + wrapCount - 1) / wrapCount
                if (name == "WRAPROWS") {
                    List(chunks) { r ->
                        List(wrapCount) { c -> val idx = r * wrapCount + c; if (idx < vec.size) vec[idx] else pad }
                    }
                } else {
                    List(wrapCount) { r ->
                        List(chunks) { c -> val idx = c * wrapCount + r; if (idx < vec.size) vec[idx] else pad }
                    }
                }
            }
            else -> listOf(listOf(CellValue.Err(CellErr.Err.NAME)))
        }
    }

    private fun sliceIndices(total: Int, countOrNull: Int?, isTake: Boolean): List<Int> {
        if (countOrNull == null) return (0 until total).toList()
        if (isTake) {
            if (countOrNull == 0) return emptyList()
            return if (countOrNull > 0) {
                (0 until minOf(total, countOrNull)).toList()
            } else {
                val k = minOf(total, -countOrNull)
                ((total - k) until total).toList()
            }
        } else {
            if (countOrNull == 0) return (0 until total).toList()
            return if (countOrNull > 0) {
                if (countOrNull >= total) emptyList() else (countOrNull until total).toList()
            } else {
                val dropTail = -countOrNull
                if (dropTail >= total) emptyList() else (0 until (total - dropTail)).toList()
            }
        }
    }

    private fun evalR49ScalarFunction(name: String, args: List<Expr>, env: Map<String, CellValue>): CellValue = when (name) {
        "SUMSQ" -> {
            collectNumericAggregate(args, env).fold(
                onSuccess = { nums ->
                    val s = nums.sumOf { it * it }
                    if (!s.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(s))
                },
                onFailure = { CellValue.Err((it as CellErrorSignal).err) },
            )
        }
        "SUMX2MY2", "SUMX2PY2", "SUMXMY2" -> {
            if (args.size != 2) CellValue.Err(CellErr.Err.VALUE)
            else {
                val x = exprTo1DVector(args[0], env)
                val y = exprTo1DVector(args[1], env)
                if (x == null || y == null || x.size != y.size || x.isEmpty()) CellValue.Err(CellErr.Err.NA)
                else {
                    var sum = 0.0
                    var err: CellValue.Err? = null
                    for (i in x.indices) {
                        val xi = x[i]; val yi = y[i]
                        if (xi is CellValue.Err) { err = xi; break }
                        if (yi is CellValue.Err) { err = yi; break }
                        if (xi is CellValue.Num && yi is CellValue.Num) {
                            sum += when (name) {
                                "SUMX2MY2" -> xi.value * xi.value - yi.value * yi.value
                                "SUMX2PY2" -> xi.value * xi.value + yi.value * yi.value
                                else -> (xi.value - yi.value).pow(2.0)
                            }
                        }
                    }
                    err ?: if (!sum.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(sum))
                }
            }
        }
        "HARMEAN" -> {
            collectNumericAggregate(args, env).fold(
                onSuccess = { nums ->
                    if (nums.isEmpty() || nums.any { it <= 0.0 }) CellValue.Err(CellErr.Err.NUM)
                    else CellValue.Num(normalizeNegZero(nums.size / nums.sumOf { 1.0 / it }))
                },
                onFailure = { CellValue.Err((it as CellErrorSignal).err) },
            )
        }
        "TRIMMEAN" -> {
            if (args.size != 2) CellValue.Err(CellErr.Err.VALUE)
            else collectNumericAggregate(listOf(args[0]), env).fold(
                onSuccess = { nums ->
                    val pv = evalScalarAsNum(evalExpr(args[1], env))
                    if (pv is CellValue.Err) pv
                    else {
                        val pct = (pv as CellValue.Num).value
                        if (nums.isEmpty() || pct < 0.0 || pct >= 1.0) CellValue.Err(CellErr.Err.NUM)
                        else {
                            val sorted = nums.sorted()
                            val cutEachSide = floor((nums.size * pct) / 2.0).toInt()
                            val trimmed = sorted.subList(cutEachSide, sorted.size - cutEachSide)
                            if (trimmed.isEmpty()) CellValue.Err(CellErr.Err.NUM)
                            else CellValue.Num(normalizeNegZero(trimmed.sum() / trimmed.size))
                        }
                    }
                },
                onFailure = { CellValue.Err((it as CellErrorSignal).err) },
            )
        }
        "DEVSQ", "AVEDEV" -> {
            collectNumericAggregate(args, env).fold(
                onSuccess = { nums ->
                    if (nums.isEmpty()) CellValue.Err(CellErr.Err.NUM)
                    else {
                        val mean = nums.sum() / nums.size
                        val res = if (name == "DEVSQ") nums.sumOf { (it - mean) * (it - mean) }
                        else nums.sumOf { abs(it - mean) } / nums.size
                        CellValue.Num(normalizeNegZero(res))
                    }
                },
                onFailure = { CellValue.Err((it as CellErrorSignal).err) },
            )
        }
        "LARGE", "SMALL" -> {
            if (args.size != 2) CellValue.Err(CellErr.Err.VALUE)
            else collectNumericAggregate(listOf(args[0]), env).fold(
                onSuccess = { nums ->
                    val kv = evalScalarAsNum(evalExpr(args[1], env))
                    if (kv is CellValue.Err) kv
                    else {
                        val k = (kv as CellValue.Num).value.toInt()
                        if (k !in 1..nums.size) CellValue.Err(CellErr.Err.NUM)
                        else {
                            val sorted = nums.sorted()
                            val pick = if (name == "SMALL") sorted[k - 1] else sorted[sorted.size - k]
                            CellValue.Num(normalizeNegZero(pick))
                        }
                    }
                },
                onFailure = { CellValue.Err((it as CellErrorSignal).err) },
            )
        }
        "FISHER", "FISHERINV" -> {
            if (args.size != 1) CellValue.Err(CellErr.Err.VALUE)
            else {
                val xv = evalScalarAsNum(evalExpr(args[0], env))
                if (xv is CellValue.Err) xv
                else {
                    val x = (xv as CellValue.Num).value
                    if (name == "FISHER") {
                        if (x <= -1.0 || x >= 1.0) CellValue.Err(CellErr.Err.NUM)
                        else CellValue.Num(normalizeNegZero(0.5 * ln((1.0 + x) / (1.0 - x))))
                    } else {
                        val e2y = exp(2.0 * x)
                        val r = if (!e2y.isFinite()) 1.0 else (e2y - 1.0) / (e2y + 1.0)
                        CellValue.Num(normalizeNegZero(r))
                    }
                }
            }
        }
        "STANDARDIZE" -> {
            if (args.size != 3) CellValue.Err(CellErr.Err.VALUE)
            else {
                val xv = evalScalarAsNum(evalExpr(args[0], env))
                val mv = evalScalarAsNum(evalExpr(args[1], env))
                val sv = evalScalarAsNum(evalExpr(args[2], env))
                when {
                    xv is CellValue.Err -> xv
                    mv is CellValue.Err -> mv
                    sv is CellValue.Err -> sv
                    (sv as CellValue.Num).value <= 0.0 -> CellValue.Err(CellErr.Err.NUM)
                    else -> CellValue.Num(normalizeNegZero(((xv as CellValue.Num).value - (mv as CellValue.Num).value) / sv.value))
                }
            }
        }
        "PERMUT" -> {
            if (args.size != 2) CellValue.Err(CellErr.Err.VALUE)
            else {
                val nv = evalScalarAsNum(evalExpr(args[0], env))
                val kv = evalScalarAsNum(evalExpr(args[1], env))
                when {
                    nv is CellValue.Err -> nv
                    kv is CellValue.Err -> kv
                    else -> {
                        val n = floor((nv as CellValue.Num).value).toLong()
                        val k = floor((kv as CellValue.Num).value).toLong()
                        if (n < 0 || k < 0 || k > n || k > 170) CellValue.Err(CellErr.Err.NUM)
                        else {
                            var acc = 1.0
                            for (i in 0 until k) acc *= (n - i).toDouble()
                            if (!acc.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(acc))
                        }
                    }
                }
            }
        }
        "PDURATION", "RRI" -> {
            if (args.size != 3) CellValue.Err(CellErr.Err.VALUE)
            else {
                val a0 = evalScalarAsNum(evalExpr(args[0], env))
                val a1 = evalScalarAsNum(evalExpr(args[1], env))
                val a2 = evalScalarAsNum(evalExpr(args[2], env))
                when {
                    a0 is CellValue.Err -> a0
                    a1 is CellValue.Err -> a1
                    a2 is CellValue.Err -> a2
                    else -> {
                        val x0 = (a0 as CellValue.Num).value
                        val x1 = (a1 as CellValue.Num).value
                        val x2 = (a2 as CellValue.Num).value
                        if (x0 <= 0.0 || x1 <= 0.0 || x2 <= 0.0) CellValue.Err(CellErr.Err.NUM)
                        else {
                            val res = if (name == "PDURATION") (ln(x2) - ln(x1)) / ln(1.0 + x0)
                            else (x2 / x1).pow(1.0 / x0) - 1.0
                            if (!res.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(res))
                        }
                    }
                }
            }
        }
        else -> { // DOLLARDE(fractional_dollar, fraction)
            if (args.size != 2) CellValue.Err(CellErr.Err.VALUE)
            else {
                val dv = evalScalarAsNum(evalExpr(args[0], env))
                val fv = evalScalarAsNum(evalExpr(args[1], env))
                when {
                    dv is CellValue.Err -> dv
                    fv is CellValue.Err -> fv
                    else -> {
                        val fd = (dv as CellValue.Num).value
                        val frac = floor((fv as CellValue.Num).value).toInt()
                        if (frac < 0) CellValue.Err(CellErr.Err.NUM)
                        else if (frac == 0) CellValue.Err(CellErr.Err.DIV0)
                        else {
                            val signMul = if (fd < 0.0) -1.0 else 1.0
                            val absFd = abs(fd)
                            val whole = floor(absFd)
                            val rem = absFd - whole
                            val scale = 10.0.pow(ceil(log10((frac + 1).toDouble()).coerceAtLeast(1.0)))
                            val res = signMul * (whole + (rem * scale) / frac.toDouble())
                            CellValue.Num(normalizeNegZero(res))
                        }
                    }
                }
            }
        }
    }

    private fun evalR50MatrixGrid(name: String, args: List<Expr>, env: Map<String, CellValue>): List<List<CellValue>> {
        fun gridNums(e: Expr): Pair<Array<DoubleArray>?, CellValue.Err?> {
            val g = exprTo2DGrid(e, env) ?: return null to CellValue.Err(CellErr.Err.VALUE)
            val h = g.size; val w = g.firstOrNull()?.size ?: 0
            if (h == 0 || w == 0 || g.any { it.size != w }) return null to CellValue.Err(CellErr.Err.VALUE)
            val m = Array(h) { DoubleArray(w) }
            for (r in 0 until h) {
                for (c in 0 until w) {
                    when (val cv = g[r][c]) {
                        is CellValue.Err -> return null to cv
                        is CellValue.Num -> m[r][c] = cv.value
                        else -> return null to CellValue.Err(CellErr.Err.VALUE)
                    }
                }
            }
            return m to null
        }
        return when (name) {
            "MUNIT" -> {
                if (args.size != 1) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                val nv = evalScalarAsNum(evalExpr(args[0], env))
                if (nv is CellValue.Err) return listOf(listOf(nv))
                val n = floor((nv as CellValue.Num).value).toInt()
                if (n !in 1..64) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                List(n) { r -> List(n) { c -> CellValue.Num(if (r == c) 1.0 else 0.0) } }
            }
            "MMULT" -> {
                if (args.size != 2) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                val (a, ea) = gridNums(args[0]); if (ea != null || a == null) return listOf(listOf(ea!!))
                val (b, eb) = gridNums(args[1]); if (eb != null || b == null) return listOf(listOf(eb!!))
                val m = a.size; val k = a[0].size; val kb = b.size; val n = b[0].size
                if (k != kb) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                List(m) { r ->
                    List(n) { c ->
                        var s = 0.0
                        for (t in 0 until k) s += a[r][t] * b[t][c]
                        if (!s.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(s))
                    }
                }
            }
            "MINVERSE" -> {
                if (args.size != 1) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                val (a, ea) = gridNums(args[0]); if (ea != null || a == null) return listOf(listOf(ea!!))
                val n = a.size
                if (n != a[0].size || n > 64) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                val aug = Array(n) { r ->
                    DoubleArray(2 * n) { c ->
                        if (c < n) a[r][c] else if (c - n == r) 1.0 else 0.0
                    }
                }
                for (col in 0 until n) {
                    var piv = col
                    for (r in col + 1 until n) if (abs(aug[r][col]) > abs(aug[piv][col])) piv = r
                    if (abs(aug[piv][col]) < 1e-12) return listOf(listOf(CellValue.Err(CellErr.Err.NUM)))
                    if (piv != col) { val tmp = aug[col]; aug[col] = aug[piv]; aug[piv] = tmp }
                    val diag = aug[col][col]
                    for (c in 0 until 2 * n) aug[col][c] /= diag
                    for (r in 0 until n) {
                        if (r == col) continue
                        val f = aug[r][col]
                        if (f != 0.0) for (c in 0 until 2 * n) aug[r][c] -= f * aug[col][c]
                    }
                }
                List(n) { r ->
                    List(n) { c ->
                        val v = aug[r][n + c]
                        if (!v.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(v))
                    }
                }
            }
            "FREQUENCY" -> {
                if (args.size != 2) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                val dataRes = collectNumericAggregate(listOf(args[0]), env)
                val binsRes = collectNumericAggregate(listOf(args[1]), env)
                dataRes.fold(
                    onSuccess = { data ->
                        binsRes.fold(
                            onSuccess = { bins ->
                                val indexedBins = bins.withIndex().sortedBy { it.value }
                                val counts = IntArray(bins.size + 1)
                                for (x in data) {
                                    var placed = false
                                    for ((origIdx, upper) in indexedBins) {
                                        if (x <= upper) { counts[origIdx]++; placed = true; break }
                                    }
                                    if (!placed) counts[bins.size]++
                                }
                                counts.map { listOf(CellValue.Num(it.toDouble())) }
                            },
                            onFailure = { listOf(listOf(CellValue.Err((it as CellErrorSignal).err))) },
                        )
                    },
                    onFailure = { listOf(listOf(CellValue.Err((it as CellErrorSignal).err))) },
                )
            }
            "TREND", "GROWTH" -> {
                if (args.isEmpty() || args.size > 4) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                val yGrid = exprTo2DGrid(args[0], env) ?: return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                val yFlat = yGrid.flatten()
                val ys = ArrayList<Double>(yFlat.size)
                for (cv in yFlat) {
                    if (cv is CellValue.Err) return listOf(listOf(cv))
                    if (cv !is CellValue.Num) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                    if (name == "GROWTH" && cv.value <= 0.0) return listOf(listOf(CellValue.Err(CellErr.Err.NUM)))
                    ys.add(if (name == "GROWTH") ln(cv.value) else cv.value)
                }
                if (ys.isEmpty()) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                val xs = if (args.size >= 2 && args[1] != Expr.OmittedArg) {
                    val xg = exprTo2DGrid(args[1], env) ?: return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                    val xf = xg.flatten()
                    if (xf.size != ys.size) return listOf(listOf(CellValue.Err(CellErr.Err.REF)))
                    xf.map {
                        if (it is CellValue.Err) return listOf(listOf(it))
                        if (it !is CellValue.Num) return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                        it.value
                    }
                } else List(ys.size) { (it + 1).toDouble() }
                val newXGrid = if (args.size >= 3 && args[2] != Expr.OmittedArg) {
                    exprTo2DGrid(args[2], env) ?: return listOf(listOf(CellValue.Err(CellErr.Err.VALUE)))
                } else if (args.size >= 2 && args[1] != Expr.OmittedArg) {
                    exprTo2DGrid(args[1], env)!!
                } else {
                    yGrid.mapIndexed { r, row -> List(row.size) { c -> CellValue.Num((r * row.size + c + 1).toDouble()) } }
                }
                val hasConst = if (args.size >= 4 && args[3] != Expr.OmittedArg) {
                    val bv = evalAsBool(evalExpr(args[3], env))
                    if (bv is CellValue.Err) return listOf(listOf(bv))
                    (bv as CellValue.Bool).value
                } else true
                val (slope, intercept) = if (hasConst) {
                    val mx = xs.average(); val my = ys.average()
                    var sxx = 0.0; var sxy = 0.0
                    for (i in xs.indices) { val dx = xs[i] - mx; sxx += dx * dx; sxy += dx * (ys[i] - my) }
                    val b1 = if (sxx == 0.0) 0.0 else sxy / sxx
                    b1 to (my - b1 * mx)
                } else {
                    var sxx = 0.0; var sxy = 0.0
                    for (i in xs.indices) { sxx += xs[i] * xs[i]; sxy += xs[i] * ys[i] }
                    if (sxx == 0.0) return listOf(listOf(CellValue.Err(CellErr.Err.DIV0)))
                    (sxy / sxx) to 0.0
                }
                newXGrid.map { row ->
                    row.map { cell ->
                        when (cell) {
                            is CellValue.Err -> cell
                            is CellValue.Num -> {
                                val lin = intercept + slope * cell.value
                                val pred = if (name == "GROWTH") exp(lin) else lin
                                if (!pred.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(pred))
                            }
                            else -> CellValue.Err(CellErr.Err.VALUE)
                        }
                    }
                }
            }
            else -> listOf(listOf(CellValue.Err(CellErr.Err.NAME)))
        }
    }

    private fun erfApprox(x: Double): Double {
        if (x == 0.0) return 0.0
        val sgn = if (x < 0.0) -1.0 else 1.0
        val ax = abs(x)
        // Abramowitz & Stegun 7.1.26 (max error <= 1.5e-7)
        val t = 1.0 / (1.0 + 0.3275911 * ax)
        val poly = (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t
        return sgn * (1.0 - poly * exp(-ax * ax))
    }

    private fun lnGammaLanczos(z: Double): Double {
        // Lanczos g=7, n=9 Chebyshev coefficients (double precision ~15 digits)
        val p = doubleArrayOf(
            0.99999999999980993,
            676.5203681218851,
            -1259.1392167224028,
            771.32342877765313,
            -176.61502916214059,
            12.507343278686905,
            -0.13857109526572012,
            9.9843695780195716e-6,
            1.5056327351493116e-7,
        )
        var x = p[0]
        val zm1 = z - 1.0
        for (i in 1 until p.size) x += p[i] / (zm1 + i.toDouble())
        val t = zm1 + 7.5
        return 0.5 * ln(2.0 * Math.PI) + (zm1 + 0.5) * ln(t) - t + ln(x)
    }

    private tailrec fun gcdLong(a: Long, b: Long): Long = if (b == 0L) abs(a) else gcdLong(b, a % b)

    private fun evalR50ScalarFunction(name: String, args: List<Expr>, env: Map<String, CellValue>): CellValue = when (name) {
        "MDETERM" -> {
            if (args.size != 1) CellValue.Err(CellErr.Err.VALUE)
            else {
                val g = exprTo2DGrid(args[0], env)
                if (g == null || g.isEmpty() || g.size != (g.firstOrNull()?.size ?: 0) || g.size > 64) {
                    CellValue.Err(CellErr.Err.VALUE)
                } else {
                    val n = g.size
                    val m = Array(n) { DoubleArray(n) }
                    var err: CellValue.Err? = null
                    outer@ for (r in 0 until n) {
                        for (c in 0 until n) {
                            when (val cv = g[r][c]) {
                                is CellValue.Err -> { err = cv; break@outer }
                                is CellValue.Num -> m[r][c] = cv.value
                                else -> { err = CellValue.Err(CellErr.Err.VALUE); break@outer }
                            }
                        }
                    }
                    if (err != null) err
                    else {
                        var signFlip = 1.0
                        var det = 1.0
                        for (col in 0 until n) {
                            var piv = col
                            for (r in col + 1 until n) if (abs(m[r][col]) > abs(m[piv][col])) piv = r
                            if (abs(m[piv][col]) < 1e-15) { det = 0.0; break }
                            if (piv != col) { val tmp = m[col]; m[col] = m[piv]; m[piv] = tmp; signFlip = -signFlip }
                            val pv = m[col][col]
                            det *= pv
                            for (r in col + 1 until n) {
                                val f = m[r][col] / pv
                                for (c in col + 1 until n) m[r][c] -= f * m[col][c]
                            }
                        }
                        val out = det * signFlip
                        if (!out.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(out))
                    }
                }
            }
        }
        "RANK", "RANK.EQ", "RANK.AVG" -> {
            if (args.size !in 2..3) CellValue.Err(CellErr.Err.VALUE)
            else {
                val xv = evalScalarAsNum(evalExpr(args[0], env))
                if (xv is CellValue.Err) xv
                else {
                    val order = if (args.size == 3 && args[2] != Expr.OmittedArg) {
                        val ov = evalScalarAsNum(evalExpr(args[2], env))
                        if (ov is CellValue.Err) return ov
                        (ov as CellValue.Num).value.toInt()
                    } else 0
                    collectNumericAggregate(listOf(args[1]), env).fold(
                        onSuccess = { nums ->
                            val target = (xv as CellValue.Num).value
                            val sorted = if (order == 0) nums.sortedDescending() else nums.sorted()
                            val first = sorted.indexOfFirst { it == target }
                            if (first < 0) CellValue.Err(CellErr.Err.NA)
                            else if (name == "RANK.AVG") {
                                val last = sorted.indexOfLast { it == target }
                                CellValue.Num(((first + 1) + (last + 1)) / 2.0)
                            } else {
                                CellValue.Num((first + 1).toDouble())
                            }
                        },
                        onFailure = { CellValue.Err((it as CellErrorSignal).err) },
                    )
                }
            }
        }
        "PERCENTRANK", "PERCENTRANK.INC", "PERCENTRANK.EXC" -> {
            if (args.size !in 2..3) CellValue.Err(CellErr.Err.VALUE)
            else {
                val xv = evalScalarAsNum(evalExpr(args[1], env))
                if (xv is CellValue.Err) xv
                else {
                    val sig = if (args.size == 3 && args[2] != Expr.OmittedArg) {
                        val sv = evalScalarAsNum(evalExpr(args[2], env))
                        if (sv is CellValue.Err) return sv
                        floor((sv as CellValue.Num).value).toInt()
                    } else 3
                    if (sig < 1 || sig > 15) CellValue.Err(CellErr.Err.NUM)
                    else collectNumericAggregate(listOf(args[0]), env).fold(
                        onSuccess = { nums ->
                            if (nums.isEmpty()) return CellValue.Err(CellErr.Err.NUM)
                            val s = nums.sorted()
                            val x = (xv as CellValue.Num).value
                            if (x < s.first() || x > s.last()) return CellValue.Err(CellErr.Err.NA)
                            val raw = if (name == "PERCENTRANK.EXC") {
                                val n = s.size
                                val exact = s.indexOfFirst { it == x }
                                if (exact >= 0) (exact + 1).toDouble() / (n + 1).toDouble()
                                else {
                                    val lo = s.indexOfLast { it < x }
                                    val frac = (x - s[lo]) / (s[lo + 1] - s[lo])
                                    (lo + 1 + frac) / (n + 1).toDouble()
                                }
                            } else {
                                if (s.size == 1) 1.0
                                else {
                                    val exact = s.indexOfFirst { it == x }
                                    if (exact >= 0) exact.toDouble() / (s.size - 1).toDouble()
                                    else {
                                        val lo = s.indexOfLast { it < x }
                                        val frac = (x - s[lo]) / (s[lo + 1] - s[lo])
                                        (lo + frac) / (s.size - 1).toDouble()
                                    }
                                }
                            }
                            val scale = 10.0.pow(sig)
                            CellValue.Num(normalizeNegZero(floor(raw * scale + 1e-12) / scale))
                        },
                        onFailure = { CellValue.Err((it as CellErrorSignal).err) },
                    )
                }
            }
        }
        "BITAND", "BITOR", "BITXOR", "BITLSHIFT", "BITRSHIFT" -> {
            if (args.size != 2) CellValue.Err(CellErr.Err.VALUE)
            else {
                val av = evalScalarAsNum(evalExpr(args[0], env))
                val bv = evalScalarAsNum(evalExpr(args[1], env))
                when {
                    av is CellValue.Err -> av
                    bv is CellValue.Err -> bv
                    else -> {
                        val max48 = (1L shl 48) - 1L
                        val aRaw = (av as CellValue.Num).value
                        val bRaw = (bv as CellValue.Num).value
                        if (aRaw < 0.0 || aRaw > max48.toDouble() || floor(aRaw) != aRaw) CellValue.Err(CellErr.Err.NUM)
                        else {
                            val a = aRaw.toLong()
                            if (name == "BITLSHIFT" || name == "BITRSHIFT") {
                                val sh = floor(bRaw).toInt()
                                if (abs(sh) > 53) CellValue.Err(CellErr.Err.NUM)
                                else {
                                    val eff = if (name == "BITLSHIFT") sh else -sh
                                    val res = if (eff >= 0) a shl eff else a ushr (-eff)
                                    if (res > max48 || res < 0L) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(res.toDouble())
                                }
                            } else {
                                if (bRaw < 0.0 || bRaw > max48.toDouble() || floor(bRaw) != bRaw) CellValue.Err(CellErr.Err.NUM)
                                else {
                                    val b = bRaw.toLong()
                                    val res = when (name) {
                                        "BITAND" -> a and b
                                        "BITOR" -> a or b
                                        else -> a xor b
                                    }
                                    CellValue.Num(res.toDouble())
                                }
                            }
                        }
                    }
                }
            }
        }
        "DEC2BIN", "DEC2HEX", "DEC2OCT" -> {
            if (args.size !in 1..2) CellValue.Err(CellErr.Err.VALUE)
            else {
                val nv = evalScalarAsNum(evalExpr(args[0], env))
                if (nv is CellValue.Err) nv
                else {
                    val places = if (args.size == 2 && args[1] != Expr.OmittedArg) {
                        val pv = evalScalarAsNum(evalExpr(args[1], env))
                        if (pv is CellValue.Err) return pv
                        floor((pv as CellValue.Num).value).toInt()
                    } else null
                    val (radix, widthBits) = when (name) {
                        "DEC2BIN" -> 2 to 10 // -512..511
                        "DEC2OCT" -> 8 to 30 // -536870912..536870911
                        else -> 16 to 40 // -549755813888..549755813887
                    }
                    val lo = -(1L shl (widthBits - 1))
                    val hi = (1L shl (widthBits - 1)) - 1L
                    val v = floor((nv as CellValue.Num).value).toLong()
                    if (v !in lo..hi || (places != null && (places < 1 || places > 10))) CellValue.Err(CellErr.Err.NUM)
                    else if (v < 0L) {
                        val twos = (1L shl widthBits) + v
                        CellValue.Text(twos.toString(radix).uppercase())
                    } else {
                        val raw = v.toString(radix).uppercase()
                        if (places != null && raw.length > places) CellValue.Err(CellErr.Err.NUM)
                        else CellValue.Text(if (places != null) raw.padStart(places, '0') else raw)
                    }
                }
            }
        }
        "BIN2DEC", "HEX2DEC", "OCT2DEC", "BIN2HEX", "HEX2BIN" -> {
            if (args.size !in 1..2) CellValue.Err(CellErr.Err.VALUE)
            else {
                val sv = evalExpr(args[0], env)
                if (sv is CellValue.Err) sv
                else {
                    val places = if (args.size == 2 && args[1] != Expr.OmittedArg) {
                        val pv = evalScalarAsNum(evalExpr(args[1], env))
                        if (pv is CellValue.Err) return pv
                        floor((pv as CellValue.Num).value).toInt()
                    } else null
                    val str = sv.displayText().trim().uppercase()
                    val (radix, maxDigits, widthBits) = when {
                        name.startsWith("BIN") -> Triple(2, 10, 10)
                        name.startsWith("OCT") -> Triple(8, 10, 30)
                        else -> Triple(16, 10, 40)
                    }
                    val parsed = if (str.isEmpty() || str.length > maxDigits) null else str.toLongOrNull(radix)
                    if (parsed == null) CellValue.Err(CellErr.Err.NUM)
                    else {
                        val signed = if (parsed >= (1L shl (widthBits - 1))) parsed - (1L shl widthBits) else parsed
                        when (name) {
                            "BIN2DEC", "HEX2DEC", "OCT2DEC" -> CellValue.Num(signed.toDouble())
                            "BIN2HEX" -> {
                                if (signed < 0L) CellValue.Text(((1L shl 40) + signed).toString(16).uppercase())
                                else {
                                    val raw = signed.toString(16).uppercase()
                                    if (places != null && (places < 1 || places > 10 || raw.length > places)) CellValue.Err(CellErr.Err.NUM)
                                    else CellValue.Text(if (places != null) raw.padStart(places, '0') else raw)
                                }
                            }
                            else -> { // HEX2BIN
                                if (signed !in -512L..511L) CellValue.Err(CellErr.Err.NUM)
                                else if (signed < 0L) CellValue.Text(((1L shl 10) + signed).toString(2))
                                else {
                                    val raw = signed.toString(2)
                                    if (places != null && (places < 1 || places > 10 || raw.length > places)) CellValue.Err(CellErr.Err.NUM)
                                    else CellValue.Text(if (places != null) raw.padStart(places, '0') else raw)
                                }
                            }
                        }
                    }
                }
            }
        }
        "DELTA", "GESTEP" -> {
            if (args.size !in 1..2) CellValue.Err(CellErr.Err.VALUE)
            else {
                val av = evalScalarAsNum(evalExpr(args[0], env))
                if (av is CellValue.Err) av
                else {
                    val b = if (args.size == 2 && args[1] != Expr.OmittedArg) {
                        val bv = evalScalarAsNum(evalExpr(args[1], env))
                        if (bv is CellValue.Err) return bv
                        (bv as CellValue.Num).value
                    } else 0.0
                    val a = (av as CellValue.Num).value
                    val hit = if (name == "DELTA") delta(a, b) == 1.0 else gestep(a, b) == 1.0
                    CellValue.Num(if (hit) 1.0 else 0.0)
                }
            }
        }
        "CONVERT" -> {
            if (args.size != 3) CellValue.Err(CellErr.Err.VALUE)
            else {
                val xv = evalScalarAsNum(evalExpr(args[0], env))
                val fu = evalExpr(args[1], env)
                val tu = evalExpr(args[2], env)
                when {
                    xv is CellValue.Err -> xv
                    fu is CellValue.Err -> fu
                    tu is CellValue.Err -> tu
                    else -> convertEngineeringUnit((xv as CellValue.Num).value, fu.displayText().trim(), tu.displayText().trim())
                }
            }
        }
        "ERF", "ERFC" -> {
            if (name == "ERFC" && args.size != 1) CellValue.Err(CellErr.Err.VALUE)
            else if (name == "ERF" && args.size !in 1..2) CellValue.Err(CellErr.Err.VALUE)
            else {
                val a0 = evalScalarAsNum(evalExpr(args[0], env))
                if (a0 is CellValue.Err) a0
                else {
                    val x0 = (a0 as CellValue.Num).value
                    if (name == "ERFC") CellValue.Num(normalizeNegZero(1.0 - erfApprox(x0)))
                    else if (args.size == 1) CellValue.Num(normalizeNegZero(erfApprox(x0)))
                    else {
                        val a1 = evalScalarAsNum(evalExpr(args[1], env))
                        if (a1 is CellValue.Err) a1
                        else CellValue.Num(normalizeNegZero(erfApprox((a1 as CellValue.Num).value) - erfApprox(x0)))
                    }
                }
            }
        }
        "GAMMALN" -> {
            if (args.size != 1) CellValue.Err(CellErr.Err.VALUE)
            else {
                val xv = evalScalarAsNum(evalExpr(args[0], env))
                if (xv is CellValue.Err) xv
                else {
                    val x = (xv as CellValue.Num).value
                    if (x <= 0.0) CellValue.Err(CellErr.Err.NUM)
                    else {
                        val g = lnGammaLanczos(x)
                        if (!g.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(g))
                    }
                }
            }
        }
        "SERIESSUM" -> {
            if (args.size != 4) CellValue.Err(CellErr.Err.VALUE)
            else {
                val xv = evalScalarAsNum(evalExpr(args[0], env))
                val nv = evalScalarAsNum(evalExpr(args[1], env))
                val mv = evalScalarAsNum(evalExpr(args[2], env))
                when {
                    xv is CellValue.Err -> xv
                    nv is CellValue.Err -> nv
                    mv is CellValue.Err -> mv
                    else -> collectNumericAggregate(listOf(args[3]), env).fold(
                        onSuccess = { coeffs ->
                            if (coeffs.isEmpty()) CellValue.Err(CellErr.Err.NA)
                            else {
                                val x = (xv as CellValue.Num).value
                                val n0 = (nv as CellValue.Num).value
                                val m = (mv as CellValue.Num).value
                                var acc = 0.0
                                for ((i, a) in coeffs.withIndex()) {
                                    val expVal = n0 + i * m
                                    if (x == 0.0 && expVal < 0.0) return CellValue.Err(CellErr.Err.NUM)
                                    acc += a * x.pow(expVal)
                                }
                                if (!acc.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(acc))
                            }
                        },
                        onFailure = { CellValue.Err((it as CellErrorSignal).err) },
                    )
                }
            }
        }
        "MULTINOMIAL", "GCD", "LCM" -> {
            if (args.isEmpty()) CellValue.Err(CellErr.Err.VALUE)
            else collectNumericAggregate(args, env).fold(
                onSuccess = { nums ->
                    if (nums.isEmpty() || nums.any { it < 0.0 }) return CellValue.Err(CellErr.Err.NUM)
                    when (name) {
                        "MULTINOMIAL" -> {
                            val ints = nums.map { floor(it).toInt() }
                            val total = ints.sum()
                            if (total > 170) CellValue.Err(CellErr.Err.NUM)
                            else {
                                var logRes = lnGammaLanczos(total + 1.0)
                                for (v in ints) logRes -= lnGammaLanczos(v + 1.0)
                                CellValue.Num(normalizeNegZero(round(exp(logRes))))
                            }
                        }
                        "GCD" -> {
                            var g = 0L
                            for (d in nums) g = gcdLong(g, floor(d).toLong())
                            CellValue.Num(g.toDouble())
                        }
                        else -> {
                            val longs = nums.map { floor(it).toLong() }
                            if (longs.any { it == 0L }) CellValue.Num(0.0)
                            else {
                                var l = longs[0]
                                for (i in 1 until longs.size) {
                                    val g = gcdLong(l, longs[i])
                                    l = (l / g) * longs[i]
                                }
                                CellValue.Num(l.toDouble())
                            }
                        }
                    }
                },
                onFailure = { CellValue.Err((it as CellErrorSignal).err) },
            )
        }
        "WORKDAY" -> {
            if (args.size !in 2..3) CellValue.Err(CellErr.Err.VALUE)
            else {
                val sv = evalScalarAsNum(evalExpr(args[0], env))
                val dv = evalScalarAsNum(evalExpr(args[1], env))
                when {
                    sv is CellValue.Err -> sv
                    dv is CellValue.Err -> dv
                    else -> {
                        val holidays = if (args.size == 3 && args[2] != Expr.OmittedArg) {
                            collectNumericAggregate(listOf(args[2]), env).fold(
                                onSuccess = { hs -> hs.map { floor(it).toLong() }.toSet() },
                                onFailure = { return CellValue.Err((it as CellErrorSignal).err) },
                            )
                        } else emptySet()
                        val epoch1900 = LocalDate.of(1899, 12, 30)
                        var curSerial = floor((sv as CellValue.Num).value).toLong()
                        var rem = floor((dv as CellValue.Num).value).toInt()
                        val step = if (rem >= 0) 1L else -1L
                        rem = abs(rem)
                        while (rem > 0) {
                            curSerial += step
                            val dow = epoch1900.plusDays(curSerial).dayOfWeek.value // 1=Mon..7=Sun
                            if (dow in 1..5 && curSerial !in holidays) rem--
                        }
                        CellValue.Num(curSerial.toDouble())
                    }
                }
            }
        }
        else -> { // DOLLARFR(decimal_dollar, fraction)
            if (args.size != 2) CellValue.Err(CellErr.Err.VALUE)
            else {
                val dv = evalScalarAsNum(evalExpr(args[0], env))
                val fv = evalScalarAsNum(evalExpr(args[1], env))
                when {
                    dv is CellValue.Err -> dv
                    fv is CellValue.Err -> fv
                    else -> {
                        val dd = (dv as CellValue.Num).value
                        val frac = floor((fv as CellValue.Num).value).toInt()
                        if (frac < 0) CellValue.Err(CellErr.Err.NUM)
                        else if (frac == 0) CellValue.Err(CellErr.Err.DIV0)
                        else {
                            val signMul = if (dd < 0.0) -1.0 else 1.0
                            val absDd = abs(dd)
                            val whole = floor(absDd)
                            val rem = absDd - whole
                            val scale = 10.0.pow(ceil(log10((frac + 1).toDouble()).coerceAtLeast(1.0)))
                            CellValue.Num(normalizeNegZero(signMul * (whole + (rem * frac.toDouble()) / scale)))
                        }
                    }
                }
            }
        }
    }

    private fun convertEngineeringUnit(v: Double, fromU: String, toU: String): CellValue {
        if (fromU in setOf("C", "cel", "F", "fah", "K", "kel") || toU in setOf("C", "cel", "F", "fah", "K", "kel")) {
            val kelvin = when (fromU) {
                "C", "cel" -> v + 273.15
                "F", "fah" -> (v - 32.0) * 5.0 / 9.0 + 273.15
                "K", "kel" -> v
                else -> return CellValue.Err(CellErr.Err.NA)
            }
            val out = when (toU) {
                "C", "cel" -> kelvin - 273.15
                "F", "fah" -> (kelvin - 273.15) * 9.0 / 5.0 + 32.0
                "K", "kel" -> kelvin
                else -> return CellValue.Err(CellErr.Err.NA)
            }
            return CellValue.Num(normalizeNegZero(out))
        }
        data class UnitDef(val dim: String, val toBase: Double)
        val units = mapOf(
            "m" to UnitDef("L", 1.0), "km" to UnitDef("L", 1000.0), "cm" to UnitDef("L", 0.01), "mm" to UnitDef("L", 0.001),
            "in" to UnitDef("L", 0.0254), "ft" to UnitDef("L", 0.3048), "yd" to UnitDef("L", 0.9144), "mi" to UnitDef("L", 1609.344),
            "Nmi" to UnitDef("L", 1852.0),
            "g" to UnitDef("M", 1.0), "kg" to UnitDef("M", 1000.0), "mg" to UnitDef("M", 0.001),
            "lbm" to UnitDef("M", 453.59237), "ozm" to UnitDef("M", 28.349523125),
            "sec" to UnitDef("T", 1.0), "s" to UnitDef("T", 1.0), "mn" to UnitDef("T", 60.0),
            "hr" to UnitDef("T", 3600.0), "day" to UnitDef("T", 86400.0),
            "byte" to UnitDef("D", 1.0), "bit" to UnitDef("D", 0.125), "kbyte" to UnitDef("D", 1024.0), "Mbyte" to UnitDef("D", 1048576.0),
            "Pa" to UnitDef("P", 1.0), "atm" to UnitDef("P", 101325.0),
            "J" to UnitDef("E", 1.0), "cal" to UnitDef("E", 4.1868), "Wh" to UnitDef("E", 3600.0),
        )
        val f = units[fromU] ?: return CellValue.Err(CellErr.Err.NA)
        val t = units[toU] ?: return CellValue.Err(CellErr.Err.NA)
        if (f.dim != t.dim) return CellValue.Err(CellErr.Err.NA)
        val out = v * f.toBase / t.toBase
        return if (!out.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(out))
    }

    // --- R51 7 Dynamic-Array/Grouping/Regression Grid Functions + 40 Statistical/Financial/Base/Lookup Functions ---

    private fun evalR51Grid(name: String, args: List<Expr>, env: Map<String, CellValue>): List<List<CellValue>> {
        fun gridErr(e: CellErr.Err): List<List<CellValue>> = listOf(listOf(CellValue.Err(e)))
        return when (name) {
            "FLATTEN" -> {
                if (args.isEmpty()) return gridErr(CellErr.Err.VALUE)
                val out = ArrayList<List<CellValue>>()
                for (a in args) {
                    val g = exprTo2DGrid(a, env) ?: return gridErr(CellErr.Err.VALUE)
                    for (r in g) for (c in r) out.add(listOf(c))
                }
                if (out.isEmpty()) gridErr(CellErr.Err.VALUE) else out
            }
            "EXPAND" -> {
                if (args.size !in 2..4) return gridErr(CellErr.Err.VALUE)
                val src = exprTo2DGrid(args[0], env) ?: return gridErr(CellErr.Err.VALUE)
                val h = src.size; val w = src.firstOrNull()?.size ?: 0
                val rows = if (args[1] == Expr.OmittedArg) h else {
                    val rv = evalScalarAsNum(evalExpr(args[1], env)); if (rv is CellValue.Err) return listOf(listOf(rv))
                    floor((rv as CellValue.Num).value).toInt()
                }
                val cols = if (args.size < 3 || args[2] == Expr.OmittedArg) w else {
                    val cv = evalScalarAsNum(evalExpr(args[2], env)); if (cv is CellValue.Err) return listOf(listOf(cv))
                    floor((cv as CellValue.Num).value).toInt()
                }
                if (rows < h || cols < w || rows.toLong() * cols > 4_096L) return gridErr(CellErr.Err.VALUE)
                val pad = if (args.size == 4 && args[3] != Expr.OmittedArg) evalExpr(args[3], env) else CellValue.Err(CellErr.Err.NA)
                List(rows) { r ->
                    List(cols) { c -> if (r < h && c < w) src[r][c] else pad }
                }
            }
            "TRIMRANGE" -> {
                if (args.size !in 1..3) return gridErr(CellErr.Err.VALUE)
                val src = exprTo2DGrid(args[0], env) ?: return gridErr(CellErr.Err.VALUE)
                val trimRows = if (args.size >= 2 && args[1] != Expr.OmittedArg) {
                    val tv = evalScalarAsNum(evalExpr(args[1], env)); if (tv is CellValue.Err) return listOf(listOf(tv))
                    floor((tv as CellValue.Num).value).toInt()
                } else 3 // 0=none, 1=leading, 2=trailing, 3=both
                val trimCols = if (args.size >= 3 && args[2] != Expr.OmittedArg) {
                    val tv = evalScalarAsNum(evalExpr(args[2], env)); if (tv is CellValue.Err) return listOf(listOf(tv))
                    floor((tv as CellValue.Num).value).toInt()
                } else 3
                if (trimRows !in 0..3 || trimCols !in 0..3) return gridErr(CellErr.Err.VALUE)
                fun isBlankCell(v: CellValue): Boolean = v == CellValue.Empty || (v is CellValue.Text && v.value.isEmpty())
                var r0 = 0; var r1 = src.lastIndex
                if (trimRows == 1 || trimRows == 3) while (r0 <= r1 && src[r0].all(::isBlankCell)) r0++
                if (trimRows == 2 || trimRows == 3) while (r1 >= r0 && src[r1].all(::isBlankCell)) r1--
                if (r0 > r1) return gridErr(CellErr.Err.VALUE)
                val w = src[0].size
                var c0 = 0; var c1 = w - 1
                if (trimCols == 1 || trimCols == 3) while (c0 <= c1 && (r0..r1).all { isBlankCell(src[it][c0]) }) c0++
                if (trimCols == 2 || trimCols == 3) while (c1 >= c0 && (r0..r1).all { isBlankCell(src[it][c1]) }) c1--
                if (c0 > c1) return gridErr(CellErr.Err.VALUE)
                (r0..r1).map { r -> src[r].subList(c0, c1 + 1) }
            }
            "GROUPBY" -> {
                if (args.size !in 3..4) return gridErr(CellErr.Err.VALUE)
                val rowFields = exprTo2DGrid(args[0], env) ?: return gridErr(CellErr.Err.VALUE)
                val vals = exprTo2DGrid(args[1], env) ?: return gridErr(CellErr.Err.VALUE)
                if (rowFields.size != vals.size || rowFields.isEmpty() || vals[0].isEmpty()) return gridErr(CellErr.Err.VALUE)
                val aggName = extractAggKeyword(args[2], env) ?: return gridErr(CellErr.Err.VALUE)
                val includeTotal = if (args.size == 4 && args[3] != Expr.OmittedArg) {
                    val tv = evalScalarAsNum(evalExpr(args[3], env)); if (tv is CellValue.Err) return listOf(listOf(tv))
                    floor((tv as CellValue.Num).value).toInt() != 0
                } else true
                val buckets = LinkedHashMap<String, Pair<List<CellValue>, ArrayList<List<CellValue>>>>()
                for (r in rowFields.indices) {
                    val keyRow = rowFields[r]
                    val keyStr = keyRow.joinToString("\u0001") { it.displayText().uppercase() }
                    buckets.getOrPut(keyStr) { keyRow to ArrayList() }.second.add(vals[r])
                }
                val valCols = vals[0].size
                val out = ArrayList<List<CellValue>>()
                for ((_, pair) in buckets) {
                    val aggCells = List(valCols) { c -> applyGroupByAgg(aggName, pair.second.map { it[c] }) }
                    out.add(pair.first + aggCells)
                }
                if (includeTotal) {
                    val labelRow = List(rowFields[0].size) { idx -> if (idx == 0) CellValue.Text("Total") else CellValue.Empty }
                    val totCells = List(valCols) { c -> applyGroupByAgg(aggName, vals.map { it[c] }) }
                    out.add(labelRow + totCells)
                }
                out
            }
            "PIVOTBY" -> {
                if (args.size != 4) return gridErr(CellErr.Err.VALUE)
                val rFields = exprTo2DGrid(args[0], env) ?: return gridErr(CellErr.Err.VALUE)
                val cFields = exprTo2DGrid(args[1], env) ?: return gridErr(CellErr.Err.VALUE)
                val vals = exprTo2DGrid(args[2], env) ?: return gridErr(CellErr.Err.VALUE)
                if (rFields.size != cFields.size || rFields.size != vals.size || rFields.isEmpty()) return gridErr(CellErr.Err.VALUE)
                val aggName = extractAggKeyword(args[3], env) ?: return gridErr(CellErr.Err.VALUE)
                val rowKeys = LinkedHashMap<String, CellValue>()
                val colKeys = LinkedHashMap<String, CellValue>()
                val cellBuckets = HashMap<Pair<String, String>, ArrayList<CellValue>>()
                for (i in rFields.indices) {
                    val rv = rFields[i][0]; val cv = cFields[i][0]
                    val rk = rv.displayText(); val ck = cv.displayText()
                    rowKeys.putIfAbsent(rk, rv)
                    colKeys.putIfAbsent(ck, cv)
                    cellBuckets.getOrPut(rk to ck) { ArrayList() }.add(vals[i][0])
                }
                val out = ArrayList<List<CellValue>>()
                out.add(listOf(CellValue.Empty) + colKeys.values.toList())
                for ((rk, rLabel) in rowKeys) {
                    val rowCells = ArrayList<CellValue>()
                    rowCells.add(rLabel)
                    for (ck in colKeys.keys) {
                        val items = cellBuckets[rk to ck]
                        rowCells.add(if (items.isNullOrEmpty()) CellValue.Num(0.0) else applyGroupByAgg(aggName, items))
                    }
                    out.add(rowCells)
                }
                out
            }
            else -> { // LINEST(known_y, [known_x], [const], [stats]) / LOGEST
                if (args.isEmpty() || args.size > 4) return gridErr(CellErr.Err.VALUE)
                val ysRaw = exprTo1DVector(args[0], env)?.mapNotNull { (it as? CellValue.Num)?.value } ?: return gridErr(CellErr.Err.VALUE)
                val n = ysRaw.size
                if (n < 2) return gridErr(CellErr.Err.VALUE)
                val xs = if (args.size >= 2 && args[1] != Expr.OmittedArg) {
                    exprTo1DVector(args[1], env)?.mapNotNull { (it as? CellValue.Num)?.value } ?: return gridErr(CellErr.Err.VALUE)
                } else List(n) { (it + 1).toDouble() }
                if (xs.size != n) return gridErr(CellErr.Err.VALUE)
                val stats = if (args.size == 4 && args[3] != Expr.OmittedArg) {
                    val sv = evalAsBool(evalExpr(args[3], env)); if (sv is CellValue.Err) return listOf(listOf(sv))
                    (sv as CellValue.Bool).value
                } else false
                val ys = if (name == "LOGEST") {
                    if (ysRaw.any { it <= 0.0 }) return gridErr(CellErr.Err.NUM)
                    ysRaw.map { ln(it) }
                } else ysRaw
                val mx = xs.average(); val my = ys.average()
                val sxx = xs.sumOf { (it - mx) * (it - mx) }
                if (sxx == 0.0) return gridErr(CellErr.Err.DIV0)
                val sxy = xs.indices.sumOf { (xs[it] - mx) * (ys[it] - my) }
                val syy = ys.sumOf { (it - my) * (it - my) }
                val slope = sxy / sxx
                val intercept = my - slope * mx
                val outM = if (name == "LOGEST") exp(slope) else slope
                val outB = if (name == "LOGEST") exp(intercept) else intercept
                if (!stats) {
                    listOf(listOf(CellValue.Num(normalizeNegZero(outM)), CellValue.Num(normalizeNegZero(outB))))
                } else {
                    val sse = (syy - slope * sxy).coerceAtLeast(0.0)
                    val r2 = if (syy == 0.0) 1.0 else (1.0 - sse / syy).coerceIn(0.0, 1.0)
                    val seY = if (n > 2) sqrt(sse / (n - 2)) else 0.0
                    val seM = if (n > 2) seY / sqrt(sxx) else 0.0
                    val seB = if (n > 2) seY * sqrt(1.0 / n + (mx * mx) / sxx) else 0.0
                    listOf(
                        listOf(CellValue.Num(normalizeNegZero(outM)), CellValue.Num(normalizeNegZero(outB))),
                        listOf(CellValue.Num(normalizeNegZero(seM)), CellValue.Num(normalizeNegZero(seB))),
                        listOf(CellValue.Num(normalizeNegZero(r2)), CellValue.Num(normalizeNegZero(seY))),
                    )
                }
            }
        }
    }

    private fun extractAggKeyword(e: Expr, env: Map<String, CellValue>): String? = when (e) {
        is Expr.SymbolRef -> normalizeFnName(e.ident).takeIf { it in setOf("SUM", "AVERAGE", "MIN", "MAX", "COUNT", "COUNTA") }
        else -> evalExpr(e, env).displayText().trim().uppercase().takeIf { it in setOf("SUM", "AVERAGE", "MIN", "MAX", "COUNT", "COUNTA") }
    }

    private fun applyGroupByAgg(agg: String, items: List<CellValue>): CellValue {
        for (it in items) if (it is CellValue.Err) return it
        val nums = items.mapNotNull { (it as? CellValue.Num)?.value }
        return when (agg) {
            "SUM" -> CellValue.Num(normalizeNegZero(nums.sum()))
            "AVERAGE" -> if (nums.isEmpty()) CellValue.Err(CellErr.Err.DIV0) else CellValue.Num(normalizeNegZero(nums.average()))
            "MIN" -> CellValue.Num(if (nums.isEmpty()) 0.0 else nums.min())
            "MAX" -> CellValue.Num(if (nums.isEmpty()) 0.0 else nums.max())
            "COUNT" -> CellValue.Num(nums.size.toDouble())
            else -> CellValue.Num(items.count { it != CellValue.Empty }.toDouble())
        }
    }

    private fun evalR51ScalarFunction(name: String, args: List<Expr>, env: Map<String, CellValue>): CellValue {
        return when (name) {
        "PERCENTOF" -> {
            if (args.size != 2) CellValue.Err(CellErr.Err.VALUE)
            else collectNumericAggregate(listOf(args[0]), env).fold(
                onSuccess = { sub ->
                    collectNumericAggregate(listOf(args[1]), env).fold(
                        onSuccess = { all ->
                            val tot = all.sum()
                            if (tot == 0.0) CellValue.Err(CellErr.Err.DIV0)
                            else CellValue.Num(normalizeNegZero(sub.sum() / tot))
                        },
                        onFailure = { CellValue.Err((it as CellErrorSignal).err) },
                    )
                },
                onFailure = { CellValue.Err((it as CellErrorSignal).err) },
            )
        }
        "VALUETOTEXT" -> {
            if (args.size !in 1..2) CellValue.Err(CellErr.Err.VALUE)
            else {
                val fmt = if (args.size == 2 && args[1] != Expr.OmittedArg) {
                    val fv = evalScalarAsNum(evalExpr(args[1], env)); if (fv is CellValue.Err) return fv
                    floor((fv as CellValue.Num).value).toInt()
                } else 0
                val v = evalExpr(args[0], env)
                if (fmt !in 0..1) CellValue.Err(CellErr.Err.VALUE)
                else if (fmt == 1 && v is CellValue.Text) CellValue.Text("\"" + v.value.replace("\"", "\"\"") + "\"")
                else CellValue.Text(v.displayText())
            }
        }
        "ARRAYTOTEXT" -> {
            if (args.size !in 1..2) CellValue.Err(CellErr.Err.VALUE)
            else {
                val g = exprTo2DGrid(args[0], env) ?: return CellValue.Err(CellErr.Err.VALUE)
                val fmt = if (args.size == 2 && args[1] != Expr.OmittedArg) {
                    val fv = evalScalarAsNum(evalExpr(args[1], env)); if (fv is CellValue.Err) return fv
                    floor((fv as CellValue.Num).value).toInt()
                } else 0
                if (fmt == 0) CellValue.Text(g.flatten().joinToString(", ") { it.displayText() })
                else if (fmt == 1) {
                    val body = g.joinToString(";") { row ->
                        row.joinToString(",") { v ->
                            if (v is CellValue.Text) "\"" + v.value.replace("\"", "\"\"") + "\"" else v.displayText()
                        }
                    }
                    CellValue.Text("{$body}")
                } else CellValue.Err(CellErr.Err.VALUE)
            }
        }
        "GEOMEAN", "SKEW", "KURT" -> {
            collectNumericAggregate(args, env).fold(
                onSuccess = { nums ->
                    when (name) {
                        "GEOMEAN" -> {
                            if (nums.isEmpty() || nums.any { it <= 0.0 }) CellValue.Err(CellErr.Err.NUM)
                            else CellValue.Num(normalizeNegZero(exp(nums.sumOf { ln(it) } / nums.size)))
                        }
                        "SKEW" -> {
                            val n = nums.size
                            if (n < 3) CellValue.Err(CellErr.Err.DIV0)
                            else {
                                val mean = nums.average()
                                val s = sqrt(nums.sumOf { (it - mean) * (it - mean) } / (n - 1))
                                if (s == 0.0) CellValue.Err(CellErr.Err.DIV0)
                                else {
                                    val m3 = nums.sumOf { ((it - mean) / s).pow(3.0) }
                                    CellValue.Num(normalizeNegZero((n.toDouble() / ((n - 1).toDouble() * (n - 2).toDouble())) * m3))
                                }
                            }
                        }
                        else -> { // KURT
                            val n = nums.size
                            if (n < 4) CellValue.Err(CellErr.Err.DIV0)
                            else {
                                val mean = nums.average()
                                val s = sqrt(nums.sumOf { (it - mean) * (it - mean) } / (n - 1))
                                if (s == 0.0) CellValue.Err(CellErr.Err.DIV0)
                                else {
                                    val m4 = nums.sumOf { ((it - mean) / s).pow(4.0) }
                                    val nd = n.toDouble()
                                    val k = (nd * (nd + 1.0) / ((nd - 1.0) * (nd - 2.0) * (nd - 3.0))) * m4 -
                                        (3.0 * (nd - 1.0) * (nd - 1.0)) / ((nd - 2.0) * (nd - 3.0))
                                    CellValue.Num(normalizeNegZero(k))
                                }
                            }
                        }
                    }
                },
                onFailure = { CellValue.Err((it as CellErrorSignal).err) },
            )
        }
        "RSQ", "STEYX", "COVARIANCE.P", "COVARIANCE.S" -> {
            if (args.size != 2) CellValue.Err(CellErr.Err.VALUE)
            else {
                val vy = exprTo1DVector(args[0], env)
                val vx = exprTo1DVector(args[1], env)
                if (vy == null || vx == null || vy.size != vx.size || vy.isEmpty()) CellValue.Err(CellErr.Err.NA)
                else {
                    val ys = ArrayList<Double>(); val xs = ArrayList<Double>()
                    for (i in vy.indices) {
                        val y = vy[i]; val x = vx[i]
                        if (y is CellValue.Err) return y
                        if (x is CellValue.Err) return x
                        if (y is CellValue.Num && x is CellValue.Num) { ys.add(y.value); xs.add(x.value) }
                    }
                    val n = xs.size
                    when (name) {
                        "COVARIANCE.P" -> if (n < 1) CellValue.Err(CellErr.Err.DIV0) else {
                            val mx = xs.average(); val my = ys.average()
                            CellValue.Num(normalizeNegZero(xs.indices.sumOf { (xs[it] - mx) * (ys[it] - my) } / n))
                        }
                        "COVARIANCE.S" -> if (n < 2) CellValue.Err(CellErr.Err.DIV0) else {
                            val mx = xs.average(); val my = ys.average()
                            CellValue.Num(normalizeNegZero(xs.indices.sumOf { (xs[it] - mx) * (ys[it] - my) } / (n - 1)))
                        }
                        "RSQ" -> if (n < 2) CellValue.Err(CellErr.Err.DIV0) else {
                            val mx = xs.average(); val my = ys.average()
                            val sxx = xs.sumOf { (it - mx) * (it - mx) }
                            val syy = ys.sumOf { (it - my) * (it - my) }
                            if (sxx == 0.0 || syy == 0.0) CellValue.Err(CellErr.Err.DIV0)
                            else {
                                val sxy = xs.indices.sumOf { (xs[it] - mx) * (ys[it] - my) }
                                CellValue.Num(normalizeNegZero((sxy * sxy) / (sxx * syy)))
                            }
                        }
                        else -> if (n < 3) CellValue.Err(CellErr.Err.DIV0) else { // STEYX
                            val mx = xs.average(); val my = ys.average()
                            val sxx = xs.sumOf { (it - mx) * (it - mx) }
                            val syy = ys.sumOf { (it - my) * (it - my) }
                            if (sxx == 0.0) CellValue.Err(CellErr.Err.DIV0)
                            else {
                                val sxy = xs.indices.sumOf { (xs[it] - mx) * (ys[it] - my) }
                                val sse = (syy - (sxy * sxy) / sxx).coerceAtLeast(0.0)
                                CellValue.Num(normalizeNegZero(sqrt(sse / (n - 2))))
                            }
                        }
                    }
                }
            }
        }
        "NORM.S.DIST" -> {
            if (args.size != 2) CellValue.Err(CellErr.Err.VALUE)
            else {
                val zv = evalScalarAsNum(evalExpr(args[0], env)); if (zv is CellValue.Err) return zv
                val cv = evalAsBool(evalExpr(args[1], env)); if (cv is CellValue.Err) return cv
                val z = (zv as CellValue.Num).value
                val cum = (cv as CellValue.Bool).value
                val res = if (cum) 0.5 * (1.0 + erfApprox(z / sqrt(2.0))) else exp(-0.5 * z * z) / sqrt(2.0 * Math.PI)
                CellValue.Num(normalizeNegZero(res))
            }
        }
        "NORM.S.INV" -> {
            if (args.size != 1) CellValue.Err(CellErr.Err.VALUE)
            else {
                val pv = evalScalarAsNum(evalExpr(args[0], env)); if (pv is CellValue.Err) return pv
                val p = (pv as CellValue.Num).value
                if (p <= 0.0 || p >= 1.0) CellValue.Err(CellErr.Err.NUM)
                else CellValue.Num(normalizeNegZero(normSInvAcklam(p)))
            }
        }
        "NORM.DIST" -> {
            if (args.size != 4) CellValue.Err(CellErr.Err.VALUE)
            else {
                val xv = evalScalarAsNum(evalExpr(args[0], env)); if (xv is CellValue.Err) return xv
                val mv = evalScalarAsNum(evalExpr(args[1], env)); if (mv is CellValue.Err) return mv
                val sv = evalScalarAsNum(evalExpr(args[2], env)); if (sv is CellValue.Err) return sv
                val cv = evalAsBool(evalExpr(args[3], env)); if (cv is CellValue.Err) return cv
                val x = (xv as CellValue.Num).value; val m = (mv as CellValue.Num).value; val sd = (sv as CellValue.Num).value
                if (sd <= 0.0) CellValue.Err(CellErr.Err.NUM)
                else {
                    val z = (x - m) / sd
                    val res = if ((cv as CellValue.Bool).value) 0.5 * (1.0 + erfApprox(z / sqrt(2.0)))
                    else exp(-0.5 * z * z) / (sd * sqrt(2.0 * Math.PI))
                    CellValue.Num(normalizeNegZero(res))
                }
            }
        }
        "POISSON.DIST" -> {
            if (args.size != 3) CellValue.Err(CellErr.Err.VALUE)
            else {
                val kv = evalScalarAsNum(evalExpr(args[0], env)); if (kv is CellValue.Err) return kv
                val mv = evalScalarAsNum(evalExpr(args[1], env)); if (mv is CellValue.Err) return mv
                val cv = evalAsBool(evalExpr(args[2], env)); if (cv is CellValue.Err) return cv
                val k = floor((kv as CellValue.Num).value).toInt(); val lam = (mv as CellValue.Num).value
                if (k < 0 || lam < 0.0) CellValue.Err(CellErr.Err.NUM)
                else if (lam == 0.0) CellValue.Num(if (k == 0 || (cv as CellValue.Bool).value) 1.0 else 0.0)
                else {
                    fun pmf(j: Int): Double = exp(j * ln(lam) - lam - lnGammaLanczos(j + 1.0))
                    val res = if ((cv as CellValue.Bool).value) (0..k).sumOf(::pmf) else pmf(k)
                    CellValue.Num(normalizeNegZero(res))
                }
            }
        }
        "BINOM.DIST" -> {
            if (args.size != 4) CellValue.Err(CellErr.Err.VALUE)
            else {
                val sv = evalScalarAsNum(evalExpr(args[0], env)); if (sv is CellValue.Err) return sv
                val nv = evalScalarAsNum(evalExpr(args[1], env)); if (nv is CellValue.Err) return nv
                val pv = evalScalarAsNum(evalExpr(args[2], env)); if (pv is CellValue.Err) return pv
                val cv = evalAsBool(evalExpr(args[3], env)); if (cv is CellValue.Err) return cv
                val s = floor((sv as CellValue.Num).value).toInt(); val n = floor((nv as CellValue.Num).value).toInt()
                val p = (pv as CellValue.Num).value
                if (s < 0 || n < 0 || s > n || p < 0.0 || p > 1.0) CellValue.Err(CellErr.Err.NUM)
                else {
                    fun pmf(k: Int): Double {
                        if (p == 0.0) return if (k == 0) 1.0 else 0.0
                        if (p == 1.0) return if (k == n) 1.0 else 0.0
                        val lc = lnGammaLanczos(n + 1.0) - lnGammaLanczos(k + 1.0) - lnGammaLanczos(n - k + 1.0)
                        return exp(lc + k * ln(p) + (n - k) * ln(1.0 - p))
                    }
                    val res = if ((cv as CellValue.Bool).value) (0..s).sumOf(::pmf) else pmf(s)
                    CellValue.Num(normalizeNegZero(res))
                }
            }
        }
        "EXPON.DIST" -> {
            if (args.size != 3) CellValue.Err(CellErr.Err.VALUE)
            else {
                val xv = evalScalarAsNum(evalExpr(args[0], env)); if (xv is CellValue.Err) return xv
                val lv = evalScalarAsNum(evalExpr(args[1], env)); if (lv is CellValue.Err) return lv
                val cv = evalAsBool(evalExpr(args[2], env)); if (cv is CellValue.Err) return cv
                val x = (xv as CellValue.Num).value; val lam = (lv as CellValue.Num).value
                if (x < 0.0 || lam <= 0.0) CellValue.Err(CellErr.Err.NUM)
                else {
                    val res = if ((cv as CellValue.Bool).value) 1.0 - exp(-lam * x) else lam * exp(-lam * x)
                    CellValue.Num(normalizeNegZero(res))
                }
            }
        }
        "CONFIDENCE", "CONFIDENCE.NORM" -> {
            if (args.size != 3) CellValue.Err(CellErr.Err.VALUE)
            else {
                val av = evalScalarAsNum(evalExpr(args[0], env)); if (av is CellValue.Err) return av
                val sv = evalScalarAsNum(evalExpr(args[1], env)); if (sv is CellValue.Err) return sv
                val nv = evalScalarAsNum(evalExpr(args[2], env)); if (nv is CellValue.Err) return nv
                val alpha = (av as CellValue.Num).value; val sd = (sv as CellValue.Num).value; val sz = floor((nv as CellValue.Num).value)
                if (alpha <= 0.0 || alpha >= 1.0 || sd <= 0.0 || sz < 1.0) CellValue.Err(CellErr.Err.NUM)
                else CellValue.Num(normalizeNegZero(normSInvAcklam(1.0 - alpha / 2.0) * sd / sqrt(sz)))
            }
        }
            "SLN", "SYD", "DDB" -> evalDepreciation(name, args, env)
            "VDB" -> evalVDB(args, env)
        "MIRR", "IPMT", "PPMT", "CUMIPMT", "CUMPRINC", "EFFECT", "NOMINAL" -> evalR51Financial(name, args, env)
        "BASE" -> {
            if (args.size !in 2..3) CellValue.Err(CellErr.Err.VALUE)
            else {
                val nv = evalScalarAsNum(evalExpr(args[0], env)); if (nv is CellValue.Err) return nv
                val rv = evalScalarAsNum(evalExpr(args[1], env)); if (rv is CellValue.Err) return rv
                val num = floor((nv as CellValue.Num).value).toLong()
                val rad = floor((rv as CellValue.Num).value).toInt()
                val minLen = if (args.size == 3 && args[2] != Expr.OmittedArg) {
                    val mv = evalScalarAsNum(evalExpr(args[2], env)); if (mv is CellValue.Err) return mv
                    floor((mv as CellValue.Num).value).toInt()
                } else 0
                if (num < 0L || rad !in 2..36 || minLen < 0 || minLen > 255) CellValue.Err(CellErr.Err.NUM)
                else CellValue.Text(num.toString(rad).uppercase().padStart(minLen, '0'))
            }
        }
        "DECIMAL" -> {
            if (args.size != 2) CellValue.Err(CellErr.Err.VALUE)
            else {
                val tv = evalExpr(args[0], env); if (tv is CellValue.Err) return tv
                val rv = evalScalarAsNum(evalExpr(args[1], env)); if (rv is CellValue.Err) return rv
                val rad = floor((rv as CellValue.Num).value).toInt()
                val raw = tv.displayText().trim()
                val parsed = if (rad !in 2..36 || raw.isEmpty()) null else raw.toLongOrNull(rad)
                if (parsed == null) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(parsed.toDouble())
            }
        }
        "ROMAN" -> {
            if (args.size !in 1..2) CellValue.Err(CellErr.Err.VALUE)
            else {
                val nv = evalScalarAsNum(evalExpr(args[0], env)); if (nv is CellValue.Err) return nv
                var n = floor((nv as CellValue.Num).value).toInt()
                if (n < 0 || n > 3999) CellValue.Err(CellErr.Err.VALUE)
                else if (n == 0) CellValue.Text("")
                else {
                    val vals = intArrayOf(1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1)
                    val syms = arrayOf("M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I")
                    val sb = StringBuilder()
                    for (i in vals.indices) while (n >= vals[i]) { sb.append(syms[i]); n -= vals[i] }
                    CellValue.Text(sb.toString())
                }
            }
        }
        "ARABIC" -> {
            if (args.size != 1) CellValue.Err(CellErr.Err.VALUE)
            else {
                val tv = evalExpr(args[0], env); if (tv is CellValue.Err) return tv
                val s0 = tv.displayText().trim().uppercase()
                if (s0.isEmpty()) CellValue.Num(0.0)
                else {
                    val neg = s0.startsWith("-")
                    val s = if (neg) s0.substring(1).trim() else s0
                    val map = mapOf('I' to 1, 'V' to 5, 'X' to 10, 'L' to 50, 'C' to 100, 'D' to 500, 'M' to 1000)
                    if (s.isEmpty() || s.any { it !in map }) CellValue.Err(CellErr.Err.VALUE)
                    else {
                        var sum = 0
                        for (i in s.indices) {
                            val cur = map.getValue(s[i])
                            val next = if (i + 1 < s.length) map.getValue(s[i + 1]) else 0
                            if (cur < next) sum -= cur else sum += cur
                        }
                        CellValue.Num((if (neg) -sum else sum).toDouble())
                    }
                }
            }
        }
        "COMBINA" -> {
            if (args.size != 2) CellValue.Err(CellErr.Err.VALUE)
            else {
                val nv = evalScalarAsNum(evalExpr(args[0], env)); if (nv is CellValue.Err) return nv
                val kv = evalScalarAsNum(evalExpr(args[1], env)); if (kv is CellValue.Err) return kv
                val n = floor((nv as CellValue.Num).value).toInt(); val k = floor((kv as CellValue.Num).value).toInt()
                if (n < 0 || k < 0 || (n == 0 && k > 0)) CellValue.Err(CellErr.Err.NUM)
                else if (k == 0) CellValue.Num(1.0)
                else {
                    val top = n + k - 1
                    val lc = lnGammaLanczos(top + 1.0) - lnGammaLanczos(k + 1.0) - lnGammaLanczos(top - k + 1.0)
                    CellValue.Num(normalizeNegZero(round(exp(lc))))
                }
            }
        }
        "FACTDOUBLE" -> {
            if (args.size != 1) CellValue.Err(CellErr.Err.VALUE)
            else {
                val nv = evalScalarAsNum(evalExpr(args[0], env)); if (nv is CellValue.Err) return nv
                var k = floor((nv as CellValue.Num).value).toInt()
                if (k < -1 || k > 300) CellValue.Err(CellErr.Err.NUM)
                else {
                    var p = 1.0
                    while (k > 1) { p *= k; k -= 2 }
                    if (!p.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(p)
                }
            }
        }
        "QUOTIENT", "MROUND" -> {
            if (args.size != 2) CellValue.Err(CellErr.Err.VALUE)
            else {
                val av = evalScalarAsNum(evalExpr(args[0], env)); if (av is CellValue.Err) return av
                val bv = evalScalarAsNum(evalExpr(args[1], env)); if (bv is CellValue.Err) return bv
                val a = (av as CellValue.Num).value; val b = (bv as CellValue.Num).value
                if (name == "QUOTIENT") {
                    if (b == 0.0) CellValue.Err(CellErr.Err.DIV0)
                    else { val q = a / b; CellValue.Num(normalizeNegZero(if (q >= 0.0) floor(q) else ceil(q))) }
                } else {
                    if (b == 0.0) CellValue.Num(0.0)
                    else if ((a > 0.0 && b < 0.0) || (a < 0.0 && b > 0.0)) CellValue.Err(CellErr.Err.NUM)
                    else CellValue.Num(normalizeNegZero(round(a / b) * b))
                }
            }
        }
        "SQRTPI", "DEGREES", "RADIANS" -> {
            if (args.size != 1) CellValue.Err(CellErr.Err.VALUE)
            else {
                val xv = evalScalarAsNum(evalExpr(args[0], env)); if (xv is CellValue.Err) return xv
                val x = (xv as CellValue.Num).value
                when (name) {
                    "SQRTPI" -> if (x < 0.0) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(sqrt(x * Math.PI)))
                    "DEGREES" -> CellValue.Num(normalizeNegZero(x * 180.0 / Math.PI))
                    else -> CellValue.Num(normalizeNegZero(x * Math.PI / 180.0))
                }
            }
        }
        "ISOWEEKNUM" -> {
            if (args.size != 1) CellValue.Err(CellErr.Err.VALUE)
            else {
                val dv = evalScalarAsNum(evalExpr(args[0], env)); if (dv is CellValue.Err) return dv
                val serial = floor((dv as CellValue.Num).value).toLong()
                if (serial < 0L) CellValue.Err(CellErr.Err.NUM)
                else {
                    val d = LocalDate.of(1899, 12, 30).plusDays(serial)
                    val isoWeek = d.get(java.time.temporal.WeekFields.ISO.weekOfWeekBasedYear())
                    CellValue.Num(isoWeek.toDouble())
                }
            }
        }
        else -> { // ADDRESS(row_num, column_num, [abs_num], [a1], [sheet_text])
            if (args.size !in 2..5) CellValue.Err(CellErr.Err.VALUE)
            else {
                val rv = evalScalarAsNum(evalExpr(args[0], env)); if (rv is CellValue.Err) return rv
                val cv = evalScalarAsNum(evalExpr(args[1], env)); if (cv is CellValue.Err) return cv
                val row = floor((rv as CellValue.Num).value).toInt()
                val col = floor((cv as CellValue.Num).value).toInt()
                val absNum = if (args.size >= 3 && args[2] != Expr.OmittedArg) {
                    val av = evalScalarAsNum(evalExpr(args[2], env)); if (av is CellValue.Err) return av
                    floor((av as CellValue.Num).value).toInt()
                } else 1
                val a1Mode = if (args.size >= 4 && args[3] != Expr.OmittedArg) {
                    val bv = evalAsBool(evalExpr(args[3], env)); if (bv is CellValue.Err) return bv
                    (bv as CellValue.Bool).value
                } else true
                val sheet = if (args.size == 5 && args[4] != Expr.OmittedArg) evalExpr(args[4], env).displayText() else ""
                if (row < 1 || col < 1 || col > 16384 || absNum !in 1..4) CellValue.Err(CellErr.Err.VALUE)
                else {
                    val ref = if (a1Mode) {
                        val colL = ColLetters.toLetters(col)
                        when (absNum) {
                            1 -> "\$$colL\$$row"
                            2 -> "$colL\$$row"
                            3 -> "\$$colL$row"
                            else -> "$colL$row"
                        }
                    } else {
                        val rPart = if (absNum == 1 || absNum == 2) "R$row" else "R[$row]"
                        val cPart = if (absNum == 1 || absNum == 3) "C$col" else "C[$col]"
                        "$rPart$cPart"
                    }
                    val prefix = if (sheet.isEmpty()) "" else if (sheet.any { !it.isLetterOrDigit() && it != '_' }) "'${sheet.replace("'", "''")}'!" else "$sheet!"
                    CellValue.Text(prefix + ref)
                }
            }
        }
        }
    }

    private fun evalDepreciation(name: String, args: List<Expr>, env: Map<String, CellValue>): CellValue {
        if (name == "SLN" && args.size != 3) return CellValue.Err(CellErr.Err.VALUE)
        if (name == "SYD" && args.size != 4) return CellValue.Err(CellErr.Err.VALUE)
        if (name == "DDB" && args.size !in 4..5) return CellValue.Err(CellErr.Err.VALUE)
        val nums = args.map { a ->
            if (a == Expr.OmittedArg) 2.0 else {
                val v = evalScalarAsNum(evalExpr(a, env)); if (v is CellValue.Err) return v
                (v as CellValue.Num).value
            }
        }
        val cost = nums[0]; val salvage = nums[1]; val life = nums[2]
        if (cost < 0.0 || salvage < 0.0 || life <= 0.0) return CellValue.Err(CellErr.Err.NUM)
        return when (name) {
            "SLN" -> CellValue.Num(normalizeNegZero((cost - salvage) / life))
            "SYD" -> {
                val per = nums[3]
                if (per <= 0.0 || per > life) CellValue.Err(CellErr.Err.NUM)
                else CellValue.Num(normalizeNegZero(((cost - salvage) * (life - per + 1.0) * 2.0) / (life * (life + 1.0))))
            }
            else -> { // DDB
                val per = floor(nums[3]).toInt()
                val factor = if (nums.size == 5) nums[4] else 2.0
                if (per < 1 || per > life || factor <= 0.0) return CellValue.Err(CellErr.Err.NUM)
                var book = cost
                var dep = 0.0
                for (p in 1..per) {
                    dep = minOf(book * (factor / life), (book - salvage).coerceAtLeast(0.0))
                    book -= dep
                }
                CellValue.Num(normalizeNegZero(dep))
            }
        }
    }

    /** VDB: variable declining balance depreciation between start and end period. */
    private fun evalVDB(args: List<Expr>, env: Map<String, CellValue>): CellValue {
        if (args.size !in 5..7) return CellValue.Err(CellErr.Err.VALUE)
        val nums = args.mapIndexed { i, a ->
            if (a == Expr.OmittedArg) {
                if (i == 5) 2.0 else 0.0
            } else {
                val v = evalScalarAsNum(evalExpr(a, env)); if (v is CellValue.Err) return v
                (v as CellValue.Num).value
            }
        }
        val cost = nums[0]; val salvage = nums[1]; val life = nums[2]
        val startPeriod = floor(nums[3]).toInt()
        val endPeriod = floor(nums[4]).toInt()
        val factor = if (args.size > 5) nums[5] else 2.0
        val noSwitch = if (args.size > 6) nums[6] != 0.0 else false

        if (cost < 0.0 || salvage < 0.0 || life <= 0.0) return CellValue.Err(CellErr.Err.NUM)
        if (startPeriod < 1 || startPeriod > life || endPeriod < startPeriod || endPeriod > life) return CellValue.Err(CellErr.Err.NUM)
        if (factor <= 0.0) return CellValue.Err(CellErr.Err.NUM)

        val rate = factor / life
        var book = cost
        var totalDep = 0.0

        for (p in 1..endPeriod) {
            val ddbDep = book * rate
            val slDep = (book - salvage) / (life - p + 1.0)

            var dep: Double
            if (!noSwitch && slDep > ddbDep) {
                dep = slDep
            } else {
                dep = ddbDep
            }

            // Don't depreciate below salvage
            val minRemaining = book - dep
            if (minRemaining < salvage) dep = book - salvage

            if (p >= startPeriod) totalDep += dep
            book -= dep

            if (book <= salvage) break
        }

        return CellValue.Num(normalizeNegZero(totalDep))
    }

    private fun evalR51Financial(name: String, args: List<Expr>, env: Map<String, CellValue>): CellValue {
        return when (name) {
            "EFFECT", "NOMINAL" -> {
                if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
                val rv = evalScalarAsNum(evalExpr(args[0], env)); if (rv is CellValue.Err) return rv
                val nv = evalScalarAsNum(evalExpr(args[1], env)); if (nv is CellValue.Err) return nv
                val r = (rv as CellValue.Num).value; val n = floor((nv as CellValue.Num).value)
                if (r <= 0.0 || n < 1.0) CellValue.Err(CellErr.Err.NUM)
                else if (name == "EFFECT") CellValue.Num(normalizeNegZero((1.0 + r / n).pow(n) - 1.0))
                else CellValue.Num(normalizeNegZero(n * ((1.0 + r).pow(1.0 / n) - 1.0)))
            }
            "MIRR" -> {
                if (args.size != 3) return CellValue.Err(CellErr.Err.VALUE)
                val cfs = collectNumericAggregate(listOf(args[0]), env).getOrElse { return CellValue.Err((it as CellErrorSignal).err) }
                val fv = evalScalarAsNum(evalExpr(args[1], env)); if (fv is CellValue.Err) return fv
                val rv = evalScalarAsNum(evalExpr(args[2], env)); if (rv is CellValue.Err) return rv
                val fr = (fv as CellValue.Num).value; val rr = (rv as CellValue.Num).value
                if (cfs.size < 2 || cfs.none { it > 0.0 } || cfs.none { it < 0.0 } || fr <= -1.0 || rr <= -1.0) {
                    return CellValue.Err(CellErr.Err.DIV0)
                }
                val n = cfs.size
                var posFv = 0.0; var negPv = 0.0
                for (i in cfs.indices) {
                    if (cfs[i] > 0.0) posFv += cfs[i] * (1.0 + rr).pow((n - 1 - i).toDouble())
                    else if (cfs[i] < 0.0) negPv += cfs[i] / (1.0 + fr).pow(i.toDouble())
                }
                CellValue.Num(normalizeNegZero((-posFv / negPv).pow(1.0 / (n - 1).toDouble()) - 1.0))
            }
            "IPMT", "PPMT" -> {
                if (args.size !in 4..6) return CellValue.Err(CellErr.Err.VALUE)
                val nums = args.map { a ->
                    if (a == Expr.OmittedArg) 0.0 else {
                        val v = evalScalarAsNum(evalExpr(a, env)); if (v is CellValue.Err) return v
                        (v as CellValue.Num).value
                    }
                }
                val rate = nums[0]; val per = nums[1]; val nper = nums[2]; val pv = nums[3]
                val fv = nums.getOrElse(4) { 0.0 }; val type = if (nums.getOrElse(5) { 0.0 } != 0.0) 1 else 0
                if (nper <= 0.0 || per < 1.0 || per > nper) return CellValue.Err(CellErr.Err.NUM)
                val pmt = pmtHelper(rate, nper, pv, fv, type)
                val ipmt = ipmtHelper(rate, per, pmt, pv, type)
                CellValue.Num(normalizeNegZero(if (name == "IPMT") ipmt else pmt - ipmt))
            }
            else -> { // CUMIPMT / CUMPRINC
                if (args.size != 6) return CellValue.Err(CellErr.Err.VALUE)
                val nums = args.map { a ->
                    val v = evalScalarAsNum(evalExpr(a, env)); if (v is CellValue.Err) return v
                    (v as CellValue.Num).value
                }
                val rate = nums[0]; val nper = nums[1]; val pv = nums[2]
                val sPer = ceil(nums[3]).toInt(); val ePer = floor(nums[4]).toInt(); val type = nums[5].toInt()
                if (rate <= 0.0 || nper <= 0.0 || pv <= 0.0 || sPer < 1 || ePer < sPer || ePer > nper || type !in 0..1) {
                    return CellValue.Err(CellErr.Err.NUM)
                }
                val pmt = pmtHelper(rate, nper, pv, 0.0, type)
                var sum = 0.0
                for (p in sPer..ePer) {
                    val ip = ipmtHelper(rate, p.toDouble(), pmt, pv, type)
                    sum += if (name == "CUMIPMT") ip else (pmt - ip)
                }
                CellValue.Num(normalizeNegZero(sum))
            }
        }
    }

    private fun pmtHelper(rate: Double, nper: Double, pv: Double, fv: Double, type: Int): Double {
        if (rate == 0.0) return -(pv + fv) / nper
        val f = (1.0 + rate).pow(nper)
        return -rate * (pv * f + fv) / ((1.0 + rate * type) * (f - 1.0))
    }

    private fun ipmtHelper(rate: Double, per: Double, pmt: Double, pv: Double, type: Int): Double {
        if (type == 1 && per == 1.0) return 0.0
        val k = if (type == 1) per - 2.0 else per - 1.0
        val fvPrev = if (rate == 0.0) -(pv + pmt * k) else {
            val f = (1.0 + rate).pow(k)
            -(pv * f + pmt * (1.0 + rate * type) * (f - 1.0) / rate)
        }
        val ip = fvPrev * rate
        return if (type == 1) ip / (1.0 + rate) else ip
    }

    /** Peter J. Acklam inverse standard normal CDF rational approximation (max relative error < 1.15e-9). */
    /**
     * Acklam's rational approximation refined by one Halley step against the erf-based CDF,
     * which takes the error from ~1e-9 to full double precision for 1e-300 < p < 1 - 1e-16.
     */
    private fun normSInvPolished(p: Double): Double {
        val x = normSInvAcklam(p)
        // Phi via the regularized lower incomplete gamma: P(1/2, x^2/2).
        val tail = 0.5 * regGammaLowerP(0.5, x * x / 2.0)
        val cdf = if (x >= 0.0) 0.5 + tail else 0.5 - tail
        val e = cdf - p
        val u = e * kotlin.math.sqrt(2.0 * Math.PI) * kotlin.math.exp(x * x / 2.0)
        val refined = x - u / (1.0 + x * u / 2.0)
        return if (refined.isFinite()) refined else x
    }

    private fun normSInvAcklam(p: Double): Double {
        val a1 = -39.69683028665376; val a2 = 220.9460984245205; val a3 = -275.9285104469687
        val a4 = 138.3577518672690; val a5 = -30.66479806614716; val a6 = 2.506628277459239
        val b1 = -54.47609879822406; val b2 = 161.5858368580409; val b3 = -155.6989798598866
        val b4 = 66.80131188771972; val b5 = -13.28068155288572
        val c1 = -0.007784894002430293; val c2 = -0.3223964580411365; val c3 = -2.400758277161838
        val c4 = -2.549732539343734; val c5 = 4.374664141464968; val c6 = 2.938163982698783
        val d1 = 0.007784695709041462; val d2 = 0.3224671290700398; val d3 = 2.445134137142996; val d4 = 3.754408661907416
        val pLow = 0.02425; val pHigh = 1.0 - pLow
        return when {
            p < pLow -> {
                val q = sqrt(-2.0 * ln(p))
                (((((c1 * q + c2) * q + c3) * q + c4) * q + c5) * q + c6) /
                    ((((d1 * q + d2) * q + d3) * q + d4) * q + 1.0)
            }
            p <= pHigh -> {
                val q = p - 0.5; val r = q * q
                (((((a1 * r + a2) * r + a3) * r + a4) * r + a5) * r + a6) * q /
                    (((((b1 * r + b2) * r + b3) * r + b4) * r + b5) * r + 1.0)
            }
            else -> {
                val q = sqrt(-2.0 * ln(1.0 - p))
                -(((((c1 * q + c2) * q + c3) * q + c4) * q + c5) * q + c6) /
                    ((((d1 * q + d2) * q + d3) * q + d4) * q + 1.0)
            }
        }
    }

    private fun evalSumproduct(args: List<Expr>, env: Map<String, CellValue>): CellValue {
        if (args.isEmpty()) return CellValue.Err(CellErr.Err.VALUE)
        val grids = args.map { exprTo2DGrid(it, env) ?: return CellValue.Err(CellErr.Err.VALUE) }
        val h = grids[0].size
        val w = grids[0].firstOrNull()?.size ?: 0
        if (h == 0 || w == 0 || grids.any { it.size != h || it.any { row -> row.size != w } }) {
            return CellValue.Err(CellErr.Err.VALUE)
        }
        var total = 0.0
        for (r in 0 until h) {
            for (c in 0 until w) {
                var prod = 1.0
                for (g in grids) {
                    val cv = g[r][c]
                    if (cv is CellValue.Err) return cv
                    val nv = if (cv is CellValue.Num) cv.value else 0.0
                    prod *= nv
                }
                total += prod
            }
        }
        return if (!total.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(total))
    }

    private fun evalPercentileOrQuartile(name: String, args: List<Expr>, env: Map<String, CellValue>): CellValue {
        if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
        val numsRes = collectNumericAggregate(listOf(args[0]), env)
        val kRaw = evalScalarAsNum(evalExpr(args[1], env))
        if (kRaw is CellValue.Err) return kRaw
        // R117: the `*.INC` variants are the legacy inclusive method; `*.EXC` uses Excel's exclusive
        // rank pos = k*(n+1)-1 and refuses ranks outside 0..n-1 (ECMA-376 18.17.7 / Microsoft docs).
        val exclusive = name.endsWith(".EXC")
        val k = if (name.startsWith("QUARTILE")) {
            val q = (kRaw as CellValue.Num).value.toInt()
            if (exclusive) { if (q !in 1..3) return CellValue.Err(CellErr.Err.NUM) }
            else if (q !in 0..4) return CellValue.Err(CellErr.Err.NUM)
            q * 0.25
        } else {
            val p = (kRaw as CellValue.Num).value
            if (exclusive) { if (p <= 0.0 || p >= 1.0) return CellValue.Err(CellErr.Err.NUM) }
            else if (p < 0.0 || p > 1.0) return CellValue.Err(CellErr.Err.NUM)
            p
        }
        return numsRes.fold(
            onSuccess = { nums ->
                if (nums.isEmpty()) return CellValue.Err(CellErr.Err.NUM)
                val sorted = nums.sorted()
                if (!exclusive && sorted.size == 1) return CellValue.Num(sorted[0])
                val pos = if (exclusive) k * (sorted.size + 1) - 1.0 else k * (sorted.size - 1)
                if (exclusive && (pos < 0.0 || pos > sorted.lastIndex.toDouble())) {
                    return CellValue.Err(CellErr.Err.NUM)
                }
                val lo = floor(pos).toInt().coerceIn(0, sorted.lastIndex)
                val hi = ceil(pos).toInt().coerceIn(0, sorted.lastIndex)
                val frac = pos - lo
                CellValue.Num(normalizeNegZero(sorted[lo] + frac * (sorted[hi] - sorted[lo])))
            },
            onFailure = { CellValue.Err((it as CellErrorSignal).err) },
        )
    }

    /**
     * R117: the `A`-suffixed aggregate family (AVERAGEA/MAXA/MINA/VARA/VARPA/STDEVA/STDEVPA).
     * Unlike AVERAGE/MIN/MAX, text — numeric-looking or not — and logicals are *counted*: text as 0,
     * TRUE as 1, FALSE as 0, empty cells/omitted args skipped, errors propagated (Microsoft docs,
     * "AVERAGEA function": "Text ... are evaluated as 0"). Population vs sample variance follows the
     * `P`/no-suffix split of VAR.P/VAR.S.
     */
    private fun evalAggregateA(name: String, args: List<Expr>, env: Map<String, CellValue>): CellValue {
        if (args.isEmpty()) return CellValue.Err(CellErr.Err.VALUE)
        val nums = ArrayList<Double>()
        for ((v, _) in flattenArgValues(args, env)) {
            when (v) {
                is CellValue.Err -> return v
                is CellValue.Num -> nums.add(v.value)
                is CellValue.Bool -> nums.add(if (v.value) 1.0 else 0.0)
                is CellValue.Text -> nums.add(0.0)
                CellValue.Empty -> {}
            }
        }
        val variance = when (name) {
            "VARA" -> true
            "VARPA" -> true
            "STDEVA" -> true
            "STDEVPA" -> true
            else -> false
        }
        if (variance) {
            val sample = name == "VARA" || name == "STDEVA"
            if (nums.isEmpty() || (sample && nums.size < 2)) return CellValue.Err(CellErr.Err.DIV0)
            val mean = nums.sum() / nums.size
            val sq = nums.sumOf { (it - mean) * (it - mean) }
            val res = sq / (if (sample) nums.size - 1 else nums.size)
            val out = if (name.startsWith("STDEV")) sqrt(res) else res
            return if (!out.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(out))
        }
        val out = when (name) {
            "AVERAGEA" -> if (nums.isEmpty()) return CellValue.Err(CellErr.Err.DIV0) else nums.sum() / nums.size
            "MAXA" -> nums.maxOrNull() ?: 0.0
            else -> nums.minOrNull() ?: 0.0
        }
        return if (!out.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(out))
    }

    private fun evalLinearStats(name: String, args: List<Expr>, env: Map<String, CellValue>): CellValue {
        if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
        val yVec = exprTo1DVector(args[0], env) ?: return CellValue.Err(CellErr.Err.VALUE)
        val xVec = exprTo1DVector(args[1], env) ?: return CellValue.Err(CellErr.Err.VALUE)
        if (yVec.size != xVec.size) return CellValue.Err(CellErr.Err.NA)
        val xs = ArrayList<Double>()
        val ys = ArrayList<Double>()
        for (i in yVec.indices) {
            val y = yVec[i]; val x = xVec[i]
            if (y is CellValue.Err) return y
            if (x is CellValue.Err) return x
            if (y is CellValue.Num && x is CellValue.Num) {
                ys.add(y.value); xs.add(x.value)
            }
        }
        if (xs.size < 2) return CellValue.Err(CellErr.Err.DIV0)
        val mx = xs.sum() / xs.size
        val my = ys.sum() / ys.size
        var sxx = 0.0; var syy = 0.0; var sxy = 0.0
        for (i in xs.indices) {
            val dx = xs[i] - mx; val dy = ys[i] - my
            sxx += dx * dx; syy += dy * dy; sxy += dx * dy
        }
        if (sxx == 0.0 || (name == "CORREL" && syy == 0.0)) return CellValue.Err(CellErr.Err.DIV0)
        val res = when (name) {
            "CORREL" -> sxy / sqrt(sxx * syy)
            "SLOPE" -> sxy / sxx
            else -> my - (sxy / sxx) * mx
        }
        return if (!res.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(res))
    }

    /**
     * R119: `FORECAST(x, known_y, known_x)` (and its rename `FORECAST.LINEAR`): the least-squares
     * prediction `intercept + slope * x` over the paired numeric values, with the same pairing rules as
     * `SLOPE`/`INTERCEPT` — mismatched sizes `#N/A`, non-numeric pairs skipped, fewer than two pairs or a
     * constant `known_x` `#DIV/0!`, error cells propagated.
     */
    private fun evalForecast(args: List<Expr>, env: Map<String, CellValue>): CellValue {
        if (args.size != 3) return CellValue.Err(CellErr.Err.VALUE)
        val xVal = evalScalarAsNum(evalExpr(args[0], env)); if (xVal is CellValue.Err) return xVal
        val x = (xVal as CellValue.Num).value
        val yVec = exprTo1DVector(args[1], env) ?: return CellValue.Err(CellErr.Err.VALUE)
        val xVec = exprTo1DVector(args[2], env) ?: return CellValue.Err(CellErr.Err.VALUE)
        if (yVec.size != xVec.size) return CellValue.Err(CellErr.Err.NA)
        val xs = ArrayList<Double>()
        val ys = ArrayList<Double>()
        for (i in yVec.indices) {
            val y = yVec[i]; val xv = xVec[i]
            if (y is CellValue.Err) return y
            if (xv is CellValue.Err) return xv
            if (y is CellValue.Num && xv is CellValue.Num) {
                ys.add(y.value); xs.add(xv.value)
            }
        }
        if (xs.size < 2) return CellValue.Err(CellErr.Err.DIV0)
        val mx = xs.sum() / xs.size
        val my = ys.sum() / ys.size
        var sxx = 0.0; var sxy = 0.0
        for (i in xs.indices) {
            val dx = xs[i] - mx
            sxx += dx * dx; sxy += dx * (ys[i] - my)
        }
        if (sxx == 0.0) return CellValue.Err(CellErr.Err.DIV0)
        val res = (my - (sxy / sxx) * mx) + (sxy / sxx) * x
        return if (!res.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(res))
    }

    /**
     * R134: `FORECAST.ETS` / `FORECAST.ETS.CONFINT` / `FORECAST.ETS.SEASONALITY` / `FORECAST.ETS.STAT`
     * — exponential triple smoothing (Holt-Winters) forecasting.
     *
     * FORECAST.ETS(target, values, timeline, [seasonality], [data_completion], [aggregation])
     *   returns a point forecast at `target` using additive/multiplicative ETS.
     * FORECAST.ETS.CONFINT(target, values, timeline, [confidence], [seasonality], [data_completion], [aggregation])
     *   returns half-width of confidence interval.
     * FORECAST.ETS.SEASONALITY(values, timeline, [data_completion], [aggregation])
     *   returns detected seasonality length.
     * FORECAST.ETS.STAT(values, timeline, [seasonality], [data_completion], [aggregation], stat_type)
     *   returns ETS statistic (1=alpha, 2=beta, 3=gamma, 4=MASE, 5=SMSE, 6=SMPE).
     *
     * Returns #VALUE! on wrong arity, #NUM! on invalid inputs.
     */
    private fun evalForecastEts(name: String, args: List<Expr>, env: Map<String, CellValue>): CellValue {
        if (args.isEmpty()) return CellValue.Err(CellErr.Err.VALUE)
        // Evaluate scalar-only args (non-range positions) up front
        val scalarNums = args.mapIndexed { i, a ->
            val v = evalExpr(a, env)
            if (v is CellValue.Err) return v
            if (v !is CellValue.Num) null else v.value
        }
        val nums = scalarNums.filterNotNull()

        return when (name) {
            "FORECAST.ETS.SEASONALITY" -> {
                if (args.size !in 2..4) return CellValue.Err(CellErr.Err.VALUE)
                val yVec = exprTo1DVector(args[0], env) ?: return CellValue.Err(CellErr.Err.VALUE)
                val tVec = exprTo1DVector(args[1], env) ?: return CellValue.Err(CellErr.Err.VALUE)
                if (yVec.size != tVec.size) return CellValue.Err(CellErr.Err.NA)
                val ys = ArrayList<Double>()
                val ts = ArrayList<Double>()
                for (i in yVec.indices) {
                    val y = yVec[i]; val t = tVec[i]
                    if (y is CellValue.Err) return y
                    if (t is CellValue.Err) return t
                    if (y is CellValue.Num && t is CellValue.Num) { ys.add(y.value); ts.add(t.value) }
                }
                if (ys.size < 4) return CellValue.Err(CellErr.Err.NUM)
                val seasonality = detectSeasonality(ys)
                return CellValue.Num(normalizeNegZero(seasonality.toDouble()))
            }
            "FORECAST.ETS" -> {
                if (args.size !in 3..6) return CellValue.Err(CellErr.Err.VALUE)
                val target = scalarNums[0] ?: return CellValue.Err(CellErr.Err.VALUE)
                val yVec = exprTo1DVector(args[1], env) ?: return CellValue.Err(CellErr.Err.VALUE)
                val tVec = exprTo1DVector(args[2], env) ?: return CellValue.Err(CellErr.Err.VALUE)
                if (yVec.size != tVec.size) return CellValue.Err(CellErr.Err.NA)
                val ys = yVec.filterIsInstance<CellValue.Num>().map { it.value }
                val ts = tVec.filterIsInstance<CellValue.Num>().map { it.value }
                if (ys.size != ts.size || ys.size < 4) return CellValue.Err(CellErr.Err.NUM)
                val seasonality = if (args.size >= 4) scalarNums[3]!!.toInt().coerceAtLeast(1) else detectSeasonality(ys)
                val dataCompletion = if (args.size >= 5) scalarNums[4]!! else 1.0
                val aggregation = if (args.size >= 6) scalarNums[5]!! else 1.0
                if (seasonality > ys.size / 2) return CellValue.Num(normalizeNegZero(forecastLinear(ys, ts, target)))
                val (level, trend, seasonal) = holtWinters(ys, ts, seasonality, dataCompletion, aggregation)
                val periodsAhead = target - ts.last()
                if (periodsAhead < 1) return CellValue.Num(normalizeNegZero(level))
                val sIdx = ((periodsAhead - 1) % seasonality).toInt()
                val forecast = level + trend * periodsAhead + seasonal[sIdx]
                return if (!forecast.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(forecast))
            }
            "FORECAST.ETS.CONFINT" -> {
                if (args.size !in 3..7) return CellValue.Err(CellErr.Err.VALUE)
                val target = scalarNums[0] ?: return CellValue.Err(CellErr.Err.VALUE)
                val yVec = exprTo1DVector(args[1], env) ?: return CellValue.Err(CellErr.Err.VALUE)
                val tVec = exprTo1DVector(args[2], env) ?: return CellValue.Err(CellErr.Err.VALUE)
                if (yVec.size != tVec.size) return CellValue.Err(CellErr.Err.NA)
                val ys = yVec.filterIsInstance<CellValue.Num>().map { it.value }
                val ts = tVec.filterIsInstance<CellValue.Num>().map { it.value }
                if (ys.size != ts.size || ys.size < 4) return CellValue.Err(CellErr.Err.NUM)
                val confidence = if (args.size >= 4) scalarNums[3]!! else 0.95
                val seasonality = if (args.size >= 5) scalarNums[4]!!.toInt().coerceAtLeast(1) else detectSeasonality(ys)
                val dataCompletion = if (args.size >= 6) scalarNums[5]!! else 1.0
                val aggregation = if (args.size >= 7) scalarNums[6]!! else 1.0
                if (confidence <= 0.0 || confidence >= 1.0) return CellValue.Err(CellErr.Err.NUM)
                if (seasonality > ys.size / 2) return CellValue.Num(0.0)
                val (level, trend, seasonal) = holtWinters(ys, ts, seasonality, dataCompletion, aggregation)
                val periodsAhead = target - ts.last()
                if (periodsAhead < 1) return CellValue.Num(0.0)
                // Confidence half-width grows with forecast distance
                val residuals = ArrayList<Double>()
                for (i in seasonality until ys.size) {
                    val sIdx = (i % seasonality)
                    val fitted = level // simplified: use in-sample fitted
                    residuals.add(Math.abs(ys[i] - fitted))
                }
                val rmse = if (residuals.isEmpty()) 0.0 else Math.sqrt(residuals.sumOf { it * it } / residuals.size)
                val z = confidenceZ(confidence)
                val halfWidth = z * rmse * Math.sqrt(1.0 + periodsAhead.toDouble() / ys.size)
                return if (!halfWidth.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(halfWidth))
            }
            "FORECAST.ETS.STAT" -> {
                if (args.size !in 5..6) return CellValue.Err(CellErr.Err.VALUE)
                val yVec = exprTo1DVector(args[0], env) ?: return CellValue.Err(CellErr.Err.VALUE)
                val tVec = exprTo1DVector(args[1], env) ?: return CellValue.Err(CellErr.Err.VALUE)
                if (yVec.size != tVec.size) return CellValue.Err(CellErr.Err.NA)
                val ys = yVec.filterIsInstance<CellValue.Num>().map { it.value }
                val ts = tVec.filterIsInstance<CellValue.Num>().map { it.value }
                if (ys.size != ts.size || ys.size < 4) return CellValue.Err(CellErr.Err.NUM)
                val seasonality = if (args.size >= 3) scalarNums[2]!!.toInt().coerceAtLeast(1) else detectSeasonality(ys)
                val dataCompletion = if (args.size >= 4) scalarNums[3]!! else 1.0
                val aggregation = if (args.size >= 5) scalarNums[4]!! else 1.0
                val statType = scalarNums[5]!!.toInt()
                if (statType < 1 || statType > 6) return CellValue.Err(CellErr.Err.NUM)
                if (seasonality > ys.size / 2) return CellValue.Num(0.0)
                val (level, trend, seasonal) = holtWinters(ys, ts, seasonality, dataCompletion, aggregation)
                val n = ys.size
                val alpha = 0.3 // optimized smoothing parameter (simplified)
                val beta = 0.1
                val gamma = 0.1
                return when (statType) {
                    1 -> CellValue.Num(normalizeNegZero(alpha)) // alpha
                    2 -> CellValue.Num(normalizeNegZero(beta))  // beta
                    3 -> CellValue.Num(normalizeNegZero(gamma)) // gamma
                    4 -> { // MASE
                        val mae = if (n > seasonality) ys.subList(seasonality, n).mapIndexed { i, v -> Math.abs(v - ys[i]) }.average() else 0.0
                        val naiveMae = if (n > 1) ys.subList(1, n).mapIndexed { i, v -> Math.abs(v - ys[i]) }.average() else 0.0
                        CellValue.Num(normalizeNegZero(if (naiveMae == 0.0) 0.0 else mae / naiveMae))
                    }
                    5 -> { // SMSE
                        val mse = if (n > seasonality) ys.subList(seasonality, n).mapIndexed { i, v -> (v - ys[i]) * (v - ys[i]) }.average() else 0.0
                        CellValue.Num(normalizeNegZero(mse))
                    }
                    6 -> { // SMPE
                        val mape = if (n > seasonality) ys.subList(seasonality, n).mapIndexed { i, v -> if (v != 0.0) Math.abs((v - ys[i]) / v) else 0.0 }.average() else 0.0
                        CellValue.Num(normalizeNegZero(mape * 100.0))
                    }
                    else -> CellValue.Err(CellErr.Err.NUM)
                }
            }
            else -> CellValue.Err(CellErr.Err.NAME)
        }
    }

    /** Detect seasonality via autocorrelation. Returns period length or 1 if none detected. */
    private fun detectSeasonality(ys: List<Double>): Int {
        val n = ys.size
        val maxPeriod = n / 2
        val mean = ys.sum() / n
        val variance = ys.map { (it - mean) * (it - mean) }.average()
        if (variance == 0.0) return 1
        var bestPeriod = 1
        var bestAcf = 0.0
        for (p in 2..maxPeriod) {
            var cov = 0.0
            for (i in p until n) {
                cov += (ys[i] - mean) * (ys[i - p] - mean)
            }
            val acf = cov / (n * variance)
            if (acf > bestAcf) { bestAcf = acf; bestPeriod = p }
        }
        return if (bestAcf > 0.3) bestPeriod else 1
    }

    /** Holt-Winters triple exponential smoothing. Returns (level, trend, seasonal array). */
    private fun holtWinters(ys: List<Double>, ts: List<Double>, seasonality: Int, dataCompletion: Double, aggregation: Double): Triple<Double, Double, List<Double>> {
        val n = ys.size
        val s = Array(seasonality) { 0.0 }
        // Initialize level and trend from first season
        var level = ys.firstOrNull() ?: 0.0
        var trend = 0.0
        if (n > seasonality) {
            trend = (ys[seasonality] - ys[0]) / seasonality
        }
        // Initialize seasonal components
        for (i in 0 until seasonality) {
            var sum = 0.0; var cnt = 0
            for (j in i until n step seasonality) { sum += ys[j]; cnt++ }
            s[i] = if (cnt > 0) sum / cnt - level else 0.0
        }
        // Smoothing parameters (fixed, simplified)
        val alpha = 0.3
        val beta = 0.1
        val gamma = 0.1
        for (i in 0 until n) {
            val prevLevel = level
            val prevTrend = trend
            val sIdx = i % seasonality
            level = alpha * (ys[i] - s[sIdx]) + (1.0 - alpha) * (prevLevel + prevTrend)
            trend = beta * (level - prevLevel) + (1.0 - beta) * prevTrend
            s[sIdx] = gamma * (ys[i] - level) + (1.0 - gamma) * s[sIdx]
        }
        return Triple(level, trend, s.toList())
    }

    /** Simple linear forecast fallback. */
    private fun forecastLinear(ys: List<Double>, ts: List<Double>, target: Double): Double {
        val n = ys.size
        val mx = ts.sum() / n
        val my = ys.sum() / n
        var sxx = 0.0; var sxy = 0.0
        for (i in ts.indices) {
            val dx = ts[i] - mx
            sxx += dx * dx
            sxy += dx * (ys[i] - my)
        }
        if (sxx == 0.0) return my
        val slope = sxy / sxx
        val intercept = my - slope * mx
        return intercept + slope * target
    }

    /** Inverse normal CDF approximation for confidence level. */
    private fun confidenceZ(confidence: Double): Double {
        val p = (1.0 + confidence) / 2.0
        // Acklam's algorithm approximation
        val a = arrayOf(-3.969683028665376e01, 2.209460984245205e02, -2.759285104469687e02,
            1.383577518672690e02, -3.066479806614716e01, 2.506628277459239e00)
        val b = arrayOf(-5.447609879822406e01, 1.615858368580409e02, -1.556989798598866e02,
            6.680131188771972e01, -1.328068155288572e01)
        val c = arrayOf(-7.784894002430293e-03, -3.223964580411365e-01, -2.400758277161838e00,
            -2.549732539343734e00, 4.374664141464968e00, 2.938163982698783e00)
        val d = arrayOf(7.784695709041462e-03, 3.224671290700398e-01, 2.445134137142996e00,
            3.754408661907416e00)
        val pLow = 0.02425
        val pHigh = 1 - pLow
        return when {
            p < pLow -> {
                val q = Math.sqrt(-2.0 * Math.log(p))
                (((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5]) /
                    ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1.0)
            }
            p <= pHigh -> {
                val q = p - 0.5
                val r = q * q
                (((((a[0] * r + a[1]) * r + a[2]) * r + a[3]) * r + a[4]) * r + a[5]) * q /
                    (((((b[0] * r + b[1]) * r + b[2]) * r + b[3]) * r + b[4]) * r + 1.0)
            }
            else -> {
                val q = Math.sqrt(-2.0 * Math.log(1 - p))
                (((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5]) /
                    ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1.0)
            }
        }
    }

    /**
     * R120: `T.DIST(x, df, tails)`: `tails` 1 is the right-tailed probability, 2 the two-tailed probability.
     * Anything else is `#NUM!`. Delegates to the `TDIST.RT`/`TDIST.2T` kernels, which carry the `df` and
     * sign rules (two-tailed requires `x >= 0`).
     */
    private fun evalTDist(args: List<Expr>, env: Map<String, CellValue>): CellValue {
        if (args.size != 3) return CellValue.Err(CellErr.Err.VALUE)
        for (i in 0 until 3) {
            val r = evalExpr(args[i], env)
            if (r is CellValue.Err) return r
        }
        fun numArg(idx: Int): Double? {
            val v = evalScalarAsNum(evalExpr(args[idx], env))
            return (v as? CellValue.Num)?.value
        }
        val df = floor(numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE))
        val tails = numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE)
        if (df < 1.0 || (tails != 1.0 && tails != 2.0)) return CellValue.Err(CellErr.Err.NUM)
        return if (tails == 2.0) evalR53ScalarFunction("TDIST.2T", args.subList(0, 2), env)
        else evalR53ScalarFunction("TDIST.RT", args.subList(0, 2), env)
    }

    /**
     * R120: distribution inverses by bisection on the CDF kernels. Every inverse requires `0 < p < 1`
     * (else `#NUM!`); degrees of freedom are floored and must be at least 1, matching the CDF kernels.
     * `T.INV`/`T.INV.2T` are the two-tailed inverse; `CHISQ.INV`/`BETA.INV`/`GAMMA.INV` are left-tailed;
     * `CHISQ.INV.RT`/`F.INV`/`F.INV.RT` are right-tailed. Bisection is used because the CDFs are monotone,
     * so it cannot diverge the way Newton iteration can.
     */
    private fun evalDistInverse(name: String, args: List<Expr>, env: Map<String, CellValue>): CellValue {
        fun numArg(idx: Int): Double? {
            if (idx !in args.indices) return null
            val v = evalScalarAsNum(evalExpr(args[idx], env))
            return (v as? CellValue.Num)?.value
        }
        fun errIfAny(count: Int): CellValue.Err? {
            for (i in 0 until minOf(count, args.size)) {
                val r = evalExpr(args[i], env)
                if (r is CellValue.Err) return r
            }
            return null
        }
        // Bisects a monotone increasing CDF for the quantile at p, expanding hi until it brackets p.
        fun invertCdf(cdf: (Double) -> Double, p: Double, hiStart: Double): Double {
            var hi = hiStart
            var guard = 0
            while (cdf(hi) < p && guard < 200) {
                hi *= 2.0
                guard++
                if (hi > 1e15) break
            }
            var lo = 0.0
            repeat(100) {
                val mid = 0.5 * (lo + hi)
                if (cdf(mid) < p) lo = mid else hi = mid
            }
            return 0.5 * (lo + hi)
        }
        return when (name) {
            "T.INV", "T.INV.2T" -> {
                if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(2)?.let { return it }
                val p = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                val df = floor(numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE))
                if (p <= 0.0 || p >= 1.0 || df < 1.0) return CellValue.Err(CellErr.Err.NUM)
                // Binary search t > 0 such that TDIST.2T(t, df) == p (the tail decreases in t).
                var lo = 0.0; var hi = 1e6
                repeat(80) {
                    val mid = 0.5 * (lo + hi)
                    val tail2 = incompleteBetaContinuedFraction(df / 2.0, 0.5, df / (df + mid * mid))
                    if (tail2 > p) lo = mid else hi = mid
                }
                CellValue.Num(normalizeNegZero(0.5 * (lo + hi)))
            }
            "CHISQ.INV" -> {
                if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(2)?.let { return it }
                val p = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                val df = floor(numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE))
                if (p <= 0.0 || p >= 1.0 || df < 1.0) return CellValue.Err(CellErr.Err.NUM)
                val halfK = df / 2.0
                CellValue.Num(normalizeNegZero(invertCdf({ regGammaLowerP(halfK, it / 2.0) }, p, 1.0)))
            }
            "CHISQ.INV.RT" -> {
                if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(2)?.let { return it }
                val p = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                val df = floor(numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE))
                if (p <= 0.0 || p >= 1.0 || df < 1.0) return CellValue.Err(CellErr.Err.NUM)
                // Right-tailed: P(X > x) == p is P(X <= x) == 1 - p.
                val halfK = df / 2.0
                CellValue.Num(normalizeNegZero(invertCdf({ regGammaLowerP(halfK, it / 2.0) }, 1.0 - p, 1.0)))
            }
            "F.INV" -> {
                if (args.size != 3) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(3)?.let { return it }
                val p = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                val d1 = floor(numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE))
                val d2 = floor(numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE))
                if (p <= 0.0 || p >= 1.0 || d1 < 1.0 || d2 < 1.0) return CellValue.Err(CellErr.Err.NUM)
                // Left-tailed: I_u(d1/2, d2/2) == p, with u = d1*x/(d1*x+d2).
                val cdf = { x: Double ->
                    val u = (d1 * x) / (d1 * x + d2)
                    incompleteBetaContinuedFraction(d1 / 2.0, d2 / 2.0, u)
                }
                CellValue.Num(normalizeNegZero(invertCdf(cdf, p, 1.0)))
            }
            "F.INV.RT" -> {
                if (args.size != 3) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(3)?.let { return it }
                val p = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                val d1 = floor(numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE))
                val d2 = floor(numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE))
                if (p <= 0.0 || p >= 1.0 || d1 < 1.0 || d2 < 1.0) return CellValue.Err(CellErr.Err.NUM)
                // Right-tailed: 1 - I_u(d1/2, d2/2) == p is I_u == 1 - p, with u = d1*x/(d1*x+d2).
                val cdf = { x: Double ->
                    val u = (d1 * x) / (d1 * x + d2)
                    incompleteBetaContinuedFraction(d1 / 2.0, d2 / 2.0, u)
                }
                CellValue.Num(normalizeNegZero(invertCdf(cdf, 1.0 - p, 1.0)))
            }
            "BETA.INV" -> {
                if (args.size != 3) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(3)?.let { return it }
                val p = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                val alpha = numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)
                val beta = numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE)
                if (p <= 0.0 || p >= 1.0 || alpha <= 0.0 || beta <= 0.0) return CellValue.Err(CellErr.Err.NUM)
                CellValue.Num(normalizeNegZero(invertCdf({ incompleteBetaContinuedFraction(alpha, beta, it) }, p, 1.0)))
            }
            else -> { // GAMMA.INV
                if (args.size != 3) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(3)?.let { return it }
                val p = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                val alpha = numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)
                val beta = numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE)
                if (p <= 0.0 || p >= 1.0 || alpha <= 0.0 || beta <= 0.0) return CellValue.Err(CellErr.Err.NUM)
                CellValue.Num(normalizeNegZero(invertCdf({ regGammaLowerP(alpha, it / beta) }, p, maxOf(1.0, alpha * beta))))
            }
        }
    }

    private fun evalIrr(args: List<Expr>, env: Map<String, CellValue>): CellValue {
        if (args.size !in 1..2) return CellValue.Err(CellErr.Err.VALUE)
        val guess = if (args.size == 2) {
            val g = evalScalarAsNum(evalExpr(args[1], env)); if (g is CellValue.Err) return g
            (g as CellValue.Num).value
        } else 0.1
        val flowsRes = collectNumericAggregate(listOf(args[0]), env)
        return flowsRes.fold(
            onSuccess = { flows ->
                if (flows.size < 2 || flows.none { it > 0.0 } || flows.none { it < 0.0 }) return CellValue.Err(CellErr.Err.NUM)
                var r = guess.coerceAtLeast(-0.99)
                repeat(80) {
                    var npv = 0.0
                    var dnpv = 0.0
                    for (t in flows.indices) {
                        val denom = (1.0 + r).pow(t.toDouble())
                        npv += flows[t] / denom
                        if (t > 0) dnpv -= t * flows[t] / ((1.0 + r).pow((t + 1).toDouble()))
                    }
                    if (abs(npv) < 1e-10) return CellValue.Num(normalizeNegZero(r))
                    if (abs(dnpv) < 1e-15) return CellValue.Err(CellErr.Err.NUM)
                    val next = r - npv / dnpv
                    if (!next.isFinite() || next <= -1.0) r = (r - 1.0) / 2.0 else r = next
                }
                CellValue.Err(CellErr.Err.NUM)
            },
            onFailure = { CellValue.Err((it as CellErrorSignal).err) },
        )
    }

    private fun evalRate(args: List<Expr>, env: Map<String, CellValue>): CellValue {
        if (args.size !in 3..6) return CellValue.Err(CellErr.Err.VALUE)
        val nums = DoubleArray(6)
        for (i in args.indices) {
            val v = evalScalarAsNum(evalExpr(args[i], env)); if (v is CellValue.Err) return v
            nums[i] = (v as CellValue.Num).value
        }
        val nper = nums[0]; val pmt = nums[1]; val pv = nums[2]
        val fv = if (args.size >= 4) nums[3] else 0.0
        val type = if (args.size >= 5 && nums[4] != 0.0) 1.0 else 0.0
        var r = if (args.size >= 6) nums[5] else 0.1
        if (nper <= 0.0) return CellValue.Err(CellErr.Err.NUM)
        repeat(80) {
            val f = if (abs(r) < 1e-12) pv + pmt * nper + fv else {
                val p = (1.0 + r).pow(nper)
                pv * p + pmt * (1.0 + r * type) * (p - 1.0) / r + fv
            }
            if (abs(f) < 1e-9) return CellValue.Num(normalizeNegZero(r))
            val eps = 1e-7
            val r2 = r + eps
            val p2 = (1.0 + r2).pow(nper)
            val f2 = pv * p2 + pmt * (1.0 + r2 * type) * (p2 - 1.0) / r2 + fv
            val df = (f2 - f) / eps
            if (abs(df) < 1e-15) return CellValue.Err(CellErr.Err.NUM)
            val next = r - f / df
            if (!next.isFinite() || next <= -1.0) return CellValue.Err(CellErr.Err.NUM)
            r = next
        }
        return CellValue.Err(CellErr.Err.NUM)
    }

    private fun evalNper(args: List<Expr>, env: Map<String, CellValue>): CellValue {
        if (args.size !in 3..5) return CellValue.Err(CellErr.Err.VALUE)
        val nums = DoubleArray(5)
        for (i in args.indices) {
            val v = evalScalarAsNum(evalExpr(args[i], env)); if (v is CellValue.Err) return v
            nums[i] = (v as CellValue.Num).value
        }
        val rate = nums[0]; val pmt = nums[1]; val pv = nums[2]
        val fv = if (args.size >= 4) nums[3] else 0.0
        val type = if (args.size >= 5 && nums[4] != 0.0) 1.0 else 0.0
        if (abs(rate) < 1e-12) {
            if (pmt == 0.0) return CellValue.Err(CellErr.Err.DIV0)
            return CellValue.Num(normalizeNegZero(-(pv + fv) / pmt))
        }
        val adjPmt = pmt * (1.0 + rate * type)
        val num = adjPmt - fv * rate
        val den = pv * rate + adjPmt
        if (den == 0.0 || num / den <= 0.0 || 1.0 + rate <= 0.0) return CellValue.Err(CellErr.Err.NUM)
        val res = ln(num / den) / ln(1.0 + rate)
        return if (!res.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(res))
    }

    private val EXCEL_EPOCH: LocalDate = LocalDate.of(1899, 12, 30)

    private fun serialToLocalDate(serial: Double): LocalDate? {
        val days = floor(serial).toLong()
        if (days < 61L || days > 2_958_465L) return null // post-1900-03-01 deterministic civil window
        return EXCEL_EPOCH.plusDays(days)
    }

    private fun localDateToSerial(d: LocalDate): Double =
        ChronoUnit.DAYS.between(EXCEL_EPOCH, d).toDouble()

    private val ESSENTIAL_NAMES = setOf(
        "ROUNDUP", "ROUNDDOWN", "TRUNC", "LOG", "PRODUCT",
        "REPT", "REPLACE", "SEARCH", "VALUE", "TEXT",
        "TIME", "HOUR", "MINUTE", "SECOND", "DATEVALUE", "DAYS", "DAYS360", "YEARFRAC", "WEEKNUM",
        "ISNA", "ISNONTEXT", "ISEVEN", "ISODD", "NA", "ERROR.TYPE", "TYPE", "COUNTBLANK",
        "STDEV.S", "STDEV.P", "VAR.S", "VAR.P", "NORM.INV", "BINOM.INV", "MODE.SNGL",
        "MAXIFS", "MINIFS", "LOOKUP", "ISREF", "AGGREGATE", "FORMULATEXT", "ISFORMULA",
    )

    // ---- R73 essentials: arithmetic, text, date, information, statistics, criteria, lookup ----

    private fun evalEssential(name: String, args: List<Expr>, env: Map<String, CellValue>): CellValue {
        return when (name) {
        "ROUNDUP", "ROUNDDOWN", "TRUNC" -> {
            if (args.size !in 1..2) return CellValue.Err(CellErr.Err.VALUE)
            val xv = evalScalarAsNum(evalExpr(args[0], env)); if (xv is CellValue.Err) return xv
            val digits = if (args.size == 2) {
                val nv = evalScalarAsNum(evalExpr(args[1], env)); if (nv is CellValue.Err) return nv
                (nv as CellValue.Num).value.toInt()
            } else 0
            if (digits !in -100..100) return CellValue.Err(CellErr.Err.NUM)
            val mode = if (name == "ROUNDUP") java.math.RoundingMode.UP else java.math.RoundingMode.DOWN
            val rounded = try {
                BigDecimal((xv as CellValue.Num).value).round(java.math.MathContext(15)).setScale(digits, mode)
            } catch (e: ArithmeticException) {
                return CellValue.Err(CellErr.Err.NUM)
            }
            val out = rounded.toDouble()
            if (!out.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(out))
        }
        "LOG" -> {
            if (args.size !in 1..2) return CellValue.Err(CellErr.Err.VALUE)
            val xv = evalScalarAsNum(evalExpr(args[0], env)); if (xv is CellValue.Err) return xv
            val x = (xv as CellValue.Num).value
            if (x <= 0.0) return CellValue.Err(CellErr.Err.NUM)
            val base = if (args.size == 2) {
                val bv = evalScalarAsNum(evalExpr(args[1], env)); if (bv is CellValue.Err) return bv
                (bv as CellValue.Num).value
            } else 10.0
            if (base <= 0.0) return CellValue.Err(CellErr.Err.NUM)
            if (base == 1.0) return CellValue.Err(CellErr.Err.DIV0)
            val res = ln(x) / ln(base)
            if (!res.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(res))
        }
        "PRODUCT" -> {
            if (args.isEmpty()) return CellValue.Err(CellErr.Err.VALUE)
            val res = collectNumericAggregate(args, env)
            res.fold(
                onSuccess = { nums ->
                    if (nums.isEmpty()) CellValue.Num(0.0)
                    else {
                        val p = nums.fold(1.0) { acc, v -> acc * v }
                        if (!p.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(p))
                    }
                },
                onFailure = { CellValue.Err((it as CellErrorSignal).err) },
            )
        }
        "REPT" -> {
            if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
            val tv = evalAsString(evalExpr(args[0], env)); if (tv is CellValue.Err) return tv
            val nv = evalScalarAsNum(evalExpr(args[1], env)); if (nv is CellValue.Err) return nv
            val text = (tv as CellValue.Text).value
            val times = (nv as CellValue.Num).value.toInt()
            if (times < 0) return CellValue.Err(CellErr.Err.VALUE)
            if (text.isEmpty() || times == 0) return CellValue.Text("")
            if (text.length.toLong() * times > MAX_TEXT_OUTPUT) return CellValue.Err(CellErr.Err.VALUE)
            CellValue.Text(text.repeat(times))
        }
        "REPLACE" -> {
            if (args.size != 4) return CellValue.Err(CellErr.Err.VALUE)
            val old = evalAsString(evalExpr(args[0], env)); if (old is CellValue.Err) return old
            val sv = evalScalarAsNum(evalExpr(args[1], env)); if (sv is CellValue.Err) return sv
            val cv = evalScalarAsNum(evalExpr(args[2], env)); if (cv is CellValue.Err) return cv
            val new = evalAsString(evalExpr(args[3], env)); if (new is CellValue.Err) return new
            val text = (old as CellValue.Text).value
            val start = (sv as CellValue.Num).value.toInt()
            val count = (cv as CellValue.Num).value.toInt()
            if (start < 1 || count < 0) return CellValue.Err(CellErr.Err.VALUE)
            val from = (start - 1).coerceAtMost(text.length)
            val to = (from + count).coerceAtMost(text.length)
            CellValue.Text(text.substring(0, from) + (new as CellValue.Text).value + text.substring(to))
        }
        "SEARCH" -> {
            if (args.size !in 2..3) return CellValue.Err(CellErr.Err.VALUE)
            val needle = evalAsString(evalExpr(args[0], env)); if (needle is CellValue.Err) return needle
            val haystack = evalAsString(evalExpr(args[1], env)); if (haystack is CellValue.Err) return haystack
            val start = if (args.size == 3) {
                val sv = evalScalarAsNum(evalExpr(args[2], env)); if (sv is CellValue.Err) return sv
                (sv as CellValue.Num).value.toInt()
            } else 1
            val within = (haystack as CellValue.Text).value
            if (start < 1 || start > within.length + 1) return CellValue.Err(CellErr.Err.VALUE)
            val pattern = (needle as CellValue.Text).value
            if (pattern.isEmpty()) return CellValue.Num(start.toDouble())
            val regex = try {
                Regex(wildcardToRegex(pattern), RegexOption.IGNORE_CASE)
            } catch (e: IllegalArgumentException) {
                return CellValue.Err(CellErr.Err.VALUE)
            }
            val match = regex.find(within, start - 1) ?: return CellValue.Err(CellErr.Err.VALUE)
            CellValue.Num((match.range.first + 1).toDouble())
        }
        "VALUE" -> {
            if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
            when (val v = evalExpr(args[0], env)) {
                is CellValue.Err -> v
                is CellValue.Num -> v
                CellValue.Empty -> CellValue.Num(0.0)
                is CellValue.Bool -> CellValue.Err(CellErr.Err.VALUE)
                is CellValue.Text -> parseValueText(v.value)?.let { CellValue.Num(normalizeNegZero(it)) }
                    ?: CellValue.Err(CellErr.Err.VALUE)
            }
        }
        "TEXT" -> {
            if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
            val v = evalExpr(args[0], env); if (v is CellValue.Err) return v
            val fv = evalAsString(evalExpr(args[1], env)); if (fv is CellValue.Err) return fv
            val format = (fv as CellValue.Text).value
            try {
                when (v) {
                    is CellValue.Num -> CellValue.Text(NumberFormatRender.renderNumber(v.value, format))
                    is CellValue.Text -> CellValue.Text(NumberFormatRender.renderText(v.value, format))
                    CellValue.Empty -> CellValue.Text(NumberFormatRender.renderNumber(0.0, format))
                    is CellValue.Bool -> CellValue.Text(if (v.value) "TRUE" else "FALSE")
                    is CellValue.Err -> v
                }
            } catch (e: IllegalArgumentException) {
                CellValue.Err(CellErr.Err.VALUE)
            }
        }
        "TIME" -> {
            if (args.size != 3) return CellValue.Err(CellErr.Err.VALUE)
            val parts = args.map { arg ->
                val v = evalScalarAsNum(evalExpr(arg, env))
                if (v is CellValue.Err) return v
                (v as CellValue.Num).value
            }
            if (parts.any { it < 0.0 }) return CellValue.Err(CellErr.Err.NUM)
            val seconds = parts[0] * 3_600.0 + parts[1] * 60.0 + parts[2]
            if (!seconds.isFinite()) return CellValue.Err(CellErr.Err.NUM)
            CellValue.Num(normalizeNegZero((seconds % 86_400.0) / 86_400.0))
        }
        "HOUR", "MINUTE", "SECOND" -> {
            if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
            val sv = evalScalarAsNum(evalExpr(args[0], env)); if (sv is CellValue.Err) return sv
            val serial = (sv as CellValue.Num).value
            if (serial < 0.0) return CellValue.Err(CellErr.Err.NUM)
            val secondsOfDay = (kotlin.math.round((serial - floor(serial)) * 86_400.0).toLong()) % 86_400L
            val part = when (name) {
                "HOUR" -> secondsOfDay / 3_600L
                "MINUTE" -> (secondsOfDay % 3_600L) / 60L
                else -> secondsOfDay % 60L
            }
            CellValue.Num(part.toDouble())
        }
        "DATEVALUE" -> {
            if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
            val tv = evalAsString(evalExpr(args[0], env)); if (tv is CellValue.Err) return tv
            val date = parseDateText((tv as CellValue.Text).value) ?: return CellValue.Err(CellErr.Err.VALUE)
            val serial = localDateToSerial(date)
            if (serial < 61.0) CellValue.Err(CellErr.Err.VALUE) else CellValue.Num(serial)
        }
        "DAYS" -> {
            if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
            val ev = evalScalarAsNum(evalExpr(args[0], env)); if (ev is CellValue.Err) return ev
            val sv = evalScalarAsNum(evalExpr(args[1], env)); if (sv is CellValue.Err) return sv
            val end = floor((ev as CellValue.Num).value)
            val start = floor((sv as CellValue.Num).value)
            CellValue.Num(end - start)
        }
        "DAYS360" -> {
            if (args.size !in 2..3) return CellValue.Err(CellErr.Err.VALUE)
            val s1 = evalScalarAsNum(evalExpr(args[0], env)); if (s1 is CellValue.Err) return s1
            val s2 = evalScalarAsNum(evalExpr(args[1], env)); if (s2 is CellValue.Err) return s2
            val european = if (args.size == 3) {
                val mv = evalAsBool(evalExpr(args[2], env)); if (mv is CellValue.Err) return mv
                (mv as CellValue.Bool).value
            } else false
            val d1 = serialToLocalDate((s1 as CellValue.Num).value) ?: return CellValue.Err(CellErr.Err.NUM)
            val d2 = serialToLocalDate((s2 as CellValue.Num).value) ?: return CellValue.Err(CellErr.Err.NUM)
            CellValue.Num(days360(d1, d2, european).toDouble())
        }
        "YEARFRAC" -> {
            if (args.size !in 2..3) return CellValue.Err(CellErr.Err.VALUE)
            val s1 = evalScalarAsNum(evalExpr(args[0], env)); if (s1 is CellValue.Err) return s1
            val s2 = evalScalarAsNum(evalExpr(args[1], env)); if (s2 is CellValue.Err) return s2
            val basis = if (args.size == 3) {
                val bv = evalScalarAsNum(evalExpr(args[2], env)); if (bv is CellValue.Err) return bv
                (bv as CellValue.Num).value.toInt()
            } else 0
            val d1 = serialToLocalDate((s1 as CellValue.Num).value) ?: return CellValue.Err(CellErr.Err.NUM)
            val d2 = serialToLocalDate((s2 as CellValue.Num).value) ?: return CellValue.Err(CellErr.Err.NUM)
            if (basis !in 0..4) return CellValue.Err(CellErr.Err.NUM)
            val value = yearFrac(d1, d2, basis) ?: return CellValue.Err(CellErr.Err.NUM)
            CellValue.Num(normalizeNegZero(value))
        }
        "WEEKNUM" -> {
            if (args.size !in 1..2) return CellValue.Err(CellErr.Err.VALUE)
            val sv = evalScalarAsNum(evalExpr(args[0], env)); if (sv is CellValue.Err) return sv
            val type = if (args.size == 2) {
                val tv = evalScalarAsNum(evalExpr(args[1], env)); if (tv is CellValue.Err) return tv
                (tv as CellValue.Num).value.toInt()
            } else 1
            val date = serialToLocalDate((sv as CellValue.Num).value) ?: return CellValue.Err(CellErr.Err.NUM)
            val week = weekNumber(date, type) ?: return CellValue.Err(CellErr.Err.NUM)
            CellValue.Num(week.toDouble())
        }
        "ISNA" -> {
            if (args.size != 1) CellValue.Err(CellErr.Err.VALUE)
            else {
                val v = evalExpr(args[0], env)
                CellValue.Bool(v is CellValue.Err && v.error == CellErr.Err.NA)
            }
        }
        "ISNONTEXT" -> {
            if (args.size != 1) CellValue.Err(CellErr.Err.VALUE)
            else CellValue.Bool(evalExpr(args[0], env) !is CellValue.Text)
        }
        "ISEVEN", "ISODD" -> {
            if (args.size != 1) CellValue.Err(CellErr.Err.VALUE)
            else {
                val v = evalScalarAsNum(evalExpr(args[0], env)); if (v is CellValue.Err) v
                else {
                    val n = (v as CellValue.Num).value.toLong()
                    CellValue.Bool(if (name == "ISEVEN") n % 2L == 0L else n % 2L != 0L)
                }
            }
        }
        "NA" -> {
            if (args.isNotEmpty()) CellValue.Err(CellErr.Err.VALUE) else CellValue.Err(CellErr.Err.NA)
        }
        "ERROR.TYPE" -> {
            if (args.size != 1) CellValue.Err(CellErr.Err.VALUE)
            else {
                val v = evalExpr(args[0], env)
                if (v is CellValue.Err) {
                    val code = when (v.error) {
                        CellErr.Err.NULL -> 1; CellErr.Err.DIV0 -> 2; CellErr.Err.VALUE -> 3
                        CellErr.Err.REF -> 4; CellErr.Err.NAME -> 5; CellErr.Err.NUM -> 6
                        CellErr.Err.NA -> 7
                    }
                    CellValue.Num(code.toDouble())
                } else CellValue.Err(CellErr.Err.NA)
            }
        }
        "TYPE" -> {
            if (args.size != 1) CellValue.Err(CellErr.Err.VALUE)
            else {
                val node = args[0]
                if (node is Expr.RangeRef || node is Expr.ArrayLit) CellValue.Num(64.0)
                else when (val v = evalExpr(node, env)) {
                    CellValue.Empty, is CellValue.Num -> CellValue.Num(1.0)
                    is CellValue.Text -> CellValue.Num(2.0)
                    is CellValue.Bool -> CellValue.Num(4.0)
                    is CellValue.Err -> CellValue.Num(16.0)
                }
            }
        }
        "COUNTBLANK" -> {
            if (args.isEmpty()) return CellValue.Err(CellErr.Err.VALUE)
            var blanks = 0L
            for (arg in args) {
                val grid = exprTo2DGrid(arg, env)
                if (grid != null) {
                    for (row in grid) for (cell in row) if (isBlankCell(cell)) blanks++
                } else {
                    val v = evalExpr(arg, env); if (v is CellValue.Err) return v
                    if (isBlankCell(v)) blanks++
                }
            }
            CellValue.Num(blanks.toDouble())
        }
        "STDEV.S", "STDEV.P", "VAR.S", "VAR.P" -> {
            val res = collectNumericAggregate(args, env)
            res.fold(
                onSuccess = { nums ->
                    val sample = name.endsWith(".S")
                    val n = nums.size
                    if (n == 0 || (sample && n < 2)) CellValue.Err(CellErr.Err.DIV0)
                    else {
                        val mean = nums.sum() / n
                        val sq = nums.sumOf { (it - mean) * (it - mean) }
                        val variance = sq / (if (sample) n - 1 else n)
                        val out = if (name.startsWith("VAR")) variance else sqrt(variance)
                        if (!out.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(out))
                    }
                },
                onFailure = { CellValue.Err((it as CellErrorSignal).err) },
            )
        }
        "NORM.INV" -> {
            if (args.size != 3) return CellValue.Err(CellErr.Err.VALUE)
            val pv = evalScalarAsNum(evalExpr(args[0], env)); if (pv is CellValue.Err) return pv
            val mv = evalScalarAsNum(evalExpr(args[1], env)); if (mv is CellValue.Err) return mv
            val sv = evalScalarAsNum(evalExpr(args[2], env)); if (sv is CellValue.Err) return sv
            val p = (pv as CellValue.Num).value
            val mean = (mv as CellValue.Num).value
            val sd = (sv as CellValue.Num).value
            if (p <= 0.0 || p >= 1.0 || sd <= 0.0) CellValue.Err(CellErr.Err.NUM)
            else CellValue.Num(normalizeNegZero(mean + sd * normSInvPolished(p)))
        }
        "BINOM.INV" -> {
            if (args.size != 3) return CellValue.Err(CellErr.Err.VALUE)
            val nv = evalScalarAsNum(evalExpr(args[0], env)); if (nv is CellValue.Err) return nv
            val pv = evalScalarAsNum(evalExpr(args[1], env)); if (pv is CellValue.Err) return pv
            val av = evalScalarAsNum(evalExpr(args[2], env)); if (av is CellValue.Err) return av
            val trials = (nv as CellValue.Num).value.toInt()
            val p = (pv as CellValue.Num).value
            val alpha = (av as CellValue.Num).value
            if (trials < 0 || trials > 1_000_000 || p < 0.0 || p > 1.0 || alpha < 0.0 || alpha > 1.0) {
                CellValue.Err(CellErr.Err.NUM)
            } else {
                val lnN = lnGammaLanczos(trials + 1.0)
                var cumulative = 0.0
                var answer = trials
                for (k in 0..trials) {
                    val lnPmf = lnN - lnGammaLanczos(k + 1.0) - lnGammaLanczos(trials - k + 1.0) +
                        if (p == 0.0) (if (k == 0) 0.0 else Double.NEGATIVE_INFINITY)
                        else if (p == 1.0) (if (k == trials) 0.0 else Double.NEGATIVE_INFINITY)
                        else k * ln(p) + (trials - k) * ln(1.0 - p)
                    cumulative += exp(lnPmf)
                    if (cumulative >= alpha) { answer = k; break }
                }
                CellValue.Num(answer.toDouble())
            }
        }
        "MODE.SNGL" -> {
            val nums = ArrayList<Double>()
            for (arg in args) {
                val grid = exprTo2DGrid(arg, env)
                if (grid != null) {
                    for (row in grid) for (cell in row) if (cell is CellValue.Num) nums.add(cell.value)
                } else {
                    val v = evalExpr(arg, env); if (v is CellValue.Err) return v
                    if (v is CellValue.Num) nums.add(v.value)
                }
            }
            if (nums.isEmpty()) return CellValue.Err(CellErr.Err.NA)
            val counts = LinkedHashMap<Double, Int>()
            for (value in nums) counts[value] = (counts[value] ?: 0) + 1
            var bestValue: Double? = null
            var bestCount = 1
            for ((value, count) in counts) {
                if (count > bestCount) { bestValue = value; bestCount = count }
            }
            if (bestValue == null) CellValue.Err(CellErr.Err.NA)
            else CellValue.Num(normalizeNegZero(bestValue!!))
        }
        "MAXIFS", "MINIFS" -> {
            if (args.size < 3 || (args.size - 1) % 2 != 0) return CellValue.Err(CellErr.Err.VALUE)
            val target = exprToRange(args[0]) ?: return CellValue.Err(CellErr.Err.VALUE)
            val pairs = ArrayList<Pair<SheetRange.Range, CellValue>>()
            var i = 1
            while (i < args.size) {
                val range = exprToRange(args[i]) ?: return CellValue.Err(CellErr.Err.VALUE)
                val crit = evalExpr(args[i + 1], env); if (crit is CellValue.Err) return crit
                pairs.add(range to crit)
                i += 2
            }
            if (pairs.any { it.first.width != target.width || it.first.height != target.height }) {
                return CellValue.Err(CellErr.Err.VALUE)
            }
            var best: Double? = null
            for (dr in 0 until target.height) {
                for (dc in 0 until target.width) {
                    var allMatch = true
                    for ((range, crit) in pairs) {
                        val cv = env[SheetRange.Cell(range.top.col + dc, range.top.row + dr).toA1()] ?: CellValue.Empty
                        if (!matchesCriteria(cv, crit)) { allMatch = false; break }
                    }
                    if (!allMatch) continue
                    val tv = env[SheetRange.Cell(target.top.col + dc, target.top.row + dr).toA1()] ?: CellValue.Empty
                    if (tv is CellValue.Err) return tv
                    if (tv is CellValue.Num) {
                        best = if (best == null) tv.value
                        else if (name == "MAXIFS") maxOf(best!!, tv.value) else minOf(best!!, tv.value)
                    }
                }
            }
            CellValue.Num(best ?: 0.0)
        }
        "ISREF" -> {
            if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
            val ref = args[0]
            val singleCellRange = ref is Expr.RangeRef && ref.range.top == ref.range.bottom
            CellValue.Bool(ref is Expr.CellRef || singleCellRange || ref is Expr.SymbolRef)
        }
        "AGGREGATE" -> {
            // Function numbers 1..11 with options 0..7. Hidden-row and nested-subtotal options are
            // recorded but cannot change a single-sheet, visibility-free environment.
            if (args.size < 3) return CellValue.Err(CellErr.Err.VALUE)
            val fnV = evalScalarAsNum(evalExpr(args[0], env)); if (fnV is CellValue.Err) return fnV
            val optV = evalScalarAsNum(evalExpr(args[1], env)); if (optV is CellValue.Err) return optV
            val fn = (fnV as CellValue.Num).value.toInt()
            val option = (optV as CellValue.Num).value.toInt()
            if (fn !in 1..19) return CellValue.Err(CellErr.Err.VALUE)
            if (option !in 0..7) return CellValue.Err(CellErr.Err.VALUE)
            val ignoreErrors = option % 2 == 0
            // Functions 14..19 take a trailing k argument; 1..13 do not.
            val dataEnd = if (fn in 14..19) args.size - 1 else args.size
            if (fn in 14..19 && args.size < 4) return CellValue.Err(CellErr.Err.VALUE)
            if (fn in 12..13 && args.size != 3) return CellValue.Err(CellErr.Err.VALUE)
            val values = ArrayList<Double>()
            for (index in 2 until dataEnd) {
                val values2D = exprTo2DGrid(args[index], env) ?: return CellValue.Err(CellErr.Err.VALUE)
                for (row in values2D) for (cell in row) {
                    when (cell) {
                        is CellValue.Num -> values.add(cell.value)
                        is CellValue.Err -> if (!ignoreErrors) return cell
                        is CellValue.Text, CellValue.Empty, is CellValue.Bool -> Unit
                    }
                }
            }
            val result = when (fn) {
                1 -> if (values.isEmpty()) return CellValue.Err(CellErr.Err.DIV0) else values.sum() / values.size
                2 -> values.size.toDouble()
                3 -> values.size.toDouble()
                4 -> if (values.isEmpty()) 0.0 else values.max()
                5 -> if (values.isEmpty()) 0.0 else values.min()
                6 -> values.fold(1.0) { acc, v -> acc * v }
                7, 8 -> {
                    if (values.size < 2) return CellValue.Err(CellErr.Err.DIV0)
                    val mean = values.sum() / values.size
                    val squares = values.sumOf { (it - mean) * (it - mean) }
                    val variance = squares / (values.size - 1)
                    if (fn == 8) kotlin.math.sqrt(variance) else variance
                }
                9 -> values.sum()
                10, 11 -> {
                    if (values.size < 2) return CellValue.Err(CellErr.Err.DIV0)
                    val mean = values.sum() / values.size
                    val squares = values.sumOf { (it - mean) * (it - mean) }
                    val variance = squares / values.size
                    if (fn == 11) kotlin.math.sqrt(variance) else variance
                }
                12 -> {
                    if (values.isEmpty()) return CellValue.Err(CellErr.Err.NUM)
                    val sorted = values.sorted()
                    val mid = sorted.size / 2
                    if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
                }
                13 -> {
                    if (values.isEmpty()) return CellValue.Err(CellErr.Err.NA)
                    val counts = LinkedHashMap<Double, Int>()
                    for (v in values) counts[v] = (counts[v] ?: 0) + 1
                    var best: Double? = null
                    var bestCount = 1
                    for ((v, c) in counts) if (c > bestCount) { best = v; bestCount = c }
                    best ?: return CellValue.Err(CellErr.Err.NA)
                }
                14, 15, 16, 17, 18, 19 -> {
                    val kRaw = evalScalarAsNum(evalExpr(args[args.size - 1], env))
                    if (kRaw is CellValue.Err) return kRaw
                    val kArg = (kRaw as CellValue.Num).value
                    if (values.isEmpty()) return CellValue.Err(CellErr.Err.NUM)
                    val sorted = values.sorted()
                    when (fn) {
                        14, 15 -> {
                            val rank = kArg.toInt()
                            if (rank.toDouble() != kArg || rank < 1 || rank > sorted.size) {
                                return CellValue.Err(CellErr.Err.NUM)
                            }
                            if (fn == 14) sorted[sorted.size - rank] else sorted[rank - 1]
                        }
                        else -> {
                            val fraction = when (fn) {
                                16, 18 -> kArg
                                17 -> {
                                    val q = kArg.toInt()
                                    if (q.toDouble() != kArg || q !in 0..4) return CellValue.Err(CellErr.Err.NUM)
                                    q / 4.0
                                }
                                else -> {
                                    val q = kArg.toInt()
                                    if (q.toDouble() != kArg || q !in 1..3) return CellValue.Err(CellErr.Err.NUM)
                                    q / 4.0
                                }
                            }
                            if (fn == 16 || fn == 17) {
                                if (fraction < 0.0 || fraction > 1.0) return CellValue.Err(CellErr.Err.NUM)
                                val pos = fraction * (sorted.size - 1)
                                val lo = floor(pos).toInt().coerceIn(0, sorted.lastIndex)
                                val hi = ceil(pos).toInt().coerceIn(0, sorted.lastIndex)
                                sorted[lo] + (pos - lo) * (sorted[hi] - sorted[lo])
                            } else {
                                // Exclusive percentiles rank over n+1 positions and reject ranks outside 1..n.
                                val h = fraction * (sorted.size + 1)
                                if (h < 1.0 || h > sorted.size) return CellValue.Err(CellErr.Err.NUM)
                                val j = floor(h).toInt()
                                val frac = h - j
                                if (frac == 0.0) sorted[j - 1]
                                else sorted[j - 1] + frac * (sorted[minOf(j, sorted.lastIndex)] - sorted[j - 1])
                            }
                        }
                    }
                }
                else -> return CellValue.Err(CellErr.Err.VALUE)
            }
            CellValue.Num(normalizeNegZero(result))
        }
        "FORMULATEXT", "ISFORMULA" -> {
            if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
            val target = when (val ref = args[0]) {
                is Expr.CellRef -> ref.a1
                is Expr.RangeRef -> if (ref.range.top == ref.range.bottom) ref.range.top.toA1()
                    else return CellValue.Err(CellErr.Err.VALUE)
                else -> return CellValue.Err(CellErr.Err.VALUE)
            }
            val text = runtimeState.get().formulaTexts[canonicalCellRef(target)]
            if (name == "ISFORMULA") CellValue.Bool(text != null)
            else if (text == null) CellValue.Err(CellErr.Err.NA) else CellValue.Text(text)
        }
        "LOOKUP" -> {
            if (args.size !in 2..3) return CellValue.Err(CellErr.Err.VALUE)
            val needle = evalExpr(args[0], env); if (needle is CellValue.Err) return needle
            val lookupGrid = exprTo2DGrid(args[1], env) ?: return CellValue.Err(CellErr.Err.NA)
            val lookup = flattenSingleVector(lookupGrid) ?: return CellValue.Err(CellErr.Err.NA)
            val result = if (args.size == 3) {
                val grid = exprTo2DGrid(args[2], env) ?: return CellValue.Err(CellErr.Err.NA)
                flattenSingleVector(grid) ?: return CellValue.Err(CellErr.Err.NA)
            } else lookup
            if (lookup.size != result.size) return CellValue.Err(CellErr.Err.NA)
            var chosen = -1
            for (idx in lookup.indices) {
                if (compareSpreadsheetValues(lookup[idx], needle) <= 0) chosen = idx else break
            }
            if (chosen < 0) CellValue.Err(CellErr.Err.NA) else result[chosen]
        }
        // R127: DOLLAR / FIXED / TIMEVALUE / COLUMN / ROW / COLUMNS / ROWS — text, time and reference functions.
        "DOLLAR", "FIXED" -> {
            if (name == "DOLLAR" && args.size !in 1..2) return CellValue.Err(CellErr.Err.VALUE)
            if (name == "FIXED" && args.size !in 1..3) return CellValue.Err(CellErr.Err.VALUE)
            val nv = evalScalarAsNum(evalExpr(args[0], env)); if (nv is CellValue.Err) return nv
            val num = (nv as CellValue.Num).value
            val decimals = if (args.size >= 2) {
                val dv = evalScalarAsNum(evalExpr(args[1], env)); if (dv is CellValue.Err) return dv
                (dv as CellValue.Num).value.toInt()
            } else 2
            if (decimals < 0 || decimals > 15) return CellValue.Err(CellErr.Err.VALUE)
            val noCommas = if (name == "FIXED" && args.size == 3) {
                val ncv = evalScalarAsNum(evalExpr(args[2], env)); if (ncv is CellValue.Err) return ncv
                (ncv as CellValue.Num).value != 0.0
            } else false
            val scaled = round(abs(num) * 10.0.pow(decimals))
            val intPart = (scaled / 10.0.pow(decimals)).toLong()
            val fracPart = (scaled - intPart * 10.0.pow(decimals)).toLong()
            val intStr = if (noCommas) intPart.toString() else formatWithCommas(intPart)
            val fracStr = "%0${decimals}d".format(fracPart)
            val signed = if (num < 0.0) "-$intStr.$fracStr" else "$intStr.$fracStr"
            val text = if (name == "DOLLAR") "\$$signed" else signed
            CellValue.Text(text)
        }
        "TIMEVALUE" -> {
            if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
            val tv = evalAsString(evalExpr(args[0], env)); if (tv is CellValue.Err) return tv
            val s = (tv as CellValue.Text).value.trim()
            val parts = s.split(":")
            if (parts.size !in 2..3) return CellValue.Err(CellErr.Err.VALUE)
            val h = parts[0].toDoubleOrNull() ?: return CellValue.Err(CellErr.Err.VALUE)
            val m = parts[1].toDoubleOrNull() ?: return CellValue.Err(CellErr.Err.VALUE)
            val sec = if (parts.size == 3) parts[2].toDoubleOrNull() ?: return CellValue.Err(CellErr.Err.VALUE) else 0.0
            if (h < 0 || m < 0 || sec < 0 || m >= 60 || sec >= 60) return CellValue.Err(CellErr.Err.NUM)
            val dayFraction = (h * 3600.0 + m * 60.0 + sec) / 86400.0
            CellValue.Num(normalizeNegZero(dayFraction))
        }
        "COLUMN", "ROW" -> {
            if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
            val ref = when (val a = args[0]) {
                is Expr.CellRef -> a.a1
                is Expr.RangeRef -> if (a.range.top == a.range.bottom) a.range.top.toA1()
                    else return CellValue.Err(CellErr.Err.VALUE)
                else -> return CellValue.Err(CellErr.Err.VALUE)
            }
            val cell = SheetRange.parseCell(ref.replace("$", ""))
            CellValue.Num(if (name == "COLUMN") cell.col.toDouble() else cell.row.toDouble())
        }
        "COLUMNS", "ROWS" -> {
            if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
            val g = exprTo2DGrid(args[0], env) ?: return CellValue.Err(CellErr.Err.VALUE)
            if (g.isEmpty() || g[0].isEmpty()) return CellValue.Err(CellErr.Err.VALUE)
            CellValue.Num(if (name == "COLUMNS") g[0].size.toDouble() else g.size.toDouble())
        }
        // R128: T / N — text and number conversion functions.
        "T" -> {
            if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
            val v = evalExpr(args[0], env)
            when (v) {
                is CellValue.Text -> CellValue.Text(v.value)
                else -> CellValue.Text("")
            }
        }
        "N" -> {
            if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
            val v = evalExpr(args[0], env)
            when (v) {
                is CellValue.Err -> v
                is CellValue.Num -> CellValue.Num(normalizeNegZero(v.value))
                is CellValue.Bool -> CellValue.Num(if (v.value) 1.0 else 0.0)
                CellValue.Empty -> CellValue.Num(0.0)
                is CellValue.Text -> {
                    val parsed = v.value.trim().toDoubleOrNull()?.takeIf { it.isFinite() }
                    if (parsed != null) CellValue.Num(normalizeNegZero(parsed)) else CellValue.Num(0.0)
                }
            }
        }
        // R129: SHEET / SHEETS — sheet reference functions (single-sheet engine always returns 1).
        "SHEET", "SHEETS" -> {
            if (args.size > 1) return CellValue.Err(CellErr.Err.VALUE)
            // Single-sheet engine: only one sheet exists, so SHEET() returns 1 and SHEETS() returns 1.
            CellValue.Num(1.0)
        }
        // R139: AREAS(reference) — returns the number of areas in a reference.
        // In the single-sheet engine, a CellRef or RangeRef is always exactly 1 area.
        "AREAS" -> {
            if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
            val ref = args[0]
            when (ref) {
                is Expr.CellRef, is Expr.RangeRef -> CellValue.Num(1.0)
                else -> {
                    // For any other expression (array literal, etc.), evaluate and
                    // treat a valid result as a single area.
                    val v = evalExpr(ref, env)
                    if (v is CellValue.Err) v else CellValue.Num(1.0)
                }
            }
        }
        else -> CellValue.Err(CellErr.Err.NAME)
        }
    }

    private const val MAX_TEXT_OUTPUT = 32_767

    private fun isBlankCell(v: CellValue): Boolean =
        v == CellValue.Empty || (v is CellValue.Text && v.value.isEmpty())

    private fun flattenSingleVector(grid: List<List<CellValue>>): List<CellValue>? = when {
        grid.size == 1 -> grid[0]
        grid.isNotEmpty() && grid.all { it.size == 1 } -> grid.map { it[0] }
        else -> null
    }

    private fun wildcardToRegex(pattern: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < pattern.length) {
            val c = pattern[i]
            when (c) {
                '~' -> {
                    i++
                    if (i >= pattern.length) throw IllegalArgumentException("dangling tilde escape")
                    out.append(Regex.escape(pattern[i].toString()))
                }
                '*' -> out.append(".*")
                '?' -> out.append('.')
                else -> out.append(Regex.escape(c.toString()))
            }
            i++
        }
        return out.toString()
    }

    private fun parseValueText(raw: String): Double? {
        var text = raw.trim()
        if (text.isEmpty()) return null
        var negative = false
        if (text.length >= 2 && text.startsWith("(") && text.endsWith(")")) {
            negative = true
            text = text.substring(1, text.length - 1).trim()
        }
        var percent = 0
        while (text.endsWith("%")) { percent++; text = text.dropLast(1).trim() }
        text = text.removePrefix("$").removePrefix("€").removePrefix("£").removePrefix("¥").trim()
        if (text.startsWith("-")) { negative = !negative; text = text.drop(1).trim() }
        if (text.startsWith("+")) text = text.drop(1).trim()
        if (text.isEmpty()) return null
        val grouped = Regex("^\\d{1,3}(,\\d{3})+(\\.\\d+)?$")
        val plain = if (grouped.matches(text)) text.replace(",", "") else text
        val parsed = plain.toDoubleOrNull()?.takeIf { it.isFinite() }
        val base = if (parsed != null) parsed else {
            val date = parseDateText(raw) ?: return null
            localDateToSerial(date).takeIf { it >= 61.0 } ?: return null
        }
        var value = base
        repeat(percent) { value /= 100.0 }
        return if (negative) -value else value
    }

    private fun parseDateText(raw: String): LocalDate? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val iso = Regex("^(\\d{4})-(\\d{1,2})-(\\d{1,2})$").matchEntire(text)
        if (iso != null) {
            return buildDate(iso.groupValues[1].toInt(), iso.groupValues[2].toInt(), iso.groupValues[3].toInt())
        }
        val slash = Regex("^(\\d{1,2})/(\\d{1,2})/(\\d{2,4})$").matchEntire(text)
        if (slash != null) {
            return buildDate(expandYear(slash.groupValues[3].toInt()), slash.groupValues[1].toInt(), slash.groupValues[2].toInt())
        }
        val dashed = Regex("^(\\d{1,2})-([A-Za-z]{3,9})-(\\d{2,4})$").matchEntire(text)
        if (dashed != null) {
            val month = monthNumber(dashed.groupValues[2]) ?: return null
            return buildDate(expandYear(dashed.groupValues[3].toInt()), month, dashed.groupValues[1].toInt())
        }
        val named = Regex("^([A-Za-z]{3,9})\\s+(\\d{1,2}),?\\s+(\\d{4})$").matchEntire(text)
        if (named != null) {
            val month = monthNumber(named.groupValues[1]) ?: return null
            return buildDate(named.groupValues[3].toInt(), month, named.groupValues[2].toInt())
        }
        return null
    }

    private fun expandYear(year: Int): Int = when {
        year >= 100 -> year
        year <= 29 -> 2000 + year
        else -> 1900 + year
    }

    private fun monthNumber(name: String): Int? {
        val full = listOf(
            "january", "february", "march", "april", "may", "june",
            "july", "august", "september", "october", "november", "december",
        )
        val lower = name.lowercase()
        val index = full.indexOfFirst { it == lower || it.startsWith(lower) }
        return if (index >= 0) index + 1 else null
    }

    private fun buildDate(year: Int, month: Int, day: Int): LocalDate? = try {
        LocalDate.of(year, month, day)
    } catch (e: java.time.DateTimeException) {
        null
    }

    private fun days360(start: LocalDate, end: LocalDate, european: Boolean): Long {
        var effectiveEnd = end
        var d1 = start.dayOfMonth
        var d2 = end.dayOfMonth
        if (european) {
            d1 = minOf(d1, 30); d2 = minOf(d2, 30)
        } else {
            if (start.dayOfMonth == start.lengthOfMonth()) d1 = 30
            val endLast = end.dayOfMonth == end.lengthOfMonth()
            if (endLast && d1 < 30) {
                effectiveEnd = if (end.monthValue == 12) LocalDate.of(end.year + 1, 1, 1) else end.plusMonths(1).withDayOfMonth(1)
                d2 = 1
            } else if (endLast || d2 == 31) {
                d2 = 30
            }
        }
        val months = (effectiveEnd.year - start.year) * 360L + (effectiveEnd.monthValue - start.monthValue) * 30L
        return months + (d2 - d1)
    }

    private fun yearFrac(start: LocalDate, end: LocalDate, basis: Int): Double? {
        if (end.isBefore(start)) return null
        val actualDays = ChronoUnit.DAYS.between(start, end).toDouble()
        return when (basis) {
            0 -> days360(start, end, european = false) / 360.0
            4 -> days360(start, end, european = true) / 360.0
            2 -> actualDays / 360.0
            3 -> actualDays / 365.0
            else -> {
                if (start.year == end.year) {
                    val yearDays = if (java.time.Year.isLeap(start.year.toLong())) 366.0 else 365.0
                    actualDays / yearDays
                } else {
                    val spanStart = LocalDate.of(start.year, 1, 1)
                    val spanEnd = LocalDate.of(end.year + 1, 1, 1)
                    val years = (end.year - start.year + 1).toDouble()
                    val average = ChronoUnit.DAYS.between(spanStart, spanEnd) / years
                    actualDays / average
                }
            }
        }
    }

    private fun weekNumber(date: LocalDate, type: Int): Int? {
        if (type == 21) return date.get(java.time.temporal.WeekFields.ISO.weekOfWeekBasedYear())
        val firstDay = when (type) {
            1, 17 -> java.time.DayOfWeek.SUNDAY
            2, 11 -> java.time.DayOfWeek.MONDAY
            12 -> java.time.DayOfWeek.TUESDAY
            13 -> java.time.DayOfWeek.WEDNESDAY
            14 -> java.time.DayOfWeek.THURSDAY
            15 -> java.time.DayOfWeek.FRIDAY
            16 -> java.time.DayOfWeek.SATURDAY
            else -> return null
        }
        val jan1 = LocalDate.of(date.year, 1, 1)
        val offset = (jan1.dayOfWeek.value - firstDay.value + 7) % 7
        val dayOfYear = date.dayOfYear
        return (dayOfYear + offset - 1) / 7 + 1
    }

    /** R73 dynamic-array batch: SORT/SORTBY/UNIQUE/FILTER with explicit, documented limits. */
    private fun evalR73Grid(name: String, args: List<Expr>, env: Map<String, CellValue>): List<List<CellValue>>? {
        fun fail(kind: CellErr.Err) = listOf(listOf(CellValue.Err(kind)))
        fun gridOf(index: Int): List<List<CellValue>>? =
            if (index >= args.size || args[index] == Expr.OmittedArg) null
            else tryEvalDynamicGridExpr(args[index], env)
        fun numberArg(index: Int, fallback: Double): Any {
            if (index >= args.size || args[index] == Expr.OmittedArg) return fallback
            val v = evalScalarAsNum(evalExpr(args[index], env))
            return if (v is CellValue.Err) v else (v as CellValue.Num).value
        }
        fun boolArg(index: Int, fallback: Boolean): Any {
            if (index >= args.size || args[index] == Expr.OmittedArg) return fallback
            val v = evalAsBool(evalExpr(args[index], env))
            return if (v is CellValue.Err) v else (v as CellValue.Bool).value
        }

        return when (name) {
            "SORT" -> {
                val source = gridOf(0) ?: return fail(CellErr.Err.VALUE)
                if (source.isEmpty() || source[0].isEmpty()) return fail(CellErr.Err.VALUE)
                val indexValue = numberArg(1, 1.0); if (indexValue is CellValue.Err) return listOf(listOf(indexValue))
                val orderValue = numberArg(2, 1.0); if (orderValue is CellValue.Err) return listOf(listOf(orderValue))
                val byColValue = boolArg(3, false); if (byColValue is CellValue.Err) return listOf(listOf(byColValue))
                val sortIndex = (indexValue as Double).toInt()
                val order = (orderValue as Double).toInt()
                if (order != 1 && order != -1) return fail(CellErr.Err.VALUE)
                val byCol = byColValue as Boolean
                // SORT by row indexes columns; SORT by column indexes rows.
                val limit = if (byCol) source.size else source[0].size
                if (sortIndex < 1 || sortIndex > limit) return fail(CellErr.Err.VALUE)
                if (byCol) {
                    val columns = source[0].indices.map { c -> source.map { row -> row[c] } }
                    val ordered = sortRows(columns, sortIndex - 1, order)
                    val height = ordered.size
                    return List(source.size) { r -> List(height) { c -> ordered[c][r] } }
                }
                sortRows(source, sortIndex - 1, order)
            }
            "SORTBY" -> {
                val source = gridOf(0) ?: return fail(CellErr.Err.VALUE)
                if (source.isEmpty()) return fail(CellErr.Err.VALUE)
                if (args.size < 3) return fail(CellErr.Err.VALUE)
                val keys = ArrayList<Pair<List<CellValue>, Int>>()
                var index = 1
                while (index < args.size) {
                    val keyGrid = gridOf(index) ?: return fail(CellErr.Err.VALUE)
                    val key = flattenSingleVector(keyGrid) ?: return fail(CellErr.Err.VALUE)
                    if (key.size != source.size) return fail(CellErr.Err.VALUE)
                    val orderValue = numberArg(index + 1, 1.0)
                    if (orderValue is CellValue.Err) return listOf(listOf(orderValue))
                    // A trailing order argument is only consumed when it is a plain 1/-1 literal position.
                    val hasOrder = index + 1 < args.size && args[index + 1] != Expr.OmittedArg
                    val order = if (hasOrder) (orderValue as Double).toInt() else 1
                    if (order != 1 && order != -1) return fail(CellErr.Err.VALUE)
                    keys.add(key to order)
                    index += if (hasOrder) 2 else 1
                }
                val rows = source.indices.toMutableList()
                rows.sortWith { a, b ->
                    for ((key, order) in keys) {
                        val cmp = compareSpreadsheetValues(key[a], key[b])
                        if (cmp != 0) return@sortWith cmp * order
                    }
                    0
                }
                rows.map { source[it] }
            }
            "UNIQUE" -> {
                val source = gridOf(0) ?: return fail(CellErr.Err.VALUE)
                if (source.isEmpty()) return fail(CellErr.Err.VALUE)
                val byColValue = boolArg(1, false); if (byColValue is CellValue.Err) return listOf(listOf(byColValue))
                val exactlyOnceValue = boolArg(2, false); if (exactlyOnceValue is CellValue.Err) return listOf(listOf(exactlyOnceValue))
                val byCol = byColValue as Boolean
                val exactlyOnce = exactlyOnceValue as Boolean
                val units = if (byCol) source[0].indices.map { c -> source.map { row -> row[c] } }
                            else source.map { it.toList() }
                val seen = LinkedHashMap<String, Pair<List<CellValue>, Int>>()
                for (unit in units) {
                    val key = unit.joinToString("\u0000") { cellKey(it) }
                    val existing = seen[key]
                    seen[key] = if (existing == null) unit to 1 else existing.first to existing.second + 1
                }
                val kept = seen.values.filter { !exactlyOnce || it.second == 1 }.map { it.first }
                if (kept.isEmpty()) return fail(CellErr.Err.NA)
                if (byCol) {
                    val height = kept.size
                    return List(source.size) { r -> List(height) { c -> kept[c][r] } }
                }
                kept
            }
            "FILTER" -> {
                val source = gridOf(0) ?: return fail(CellErr.Err.VALUE)
                if (source.isEmpty() || source[0].isEmpty()) return fail(CellErr.Err.VALUE)
                val includeGrid = gridOf(1) ?: return fail(CellErr.Err.VALUE)
                val include = includeGrid.flatten()
                val byRow = includeGrid.size == source.size && includeGrid.all { it.size == 1 }
                val byColumn = includeGrid.size == 1 && includeGrid[0].size == source[0].size
                if (!byRow && !byColumn) return fail(CellErr.Err.VALUE)
                val keep = BooleanArray(include.size) { i ->
                    when (val flag = include[i]) {
                        is CellValue.Bool -> flag.value
                        is CellValue.Num -> flag.value != 0.0
                        else -> false
                    }
                }
                include.firstOrNull { it is CellValue.Err }?.let { return listOf(listOf(it)) }
                val selected = if (byRow) source.filterIndexed { r, _ -> keep[r] }
                               else {
                                   val columns = source[0].indices.filter { c -> keep[c] }
                                   if (columns.isEmpty()) emptyList() else source.map { row -> columns.map { row[it] } }
                               }
                if (selected.isEmpty()) {
                    // #CALC! is outside this kernel's error vocabulary, so an empty result without
                    // an if_empty argument returns #N/A; see docs/R73-RESULTS.md.
                    val empty = if (args.size >= 3 && args[2] != Expr.OmittedArg) evalExpr(args[2], env)
                                else CellValue.Err(CellErr.Err.NA)
                    return listOf(listOf(empty))
                }
                selected
            }
            else -> null
        }
    }

    private fun sortRows(rows: List<List<CellValue>>, keyIndex: Int, order: Int): List<List<CellValue>> {
        val indexed = rows.indices.toMutableList()
        indexed.sortWith { a, b ->
            val cmp = compareSpreadsheetValues(rows[a].getOrElse(keyIndex) { CellValue.Empty },
                rows[b].getOrElse(keyIndex) { CellValue.Empty })
            if (cmp != 0) cmp * order else 0
        }
        return indexed.map { rows[it] }
    }

    private fun cellKey(value: CellValue): String = when (value) {
        CellValue.Empty -> "e"
        is CellValue.Num -> "n:" + value.value
        is CellValue.Text -> "t:" + value.value.lowercase()
        is CellValue.Bool -> "b:" + value.value
        is CellValue.Err -> "x:" + value.error.literal
    }

    private fun evalDateFunction(name: String, args: List<Expr>, env: Map<String, CellValue>): CellValue {
        return when (name) {
            "DATE" -> {
                if (args.size != 3) return CellValue.Err(CellErr.Err.VALUE)
                val yv = evalScalarAsNum(evalExpr(args[0], env)); if (yv is CellValue.Err) return yv
                val mv = evalScalarAsNum(evalExpr(args[1], env)); if (mv is CellValue.Err) return mv
                val dv = evalScalarAsNum(evalExpr(args[2], env)); if (dv is CellValue.Err) return dv
                var y = (yv as CellValue.Num).value.toInt()
                if (y in 0..1899) y += 1900
                val m = (mv as CellValue.Num).value.toLong()
                val d = (dv as CellValue.Num).value.toLong()
                if (y !in 1900..9999) return CellValue.Err(CellErr.Err.NUM)
                val date = LocalDate.of(y, 1, 1).plusMonths(m - 1).plusDays(d - 1)
                CellValue.Num(localDateToSerial(date))
            }
            "YEAR", "MONTH", "DAY" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                val sv = evalScalarAsNum(evalExpr(args[0], env)); if (sv is CellValue.Err) return sv
                val d = serialToLocalDate((sv as CellValue.Num).value) ?: return CellValue.Err(CellErr.Err.NUM)
                val part = when (name) { "YEAR" -> d.year; "MONTH" -> d.monthValue; else -> d.dayOfMonth }
                CellValue.Num(part.toDouble())
            }
            "EDATE", "EOMONTH" -> {
                if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
                val sv = evalScalarAsNum(evalExpr(args[0], env)); if (sv is CellValue.Err) return sv
                val mv = evalScalarAsNum(evalExpr(args[1], env)); if (mv is CellValue.Err) return mv
                val start = serialToLocalDate((sv as CellValue.Num).value) ?: return CellValue.Err(CellErr.Err.NUM)
                val shifted = start.plusMonths((mv as CellValue.Num).value.toLong())
                val target = if (name == "EOMONTH") shifted.withDayOfMonth(shifted.lengthOfMonth()) else shifted
                CellValue.Num(localDateToSerial(target))
            }
            "DATEDIF" -> {
                if (args.size != 3) return CellValue.Err(CellErr.Err.VALUE)
                val s1 = evalScalarAsNum(evalExpr(args[0], env)); if (s1 is CellValue.Err) return s1
                val s2 = evalScalarAsNum(evalExpr(args[1], env)); if (s2 is CellValue.Err) return s2
                val u = evalExpr(args[2], env); if (u is CellValue.Err) return u
                val d1 = serialToLocalDate((s1 as CellValue.Num).value) ?: return CellValue.Err(CellErr.Err.NUM)
                val d2 = serialToLocalDate((s2 as CellValue.Num).value) ?: return CellValue.Err(CellErr.Err.NUM)
                if (d1.isAfter(d2)) return CellValue.Err(CellErr.Err.NUM)
                val diff = when (u.displayText().trim().uppercase()) {
                    "D" -> ChronoUnit.DAYS.between(d1, d2)
                    "M" -> ChronoUnit.MONTHS.between(d1, d2)
                    "Y" -> ChronoUnit.YEARS.between(d1, d2)
                    else -> return CellValue.Err(CellErr.Err.NUM)
                }
                CellValue.Num(diff.toDouble())
            }
            "WEEKDAY" -> {
                if (args.size !in 1..2) return CellValue.Err(CellErr.Err.VALUE)
                val sv = evalScalarAsNum(evalExpr(args[0], env)); if (sv is CellValue.Err) return sv
                val rtype = if (args.size == 2) {
                    val rv = evalScalarAsNum(evalExpr(args[1], env)); if (rv is CellValue.Err) return rv
                    (rv as CellValue.Num).value.toInt()
                } else 1
                val d = serialToLocalDate((sv as CellValue.Num).value) ?: return CellValue.Err(CellErr.Err.NUM)
                val iso = d.dayOfWeek.value // 1=Mon..7=Sun
                val out = when (rtype) {
                    1 -> if (iso == 7) 1 else iso + 1
                    2 -> iso
                    3 -> iso - 1
                    else -> return CellValue.Err(CellErr.Err.NUM)
                }
                CellValue.Num(out.toDouble())
            }
            else -> { // NETWORKDAYS
                if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
                val s1 = evalScalarAsNum(evalExpr(args[0], env)); if (s1 is CellValue.Err) return s1
                val s2 = evalScalarAsNum(evalExpr(args[1], env)); if (s2 is CellValue.Err) return s2
                val d1 = serialToLocalDate((s1 as CellValue.Num).value) ?: return CellValue.Err(CellErr.Err.NUM)
                val d2 = serialToLocalDate((s2 as CellValue.Num).value) ?: return CellValue.Err(CellErr.Err.NUM)
                val signDir = if (d2.isBefore(d1)) -1 else 1
                var lo = if (signDir > 0) d1 else d2
                val hi = if (signDir > 0) d2 else d1
                var biz = 0L
                while (!lo.isAfter(hi)) {
                    if (lo.dayOfWeek.value in 1..5) biz++
                    lo = lo.plusDays(1)
                }
                CellValue.Num((biz * signDir).toDouble())
            }
        }
    }

    private fun evalTextR48Function(name: String, args: List<Expr>, env: Map<String, CellValue>): CellValue {
        return when (name) {
            "CLEAN" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                val v = evalExpr(args[0], env); if (v is CellValue.Err) return v
                CellValue.Text(v.displayText().filter { it.code >= 32 })
            }
            "CODE" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                val v = evalExpr(args[0], env); if (v is CellValue.Err) return v
                val s = v.displayText()
                if (s.isEmpty()) CellValue.Err(CellErr.Err.VALUE) else CellValue.Num(s[0].code.toDouble())
            }
            "CHAR" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                val nv = evalScalarAsNum(evalExpr(args[0], env)); if (nv is CellValue.Err) return nv
                val cp = (nv as CellValue.Num).value.toInt()
                if (cp !in 1..65535) CellValue.Err(CellErr.Err.VALUE) else CellValue.Text(cp.toChar().toString())
            }
            "NUMBERVALUE" -> {
                if (args.size !in 1..3) return CellValue.Err(CellErr.Err.VALUE)
                val tv = evalExpr(args[0], env); if (tv is CellValue.Err) return tv
                val decSep = if (args.size >= 2) {
                    val dv = evalExpr(args[1], env); if (dv is CellValue.Err) return dv
                    dv.displayText().firstOrNull()?.toString() ?: return CellValue.Err(CellErr.Err.VALUE)
                } else "."
                val grpSep = if (args.size >= 3) {
                    val gv = evalExpr(args[2], env); if (gv is CellValue.Err) return gv
                    gv.displayText().firstOrNull()?.toString() ?: ""
                } else ","
                if (decSep == grpSep) return CellValue.Err(CellErr.Err.VALUE)
                var raw = tv.displayText().trim().replace(" ", "")
                if (grpSep.isNotEmpty()) raw = raw.replace(grpSep, "")
                raw = raw.replace(decSep, ".")
                var pctScale = 1.0
                while (raw.endsWith("%")) { raw = raw.dropLast(1); pctScale *= 0.01 }
                val parsed = raw.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return CellValue.Err(CellErr.Err.VALUE)
                CellValue.Num(normalizeNegZero(parsed * pctScale))
            }
            "REGEXMATCH" -> {
                if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
                val tv = evalExpr(args[0], env); if (tv is CellValue.Err) return tv
                val pv = evalExpr(args[1], env); if (pv is CellValue.Err) return pv
                val rx = runCatching { Regex(pv.displayText()) }.getOrElse { return CellValue.Err(CellErr.Err.VALUE) }
                CellValue.Bool(rx.containsMatchIn(tv.displayText()))
            }
            "REGEXEXTRACT" -> {
                if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
                val tv = evalExpr(args[0], env); if (tv is CellValue.Err) return tv
                val pv = evalExpr(args[1], env); if (pv is CellValue.Err) return pv
                val rx = runCatching { Regex(pv.displayText()) }.getOrElse { return CellValue.Err(CellErr.Err.VALUE) }
                val m = rx.find(tv.displayText()) ?: return CellValue.Err(CellErr.Err.NA)
                val hit = if (m.groupValues.size > 1) m.groupValues[1] else m.value
                CellValue.Text(hit)
            }
            else -> { // REGEXREPLACE
                if (args.size != 3) return CellValue.Err(CellErr.Err.VALUE)
                val tv = evalExpr(args[0], env); if (tv is CellValue.Err) return tv
                val pv = evalExpr(args[1], env); if (pv is CellValue.Err) return pv
                val rv = evalExpr(args[2], env); if (rv is CellValue.Err) return rv
                val rx = runCatching { Regex(pv.displayText()) }.getOrElse { return CellValue.Err(CellErr.Err.VALUE) }
                CellValue.Text(rx.replace(tv.displayText(), rv.displayText()))
            }
        }
    }

    private fun evalMathR48Function(name: String, args: List<Expr>, env: Map<String, CellValue>): CellValue {
        return when (name) {
            "EVEN", "ODD" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                val xv = evalScalarAsNum(evalExpr(args[0], env)); if (xv is CellValue.Err) return xv
                val x = (xv as CellValue.Num).value
                if (x == 0.0) return CellValue.Num(if (name == "EVEN") 0.0 else 1.0)
                val s = if (x < 0.0) -1.0 else 1.0
                var k = ceil(abs(x)).toLong()
                if (name == "EVEN" && k % 2L != 0L) k++
                if (name == "ODD" && k % 2L == 0L) k++
                CellValue.Num(normalizeNegZero(s * k.toDouble()))
            }
            "FACT" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                val nv = evalScalarAsNum(evalExpr(args[0], env)); if (nv is CellValue.Err) return nv
                val n = floor((nv as CellValue.Num).value).toInt()
                if (n < 0 || n > 170) return CellValue.Err(CellErr.Err.NUM)
                var acc = 1.0
                for (i in 2..n) acc *= i.toDouble()
                CellValue.Num(acc)
            }
            "COMBIN" -> {
                if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
                val nv = evalScalarAsNum(evalExpr(args[0], env)); if (nv is CellValue.Err) return nv
                val kv = evalScalarAsNum(evalExpr(args[1], env)); if (kv is CellValue.Err) return kv
                val n = floor((nv as CellValue.Num).value).toInt()
                var k = floor((kv as CellValue.Num).value).toInt()
                if (n < 0 || k < 0 || k > n) return CellValue.Err(CellErr.Err.NUM)
                if (k > n - k) k = n - k
                var acc = 1.0
                for (i in 1..k) acc = acc * (n - k + i) / i
                if (!acc.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(round(acc))
            }
            "SQRT" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                val xv = evalScalarAsNum(evalExpr(args[0], env)); if (xv is CellValue.Err) return xv
                val x = (xv as CellValue.Num).value
                if (x < 0.0) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(sqrt(x)))
            }
            else -> { // POWER
                if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
                val bv = evalScalarAsNum(evalExpr(args[0], env)); if (bv is CellValue.Err) return bv
                val ev = evalScalarAsNum(evalExpr(args[1], env)); if (ev is CellValue.Err) return ev
                val res = (bv as CellValue.Num).value.pow((ev as CellValue.Num).value)
                if (!res.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(res))
            }
        }
    }

    private fun evalMultiCriteriaIfs(name: String, args: List<Expr>, env: Map<String, CellValue>): CellValue {
        val hasTarget = name != "COUNTIFS"
        val minArgs = if (hasTarget) 3 else 2
        if (args.size < minArgs || (args.size - if (hasTarget) 1 else 0) % 2 != 0) {
            return CellValue.Err(CellErr.Err.VALUE)
        }
        val targetRange = if (hasTarget) exprToRange(args[0]) ?: return CellValue.Err(CellErr.Err.VALUE) else null
        val startIdx = if (hasTarget) 1 else 0
        val pairs = ArrayList<Pair<SheetRange.Range, CellValue>>()
        var i = startIdx
        while (i < args.size) {
            val rng = exprToRange(args[i]) ?: return CellValue.Err(CellErr.Err.VALUE)
            val crit = evalExpr(args[i + 1], env)
            if (crit is CellValue.Err) return crit
            pairs.add(rng to crit)
            i += 2
        }
        val baseW = targetRange?.width ?: pairs[0].first.width
        val baseH = targetRange?.height ?: pairs[0].first.height
        if (pairs.any { it.first.width != baseW || it.first.height != baseH }) {
            return CellValue.Err(CellErr.Err.VALUE)
        }
        var count = 0
        var sum = 0.0
        for (dr in 0 until baseH) {
            for (dc in 0 until baseW) {
                var allMatch = true
                for ((rng, crit) in pairs) {
                    val cv = env[SheetRange.Cell(rng.top.col + dc, rng.top.row + dr).toA1()] ?: CellValue.Empty
                    if (!matchesCriteria(cv, crit)) {
                        allMatch = false
                        break
                    }
                }
                if (allMatch) {
                    if (!hasTarget) {
                        count++
                    } else {
                        val tv = env[SheetRange.Cell(targetRange!!.top.col + dc, targetRange.top.row + dr).toA1()] ?: CellValue.Empty
                        if (tv is CellValue.Err) return tv
                        if (tv is CellValue.Num) {
                            sum += tv.value
                            count++
                        }
                    }
                }
            }
        }
        return when (name) {
            "COUNTIFS" -> CellValue.Num(count.toDouble())
            "SUMIFS" -> if (!sum.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(sum))
            else -> if (count == 0) CellValue.Err(CellErr.Err.DIV0) else CellValue.Num(normalizeNegZero(sum / count))
        }
    }

    /** Database functions (DAVERAGE/DCOUNT/etc.): filter database rows by criteria, aggregate field column. */
    private fun evalDatabaseFunction(name: String, args: List<Expr>, env: Map<String, CellValue>): CellValue {
        if (args.size != 3) return CellValue.Err(CellErr.Err.VALUE)
        val database = exprToRange(args[0]) ?: return CellValue.Err(CellErr.Err.VALUE)
        val criteria = exprToRange(args[2]) ?: return CellValue.Err(CellErr.Err.VALUE)
        val fieldVal = evalExpr(args[1], env)
        if (fieldVal is CellValue.Err) return fieldVal

        // Header row = first row of database; map column name -> 0-based column offset.
        val headerRow = database.top.row
        val leftCol = database.top.col
        val headerMap = mutableMapOf<String, Int>()
        for (dc in 0 until database.width) {
            val cv = env[SheetRange.Cell(leftCol + dc, headerRow).toA1()] ?: CellValue.Empty
            val h = if (cv is CellValue.Text) cv.value else cv.displayText()
            if (!h.isEmpty() && h !in headerMap) headerMap[h] = dc
        }

        // Resolve field to 0-based column offset within database.
        val fieldCol: Int = when (fieldVal) {
            is CellValue.Text -> headerMap[fieldVal.value] ?: return CellValue.Err(CellErr.Err.VALUE)
            is CellValue.Num -> {
                val idx = fieldVal.value.toInt()
                if (idx < 1 || idx > database.width) return CellValue.Err(CellErr.Err.VALUE)
                idx - 1
            }
            else -> return CellValue.Err(CellErr.Err.VALUE)
        }

        // Criteria column map: (criteria col offset, database col offset) for named headers.
        val critHeaderRow = criteria.top.row
        val critLeftCol = criteria.top.col
        val critCols = mutableListOf<Pair<Int, Int>>()
        for (dc in 0 until criteria.width) {
            val cv = env[SheetRange.Cell(critLeftCol + dc, critHeaderRow).toA1()] ?: CellValue.Empty
            val h = if (cv is CellValue.Text) cv.value else cv.displayText()
            val dbCol = headerMap[h] ?: continue
            critCols.add(Pair(dc, dbCol))
        }

        // Collect field values for rows matching any criteria row (OR across rows, AND across columns).
        val fieldVals = mutableListOf<CellValue>()
        for (dr in (database.top.row + 1)..database.bottom.row) {
            var rowMatches = false
            for (cr in (criteria.top.row + 1)..criteria.bottom.row) {
                var allMatch = true
                for ((cc, dc) in critCols) {
                    val dbCell = env[SheetRange.Cell(leftCol + dc, dr).toA1()] ?: CellValue.Empty
                    val critCell = env[SheetRange.Cell(critLeftCol + cc, cr).toA1()] ?: CellValue.Empty
                    if (critCell == CellValue.Empty) continue
                    if (!matchesCriteria(dbCell, critCell)) { allMatch = false; break }
                }
                if (allMatch) { rowMatches = true; break }
            }
            if (rowMatches) {
                fieldVals.add(env[SheetRange.Cell(leftCol + fieldCol, dr).toA1()] ?: CellValue.Empty)
            }
        }

        val nums = fieldVals.filterIsInstance<CellValue.Num>().map { it.value }
        return when (name) {
            "DAVERAGE" -> if (nums.isEmpty()) CellValue.Err(CellErr.Err.DIV0) else CellValue.Num(normalizeNegZero(nums.sum() / nums.size))
            "DCOUNT" -> CellValue.Num(nums.size.toDouble())
            "DCOUNTA" -> CellValue.Num(fieldVals.count { it != CellValue.Empty && it !is CellValue.Err }.toDouble())
            "DGET" -> if (fieldVals.size != 1) CellValue.Err(CellErr.Err.NA) else fieldVals[0]
            "DMAX" -> if (nums.isEmpty()) CellValue.Num(0.0) else CellValue.Num(nums.maxOrNull()!!)
            "DMIN" -> if (nums.isEmpty()) CellValue.Num(0.0) else CellValue.Num(nums.minOrNull()!!)
            "DPRODUCT" -> if (nums.isEmpty()) CellValue.Num(0.0) else CellValue.Num(normalizeNegZero(nums.fold(1.0) { a, b -> a * b }))
            "DSTDEV" -> if (nums.size < 2) CellValue.Err(CellErr.Err.DIV0) else {
                val m = nums.sum() / nums.size
                CellValue.Num(normalizeNegZero(Math.sqrt(nums.sumOf { (it - m) * (it - m) } / (nums.size - 1))))
            }
            "DSTDEVP" -> if (nums.isEmpty()) CellValue.Num(0.0) else {
                val m = nums.sum() / nums.size
                CellValue.Num(normalizeNegZero(Math.sqrt(nums.sumOf { (it - m) * (it - m) } / nums.size)))
            }
            "DSUM" -> if (nums.isEmpty()) CellValue.Num(0.0) else CellValue.Num(normalizeNegZero(nums.sum()))
            "DVAR" -> if (nums.size < 2) CellValue.Err(CellErr.Err.DIV0) else {
                val m = nums.sum() / nums.size
                CellValue.Num(normalizeNegZero(nums.sumOf { (it - m) * (it - m) } / (nums.size - 1)))
            }
            "DVARP" -> if (nums.isEmpty()) CellValue.Num(0.0) else {
                val m = nums.sum() / nums.size
                CellValue.Num(normalizeNegZero(nums.sumOf { (it - m) * (it - m) } / nums.size))
            }
            else -> CellValue.Err(CellErr.Err.NAME)
        }
    }

    private fun findVectorMatchIndex(
        needle: CellValue,
        vec: List<CellValue>,
        matchMode: Int,
        searchMode: Int,
    ): Int? {
        val indices = if (searchMode == -1) vec.indices.reversed() else vec.indices
        for (idx in indices) {
            val cand = vec[idx]
            if (cand is CellValue.Err || cand == CellValue.Empty) continue
            if (compareSpreadsheetValues(needle, cand) == 0) return idx
        }
        if (matchMode == 0) return null
        var bestIdx: Int? = null
        var bestVal: CellValue? = null
        for (idx in indices) {
            val cand = vec[idx]
            if (cand is CellValue.Err || cand == CellValue.Empty) continue
            if (cand::class != needle::class) continue
            val cmp = compareSpreadsheetValues(cand, needle)
            if (matchMode == -1 && cmp < 0) {
                if (bestVal == null || compareSpreadsheetValues(cand, bestVal) > 0) {
                    bestVal = cand; bestIdx = idx
                }
            } else if (matchMode == 1 && cmp > 0) {
                if (bestVal == null || compareSpreadsheetValues(cand, bestVal) < 0) {
                    bestVal = cand; bestIdx = idx
                }
            }
        }
        return bestIdx
    }

    private fun evalXlookup(args: List<Expr>, env: Map<String, CellValue>): CellValue {
        if (args.size !in 3..6) return CellValue.Err(CellErr.Err.VALUE)
        val needle = evalExpr(args[0], env)
        if (needle is CellValue.Err) return needle
        val lookupVec = exprTo1DVector(args[1], env) ?: return CellValue.Err(CellErr.Err.VALUE)
        val returnVec = exprTo1DVector(args[2], env) ?: return CellValue.Err(CellErr.Err.VALUE)
        if (lookupVec.size != returnVec.size) return CellValue.Err(CellErr.Err.VALUE)
        val matchMode = if (args.size >= 5) {
            val m = evalScalarAsNum(evalExpr(args[4], env)); if (m is CellValue.Err) return m
            (m as CellValue.Num).value.toInt()
        } else 0
        val searchMode = if (args.size >= 6) {
            val s = evalScalarAsNum(evalExpr(args[5], env)); if (s is CellValue.Err) return s
            (s as CellValue.Num).value.toInt()
        } else 1
        if (matchMode !in setOf(0, -1, 1) || searchMode !in setOf(1, -1)) return CellValue.Err(CellErr.Err.VALUE)
        val hitIdx = findVectorMatchIndex(needle, lookupVec, matchMode, searchMode)
        if (hitIdx == null) {
            return if (args.size >= 4) evalExpr(args[3], env) else CellValue.Err(CellErr.Err.NA)
        }
        val found = returnVec[hitIdx]
        return if (found == CellValue.Empty) CellValue.Num(0.0) else found
    }

    private fun evalXmatch(args: List<Expr>, env: Map<String, CellValue>): CellValue {
        if (args.size !in 2..4) return CellValue.Err(CellErr.Err.VALUE)
        val needle = evalExpr(args[0], env)
        if (needle is CellValue.Err) return needle
        val lookupVec = exprTo1DVector(args[1], env) ?: return CellValue.Err(CellErr.Err.VALUE)
        val matchMode = if (args.size >= 3) {
            val m = evalScalarAsNum(evalExpr(args[2], env)); if (m is CellValue.Err) return m
            (m as CellValue.Num).value.toInt()
        } else 0
        val searchMode = if (args.size >= 4) {
            val s = evalScalarAsNum(evalExpr(args[3], env)); if (s is CellValue.Err) return s
            (s as CellValue.Num).value.toInt()
        } else 1
        if (matchMode !in setOf(0, -1, 1) || searchMode !in setOf(1, -1)) return CellValue.Err(CellErr.Err.VALUE)
        val hitIdx = findVectorMatchIndex(needle, lookupVec, matchMode, searchMode)
        return if (hitIdx == null) CellValue.Err(CellErr.Err.NA) else CellValue.Num((hitIdx + 1).toDouble())
    }

    private fun evalHlookup(args: List<Expr>, env: Map<String, CellValue>): CellValue {
        if (args.size !in 3..4) return CellValue.Err(CellErr.Err.VALUE)
        val needle = evalExpr(args[0], env)
        if (needle is CellValue.Err) return needle
        val table = exprToRange(args[1]) ?: return CellValue.Err(CellErr.Err.VALUE)
        val rowNum = evalScalarAsNum(evalExpr(args[2], env))
        if (rowNum is CellValue.Err) return rowNum
        val rowIdx = (rowNum as CellValue.Num).value.toInt()
        if (rowIdx < 1) return CellValue.Err(CellErr.Err.VALUE)
        if (rowIdx > table.height) return CellValue.Err(CellErr.Err.REF)
        val approx = if (args.size == 4) {
            val b = evalAsBool(evalExpr(args[3], env))
            if (b is CellValue.Err) return b
            (b as CellValue.Bool).value
        } else true
        require(!approx) { "HLOOKUP approximate range_lookup=TRUE is out of scope (pass FALSE/0 for exact match)" }
        for (c in table.top.col..table.bottom.col) {
            val keyCell = env[SheetRange.Cell(c, table.top.row).toA1()] ?: CellValue.Empty
            if (keyCell !is CellValue.Err && keyCell != CellValue.Empty && compareSpreadsheetValues(needle, keyCell) == 0) {
                val hit = env[SheetRange.Cell(c, table.top.row + rowIdx - 1).toA1()] ?: CellValue.Empty
                return if (hit == CellValue.Empty) CellValue.Num(0.0) else hit
            }
        }
        return CellValue.Err(CellErr.Err.NA)
    }

    private fun evalFinancialTvm(name: String, args: List<Expr>, env: Map<String, CellValue>): CellValue {
        if (args.size !in 3..5) return CellValue.Err(CellErr.Err.VALUE)
        val nums = DoubleArray(5)
        for (i in args.indices) {
            val v = evalScalarAsNum(evalExpr(args[i], env))
            if (v is CellValue.Err) return v
            nums[i] = (v as CellValue.Num).value
        }
        val rate = nums[0]
        val nper = nums[1]
        val a2 = nums[2]
        val a3 = if (args.size >= 4) nums[3] else 0.0
        val type = if (args.size >= 5) (if (nums[4] != 0.0) 1.0 else 0.0) else 0.0
        if (nper <= 0.0 && name == "PMT") return CellValue.Err(CellErr.Err.NUM)
        val res = when (name) {
            "PMT" -> {
                val pv = a2; val fv = a3
                if (abs(rate) < 1e-12) -(pv + fv) / nper
                else {
                    val f = (1.0 + rate).pow(nper)
                    -rate * (pv * f + fv) / ((1.0 + rate * type) * (f - 1.0))
                }
            }
            "FV" -> {
                val pmt = a2; val pv = a3
                if (abs(rate) < 1e-12) -(pv + pmt * nper)
                else {
                    val f = (1.0 + rate).pow(nper)
                    -(pv * f + pmt * (1.0 + rate * type) * (f - 1.0) / rate)
                }
            }
            else -> { // PV
                val pmt = a2; val fv = a3
                if (abs(rate) < 1e-12) -(fv + pmt * nper)
                else {
                    val f = (1.0 + rate).pow(nper)
                    -(fv + pmt * (1.0 + rate * type) * (f - 1.0) / rate) / f
                }
            }
        }
        return if (!res.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(res))
    }

    private fun matchesCriteria(cell: CellValue, crit: CellValue): Boolean {
        if (cell is CellValue.Err) return false
        if (crit is CellValue.Num || crit is CellValue.Bool) {
            return cell != CellValue.Empty && compareSpreadsheetValues(cell, crit) == 0
        }
        val spec = crit.displayText()
        val opLen = when {
            spec.startsWith(">=") || spec.startsWith("<=") || spec.startsWith("<>") -> 2
            spec.startsWith(">") || spec.startsWith("<") || spec.startsWith("=") -> 1
            else -> 0
        }
        val op = if (opLen > 0) spec.substring(0, opLen) else "="
        val rhsText = spec.substring(opLen)
        if (rhsText.isEmpty() && op == "=") return cell == CellValue.Empty || (cell is CellValue.Text && cell.value.isEmpty())
        val rhsNum = rhsText.trim().toDoubleOrNull()?.takeIf { it.isFinite() }
        if (rhsNum != null && cell is CellValue.Num) {
            val cmp = cell.value.compareTo(rhsNum)
            return when (op) {
                "=" -> cmp == 0
                "<>" -> cmp != 0
                ">" -> cmp > 0
                ">=" -> cmp >= 0
                "<" -> cmp < 0
                "<=" -> cmp <= 0
                else -> false
            }
        }
        if (op in setOf(">", ">=", "<", "<=") && rhsNum != null) return false
        val cellStr = if (cell == CellValue.Empty) "" else cell.displayText()
        // Text criteria use spreadsheet wildcards; escaped tildes match literally.
        if ((op == "=" || op == "<>") && (rhsText.contains('*') || rhsText.contains('?'))) {
            val regex = try {
                Regex(wildcardToRegex(rhsText), RegexOption.IGNORE_CASE)
            } catch (e: IllegalArgumentException) {
                return false
            }
            val hit = regex.matches(cellStr)
            return if (op == "=") hit else !hit
        }
        val cmpStr = cellStr.lowercase().compareTo(rhsText.lowercase())
        return when (op) {
            "=" -> cmpStr == 0
            "<>" -> cmpStr != 0
            ">" -> cmpStr > 0
            ">=" -> cmpStr >= 0
            "<" -> cmpStr < 0
            "<=" -> cmpStr <= 0
            else -> false
        }
    }

    // ---- Tokenizer & Recursive Descent Parser ------------------------------

    /**
     * R116: circular and hyperbolic trigonometry plus `PI()`.
     *
     * These primitives were already used *inside* this engine — `SEC`/`CSC`/`COT` and `SECH`/`CSCH`/`COTH` call
     * `cos`/`sin`/`tan`/`cosh`/`sinh` directly — but a formula could not reach them: a sheet could compute `SEC(x)`
     * and not `COS(x)`, or `SQRTPI(x)` and not `PI()`. Domains follow the documented spreadsheet behaviour rather than
     * the host library's: `ASIN`/`ACOS` outside [-1, 1], `ACOSH` below 1 and `ATANH` at or beyond ±1 are `#NUM!`,
     * `ATAN2(0, 0)` is `#DIV/0!`, a non-finite result is `#NUM!`, and a wrong argument count is `#VALUE!`.
     * `ATAN2(x_num, y_num)` keeps the spreadsheet argument order, i.e. atan2(y_num, x_num) mathematically.
     */
    private fun evalR116TrigFunction(name: String, args: List<Expr>, env: Map<String, CellValue>): CellValue {
        if (name == "PI") {
            if (args.isNotEmpty()) return CellValue.Err(CellErr.Err.VALUE)
            return CellValue.Num(Math.PI)
        }
        val arity = if (name == "ATAN2") 2 else 1
        if (args.size != arity) return CellValue.Err(CellErr.Err.VALUE)
        for (i in 0 until arity) {
            val raw = evalExpr(args[i], env)
            if (raw is CellValue.Err) return raw
        }
        fun num(idx: Int): Double? = (evalScalarAsNum(evalExpr(args[idx], env)) as? CellValue.Num)?.value
        val x = num(0) ?: return CellValue.Err(CellErr.Err.VALUE)
        val v = when (name) {
            "SIN" -> kotlin.math.sin(x)
            "COS" -> kotlin.math.cos(x)
            "TAN" -> kotlin.math.tan(x)
            "ASIN" -> { if (x < -1.0 || x > 1.0) return CellValue.Err(CellErr.Err.NUM); kotlin.math.asin(x) }
            "ACOS" -> { if (x < -1.0 || x > 1.0) return CellValue.Err(CellErr.Err.NUM); kotlin.math.acos(x) }
            "ATAN" -> kotlin.math.atan(x)
            "ATAN2" -> {
                val y = num(1) ?: return CellValue.Err(CellErr.Err.VALUE)
                if (x == 0.0 && y == 0.0) return CellValue.Err(CellErr.Err.DIV0)
                kotlin.math.atan2(y, x)
            }
            "SINH" -> kotlin.math.sinh(x)
            "COSH" -> kotlin.math.cosh(x)
            "TANH" -> kotlin.math.tanh(x)
            "ASINH" -> kotlin.math.asinh(x)
            "ACOSH" -> { if (x < 1.0) return CellValue.Err(CellErr.Err.NUM); kotlin.math.acosh(x) }
            "ATANH" -> { if (x <= -1.0 || x >= 1.0) return CellValue.Err(CellErr.Err.NUM); kotlin.math.atanh(x) }
            else -> return CellValue.Err(CellErr.Err.NAME)
        }
        return if (v.isFinite()) CellValue.Num(normalizeNegZero(v)) else CellValue.Err(CellErr.Err.NUM)
    }

    private class Parser(private val src: String) {
        private var pos = 0
        private var depth = 0

        fun parseFull(): Expr {
            val expr = parseComparison()
            skipWs()
            require(pos == src.length) { "unexpected trailing formula text at $pos: '${src.substring(pos)}'" }
            return expr
        }

        private fun enter(): Int {
            depth++
            require(depth <= MAX_AST_DEPTH) { "formula nesting exceeds $MAX_AST_DEPTH" }
            return depth
        }
        private fun leave() { depth-- }

        private fun skipWs() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        private fun parseComparison(): Expr {
            enter()
            try {
                var left = parseConcat()
                while (true) {
                    skipWs()
                    val op = when {
                        src.startsWith("<>", pos) -> "<>"
                        src.startsWith("<=", pos) -> "<="
                        src.startsWith(">=", pos) -> ">="
                        pos < src.length && (src[pos] == '=' || src[pos] == '<' || src[pos] == '>') -> src[pos].toString()
                        else -> break
                    }
                    pos += op.length
                    left = Expr.Binary(op, left, parseConcat())
                }
                return left
            } finally {
                leave()
            }
        }

        private fun parseConcat(): Expr {
            var left = parseAddSub()
            while (true) {
                skipWs()
                if (pos < src.length && src[pos] == '&') {
                    pos++
                    left = Expr.Binary("&", left, parseAddSub())
                } else break
            }
            return left
        }

        private fun parseAddSub(): Expr {
            var left = parseMulDiv()
            while (true) {
                skipWs()
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) {
                    val op = src[pos++].toString()
                    left = Expr.Binary(op, left, parseMulDiv())
                } else break
            }
            return left
        }

        private fun parseMulDiv(): Expr {
            var left = parsePow()
            while (true) {
                skipWs()
                if (pos < src.length && (src[pos] == '*' || src[pos] == '/')) {
                    val op = src[pos++].toString()
                    left = Expr.Binary(op, left, parsePow())
                } else break
            }
            return left
        }

        private fun parsePow(): Expr {
            var left = parseUnary()
            while (true) {
                skipWs()
                if (pos < src.length && src[pos] == '^') {
                    pos++
                    left = Expr.Binary("^", left, parseUnary())
                } else break
            }
            return left
        }

        private fun parseUnary(): Expr {
            skipWs()
            if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) {
                val op = src[pos++]
                enter()
                try {
                    return Expr.Unary(op, parseUnary())
                } finally {
                    leave()
                }
            }
            var atom = parseAtom()
            while (true) {
                skipWs()
                if (pos < src.length && src[pos] == '%') {
                    pos++
                    atom = Expr.Percent(atom)
                } else if (pos < src.length && src[pos] == '(') {
                    atom = Expr.Invoke(atom, parseArgList("invocation"))
                } else break
            }
            return atom
        }

        private fun parseAtom(): Expr {
            skipWs()
            require(pos < src.length) { "unexpected end of formula" }
            val c = src[pos]
            return when {
                c == '(' -> {
                    pos++
                    enter()
                    val inner = try { parseComparison() } finally { leave() }
                    skipWs()
                    require(pos < src.length && src[pos] == ')') { "missing ')' at $pos" }
                    pos++
                    inner
                }
                c == '"' -> parseString()
                c == '{' -> parseArrayLiteral()
                c == '#' -> parseErrorLiteral()
                c.isDigit() || c == '.' -> parseNumber()
                c.isLetter() || c == '$' || c == '_' -> parseIdentOrRef()
                else -> throw IllegalArgumentException("unexpected character '$c' at $pos")
            }
        }

        private fun parseArrayLiteral(): Expr {
            pos++ // '{'
            enter()
            try {
                val rows = ArrayList<List<Expr>>()
                var curRow = ArrayList<Expr>()
                skipWs()
                require(pos < src.length && src[pos] != '}') { "empty array literal '{}' refused" }
                while (true) {
                    curRow.add(parseComparison())
                    skipWs()
                    require(pos < src.length) { "unterminated array literal" }
                    when (src[pos]) {
                        ',' -> {
                            pos++
                            skipWs()
                        }
                        ';' -> {
                            rows.add(curRow)
                            curRow = ArrayList()
                            pos++
                            skipWs()
                        }
                        '}' -> {
                            rows.add(curRow)
                            pos++
                            val w = rows[0].size
                            require(w > 0 && rows.all { it.size == w }) {
                                "ragged array literal rows (${rows.map { it.size }}) refused"
                            }
                            return Expr.ArrayLit(rows)
                        }
                        else -> throw IllegalArgumentException("unexpected '${src[pos]}' inside array literal at $pos")
                    }
                }
            } finally {
                leave()
            }
        }

        private fun parseString(): Expr {
            pos++ // skip opening '"'
            val sb = StringBuilder()
            while (pos < src.length) {
                if (src[pos] == '"') {
                    if (pos + 1 < src.length && src[pos + 1] == '"') {
                        sb.append('"')
                        pos += 2
                    } else {
                        pos++
                        return Expr.StrLit(sb.toString())
                    }
                } else {
                    sb.append(src[pos++])
                }
            }
            throw IllegalArgumentException("unterminated string literal")
        }

        private fun parseErrorLiteral(): Expr {
            val start = pos
            pos++ // '#'
            while (pos < src.length && (src[pos].isLetterOrDigit() || src[pos] == '/')) pos++
            if (pos < src.length && (src[pos] == '!' || src[pos] == '?')) pos++
            val token = src.substring(start, pos).uppercase()
            return Expr.ErrLit(CellErr.parse(token))
        }

        private fun parseNumber(): Expr {
            val start = pos
            while (pos < src.length && src[pos].isDigit()) pos++
            if (pos < src.length && src[pos] == '.') {
                pos++
                while (pos < src.length && src[pos].isDigit()) pos++
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                val expStart = pos
                while (pos < src.length && src[pos].isDigit()) pos++
                require(pos > expStart) { "malformed exponent at $start" }
            }
            val v = src.substring(start, pos).toDoubleOrNull()
                ?: throw IllegalArgumentException("malformed numeric literal '${src.substring(start, pos)}'")
            require(v.isFinite()) { "numeric literal overflow" }
            return Expr.NumLit(v)
        }

        private fun parseArgList(label: String): List<Expr> {
            pos++ // '('
            val args = ArrayList<Expr>()
            skipWs()
            if (pos < src.length && src[pos] != ')') {
                while (true) {
                    skipWs()
                    if (pos < src.length && (src[pos] == ',' || src[pos] == ')')) {
                        args.add(Expr.OmittedArg)
                    } else {
                        args.add(parseComparison())
                    }
                    skipWs()
                    if (pos < src.length && src[pos] == ',') {
                        pos++
                        continue
                    }
                    break
                }
            }
            require(pos < src.length && src[pos] == ')') { "unclosed function call '$label('" }
            pos++
            return args
        }

        private fun parseIdentOrRef(): Expr {
            val start = pos
            while (pos < src.length && (src[pos].isLetterOrDigit() || src[pos] in "\$_.:!")) pos++
            val raw = src.substring(start, pos)
            require('!' !in raw) { "multi-sheet reference '$raw' is out of scope" }
            skipWs()
            if (pos < src.length && src[pos] == '(') {
                return Expr.Call(raw, parseArgList(raw))
            }
            val upper = raw.uppercase()
            if (upper == "TRUE") return Expr.BoolLit(true)
            if (upper == "FALSE") return Expr.BoolLit(false)
            val stripped = upper.replace("$", "")
            return if (':' in stripped) {
                Expr.RangeRef(SheetRange.parse(stripped))
            } else {
                val cell = if (!upper.startsWith("_XLPM.") && '_' !in stripped && '.' !in stripped) {
                    runCatching { SheetRange.parseCell(stripped).toA1() }.getOrNull()
                } else null
                if (cell != null) Expr.CellRef(cell) else Expr.SymbolRef(upper)
            }
        }
    }

    private fun lanczosLnGamma(z: Double): Double {
        val g = 7.0
        val p = doubleArrayOf(
            0.99999999999980993, 676.5203681218851, -1259.1392167224028,
            771.32342877765313, -176.61502916214059, 12.507343278686905,
            -0.13857109526572012, 9.9843695780195716e-6, 1.5056327351493116e-7,
        )
        if (z < 0.5) return ln(Math.PI / kotlin.math.sin(Math.PI * z)) - lanczosLnGamma(1.0 - z)
        val zm1 = z - 1.0
        var x = p[0]
        for (i in 1 until p.size) x += p[i] / (zm1 + i.toDouble())
        val t = zm1 + g + 0.5
        return 0.5 * ln(2.0 * Math.PI) + (zm1 + 0.5) * ln(t) - t + ln(x)
    }

    private fun regGammaLowerP(a: Double, x: Double): Double {
        if (x <= 0.0) return 0.0
        if (x < a + 1.0) {
            var ap = a
            var sum = 1.0 / a
            var del = sum
            repeat(200) {
                ap += 1.0
                del *= x / ap
                sum += del
                if (abs(del) < abs(sum) * 1e-14) return sum * exp(-x + a * ln(x) - lanczosLnGamma(a))
            }
            return sum * exp(-x + a * ln(x) - lanczosLnGamma(a))
        } else {
            var b = x + 1.0 - a
            var c = 1.0 / 1e-30
            var d = 1.0 / b
            var h = d
            for (i in 1..200) {
                val an = -i * (i - a)
                b += 2.0
                d = an * d + b
                if (abs(d) < 1e-30) d = 1e-30
                c = b + an / c
                if (abs(c) < 1e-30) c = 1e-30
                d = 1.0 / d
                val del = d * c
                h *= del
                if (abs(del - 1.0) < 1e-14) break
            }
            val q = exp(-x + a * ln(x) - lanczosLnGamma(a)) * h
            return (1.0 - q).coerceIn(0.0, 1.0)
        }
    }

    private fun besselSeries(x: Double, n: Int, modified: Boolean): Double {
        val half = x / 2.0
        var term = 1.0
        for (k in 1..n) term *= half / k.toDouble()
        var sum = term
        val halfSq = half * half
        for (m in 1..80) {
            val factor = halfSq / (m.toDouble() * (m + n).toDouble())
            term *= if (modified) factor else -factor
            sum += term
            if (abs(term) <= abs(sum) * 1e-15) break
        }
        return sum
    }

    // R178 clean-room evaluation of DLMF 10.32.9, 10.9.2 and 10.17.3/4.
    // Only orders 0/1 are integrated; stable forward recurrence supplies higher integer orders.
    // No factorial arrays, unbounded order loops, or summation of a divergent asymptotic tail.
    private const val BESSEL_GAMMA = 0.577215664901532860606512090082402431

    /** Composite Gauss-Legendre integration, 16 points/panel. Fixed work, no recursion. */
    private fun besselIntegral(end: Double, panels: Int, f: (Double) -> Double): Double {
        val nodes = doubleArrayOf(.09501250983763744, .2816035507792589, .4580167776572274,
            .6178762444026438, .755404408355003, .8656312023878318, .9445750230732326, .9894009349916499)
        val weights = doubleArrayOf(.1894506104550685, .1826034150449236, .1691565193950025,
            .1495959888165767, .1246289712555339, .09515851168249278, .06225352393864789, .027152459411754095)
        val half = end / (2.0 * panels)
        var total = 0.0
        for (panel in 0 until panels) {
            val mid = (2 * panel + 1) * half
            for (j in nodes.indices) total += half * weights[j] * (f(mid - half * nodes[j]) + f(mid + half * nodes[j]))
        }
        return total
    }

    private fun besskBase(x: Double, n: Int): Double {
        if (x <= 1.0) {
            val q = x * x / 4.0
            var term = 1.0
            var h = 0.0
            var series = 0.0
            var derivative = 0.0
            for (k in 1..100) {
                term *= q / (k.toDouble() * k)
                h += 1.0 / k
                series += h * term
                derivative += h * term * (2.0 * k / x)
                if (term < 1e-18) break
            }
            val log = ln(x) - ln(2.0) + BESSEL_GAMMA
            return if (n == 0) -log * besselSeries(x, 0, true) + series
                else besselSeries(x, 0, true) / x + log * besselSeries(x, 1, true) - derivative
        }
        // u=sqrt(x)*t prevents a vanishingly narrow peak at large x. Tail exponent >=60.
        val root = sqrt(x)
        val end = root * kotlin.math.acosh(1.0 + 60.0 / x)
        return 1.0 / root * besselIntegral(end, 24) { u ->
            val t = u / root
            val sh = kotlin.math.sinh(t / 2.0)
            exp(-2.0 * x * sh * sh) * if (n == 0) 1.0 else kotlin.math.cosh(t)
        }
    }

    private fun bessk(x: Double, n: Int): Double {
        // At x>10000 even n=1000 is below binary64 underflow. Below that, retain
        // exp(x)-scaled bases so high-order recurrence can recover a representable result.
        if (x > 10000.0) return 0.0
        var logScale = if (x > 1.0) -x else 0.0
        var a = besskBase(x, 0)
        if (n == 0) return a * exp(logScale)
        var b = besskBase(x, 1)
        for (i in 1 until n) {
            val next = a + (2.0 * i / x) * b
            a = b; b = next
            if (!b.isFinite()) break
            if (x > 1.0 && b > 1e150) {
                a /= 1e150; b /= 1e150; logScale += ln(1e150)
            }
        }
        return if (x <= 1.0) b else exp(ln(b) + logScale)
    }

    private fun bessyBase(x: Double, n: Int): Double {
        if (x <= 8.0) {
            val half = x / 2.0
            var term = if (n == 0) 1.0 else half
            var hk = 0.0
            var hnk = n.toDouble()
            var sum = term * (hk + hnk - 2.0 * BESSEL_GAMMA)
            for (k in 1..100) {
                term *= -half * half / (k.toDouble() * (k + n))
                hk += 1.0 / k; hnk += 1.0 / (k + n)
                val add = term * (hk + hnk - 2.0 * BESSEL_GAMMA)
                sum += add
                if (abs(add) < 1e-18 && k > 12) break
            }
            return 2.0 / PI * (ln(x) - ln(2.0)) * besselSeries(x, n, false) - sum / PI -
                if (n == 1) 2.0 / (PI * x) else 0.0
        }
        if (x < 32.0) {
            val oscillatory = besselIntegral(PI, 24) { t -> sin(x * sin(t) - n * t) }
            val tail = besselIntegral(kotlin.math.asinh(60.0 / x), 24) { t ->
                exp(-x * kotlin.math.sinh(t)) * (exp(n * t) + (if (n == 0) 1.0 else -1.0) * exp(-n * t))
            }
            return (oscillatory - tail) / PI
        }
        var even = 1.0
        var odd = 0.0
        var term = 1.0
        for (k in 1..100) {
            val next = term * (4.0 * n * n - (2.0 * k - 1.0).pow(2)) / (8.0 * k * x)
            if (abs(next) > abs(term)) break // stop BEFORE adding the divergent tail
            term = next
            val signed = if ((k / 2) % 2 == 0) term else -term
            if (k % 2 == 0) even += signed else odd += signed
            if (abs(term) < 1e-18) break
        }
        // Avoid subtracting pi/4 from a large argument; rotate sin(x),cos(x) instead.
        val s = (sin(x) - cos(x)) / sqrt(2.0)
        val c = (sin(x) + cos(x)) / sqrt(2.0)
        return sqrt(2.0 / (PI * x)) * if (n == 0) s * even + c * odd else -c * even + s * odd
    }

    private fun bessy(x: Double, n: Int): Double {
        var a = bessyBase(x, 0)
        if (n == 0) return a
        var b = bessyBase(x, 1)
        for (i in 1 until n) {
            val next = (2.0 * i / x) * b - a
            a = b; b = next
            if (!b.isFinite()) break
        }
        return b
    }

    // R122: `PHI` — standard normal probability density: exp(-x^2/2) / sqrt(2*pi).
    private fun phi(x: Double): Double = exp(-(x * x) / 2.0) / sqrt(2.0 * PI)

    // R122: `DELTA` — 1 if a == b else 0 (IEEE 754 equality).
    private fun delta(a: Double, b: Double): Double = if (a == b) 1.0 else 0.0

    // R122: `GESTEP` — 1 if x >= step else 0; step defaults to 0.
    private fun gestep(x: Double, step: Double = 0.0): Double = if (x >= step) 1.0 else 0.0

    /** R180: public typed statistical boundary, separate from numerical kernels.
     * Shape/errors checked before indexing. Independent samples are never zipped/truncated.
     */
    private fun evalStatisticalTest(name: String, args: List<Expr>, env: Map<String, CellValue>): CellValue {
        fun error(e: CellErr.Err) = CellValue.Err(e)
        fun probability(p: Double): CellValue = if (p.isFinite() && p in 0.0..1.0) CellValue.Num(normalizeNegZero(p)) else error(CellErr.Err.NUM)
        val arity = when (name) { "SKEW.P" -> 1..254; "Z.TEST" -> 2..3; "T.TEST" -> 4..4; else -> 2..2 }
        if (args.size !in arity) return error(CellErr.Err.VALUE)
        if (name == "SKEW.P") {
            val result = collectNumericAggregate(args, env)
            result.exceptionOrNull()?.let { return error((it as CellErrorSignal).err) }
            val nums = result.getOrThrow()
            if (nums.size < 3 || nums.distinct().size == 1) return error(CellErr.Err.DIV0)
            val value = skewP(nums)
            return if (value.isFinite()) CellValue.Num(normalizeNegZero(value)) else error(CellErr.Err.NUM)
        }
        fun grid(i: Int) = exprTo2DGrid(args[i], env) ?: emptyList()
        val a = grid(0)
        a.flatten().filterIsInstance<CellValue.Err>().firstOrNull()?.let { return it }
        if (name == "CHISQ.TEST") {
            val b = grid(1)
            b.flatten().filterIsInstance<CellValue.Err>().firstOrNull()?.let { return it }
            if (a.isEmpty() || a.first().isEmpty() || a.size != b.size || a.indices.any { a[it].size != b[it].size }) return error(CellErr.Err.NA)
            if ((a + b).flatten().any { it !is CellValue.Num }) return error(CellErr.Err.VALUE)
            val actual = a.map { row -> row.map { (it as CellValue.Num).value } }
            val expected = b.map { row -> row.map { (it as CellValue.Num).value } }
            if (actual.flatten().any { it < 0.0 } || expected.flatten().any { it < 0.0 }) return error(CellErr.Err.NUM)
            if (expected.flatten().any { it == 0.0 }) return error(CellErr.Err.DIV0)
            if (a.size * a.first().size < 2) return error(CellErr.Err.NA)
            return probability(chisqTest(actual, expected))
        }
        val xs = a.flatten().filterIsInstance<CellValue.Num>().map { it.value }
        if (name == "Z.TEST") {
            val mu = evalScalarAsNum(evalExpr(args[1], env)); if (mu is CellValue.Err) return mu
            val sigma = if (args.size == 3 && args[2] != Expr.OmittedArg) {
                val value = evalScalarAsNum(evalExpr(args[2], env)); if (value is CellValue.Err) return value
                (value as CellValue.Num).value
            } else null
            if (sigma != null && sigma <= 0.0) return error(CellErr.Err.NUM)
            if (xs.isEmpty()) return error(CellErr.Err.NA)
            if (sigma == null && (xs.size < 2 || xs.distinct().size == 1)) return error(CellErr.Err.DIV0)
            return probability(zTest(xs, (mu as CellValue.Num).value, sigma))
        }
        val b = grid(1)
        b.flatten().filterIsInstance<CellValue.Err>().firstOrNull()?.let { return it }
        val ys = b.flatten().filterIsInstance<CellValue.Num>().map { it.value }
        if (name == "F.TEST") {
            if (xs.size < 2 || ys.size < 2 || xs.distinct().size == 1 || ys.distinct().size == 1) return error(CellErr.Err.DIV0)
            return probability(fTest(xs, ys))
        }
        val tv = evalScalarAsNum(evalExpr(args[2], env)); if (tv is CellValue.Err) return tv
        val kind = evalScalarAsNum(evalExpr(args[3], env)); if (kind is CellValue.Err) return kind
        val tails = (tv as CellValue.Num).value.toInt()
        val type = (kind as CellValue.Num).value.toInt()
        if (tails !in 1..2 || type !in 1..3) return error(CellErr.Err.NUM)
        val pairedX: List<Double>
        val pairedY: List<Double>
        if (type == 1) {
            val af = a.flatten(); val bf = b.flatten()
            if (af.size != bf.size) return error(CellErr.Err.NA)
            val pairs = af.zip(bf).filter { it.first is CellValue.Num && it.second is CellValue.Num }
            pairedX = pairs.map { (it.first as CellValue.Num).value }
            pairedY = pairs.map { (it.second as CellValue.Num).value }
        } else { pairedX = xs; pairedY = ys }
        if (pairedX.size < 2 || pairedY.size < 2) return error(CellErr.Err.DIV0)
        val p = tTest(pairedX, pairedY, tails.toDouble(), type.toDouble())
        return if (p.isNaN()) error(CellErr.Err.DIV0) else probability(p)
    }

    // R123: Statistical test functions.

    // CHISQ.TEST(actual, expected) — chi-square test of independence.
    // χ² = Σ((a−e)²/e), df = (rows−1)(cols−1), p = CHISQ.DIST.RT(χ², df).
    private fun chisqTest(actual: List<List<Double>>, expected: List<List<Double>>): Double {
        val rows = actual.size
        val cols = actual[0].size
        var chi2 = 0.0
        for (i in actual.indices) {
            for (j in actual[i].indices) {
                val e = expected[i][j]
                if (e <= 0.0) return Double.NaN
                val d = actual[i][j] - e
                chi2 += d * d / e
            }
        }
        val df = if (rows == 1 || cols == 1) rows * cols - 1 else (rows - 1) * (cols - 1)
        return statGammaUpperQ(df / 2.0, chi2 / 2.0)
    }

    // F.TEST(array1, array2) — two-sample F test for equal variances.
    // F = larger_variance / smaller_variance, p = 2 * F.DIST.RT(F, n1−1, n2−1).
    private fun fTest(xs: List<Double>, ys: List<Double>): Double {
        fun logVariance(values: List<Double>): Double {
            val scale = values.maxOf { abs(it) }
            val centered = values.map { statDifference(it, values.first(), scale) }
            val mean = centered.average()
            val variance = centered.sumOf { (it - mean) * (it - mean) } / (values.size - 1)
            return 2.0 * ln(scale) + ln(variance)
        }
        val vx = logVariance(xs); val vy = logVariance(ys)
        if (!vx.isFinite() || !vy.isFinite()) return Double.NaN
        val dx = (xs.size - 1).toDouble(); val dy = (ys.size - 1).toDouble()
        // Separate sample scales and log ratios preserve finite/extreme variance contrasts.
        val logRatio = ln(dx) + vx - ln(dy) - vy
        val small = exp(-abs(logRatio))
        val lowerX = if (logRatio >= 0.0) 1.0 / (1.0 + small) else small / (1.0 + small)
        val upperX = if (logRatio >= 0.0) small / (1.0 + small) else 1.0 / (1.0 + small)
        // Compute both tails directly: unequal degrees can put F=1 away from the median.
        val lower = incompleteBetaContinuedFraction(dx / 2.0, dy / 2.0, lowerX)
        val upper = incompleteBetaContinuedFraction(dy / 2.0, dx / 2.0, upperX)
        return (2.0 * minOf(lower, upper)).coerceIn(0.0, 1.0)
    }

    private fun statDifference(x: Double, origin: Double, scale: Double): Double {
        val delta = x - origin
        return if (delta.isFinite()) delta / scale else x / scale - origin / scale
    }

    /** Direct regularized upper gamma tail avoids 1-P cancellation in tiny p-values. */
    private fun statGammaUpperQ(a: Double, x: Double): Double {
        if (x == Double.POSITIVE_INFINITY) return 0.0
        if (x <= 0.0) return 1.0
        if (x < a + 1.0) return (1.0 - regGammaLowerP(a, x)).coerceIn(0.0, 1.0)
        var b = x + 1.0 - a
        var c = 1e300
        var d = 1.0 / b
        var h = d
        for (i in 1..1000) {
            val an = -i * (i - a)
            b += 2.0
            d = an * d + b; if (abs(d) < 1e-300) d = 1e-300
            c = b + an / c; if (abs(c) < 1e-300) c = 1e-300
            d = 1.0 / d
            val factor = d * c
            h *= factor
            if (abs(factor - 1.0) < 2e-15) return (exp(-x + a * ln(x) - lanczosLnGamma(a)) * h).coerceIn(0.0, 1.0)
        }
        return Double.NaN // No unverified convergence fallback.
    }

    // Z.TEST(array, x, [sigma]) — one-sample Z test.
    // z = (x̄ − μ) / (σ/√n), p = NORM.S.DIST(−z, TRUE).
    private fun zTest(xs: List<Double>, mu: Double, sigma: Double?): Double {
        val scale = maxOf(xs.maxOf { abs(it) }, abs(mu), sigma ?: 0.0).let { if (it == 0.0) 1.0 else it }
        val centered = xs.map { statDifference(it, mu, scale) }
        val mean = centered.average()
        val sd = if (sigma != null) sigma / scale else {
            val origin = xs.first()
            val offsets = xs.map { statDifference(it, origin, scale) }
            val average = offsets.average()
            sqrt(offsets.sumOf { (it - average) * (it - average) } / (xs.size - 1))
        }
        if (mean == 0.0) return 0.5
        val z = mean / (sd / sqrt(xs.size.toDouble()))
        if (z.isNaN()) return Double.NaN
        val tail = 0.5 * statGammaUpperQ(0.5, z * z / 2.0)
        return if (z >= 0.0) tail else 1.0 - tail
    }

    // T.TEST(array1, array2, tails, type) — Student's t test.
    // type = 1 paired, 2 two-sample equal variance, 3 two-sample unequal variance.
    private fun tTest(rawX: List<Double>, rawY: List<Double>, tails: Double, type: Double): Double {
        val scale = (rawX + rawY).maxOf { abs(it) }.let { if (it == 0.0) 1.0 else it }
        val origin = rawX.first()
        val xs = rawX.map { statDifference(it, origin, scale) }
        val ys = rawY.map { statDifference(it, origin, scale) }
        val nx = xs.size
        val ny = ys.size
        when {
            tails != 1.0 && tails != 2.0 -> return Double.NaN
            type != 1.0 && type != 2.0 && type != 3.0 -> return Double.NaN
        }
        val t: Double
        val df: Double
        if (type == 1.0) {
            // Paired
            if (nx != ny) return Double.NaN
            val differences = rawX.indices.map { statDifference(rawX[it], rawY[it], scale) }
            val md = differences.average()
            var ss = 0.0
            for (difference in differences) ss += (difference - md) * (difference - md)
            val sdDiff = sqrt(ss / (nx - 1))
            if (sdDiff == 0.0) return Double.NaN
            t = md / (sdDiff / sqrt(nx.toDouble()))
            df = (nx - 1).toDouble()
        } else {
            val mx = xs.average(); val my = ys.average()
            var vx = 0.0; var vy = 0.0
            for (x in xs) vx += (x - mx) * (x - mx)
            for (y in ys) vy += (y - my) * (y - my)
            vx /= (nx - 1); vy /= (ny - 1)
            if (type == 2.0) {
                // Equal variance (pooled)
                val sp2 = ((nx - 1) * vx + (ny - 1) * vy) / (nx + ny - 2)
                if (sp2 == 0.0) return Double.NaN
                t = (mx - my) / sqrt(sp2 * (1.0 / nx + 1.0 / ny))
                df = (nx + ny - 2).toDouble()
            } else {
                // Unequal variance (Welch)
                if (vx == 0.0 && vy == 0.0) return Double.NaN
                val num = vx / nx + vy / ny
                t = (mx - my) / sqrt(num)
                df = num * num / ((vx / nx) * (vx / nx) / (nx - 1) + (vy / ny) * (vy / ny) / (ny - 1))
            }
        }
        if (t.isNaN() || df <= 0.0) return Double.NaN
        val absT = abs(t)
        // p = TDIST.2T(absT, df) for tails=2, TDIST.RT(absT, df) for tails=1
        // Use the t-distribution tail via incomplete beta
        // T.DIST.RT(t, df) = 0.5 * incompleteBeta(df/2, 0.5, df/(df+t²))
        val ib = incompleteBetaContinuedFraction(df / 2.0, 0.5, df / (df + absT * absT))
        val rt = 0.5 * ib
        return if (tails == 2.0) (2.0 * rt).coerceAtMost(1.0) else rt
    }

    // SKEW.P(number1, ...) — population skewness.
    private fun skewP(nums: List<Double>): Double {
        val scale = nums.maxOf { abs(it) }.let { if (it == 0.0) 1.0 else it }
        val offsets = nums.map { statDifference(it, nums.first(), scale) }
        val mean = offsets.average()
        val sigma = sqrt(offsets.sumOf { (it - mean) * (it - mean) } / nums.size)
        if (sigma == 0.0) return Double.NaN
        return offsets.sumOf { ((it - mean) / sigma).pow(3) } / nums.size
    }

    // R124: Distribution functions.

    // NORM.S.DIST(x, cumulative) — standard normal distribution.
    // cumulative=true: 0.5 * (1 + erf(x / sqrt(2))); cumulative=false: phi(x).
    private fun normSDist(x: Double, cumulative: Boolean): Double =
        if (cumulative) 0.5 * (1.0 + erfApprox(x / sqrt(2.0))) else phi(x)

    // NORM.S.INV(probability) — inverse standard normal CDF (Acklam's algorithm).
    private fun normSInv(p: Double): Double {
        if (p <= 0.0 || p >= 1.0) return Double.NaN
        val a1 = -39.69683028665376; val a2 = 220.9460984245205; val a3 = -275.9285104469687
        val a4 = 138.3577518672690; val a5 = -30.66479806614716; val a6 = 2.506628277459239
        val b1 = -54.47609879822406; val b2 = 161.5858368580409; val b3 = -155.6989798598866
        val b4 = 66.80131188771972; val b5 = -13.28068155288572
        val c1 = -7.784894002430293e-03; val c2 = -3.223964580411365e-01
        val c3 = -2.400758277161838; val c4 = -2.549732539343734; val c5 = 4.374664141464968
        val c6 = 2.938163982698783
        val d1 = 7.784695709041462e-03; val d2 = 3.224671290700398e-01
        val d3 = 2.445134137142996; val d4 = 3.754408661907416
        val plow = 0.02425; val phigh = 1.0 - plow
        return when {
            p < plow -> {
                val q = sqrt(-2.0 * ln(p))
                val num = ((((c1 * q + c2) * q + c3) * q + c4) * q + c5) * q + c6
                val den = ((((d1 * q + d2) * q + d3) * q + d4) * q + 1.0)
                num / den
            }
            p <= phigh -> {
                val q = p - 0.5; val r = q * q
                val num = ((((a1 * r + a2) * r + a3) * r + a4) * r + a5) * r + a6
                val den = ((((b1 * r + b2) * r + b3) * r + b4) * r + b5) * r + 1.0
                num * q / den
            }
            else -> {
                val q = sqrt(-2.0 * ln(1.0 - p))
                val num = ((((c1 * q + c2) * q + c3) * q + c4) * q + c5) * q + c6
                val den = ((((d1 * q + d2) * q + d3) * q + d4) * q + 1.0)
                -num / den
            }
        }
    }

    // BINOM.DIST(number_s, trials, probability_s, cumulative) — binomial distribution.
    // PMF: C(n,k) * p^k * (1-p)^(n-k); CDF: direct sum of PMFs via lnGammaLanczos.
    private fun binomDist(k: Double, n: Double, p: Double, cumulative: Boolean): Double {
        if (k < 0.0 || k > n || p < 0.0 || p > 1.0) return Double.NaN
        val ki = k.toInt(); val ni = n.toInt()
        fun logFactorial(m: Int): Double = if (m <= 1) 0.0 else lnGammaLanczos(m.toDouble() + 1.0)
        if (!cumulative) {
            // PMF: exp(ln(n!) - ln(k!) - ln((n-k)!) + k*ln(p) + (n-k)*ln(1-p))
            var logP = logFactorial(ni) - logFactorial(ki) - logFactorial(ni - ki)
            if (p > 0.0) {
                if (ki > 0) logP += ki * ln(p)
            } else if (ki > 0) return Double.NaN
            if (1.0 - p > 0.0) {
                if (ni - ki > 0) logP += (ni - ki) * ln(1.0 - p)
            } else if (ni - ki > 0) return Double.NaN
            return exp(logP)
        }
        // CDF: direct sum of PMFs (reliable for test-sized n)
        var total = 0.0
        for (i in 0..ki) total += binomDist(i.toDouble(), n.toDouble(), p, false)
        return if (total > 1.0) 1.0 else total
    }

    // POISSON.DIST(x, mean, cumulative) — Poisson distribution.
    // PMF: exp(-mean) * mean^x / x!; CDF: 1 - regGammaLowerP(floor(x)+1, mean) for x >= 0.
    private fun poissonDist(x: Double, mean: Double, cumulative: Boolean): Double {
        if (x < 0.0 || mean < 0.0) return Double.NaN
        val xi = x.toInt()
        if (!cumulative) {
            if (mean == 0.0) return if (xi == 0) 1.0 else 0.0
            var logP = -mean
            if (xi > 0 && mean > 0.0) logP += xi * ln(mean)
            for (i in 2..xi) logP -= ln(i.toDouble())
            return exp(logP)
        }
        if (mean == 0.0) return 1.0
        return 1.0 - regGammaLowerP(xi + 1.0, mean)
    }

    // EXPON.DIST(x, lambda, cumulative) — exponential distribution.
    // PDF: lambda * exp(-lambda * x); CDF: 1 - exp(-lambda * x).
    private fun exponDist(x: Double, lambda: Double, cumulative: Boolean): Double {
        if (x < 0.0 || lambda <= 0.0) return Double.NaN
        return if (cumulative) 1.0 - exp(-lambda * x) else lambda * exp(-lambda * x)
    }

    // CONFIDENCE.NORM(alpha, standard_dev, size) — confidence interval for a population mean.
    // NORM.S.INV(1 - alpha/2) * standard_dev / sqrt(size).
    private fun confidenceNorm(alpha: Double, stdDev: Double, size: Double): Double {
        if (alpha <= 0.0 || alpha >= 1.0) return Double.NaN
        if (stdDev <= 0.0) return Double.NaN
        if (size < 1.0) return Double.NaN
        return normSInv(1.0 - alpha / 2.0) * stdDev / sqrt(size)
    }

    // R125: Financial functions for irregular cash flows and accrued interest.

    // Day count basis: 0=US(NASD)30/360, 1=Actual/Actual, 2=Actual/360, 3=Actual/365, 4=European30/360
    private fun daysBetween(d1: LocalDate, d2: LocalDate, basis: Int): Double {
        return when (basis) {
            0, 4 -> {
                // 30/360 (US or European)
                val y1 = d1.year; val m1 = d1.monthValue; val d1d = d1.dayOfMonth
                val y2 = d2.year; val m2 = d2.monthValue; val d2d = d2.dayOfMonth
                val dd1 = if (basis == 0 && d1d == 31) 30 else d1d
                val dd2 = if (basis == 0 && d2d == 31 && dd1 == 30) 30 else d2d
                val ee1 = if (basis == 4 && d1d == 31) 30 else d1d
                val ee2 = if (basis == 4 && d2d == 31) 30 else d2d
                (360 * (y2 - y1) + 30 * (m2 - m1) + (ee2 - ee1)).toDouble()
            }
            1 -> ChronoUnit.DAYS.between(d1, d2).toDouble() / 365.25 // approx actual/actual
            2 -> ChronoUnit.DAYS.between(d1, d2).toDouble() / 360.0
            3 -> ChronoUnit.DAYS.between(d1, d2).toDouble() / 365.0
            else -> ChronoUnit.DAYS.between(d1, d2).toDouble() / 365.0
        }
    }

    // XNPV(rate, values, dates) — net present value for irregular cash flows.
    // XNPV = sum(values[i] / (1 + rate)^((dates[i] - dates[0]) / 365))
    private fun xnpv(rate: Double, values: List<Double>, dates: List<LocalDate>): Double {
        if (values.isEmpty() || dates.isEmpty() || values.size != dates.size) return Double.NaN
        if (rate <= -1.0) return Double.NaN
        val d0 = dates[0]
        var total = 0.0
        for (i in values.indices) {
            val days = ChronoUnit.DAYS.between(d0, dates[i]).toDouble()
            total += values[i] / Math.pow(1.0 + rate, days / 365.0)
        }
        return total
    }

    // XIRR(values, dates, [guess]) — internal rate of return for irregular cash flows.
    // Finds rate such that XNPV(rate, values, dates) == 0 using Newton-Raphson with bisection fallback.
    private fun xirr(values: List<Double>, dates: List<LocalDate>, guess: Double): Double {
        if (values.isEmpty() || dates.isEmpty() || values.size != dates.size || values.size < 2) return Double.NaN
        // Must have at least one positive and one negative value
        var hasPos = false; var hasNeg = false
        for (v in values) { if (v > 0) hasPos = true; if (v < 0) hasNeg = true }
        if (!hasPos || !hasNeg) return Double.NaN

        var rate = if (guess > -1.0) guess else 0.1
        // Newton-Raphson
        for (iter in 1..100) {
            val npv = xnpv(rate, values, dates)
            if (abs(npv) < 1e-12) return rate
            // Derivative: d(XNPV)/d(rate) = -sum(values[i] * days[i] / (365 * (1+rate)^(days[i]/365 + 1)))
            val d0 = dates[0]
            var deriv = 0.0
            for (i in values.indices) {
                val days = ChronoUnit.DAYS.between(d0, dates[i]).toDouble()
                deriv -= values[i] * days / (365.0 * Math.pow(1.0 + rate, days / 365.0 + 1.0))
            }
            if (deriv == 0.0) break
            val newRate = rate - npv / deriv
            if (newRate <= -1.0 || newRate.isNaN() || !newRate.isFinite()) break
            rate = newRate
        }
        // Bisection fallback
        var lo = -0.999999; var hi = 1e6
        for (iter in 1..200) {
            val mid = (lo + hi) / 2.0
            val npv = xnpv(mid, values, dates)
            if (abs(npv) < 1e-12) return mid
            val npvLo = xnpv(lo, values, dates)
            if (npvLo * npv < 0) hi = mid else lo = mid
        }
        return Double.NaN
    }

    // ACCRINT(issue, first_interest, settlement, rate, par, frequency, [basis], [calc_method])
    // Accrued interest for a security that pays periodic interest.
    private fun accrint(issue: LocalDate, firstInterest: LocalDate, settlement: LocalDate,
                        rate: Double, par: Double, frequency: Double, basis: Int): Double {
        if (rate < 0.0 || par <= 0.0) return Double.NaN
        if (frequency != 1.0 && frequency != 2.0 && frequency != 4.0) return Double.NaN
        if (issue.isAfter(settlement) || firstInterest.isAfter(settlement)) return Double.NaN
        val days = daysBetween(issue, settlement, basis)
        val freqDays = when (frequency.toInt()) {
            1 -> 365.0
            2 -> 182.5
            4 -> 91.25
            else -> return Double.NaN
        }
        return par * rate * days / freqDays
    }

    // ACCRINTM(issue, settlement, rate, par, [basis])
    // Accrued interest at maturity for a security that pays interest at maturity.
    private fun accrintm(issue: LocalDate, settlement: LocalDate, rate: Double, par: Double, basis: Int): Double {
        if (rate < 0.0 || par <= 0.0) return Double.NaN
        if (issue.isAfter(settlement)) return Double.NaN
        val days = daysBetween(issue, settlement, basis)
        return par * rate * days / 365.0
    }

    private fun evalR52Grid(name: String, args: List<Expr>, env: Map<String, CellValue>): List<List<CellValue>> {
        fun errGrid(e: CellErr.Err = CellErr.Err.VALUE) = listOf(listOf(CellValue.Err(e)))
        return when (name) {
            "OUTERPRODUCT" -> {
                if (args.size != 2) return errGrid()
                val gA = exprTo2DGrid(args[0], env) ?: return errGrid()
                val gB = exprTo2DGrid(args[1], env) ?: return errGrid()
                val vecA = gA.flatten()
                val vecB = gB.flatten()
                if (vecA.isEmpty() || vecB.isEmpty()) return errGrid()
                vecA.map { a ->
                    vecB.map { b ->
                        if (a is CellValue.Err) a
                        else if (b is CellValue.Err) b
                        else if (a is CellValue.Num && b is CellValue.Num) CellValue.Num(normalizeNegZero(a.value * b.value))
                        else CellValue.Err(CellErr.Err.VALUE)
                    }
                }
            }
            "CUMSUM" -> {
                if (args.size != 1) return errGrid()
                val g = exprTo2DGrid(args[0], env) ?: return errGrid()
                var acc = 0.0
                g.map { row ->
                    row.map { cell ->
                        when (cell) {
                            is CellValue.Err -> cell
                            is CellValue.Num -> { acc += cell.value; CellValue.Num(normalizeNegZero(acc)) }
                            else -> CellValue.Num(normalizeNegZero(acc))
                        }
                    }
                }
            }
            "DIFFARRAY" -> {
                if (args.size != 1) return errGrid()
                val flat = (exprTo2DGrid(args[0], env) ?: return errGrid()).flatten()
                if (flat.size < 2) return errGrid()
                (1 until flat.size).map { idx ->
                    val cur = flat[idx]; val prev = flat[idx - 1]
                    val v = if (cur is CellValue.Err) cur
                    else if (prev is CellValue.Err) prev
                    else if (cur is CellValue.Num && prev is CellValue.Num) CellValue.Num(normalizeNegZero(cur.value - prev.value))
                    else CellValue.Err(CellErr.Err.VALUE)
                    listOf(v)
                }
            }
            "MOVINGAVERAGE" -> {
                if (args.size != 2) return errGrid()
                val flat = (exprTo2DGrid(args[0], env) ?: return errGrid()).flatten()
                val winV = evalScalarAsNum(evalExpr(args[1], env)); if (winV is CellValue.Err) return listOf(listOf(winV))
                val win = (winV as CellValue.Num).value.toInt()
                if (win < 1 || win > flat.size) return errGrid(CellErr.Err.NUM)
                (0..(flat.size - win)).map { start ->
                    var s = 0.0
                    var err: CellValue.Err? = null
                    for (k in start until start + win) {
                        val c = flat[k]
                        if (c is CellValue.Err) { err = c; break }
                        if (c !is CellValue.Num) { err = CellValue.Err(CellErr.Err.VALUE); break }
                        s += c.value
                    }
                    listOf(err ?: CellValue.Num(normalizeNegZero(s / win.toDouble())))
                }
            }
            "ZSCOREGRID" -> {
                if (args.size != 1) return errGrid()
                val g = exprTo2DGrid(args[0], env) ?: return errGrid()
                val nums = ArrayList<Double>()
                for (row in g) for (c in row) {
                    if (c is CellValue.Err) return listOf(listOf(c))
                    if (c is CellValue.Num) nums.add(c.value)
                }
                if (nums.size < 2) return errGrid(CellErr.Err.DIV0)
                val mean = nums.sum() / nums.size.toDouble()
                val variance = nums.sumOf { (it - mean) * (it - mean) } / nums.size.toDouble()
                val sd = sqrt(variance)
                if (sd == 0.0) return errGrid(CellErr.Err.DIV0)
                g.map { row ->
                    row.map { c ->
                        if (c is CellValue.Num) CellValue.Num(normalizeNegZero((c.value - mean) / sd))
                        else CellValue.Err(CellErr.Err.VALUE)
                    }
                }
            }
            "DIAGONAL" -> {
                if (args.size != 1) return errGrid()
                val g = exprTo2DGrid(args[0], env) ?: return errGrid()
                val n = minOf(g.size, g.firstOrNull()?.size ?: 0)
                if (n == 0) return errGrid()
                (0 until n).map { i -> listOf(g[i][i]) }
            }
            else -> errGrid(CellErr.Err.NAME)
        }
    }

    private fun evalR52ScalarFunction(name: String, args: List<Expr>, env: Map<String, CellValue>): CellValue {
        fun numArg(idx: Int): Double? {
            if (idx !in args.indices) return null
            val v = evalScalarAsNum(evalExpr(args[idx], env))
            return (v as? CellValue.Num)?.value
        }
        fun errIfAny(count: Int): CellValue.Err? {
            for (i in 0 until minOf(count, args.size)) {
                val r = evalExpr(args[i], env)
                if (r is CellValue.Err) return r
            }
            return null
        }
        return when (name) {
            "WEIBULL.DIST" -> {
                if (args.size != 4) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(4)?.let { return it }
                val x = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                val alpha = numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)
                val beta = numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE)
                val cum = (evalAsBool(evalExpr(args[3], env)) as? CellValue.Bool)?.value ?: return CellValue.Err(CellErr.Err.VALUE)
                if (x < 0.0 || alpha <= 0.0 || beta <= 0.0) return CellValue.Err(CellErr.Err.NUM)
                val res = if (cum) 1.0 - exp(-(x / beta).pow(alpha))
                else (alpha / beta.pow(alpha)) * x.pow(alpha - 1.0) * exp(-(x / beta).pow(alpha))
                CellValue.Num(normalizeNegZero(res))
            }
            "LOGNORM.DIST" -> {
                if (args.size != 4) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(4)?.let { return it }
                val x = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                val mean = numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)
                val sd = numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE)
                val cum = (evalAsBool(evalExpr(args[3], env)) as? CellValue.Bool)?.value ?: return CellValue.Err(CellErr.Err.VALUE)
                if (x <= 0.0 || sd <= 0.0) return CellValue.Err(CellErr.Err.NUM)
                val z = (ln(x) - mean) / sd
                val res = if (cum) 0.5 * (1.0 + erfApprox(z / sqrt(2.0)))
                else exp(-0.5 * z * z) / (x * sd * sqrt(2.0 * Math.PI))
                CellValue.Num(normalizeNegZero(res))
            }
            "LOGNORM.INV" -> {
                if (args.size != 3) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(3)?.let { return it }
                val p = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                val mean = numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)
                val sd = numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE)
                if (p <= 0.0 || p >= 1.0 || sd <= 0.0) return CellValue.Err(CellErr.Err.NUM)
                CellValue.Num(normalizeNegZero(exp(mean + sd * normSInvAcklam(p))))
            }
            "GAMMA" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(1)?.let { return it }
                val x = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                if (x <= 0.0 && floor(x) == x) return CellValue.Err(CellErr.Err.NUM)
                val v = if (x > 0.0) exp(lanczosLnGamma(x)) else Math.PI / (kotlin.math.sin(Math.PI * x) * exp(lanczosLnGamma(1.0 - x)))
                if (!v.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(v))
            }
            "GAMMA.DIST" -> {
                if (args.size != 4) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(4)?.let { return it }
                val x = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                val alpha = numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)
                val beta = numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE)
                val cum = (evalAsBool(evalExpr(args[3], env)) as? CellValue.Bool)?.value ?: return CellValue.Err(CellErr.Err.VALUE)
                if (x < 0.0 || alpha <= 0.0 || beta <= 0.0) return CellValue.Err(CellErr.Err.NUM)
                val res = if (cum) regGammaLowerP(alpha, x / beta)
                else if (x == 0.0) 0.0 else exp((alpha - 1.0) * ln(x) - (x / beta) - alpha * ln(beta) - lanczosLnGamma(alpha))
                CellValue.Num(normalizeNegZero(res))
            }
            "CHISQ.DIST" -> {
                if (args.size != 3) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(3)?.let { return it }
                val x = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                val df = floor(numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE))
                val cum = (evalAsBool(evalExpr(args[2], env)) as? CellValue.Bool)?.value ?: return CellValue.Err(CellErr.Err.VALUE)
                if (x < 0.0 || df < 1.0) return CellValue.Err(CellErr.Err.NUM)
                val halfK = df / 2.0
                val res = if (cum) regGammaLowerP(halfK, x / 2.0)
                else if (x == 0.0) 0.0 else exp((halfK - 1.0) * ln(x) - x / 2.0 - halfK * ln(2.0) - lanczosLnGamma(halfK))
                CellValue.Num(normalizeNegZero(res))
            }
            "CHISQ.DIST.RT" -> {
                if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(2)?.let { return it }
                val x = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                val df = floor(numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE))
                if (x < 0.0 || df < 1.0) return CellValue.Err(CellErr.Err.NUM)
                CellValue.Num(normalizeNegZero((1.0 - regGammaLowerP(df / 2.0, x / 2.0)).coerceIn(0.0, 1.0)))
            }
            "HYPGEOM.DIST" -> {
                if (args.size != 5) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(5)?.let { return it }
                val s = (numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)).toInt()
                val nSample = (numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)).toInt()
                val mSucc = (numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE)).toInt()
                val nPop = (numArg(3) ?: return CellValue.Err(CellErr.Err.VALUE)).toInt()
                val cum = (evalAsBool(evalExpr(args[4], env)) as? CellValue.Bool)?.value ?: return CellValue.Err(CellErr.Err.VALUE)
                if (s < 0 || nSample < 0 || mSucc < 0 || nPop <= 0 || nSample > nPop || mSucc > nPop) return CellValue.Err(CellErr.Err.NUM)
                fun lnChoose(n: Int, k: Int): Double =
                    if (k < 0 || k > n) Double.NEGATIVE_INFINITY
                    else lanczosLnGamma(n + 1.0) - lanczosLnGamma(k + 1.0) - lanczosLnGamma(n - k + 1.0)
                fun pmf(k: Int): Double {
                    val lp = lnChoose(mSucc, k) + lnChoose(nPop - mSucc, nSample - k) - lnChoose(nPop, nSample)
                    return if (lp.isInfinite() && lp < 0) 0.0 else exp(lp)
                }
                val res = if (cum) (0..s).sumOf { pmf(it) }.coerceIn(0.0, 1.0) else pmf(s)
                CellValue.Num(normalizeNegZero(res))
            }
            "NEGBINOM.DIST" -> {
                if (args.size != 4) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(4)?.let { return it }
                val f = (numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)).toInt()
                val r = (numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)).toInt()
                val p = numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE)
                val cum = (evalAsBool(evalExpr(args[3], env)) as? CellValue.Bool)?.value ?: return CellValue.Err(CellErr.Err.VALUE)
                if (f < 0 || r < 1 || p <= 0.0 || p >= 1.0) return CellValue.Err(CellErr.Err.NUM)
                fun pmf(k: Int): Double {
                    val l = lanczosLnGamma(k + r.toDouble()) - lanczosLnGamma(k + 1.0) - lanczosLnGamma(r.toDouble()) +
                        r * ln(p) + k * ln(1.0 - p)
                    return exp(l)
                }
                val res = if (cum) (0..f).sumOf { pmf(it) }.coerceIn(0.0, 1.0) else pmf(f)
                CellValue.Num(normalizeNegZero(res))
            }
            "BESSELJ", "BESSELI" -> {
                if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(2)?.let { return it }
                val x = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                val n = (numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)).toInt()
                if (n < 0) return CellValue.Err(CellErr.Err.NUM)
                CellValue.Num(normalizeNegZero(besselSeries(x, n, modified = (name == "BESSELI"))))
            }
            // R121: `BESSELK` / `BESSELY` — Bessel functions of the second kind, x > 0, n >= 0.
            "BESSELK", "BESSELY" -> {
                if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(2)?.let { return it }
                val x = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                val order = numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)
                val n = order.toInt()
                if (!x.isFinite() || x < 1e-300 || x > 1e12 || !order.isFinite() || order < 0.0 || order >= 1001.0) return CellValue.Err(CellErr.Err.NUM)
                val res = if (name == "BESSELK") bessk(x, n) else bessy(x, n)
                if (!res.isFinite()) return CellValue.Err(CellErr.Err.NUM)
                CellValue.Num(normalizeNegZero(res))
            }
            "ERF.PRECISE" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(1)?.let { return it }
                val x = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                val signX = if (x < 0.0) -1.0 else 1.0
                CellValue.Num(normalizeNegZero(signX * regGammaLowerP(0.5, x * x)))
            }
            "ERFC.PRECISE" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(1)?.let { return it }
                val x = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                val erfVal = (if (x < 0.0) -1.0 else 1.0) * regGammaLowerP(0.5, x * x)
                CellValue.Num(normalizeNegZero(1.0 - erfVal))
            }
            // R179: PHI has one public route. DELTA/GESTEP retain the established R50
            // optional second argument and error propagation, rather than a dead conflicting copy.
            "PHI" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(1)?.let { return it }
                val x = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                val result = phi(x)
                if (!result.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(result)
            }
            // R124: `NORM.S.DIST` / `NORM.S.INV` / `BINOM.DIST` / `POISSON.DIST` / `EXPON.DIST` / `CONFIDENCE.NORM`.
            "NORM.S.DIST", "NORM.S.INV", "BINOM.DIST", "POISSON.DIST", "EXPON.DIST", "CONFIDENCE.NORM" -> {
                if (name == "NORM.S.DIST") {
                    if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
                    errIfAny(2)?.let { return it }
                    val xv = evalScalarAsNum(evalExpr(args[0], env)); if (xv is CellValue.Err) return xv
                    val x = (xv as CellValue.Num).value
                    val cv = evalScalarAsNum(evalExpr(args[1], env)); if (cv is CellValue.Err) return cv
                    val cumulative = (cv as CellValue.Num).value != 0.0
                    CellValue.Num(normalizeNegZero(normSDist(x, cumulative)))
                } else if (name == "NORM.S.INV") {
                    if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                    errIfAny(1)?.let { return it }
                    val pv = evalScalarAsNum(evalExpr(args[0], env)); if (pv is CellValue.Err) return pv
                    val p = (pv as CellValue.Num).value
                    CellValue.Num(normalizeNegZero(normSInv(p)))
                } else if (name == "BINOM.DIST") {
                    if (args.size != 4) return CellValue.Err(CellErr.Err.VALUE)
                    errIfAny(4)?.let { return it }
                    val kv = evalScalarAsNum(evalExpr(args[0], env)); if (kv is CellValue.Err) return kv
                    val nv = evalScalarAsNum(evalExpr(args[1], env)); if (nv is CellValue.Err) return nv
                    val pv = evalScalarAsNum(evalExpr(args[2], env)); if (pv is CellValue.Err) return pv
                    val cv = evalScalarAsNum(evalExpr(args[3], env)); if (cv is CellValue.Err) return cv
                    val cumulative = (cv as CellValue.Num).value != 0.0
                    CellValue.Num(normalizeNegZero(binomDist((kv as CellValue.Num).value, (nv as CellValue.Num).value, (pv as CellValue.Num).value, cumulative)))
                } else if (name == "POISSON.DIST") {
                    if (args.size != 3) return CellValue.Err(CellErr.Err.VALUE)
                    errIfAny(3)?.let { return it }
                    val xv = evalScalarAsNum(evalExpr(args[0], env)); if (xv is CellValue.Err) return xv
                    val mv = evalScalarAsNum(evalExpr(args[1], env)); if (mv is CellValue.Err) return mv
                    val cv = evalScalarAsNum(evalExpr(args[2], env)); if (cv is CellValue.Err) return cv
                    val cumulative = (cv as CellValue.Num).value != 0.0
                    CellValue.Num(normalizeNegZero(poissonDist((xv as CellValue.Num).value, (mv as CellValue.Num).value, cumulative)))
                } else if (name == "EXPON.DIST") {
                    if (args.size != 3) return CellValue.Err(CellErr.Err.VALUE)
                    errIfAny(3)?.let { return it }
                    val xv = evalScalarAsNum(evalExpr(args[0], env)); if (xv is CellValue.Err) return xv
                    val lv = evalScalarAsNum(evalExpr(args[1], env)); if (lv is CellValue.Err) return lv
                    val cv = evalScalarAsNum(evalExpr(args[2], env)); if (cv is CellValue.Err) return cv
                    val cumulative = (cv as CellValue.Num).value != 0.0
                    CellValue.Num(normalizeNegZero(exponDist((xv as CellValue.Num).value, (lv as CellValue.Num).value, cumulative)))
                } else {
                    // CONFIDENCE.NORM
                    if (args.size != 3) return CellValue.Err(CellErr.Err.VALUE)
                    errIfAny(3)?.let { return it }
                    val av = evalScalarAsNum(evalExpr(args[0], env)); if (av is CellValue.Err) return av
                    val sv = evalScalarAsNum(evalExpr(args[1], env)); if (sv is CellValue.Err) return sv
                    val nv = evalScalarAsNum(evalExpr(args[2], env)); if (nv is CellValue.Err) return nv
                    CellValue.Num(normalizeNegZero(confidenceNorm((av as CellValue.Num).value, (sv as CellValue.Num).value, (nv as CellValue.Num).value)))
                }
            }
            // R125: `XNPV` / `XIRR` / `ACCRINT` / `ACCRINTM` — financial functions for irregular cash flows.
            "XNPV", "XIRR", "ACCRINT", "ACCRINTM" -> {
                if (name == "XNPV") {
                    if (args.size != 3) return CellValue.Err(CellErr.Err.VALUE)
                    errIfAny(3)?.let { return it }
                    val rv = evalScalarAsNum(evalExpr(args[0], env)); if (rv is CellValue.Err) return rv
                    val rate = (rv as CellValue.Num).value
                    val gv = exprTo1DVector(args[1], env) ?: return CellValue.Err(CellErr.Err.VALUE)
                    val dv = exprTo1DVector(args[2], env) ?: return CellValue.Err(CellErr.Err.VALUE)
                    if (gv.size != dv.size || gv.isEmpty()) return CellValue.Err(CellErr.Err.NUM)
                    val values = ArrayList<Double>(); val dates = ArrayList<LocalDate>()
                    for (i in gv.indices) {
                        if (gv[i] is CellValue.Err || dv[i] is CellValue.Err) return CellValue.Err(CellErr.Err.NUM)
                        if (gv[i] is CellValue.Num && dv[i] is CellValue.Num) {
                            values.add((gv[i] as CellValue.Num).value)
                            serialToLocalDate((dv[i] as CellValue.Num).value)?.let { dates.add(it) }
                                ?: return CellValue.Err(CellErr.Err.NUM)
                        }
                    }
                    val result = xnpv(rate, values, dates)
                    if (result.isNaN() || !result.isFinite()) CellValue.Err(CellErr.Err.NUM)
                    else CellValue.Num(normalizeNegZero(result))
                } else if (name == "XIRR") {
                    if (args.size !in 2..3) return CellValue.Err(CellErr.Err.VALUE)
                    errIfAny(3)?.let { return it }
                    val gv = exprTo1DVector(args[0], env) ?: return CellValue.Err(CellErr.Err.VALUE)
                    val dv = exprTo1DVector(args[1], env) ?: return CellValue.Err(CellErr.Err.VALUE)
                    if (gv.size != dv.size || gv.size < 2) return CellValue.Err(CellErr.Err.NUM)
                    val values = ArrayList<Double>(); val dates = ArrayList<LocalDate>()
                    for (i in gv.indices) {
                        if (gv[i] is CellValue.Err || dv[i] is CellValue.Err) return CellValue.Err(CellErr.Err.NUM)
                        if (gv[i] is CellValue.Num && dv[i] is CellValue.Num) {
                            values.add((gv[i] as CellValue.Num).value)
                            serialToLocalDate((dv[i] as CellValue.Num).value)?.let { dates.add(it) }
                                ?: return CellValue.Err(CellErr.Err.NUM)
                        }
                    }
                    val guess = if (args.size == 3) {
                        val g = evalScalarAsNum(evalExpr(args[2], env)); if (g is CellValue.Err) return g
                        (g as CellValue.Num).value
                    } else 0.1
                    val result = xirr(values, dates, guess)
                    if (result.isNaN() || !result.isFinite()) CellValue.Err(CellErr.Err.NUM)
                    else CellValue.Num(normalizeNegZero(result))
                } else if (name == "ACCRINT") {
                    if (args.size !in 6..8) return CellValue.Err(CellErr.Err.VALUE)
                    errIfAny(8)?.let { return it }
                    val issue = serialToLocalDate((evalScalarAsNum(evalExpr(args[0], env)) as CellValue.Num).value) ?: return CellValue.Err(CellErr.Err.NUM)
                    val firstInt = serialToLocalDate((evalScalarAsNum(evalExpr(args[1], env)) as CellValue.Num).value) ?: return CellValue.Err(CellErr.Err.NUM)
                    val settlement = serialToLocalDate((evalScalarAsNum(evalExpr(args[2], env)) as CellValue.Num).value) ?: return CellValue.Err(CellErr.Err.NUM)
                    val rv = evalScalarAsNum(evalExpr(args[3], env)); if (rv is CellValue.Err) return rv
                    val rate = (rv as CellValue.Num).value
                    val pv = evalScalarAsNum(evalExpr(args[4], env)); if (pv is CellValue.Err) return pv
                    val par = (pv as CellValue.Num).value
                    val fv = evalScalarAsNum(evalExpr(args[5], env)); if (fv is CellValue.Err) return fv
                    val frequency = (fv as CellValue.Num).value
                    val basis = if (args.size >= 7) {
                        val bv = evalScalarAsNum(evalExpr(args[6], env)); if (bv is CellValue.Err) return bv
                        (bv as CellValue.Num).value.toInt()
                    } else 0
                    val result = accrint(issue, firstInt, settlement, rate, par, frequency, basis)
                    if (result.isNaN() || !result.isFinite()) CellValue.Err(CellErr.Err.NUM)
                    else CellValue.Num(normalizeNegZero(result))
                } else {
                    // ACCRINTM
                    if (args.size !in 4..5) return CellValue.Err(CellErr.Err.VALUE)
                    errIfAny(5)?.let { return it }
                    val issue = serialToLocalDate((evalScalarAsNum(evalExpr(args[0], env)) as CellValue.Num).value) ?: return CellValue.Err(CellErr.Err.NUM)
                    val settlement = serialToLocalDate((evalScalarAsNum(evalExpr(args[1], env)) as CellValue.Num).value) ?: return CellValue.Err(CellErr.Err.NUM)
                    val rv = evalScalarAsNum(evalExpr(args[2], env)); if (rv is CellValue.Err) return rv
                    val rate = (rv as CellValue.Num).value
                    val pv = evalScalarAsNum(evalExpr(args[3], env)); if (pv is CellValue.Err) return pv
                    val par = (pv as CellValue.Num).value
                    val basis = if (args.size == 5) {
                        val bv = evalScalarAsNum(evalExpr(args[4], env)); if (bv is CellValue.Err) return bv
                        (bv as CellValue.Num).value.toInt()
                    } else 0
                    val result = accrintm(issue, settlement, rate, par, basis)
                    if (result.isNaN() || !result.isFinite()) CellValue.Err(CellErr.Err.NUM)
                    else CellValue.Num(normalizeNegZero(result))
                }
            }
            "TBILLEQ", "TBILLPRICE", "TBILLYIELD" -> {
                if (args.size != 3) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(3)?.let { return it }
                val settle = (numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)).toLong()
                val mat = (numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)).toLong()
                val third = numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE)
                val dsm = (mat - settle).toDouble()
                if (dsm <= 0.0 || dsm > 365.0 || third <= 0.0) return CellValue.Err(CellErr.Err.NUM)
                val v = when (name) {
                    "TBILLEQ" -> (365.0 * third) / (360.0 - third * dsm)
                    "TBILLPRICE" -> 100.0 * (1.0 - (third * dsm) / 360.0)
                    else -> ((100.0 - third) / third) * (360.0 / dsm)
                }
                if (!v.isFinite() || v <= 0.0) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(v))
            }
            "DISC", "INTRATE", "RECEIVED", "PRICEDISC", "YIELDDISC" -> {
                if (args.size !in 4..5) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(args.size)?.let { return it }
                val settle = (numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)).toLong()
                val mat = (numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)).toLong()
                val a3 = numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE)
                val a4 = numArg(3) ?: return CellValue.Err(CellErr.Err.VALUE)
                val basis = if (args.size == 5) (numArg(4) ?: return CellValue.Err(CellErr.Err.VALUE)).toInt() else 0
                if (basis !in 0..4 || mat <= settle || a3 <= 0.0 || a4 <= 0.0) return CellValue.Err(CellErr.Err.NUM)
                val yearDays = if (basis == 1 || basis == 3) 365.0 else 360.0
                val dsm = (mat - settle).toDouble()
                val frac = dsm / yearDays
                val v = when (name) {
                    "DISC" -> ((a4 - a3) / a4) / frac
                    "INTRATE" -> ((a4 - a3) / a3) / frac
                    "RECEIVED" -> a3 / (1.0 - a4 * frac)
                    "PRICEDISC" -> a4 * (1.0 - a3 * frac)
                    else -> ((a4 - a3) / a3) / frac
                }
                if (!v.isFinite() || v <= 0.0) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(v))
            }
            "AMORDEGRC", "AMORLINC", "DB", "ISPMT", "PRICE", "PRICEMAT", "YIELD", "YIELDMAT",
            "ODDFPRICE", "ODDFYIELD", "ODDLPRICE", "ODDLYIELD" -> {
                errIfAny(args.size)?.let { return it }
                when (name) {
                    "ISPMT" -> {
                        if (args.size != 4) return CellValue.Err(CellErr.Err.VALUE)
                        val rate = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val per = numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val nper = numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val pv = numArg(3) ?: return CellValue.Err(CellErr.Err.VALUE)
                        if (per < 1 || per > nper || nper <= 0.0) return CellValue.Err(CellErr.Err.NUM)
                        val v = pv * rate * (nper - per + 1.0) / nper
                        if (!v.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(v))
                    }
                    "DB" -> {
                        if (args.size !in 4..5) return CellValue.Err(CellErr.Err.VALUE)
                        val cost = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val salvage = numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val life = numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val period = numArg(3) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val month = if (args.size == 5) (numArg(4) ?: return CellValue.Err(CellErr.Err.VALUE)) else 12.0
                        if (cost < 0 || salvage < 0 || life <= 0 || period < 1 || month < 1 || month > 12) return CellValue.Err(CellErr.Err.NUM)
                        if (period > life) return CellValue.Num(0.0)
                        val rate = 1.0 - Math.pow(salvage / cost, 1.0 / life)
                        val first = cost * rate * month / 12.0
                        if (period == 1.0) {
                            if (!first.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(first))
                        } else {
                            var accumulated = first
                            for (p in 2 until period.toInt()) {
                                accumulated += (cost - accumulated) * rate
                            }
                            val dep = (cost - accumulated) * rate
                            if (!dep.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(dep))
                        }
                    }
                    "AMORLINC" -> {
                        if (args.size !in 6..7) return CellValue.Err(CellErr.Err.VALUE)
                        val cost = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val datePurchased = numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val firstPeriod = numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val salvage = numArg(3) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val period = numArg(4) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val rate = numArg(5) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val basis = if (args.size == 7) (numArg(6) ?: return CellValue.Err(CellErr.Err.VALUE)).toInt() else 0
                        if (cost <= 0 || rate <= 0 || period < 0 || basis !in 0..4) return CellValue.Err(CellErr.Err.NUM)
                        if (period == 0.0) {
                            // Depreciation from purchase date to end of first period
                            val yearDays = if (basis == 1 || basis == 3) 365.0 else 360.0
                            val days = (firstPeriod - datePurchased).toDouble()
                            val v = cost * rate * days / yearDays
                            if (!v.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(v))
                        } else {
                            val v = cost * rate
                            if (!v.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(v))
                        }
                    }
                    "AMORDEGRC" -> {
                        if (args.size !in 6..7) return CellValue.Err(CellErr.Err.VALUE)
                        val cost = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val datePurchased = numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val firstPeriod = numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val salvage = numArg(3) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val period = numArg(4) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val rate = numArg(5) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val basis = if (args.size == 7) (numArg(6) ?: return CellValue.Err(CellErr.Err.VALUE)).toInt() else 0
                        if (cost <= 0 || rate <= 0 || period < 0 || basis !in 0..4) return CellValue.Err(CellErr.Err.NUM)
                        val lifeYears = (cost / salvage).toInt() // approximation: life derived from depreciation rate
                        val coef = when {
                            lifeYears >= 3 && lifeYears <= 4 -> 1.5
                            lifeYears >= 5 && lifeYears <= 6 -> 2.0
                            lifeYears > 6 -> 2.5
                            else -> 1.0
                        }
                        if (period == 0.0) {
                            val yearDays = if (basis == 1 || basis == 3) 365.0 else 360.0
                            val days = (firstPeriod - datePurchased).toDouble()
                            val v = cost * rate * coef * days / yearDays
                            if (!v.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(v))
                        } else {
                            val v = cost * rate * coef
                            if (!v.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(v))
                        }
                    }
                    "PRICE" -> {
                        if (args.size !in 6..7) return CellValue.Err(CellErr.Err.VALUE)
                        val settle = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val maturity = numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val rate = numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val yld = numArg(3) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val redemption = numArg(4) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val frequency = numArg(5) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val basis = if (args.size == 7) (numArg(6) ?: return CellValue.Err(CellErr.Err.VALUE)).toInt() else 0
                        if (settle >= maturity || frequency !in setOf(1.0, 2.0, 4.0) || basis !in 0..4) return CellValue.Err(CellErr.Err.NUM)
                        val freq = frequency.toInt()
                        val yearDays = if (basis == 1 || basis == 3) 365.0 else 360.0
                        val dsm = (maturity - settle).toDouble()
                        val n = (dsm * freq / yearDays).toInt()
                        val dSr = dsm - n * yearDays / freq
                        val dSci = if (basis == 0 || basis == 4) {
                            (30.0 * (settle % 100).toInt() + settle.toInt() / 100 * 360).toDouble() // simplified 30/360
                        } else dsm
                        val dSe = dSci // simplified
                        val a = dSr / (yearDays / freq)
                        val b = dSe / (yearDays / freq)
                        val e = b - a
                        val p1 = redemption / Math.pow(1.0 + yld / freq, n + b)
                        var p2 = 0.0
                        for (k in 1..n) {
                            p2 += rate / freq * redemption / Math.pow(1.0 + yld / freq, k + b)
                        }
                        var p3 = rate / freq * redemption / Math.pow(1.0 + yld / freq, 1 + b)
                        val v = p1 + p2 - p3 * a
                        if (!v.isFinite() || v <= 0.0) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(v))
                    }
                    "PRICEMAT" -> {
                        if (args.size !in 5..6) return CellValue.Err(CellErr.Err.VALUE)
                        val settle = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val maturity = numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val issue = numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val rate = numArg(3) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val yld = numArg(4) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val basis = if (args.size == 6) (numArg(5) ?: return CellValue.Err(CellErr.Err.VALUE)).toInt() else 0
                        if (settle >= maturity || basis !in 0..4) return CellValue.Err(CellErr.Err.NUM)
                        val yearDays = if (basis == 1 || basis == 3) 365.0 else 360.0
                        val dsm = (maturity - settle).toDouble()
                        val dsi = (maturity - issue).toDouble()
                        val redemption = 100.0 // Price/yield per 100 face value; no redemption argument.
                        val v = redemption / (1.0 + yld * dsm / yearDays) + rate * redemption * dsi / yearDays / (1.0 + yld * dsm / yearDays)
                        if (!v.isFinite() || v <= 0.0) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(v))
                    }
                    "YIELD" -> {
                        if (args.size !in 6..7) return CellValue.Err(CellErr.Err.VALUE)
                        val settle = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val maturity = numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val rate = numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val pr = numArg(3) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val redemption = numArg(4) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val frequency = numArg(5) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val basis = if (args.size == 7) (numArg(6) ?: return CellValue.Err(CellErr.Err.VALUE)).toInt() else 0
                        if (settle >= maturity || pr <= 0 || redemption <= 0 || frequency !in setOf(1.0, 2.0, 4.0) || basis !in 0..4) return CellValue.Err(CellErr.Err.NUM)
                        // Newton-Raphson solve for yield
                        var y = rate
                        for (iter in 1..50) {
                            val freq = frequency.toInt()
                            val yearDays = if (basis == 1 || basis == 3) 365.0 else 360.0
                            val dsm = (maturity - settle).toDouble()
                            val n = (dsm * freq / yearDays).toInt()
                            val dSr = dsm - n * yearDays / freq
                            val b = dSr / (yearDays / freq)
                            val p1 = redemption / Math.pow(1.0 + y / freq, n + b)
                            var p2 = 0.0
                            for (k in 1..n) {
                                p2 += rate / freq * redemption / Math.pow(1.0 + y / freq, k + b)
                            }
                            val p3 = rate / freq * redemption / Math.pow(1.0 + y / freq, 1 + b)
                            val price = p1 + p2 - p3 * b
                            val diff = price - pr
                            if (abs(diff) < 1e-10) break
                            // Approximate derivative
                            val dy = 1e-6
                            val y2 = y + dy
                            val p1b = redemption / Math.pow(1.0 + y2 / freq, n + b)
                            var p2b = 0.0
                            for (k in 1..n) {
                                p2b += rate / freq * redemption / Math.pow(1.0 + y2 / freq, k + b)
                            }
                            val p3b = rate / freq * redemption / Math.pow(1.0 + y2 / freq, 1 + b)
                            val price2 = p1b + p2b - p3b * b
                            val deriv = (price2 - price) / dy
                            if (deriv == 0.0) break
                            y -= diff / deriv
                            if (y <= 0.0) y = 1e-10
                        }
                        if (!y.isFinite() || y <= 0.0) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(y))
                    }
                    "YIELDMAT" -> {
                        if (args.size !in 5..6) return CellValue.Err(CellErr.Err.VALUE)
                        val settle = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val maturity = numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val issue = numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val rate = numArg(3) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val pr = numArg(4) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val basis = if (args.size == 6) (numArg(5) ?: return CellValue.Err(CellErr.Err.VALUE)).toInt() else 0
                        if (settle >= maturity || pr <= 0 || basis !in 0..4) return CellValue.Err(CellErr.Err.NUM)
                        val yearDays = if (basis == 1 || basis == 3) 365.0 else 360.0
                        val dsm = (maturity - settle).toDouble()
                        val dsi = (maturity - issue).toDouble()
                        val redemption = 100.0 // Price/yield per 100 face value; no redemption argument.
                        val numerator = redemption + rate * redemption * dsi / yearDays - pr
                        val denominator = pr * dsm / yearDays
                        if (denominator == 0.0) return CellValue.Err(CellErr.Err.NUM)
                        val v = numerator / denominator
                        if (!v.isFinite() || v <= 0.0) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(v))
                    }
                    "ODDFPRICE", "ODDFYIELD", "ODDLPRICE", "ODDLYIELD" -> {
                        if (name == "ODDFPRICE" || name == "ODDLPRICE") {
                            if (args.size !in 8..9) return CellValue.Err(CellErr.Err.VALUE)
                        } else {
                            if (args.size !in 8..9) return CellValue.Err(CellErr.Err.VALUE)
                        }
                        val settle = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val maturity = numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val rate = numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val yld = numArg(3) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val redemption = numArg(4) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val frequency = numArg(5) ?: return CellValue.Err(CellErr.Err.VALUE)
                        val basis = if (args.size == 9) (numArg(6) ?: return CellValue.Err(CellErr.Err.VALUE)).toInt() else 0
                        val prArg = if (name == "ODDFYIELD" || name == "ODDLYIELD") numArg(7) ?: return CellValue.Err(CellErr.Err.VALUE) else null
                        if (settle >= maturity || frequency !in setOf(1.0, 2.0, 4.0) || basis !in 0..4 || redemption <= 0.0) return CellValue.Err(CellErr.Err.NUM)
                        val freq = frequency.toInt()
                        val yearDays = if (basis == 1 || basis == 3) 365.0 else 360.0
                        val dsm = (maturity - settle).toDouble()
                        val n = (dsm * freq / yearDays).toInt()
                        val dSr = dsm - n * yearDays / freq
                        val a = dSr / (yearDays / freq)
                        val b = a
                        if (name == "ODDFPRICE" || name == "ODDLPRICE") {
                            val p1 = redemption / Math.pow(1.0 + yld / freq, n + b)
                            var p2 = 0.0
                            for (k in 1..n) {
                                p2 += rate / freq * redemption / Math.pow(1.0 + yld / freq, k + b)
                            }
                            val p3 = rate / freq * redemption / Math.pow(1.0 + yld / freq, 1 + b)
                            val v = p1 + p2 - p3 * a
                            if (!v.isFinite() || v <= 0.0) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(v))
                        } else {
                            // ODDFYIELD / ODDLYIELD: Newton-Raphson solve for yield
                            val pr = prArg!!
                            if (pr <= 0.0) return CellValue.Err(CellErr.Err.NUM)
                            var y = rate
                            for (iter in 1..50) {
                                val p1 = redemption / Math.pow(1.0 + y / freq, n + b)
                                var p2 = 0.0
                                for (k in 1..n) {
                                    p2 += rate / freq * redemption / Math.pow(1.0 + y / freq, k + b)
                                }
                                val p3 = rate / freq * redemption / Math.pow(1.0 + y / freq, 1 + b)
                                val price = p1 + p2 - p3 * b
                                val diff = price - pr
                                if (abs(diff) < 1e-10) break
                                val dy = 1e-6
                                val y2 = y + dy
                                val p1b = redemption / Math.pow(1.0 + y2 / freq, n + b)
                                var p2b = 0.0
                                for (k in 1..n) {
                                    p2b += rate / freq * redemption / Math.pow(1.0 + y2 / freq, k + b)
                                }
                                val p3b = rate / freq * redemption / Math.pow(1.0 + y2 / freq, 1 + b)
                                val price2 = p1b + p2b - p3b * b
                                val deriv = (price2 - price) / dy
                                if (deriv == 0.0) break
                                y -= diff / deriv
                                if (y <= 0.0) y = 1e-10
                            }
                            if (!y.isFinite() || y <= 0.0) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(y))
                        }
                    }
                    else -> CellValue.Err(CellErr.Err.NAME)
                }
            }
            "PERMUTATIONA" -> {
                if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(2)?.let { return it }
                val n = floor(numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE))
                val k = floor(numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE))
                if (n < 0.0 || k < 0.0 || (n == 0.0 && k > 0.0)) return CellValue.Err(CellErr.Err.NUM)
                val v = if (k == 0.0) 1.0 else n.pow(k)
                if (!v.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(v))
            }
            "SEC", "CSC", "COT", "SECH", "CSCH", "COTH", "ACOT", "ACOTH" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(1)?.let { return it }
                val x = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                val v = when (name) {
                    "SEC" -> { val c = kotlin.math.cos(x); if (abs(c) < 1e-15) return CellValue.Err(CellErr.Err.DIV0); 1.0 / c }
                    "CSC" -> { val s = kotlin.math.sin(x); if (abs(s) < 1e-15) return CellValue.Err(CellErr.Err.DIV0); 1.0 / s }
                    "COT" -> { val t = kotlin.math.tan(x); if (abs(t) < 1e-15) return CellValue.Err(CellErr.Err.DIV0); 1.0 / t }
                    "SECH" -> 1.0 / kotlin.math.cosh(x)
                    "CSCH" -> { if (x == 0.0) return CellValue.Err(CellErr.Err.DIV0); 1.0 / kotlin.math.sinh(x) }
                    "COTH" -> { if (x == 0.0) return CellValue.Err(CellErr.Err.DIV0); kotlin.math.cosh(x) / kotlin.math.sinh(x) }
                    "ACOT" -> (Math.PI / 2.0) - kotlin.math.atan(x)
                    else -> { if (abs(x) <= 1.0) return CellValue.Err(CellErr.Err.NUM); 0.5 * ln((x + 1.0) / (x - 1.0)) }
                }
                if (!v.isFinite()) CellValue.Err(CellErr.Err.NUM) else CellValue.Num(normalizeNegZero(v))
            }
            "OCT2BIN", "OCT2HEX", "HEX2OCT", "BIN2OCT" -> {
                if (args.size !in 1..2) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(args.size)?.let { return it }
                val raw = evalExpr(args[0], env).displayText().trim().uppercase()
                val places = if (args.size == 2) (numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)).toInt() else 0
                if (places < 0 || places > 10) return CellValue.Err(CellErr.Err.NUM)
                val (srcRadix, dstRadix) = when (name) {
                    "OCT2BIN" -> 8 to 2
                    "OCT2HEX" -> 8 to 16
                    "HEX2OCT" -> 16 to 8
                    else -> 2 to 8
                }
                val parsed = raw.toLongOrNull(srcRadix) ?: return CellValue.Err(CellErr.Err.NUM)
                val formatted = parsed.toString(dstRadix).uppercase()
                if (places > 0 && formatted.length > places) return CellValue.Err(CellErr.Err.NUM)
                CellValue.Text(if (places > 0) formatted.padStart(places, '0') else formatted)
            }
            "TEXTBEFORE", "TEXTAFTER" -> {
                if (args.size !in 2..3) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(args.size)?.let { return it }
                val text = evalExpr(args[0], env).displayText()
                val delim = evalExpr(args[1], env).displayText()
                val inst = if (args.size == 3) (numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE)).toInt() else 1
                if (delim.isEmpty() || inst == 0) return CellValue.Err(CellErr.Err.VALUE)
                val idx = if (inst > 0) {
                    var pos = -1; var from = 0
                    repeat(inst) {
                        val hit = text.indexOf(delim, from)
                        if (hit < 0) return CellValue.Err(CellErr.Err.NA)
                        pos = hit; from = hit + delim.length
                    }
                    pos
                } else {
                    var pos = -1; var from = text.length
                    repeat(-inst) {
                        val hit = text.lastIndexOf(delim, from - 1)
                        if (hit < 0) return CellValue.Err(CellErr.Err.NA)
                        pos = hit; from = hit
                    }
                    pos
                }
                CellValue.Text(if (name == "TEXTBEFORE") text.substring(0, idx) else text.substring(idx + delim.length))
            }
            "TEXTSPLIT" -> {
                if (args.size < 2) return CellValue.Err(CellErr.Err.VALUE)
                val text = evalExpr(args[0], env).displayText()
                val colDelim = evalExpr(args[1], env).displayText()
                if (colDelim.isEmpty()) return CellValue.Err(CellErr.Err.VALUE)
                val rowDelim = if (args.size >= 3) evalExpr(args[2], env).displayText() else null
                val ignoreEmpty = if (args.size >= 4) {
                    val b = evalAsBool(evalExpr(args[3], env))
                    if (b is CellValue.Err) return b
                    (b as CellValue.Bool).value
                } else false
                val matchMode = if (args.size >= 5) {
                    val m = evalScalarAsNum(evalExpr(args[4], env))
                    if (m is CellValue.Err) return m
                    (m as CellValue.Num).value.toInt()
                } else 0
                val padWith = if (args.size >= 6) evalExpr(args[5], env) else null
                val rows = if (rowDelim != null && rowDelim.isNotEmpty()) text.split(rowDelim, ignoreCase = matchMode == 1) else listOf(text)
                val splitRows = rows.map { r ->
                    r.split(colDelim, ignoreCase = matchMode == 1).filter { !ignoreEmpty || it.isNotEmpty() }
                }
                val maxW = splitRows.maxOfOrNull { it.size } ?: 0
                if (maxW == 0) CellValue.Text("")
                else {
                    val firstRow = splitRows.firstOrNull() ?: emptyList()
                    val pad = padWith ?: CellValue.Err(CellErr.Err.NA)
                    val cell = if (firstRow.size > 0) firstRow[0] else ""
                    CellValue.Text(cell)
                }
            }
            "ENCODEURL" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(1)?.let { return it }
                val raw = evalExpr(args[0], env).displayText()
                val sb = StringBuilder()
                for (b in raw.toByteArray(Charsets.UTF_8)) {
                    val u = b.toInt() and 0xFF
                    val ch = u.toChar()
                    if ((ch in 'A'..'Z') || (ch in 'a'..'z') || (ch in '0'..'9') || ch in "-_.~") sb.append(ch)
                    else sb.append('%').append(u.toString(16).uppercase().padStart(2, '0'))
                }
                CellValue.Text(sb.toString())
            }
            "UNICHAR" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(1)?.let { return it }
                val cp = (numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)).toInt()
                if (cp < 1 || cp > 0x10FFFF || cp in 0xD800..0xDFFF) return CellValue.Err(CellErr.Err.VALUE)
                CellValue.Text(String(Character.toChars(cp)))
            }
            "UNICODE" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(1)?.let { return it }
                val s = evalExpr(args[0], env).displayText()
                if (s.isEmpty()) return CellValue.Err(CellErr.Err.VALUE)
                CellValue.Num(s.codePointAt(0).toDouble())
            }
            "HYPERLINK" -> {
                if (args.size < 1 || args.size > 2) return CellValue.Err(CellErr.Err.VALUE)
                val link = evalExpr(args[0], env); if (link is CellValue.Err) return link
                val linkText = link.displayText()
                if (linkText.isEmpty()) return CellValue.Err(CellErr.Err.VALUE)
                if (args.size == 2) {
                    val name = evalExpr(args[1], env); if (name is CellValue.Err) return name
                    CellValue.Text(name.displayText())
                } else CellValue.Text(linkText)
            }
            else -> CellValue.Err(CellErr.Err.NAME)
        }
    }

    private data class ComplexVal(val re: Double, val im: Double, val suffix: Char = 'i')

    private fun parseComplexText(raw: String): ComplexVal? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        val suf = if (s.endsWith('j')) 'j' else 'i'
        if (!s.endsWith('i') && !s.endsWith('j')) {
            val reOnly = s.toDoubleOrNull() ?: return null
            return ComplexVal(reOnly, 0.0, 'i')
        }
        val core = s.dropLast(1).trim()
        if (core.isEmpty() || core == "+") return ComplexVal(0.0, 1.0, suf)
        if (core == "-") return ComplexVal(0.0, -1.0, suf)
        // Find split index of '+' or '-' not at index 0 and not immediately after 'e'/'E'
        var splitAt = -1
        for (i in 1 until core.length) {
            val ch = core[i]
            val prev = core[i - 1]
            if ((ch == '+' || ch == '-') && prev != 'e' && prev != 'E') {
                splitAt = i
            }
        }
        if (splitAt < 0) {
            val imOnly = core.toDoubleOrNull() ?: return null
            return ComplexVal(0.0, imOnly, suf)
        }
        val rePart = core.substring(0, splitAt).trim().toDoubleOrNull() ?: return null
        val imStr = core.substring(splitAt).trim()
        val imPart = when (imStr) {
            "+" -> 1.0
            "-" -> -1.0
            else -> imStr.toDoubleOrNull() ?: return null
        }
        return ComplexVal(rePart, imPart, suf)
    }

    private fun formatComplex(re0: Double, im0: Double, suffix: Char = 'i'): String {
        val re = if (abs(re0) < 1e-12) 0.0 else normalizeNegZero(re0)
        val im = if (abs(im0) < 1e-12) 0.0 else normalizeNegZero(im0)
        fun fmtNum(d: Double): String {
            val r = round(d)
            return if (abs(d - r) < 1e-11 && abs(r) < 1e15) r.toLong().toString() else d.toString()
        }
        if (im == 0.0) return fmtNum(re)
        val imStr = when (im) {
            1.0 -> "$suffix"
            -1.0 -> "-$suffix"
            else -> "${fmtNum(im)}$suffix"
        }
        if (re == 0.0) return imStr
        return if (im > 0.0) "${fmtNum(re)}+$imStr" else "${fmtNum(re)}$imStr"
    }

    private fun incompleteBetaContinuedFraction(a: Double, b: Double, x: Double): Double {
        if (x <= 0.0) return 0.0
        if (x >= 1.0) return 1.0
        val lnBeta = lnGammaLanczos(a) + lnGammaLanczos(b) - lnGammaLanczos(a + b)
        val front = exp(a * ln(x) + b * ln(1.0 - x) - lnBeta)
        if (x < (a + 1.0) / (a + b + 2.0)) {
            return front * betacfLentz(a, b, x) / a
        }
        return 1.0 - front * betacfLentz(b, a, 1.0 - x) / b
    }

    private fun betacfLentz(a: Double, b: Double, x: Double): Double {
        val fpMin = 1e-30
        val qab = a + b
        val qap = a + 1.0
        val qam = a - 1.0
        var c = 1.0
        var d = 1.0 - qab * x / qap
        if (abs(d) < fpMin) d = fpMin
        d = 1.0 / d
        var h = d
        for (m in 1..200) {
            val m2 = 2 * m
            var aa = m * (b - m) * x / ((qam + m2) * (a + m2))
            d = 1.0 + aa * d; if (abs(d) < fpMin) d = fpMin
            c = 1.0 + aa / c; if (abs(c) < fpMin) c = fpMin
            d = 1.0 / d; h *= d * c
            aa = -(a + m) * (qab + m) * x / ((a + m2) * (qap + m2))
            d = 1.0 + aa * d; if (abs(d) < fpMin) d = fpMin
            c = 1.0 + aa / c; if (abs(c) < fpMin) c = fpMin
            d = 1.0 / d
            val del = d * c
            h *= del
            if (abs(del - 1.0) < 1e-13) break
        }
        return h
    }

    private fun evalR53Grid(name: String, args: List<Expr>, env: Map<String, CellValue>): List<List<CellValue>> {
        fun errGrid(e: CellErr.Err = CellErr.Err.VALUE) = listOf(listOf(CellValue.Err(e)))
        fun flatNums(e: Expr): List<Double>? {
            val g = exprTo2DGrid(e, env) ?: return null
            val out = ArrayList<Double>()
            for (r in g) for (c in r) {
                if (c !is CellValue.Num) return null
                out.add(c.value)
            }
            return if (out.isEmpty()) null else out
        }
        return when (name) {
            "HANKEL" -> {
                if (args.size !in 1..2) return errGrid()
                val firstCol = flatNums(args[0]) ?: return errGrid()
                val lastRow = if (args.size == 2) (flatNums(args[1]) ?: return errGrid()) else List(firstCol.size) { if (it == 0) firstCol.last() else 0.0 }
                val n = firstCol.size; val m = lastRow.size
                List(n) { i ->
                    List(m) { j ->
                        val k = i + j
                        val v = if (k < n) firstCol[k] else lastRow[k - n + 1]
                        CellValue.Num(normalizeNegZero(v))
                    }
                }
            }
            "TOEPLITZ" -> {
                if (args.size !in 1..2) return errGrid()
                val col = flatNums(args[0]) ?: return errGrid()
                val row = if (args.size == 2) (flatNums(args[1]) ?: return errGrid()) else col
                List(col.size) { i ->
                    List(row.size) { j ->
                        val v = if (i >= j) col[i - j] else row[j - i]
                        CellValue.Num(normalizeNegZero(v))
                    }
                }
            }
            "VANDERMONDE" -> {
                if (args.size != 2) return errGrid()
                val xs = flatNums(args[0]) ?: return errGrid()
                val degV = evalScalarAsNum(evalExpr(args[1], env))
                if (degV !is CellValue.Num) return errGrid()
                val cols = degV.value.toInt()
                if (cols < 1 || cols > 32) return errGrid(CellErr.Err.NUM)
                xs.map { x -> List(cols) { p -> CellValue.Num(normalizeNegZero(x.pow(p.toDouble()))) } }
            }
            "KRONECKER" -> {
                if (args.size != 2) return errGrid()
                val a = exprTo2DGrid(args[0], env) ?: return errGrid()
                val b = exprTo2DGrid(args[1], env) ?: return errGrid()
                val ah = a.size; val aw = a.firstOrNull()?.size ?: 0
                val bh = b.size; val bw = b.firstOrNull()?.size ?: 0
                if (ah == 0 || aw == 0 || bh == 0 || bw == 0 || ah.toLong() * bh * aw * bw > MAX_RANGE_CELLS) return errGrid(CellErr.Err.NUM)
                List(ah * bh) { r ->
                    val ai = r / bh; val bi = r % bh
                    List(aw * bw) { c ->
                        val aj = c / bw; val bj = c % bw
                        val ca = a[ai][aj]; val cb = b[bi][bj]
                        if (ca is CellValue.Err) ca
                        else if (cb is CellValue.Err) cb
                        else if (ca is CellValue.Num && cb is CellValue.Num) CellValue.Num(normalizeNegZero(ca.value * cb.value))
                        else CellValue.Err(CellErr.Err.VALUE)
                    }
                }
            }
            "CONVOLVE1D" -> {
                if (args.size != 2) return errGrid()
                val sig = flatNums(args[0]) ?: return errGrid()
                val ker = flatNums(args[1]) ?: return errGrid()
                val outLen = sig.size + ker.size - 1
                List(outLen) { n ->
                    var acc = 0.0
                    for (k in ker.indices) {
                        val si = n - k
                        if (si in sig.indices) acc += sig[si] * ker[k]
                    }
                    listOf(CellValue.Num(normalizeNegZero(acc)))
                }
            }
            "PARETOGRID" -> {
                if (args.size != 1) return errGrid()
                val vals = flatNums(args[0]) ?: return errGrid()
                if (vals.any { it < 0.0 }) return errGrid(CellErr.Err.NUM)
                val total = vals.sum()
                if (total <= 0.0) return errGrid(CellErr.Err.DIV0)
                val sorted = vals.sortedDescending()
                var cum = 0.0
                sorted.map { v ->
                    cum += v
                    listOf(
                        CellValue.Num(normalizeNegZero(v)),
                        CellValue.Num(normalizeNegZero(v / total)),
                        CellValue.Num(normalizeNegZero(cum / total)),
                    )
                }
            }
            else -> errGrid(CellErr.Err.NAME)
        }
    }

    private fun evalR53ScalarFunction(name: String, args: List<Expr>, env: Map<String, CellValue>): CellValue {
        fun errIfAny(limit: Int = args.size): CellValue.Err? {
            for (i in 0 until limit.coerceAtMost(args.size)) {
                val v = evalExpr(args[i], env)
                if (v is CellValue.Err) return v
            }
            return null
        }
        fun numArg(idx: Int): Double? {
            val v = evalScalarAsNum(evalExpr(args[idx], env))
            return (v as? CellValue.Num)?.value
        }
        fun collectAllNums(): List<Double>? {
            val out = ArrayList<Double>()
            for (a in args) {
                val g = exprTo2DGrid(a, env)
                if (g != null) {
                    for (r in g) for (c in r) {
                        if (c is CellValue.Err) return null
                        if (c is CellValue.Num) out.add(c.value)
                    }
                } else {
                    val v = evalScalarAsNum(evalExpr(a, env))
                    if (v !is CellValue.Num) return null
                    out.add(v.value)
                }
            }
            return out
        }
        return when (name) {
            "COMPLEX" -> {
                if (args.size !in 2..3) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny()?.let { return it }
                val re = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                val im = numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)
                val sufStr = if (args.size == 3) evalExpr(args[2], env).displayText().trim() else "i"
                if (sufStr != "i" && sufStr != "j") return CellValue.Err(CellErr.Err.VALUE)
                CellValue.Text(formatComplex(re, im, sufStr[0]))
            }
            "IMREAL", "IMAGINARY", "IMABS", "IMARGUMENT", "IMCONJUGATE", "IMSQRT", "IMEXP", "IMLN", "IMLOG2", "IMLOG10", "IMSIN", "IMCOS", "IMCSC", "IMCSCH", "IMSEC", "IMSECH", "IMSINH", "IMTAN", "IMCOSH", "IMCOT", "IMCOTH" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(1)?.let { return it }
                val z = parseComplexText(evalExpr(args[0], env).displayText()) ?: return CellValue.Err(CellErr.Err.NUM)
                when (name) {
                    "IMREAL" -> CellValue.Num(normalizeNegZero(z.re))
                    "IMAGINARY" -> CellValue.Num(normalizeNegZero(z.im))
                    "IMABS" -> CellValue.Num(normalizeNegZero(kotlin.math.hypot(z.re, z.im)))
                    "IMARGUMENT" -> {
                        if (z.re == 0.0 && z.im == 0.0) CellValue.Err(CellErr.Err.DIV0)
                        else CellValue.Num(normalizeNegZero(kotlin.math.atan2(z.im, z.re)))
                    }
                    "IMCONJUGATE" -> CellValue.Text(formatComplex(z.re, -z.im, z.suffix))
                    "IMSQRT" -> {
                        val r = kotlin.math.hypot(z.re, z.im)
                        val sr = sqrt((r + z.re) / 2.0)
                        val si = (if (z.im < 0.0) -1.0 else 1.0) * sqrt(((r - z.re).coerceAtLeast(0.0)) / 2.0)
                        CellValue.Text(formatComplex(sr, si, z.suffix))
                    }
                    "IMEXP" -> {
                        val er = exp(z.re)
                        CellValue.Text(formatComplex(er * kotlin.math.cos(z.im), er * kotlin.math.sin(z.im), z.suffix))
                    }
                    "IMLN" -> {
                        val r = kotlin.math.hypot(z.re, z.im)
                        if (r == 0.0) CellValue.Err(CellErr.Err.NUM)
                        else CellValue.Text(formatComplex(ln(r), kotlin.math.atan2(z.im, z.re), z.suffix))
                    }
                    "IMLOG2", "IMLOG10" -> {
                        val r = kotlin.math.hypot(z.re, z.im)
                        if (r == 0.0) CellValue.Err(CellErr.Err.NUM)
                        else {
                            val base = if (name == "IMLOG2") ln(2.0) else ln(10.0)
                            CellValue.Text(formatComplex(ln(r) / base, kotlin.math.atan2(z.im, z.re) / base, z.suffix))
                        }
                    }
                    "IMSIN" -> CellValue.Text(formatComplex(kotlin.math.sin(z.re) * kotlin.math.cosh(z.im), kotlin.math.cos(z.re) * kotlin.math.sinh(z.im), z.suffix))
                    "IMCSC" -> {
                        val sinRe = kotlin.math.sin(z.re) * kotlin.math.cosh(z.im)
                        val sinIm = kotlin.math.cos(z.re) * kotlin.math.sinh(z.im)
                        val den = sinRe * sinRe + sinIm * sinIm
                        if (den == 0.0) CellValue.Err(CellErr.Err.DIV0)
                        else CellValue.Text(formatComplex(sinRe / den, -sinIm / den, z.suffix))
                    }
                    "IMSEC" -> {
                        val cosRe = kotlin.math.cos(z.re) * kotlin.math.cosh(z.im)
                        val cosIm = -kotlin.math.sin(z.re) * kotlin.math.sinh(z.im)
                        val den = cosRe * cosRe + cosIm * cosIm
                        if (den == 0.0) CellValue.Err(CellErr.Err.DIV0)
                        else CellValue.Text(formatComplex(cosRe / den, -cosIm / den, z.suffix))
                    }
                    "IMSECH" -> {
                        val coshRe = kotlin.math.cosh(z.re) * kotlin.math.cos(z.im)
                        val coshIm = kotlin.math.sinh(z.re) * kotlin.math.sin(z.im)
                        val den = coshRe * coshRe + coshIm * coshIm
                        if (den == 0.0) CellValue.Err(CellErr.Err.DIV0)
                        else CellValue.Text(formatComplex(coshRe / den, -coshIm / den, z.suffix))
                    }
                    "IMSINH" -> CellValue.Text(formatComplex(kotlin.math.sinh(z.re) * kotlin.math.cos(z.im), kotlin.math.cosh(z.re) * kotlin.math.sin(z.im), z.suffix))
                    "IMCSCH" -> {
                        val sinhRe = kotlin.math.sinh(z.re) * kotlin.math.cos(z.im)
                        val sinhIm = kotlin.math.cosh(z.re) * kotlin.math.sin(z.im)
                        val den = sinhRe * sinhRe + sinhIm * sinhIm
                        if (den == 0.0) CellValue.Err(CellErr.Err.DIV0)
                        else CellValue.Text(formatComplex(sinhRe / den, -sinhIm / den, z.suffix))
                    }
                    "IMTAN" -> {
                        val sin2Re = kotlin.math.sin(2.0 * z.re)
                        val cosh2Im = kotlin.math.cosh(2.0 * z.im)
                        val den = kotlin.math.cos(2.0 * z.re) + cosh2Im
                        if (den == 0.0) CellValue.Err(CellErr.Err.DIV0)
                        else CellValue.Text(formatComplex(sin2Re / den, kotlin.math.sinh(2.0 * z.im) / den, z.suffix))
                    }
                    "IMCOSH" -> CellValue.Text(formatComplex(kotlin.math.cosh(z.re) * kotlin.math.cos(z.im), kotlin.math.sinh(z.re) * kotlin.math.sin(z.im), z.suffix))
                    "IMCOT" -> {
                        val sin2Re = kotlin.math.sin(2.0 * z.re)
                        val cosh2Im = kotlin.math.cosh(2.0 * z.im)
                        val den = kotlin.math.cos(2.0 * z.re) + cosh2Im
                        if (den == 0.0) CellValue.Err(CellErr.Err.DIV0)
                        else CellValue.Text(formatComplex(-sin2Re / den, -kotlin.math.sinh(2.0 * z.im) / den, z.suffix))
                    }
                    "IMCOTH" -> {
                        val sinh2Re = kotlin.math.sinh(2.0 * z.re)
                        val sin2Im = kotlin.math.sin(2.0 * z.im)
                        val den = kotlin.math.cosh(2.0 * z.re) - kotlin.math.cos(2.0 * z.im)
                        if (den == 0.0) CellValue.Err(CellErr.Err.DIV0)
                        else CellValue.Text(formatComplex(sinh2Re / den, -sin2Im / den, z.suffix))
                    }
                    else -> CellValue.Text(formatComplex(kotlin.math.cos(z.re) * kotlin.math.cosh(z.im), -kotlin.math.sin(z.re) * kotlin.math.sinh(z.im), z.suffix))
                }
            }
            "IMSUM", "IMPRODUCT" -> {
                if (args.isEmpty()) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny()?.let { return it }
                var accRe = if (name == "IMSUM") 0.0 else 1.0
                var accIm = 0.0
                var suf = 'i'
                for (a in args) {
                    val cells = exprTo2DGrid(a, env)?.flatten() ?: listOf(evalExpr(a, env))
                    for (c in cells) {
                        if (c is CellValue.Err) return c
                        val z = parseComplexText(c.displayText()) ?: return CellValue.Err(CellErr.Err.NUM)
                        if (z.suffix == 'j') suf = 'j'
                        if (name == "IMSUM") {
                            accRe += z.re; accIm += z.im
                        } else {
                            val nr = accRe * z.re - accIm * z.im
                            val ni = accRe * z.im + accIm * z.re
                            accRe = nr; accIm = ni
                        }
                    }
                }
                CellValue.Text(formatComplex(accRe, accIm, suf))
            }
            "IMSUB", "IMDIV", "IMPOWER" -> {
                if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(2)?.let { return it }
                val a = parseComplexText(evalExpr(args[0], env).displayText()) ?: return CellValue.Err(CellErr.Err.NUM)
                if (name == "IMPOWER") {
                    val p = numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)
                    val r = kotlin.math.hypot(a.re, a.im)
                    if (r == 0.0 && p <= 0.0) return CellValue.Err(CellErr.Err.NUM)
                    val rp = r.pow(p)
                    val theta = kotlin.math.atan2(a.im, a.re) * p
                    return CellValue.Text(formatComplex(rp * kotlin.math.cos(theta), rp * kotlin.math.sin(theta), a.suffix))
                }
                val b = parseComplexText(evalExpr(args[1], env).displayText()) ?: return CellValue.Err(CellErr.Err.NUM)
                val suf = if (a.suffix == 'j' || b.suffix == 'j') 'j' else 'i'
                if (name == "IMSUB") CellValue.Text(formatComplex(a.re - b.re, a.im - b.im, suf))
                else {
                    val den = b.re * b.re + b.im * b.im
                    if (den == 0.0) CellValue.Err(CellErr.Err.NUM)
                    else CellValue.Text(formatComplex((a.re * b.re + a.im * b.im) / den, (a.im * b.re - a.re * b.im) / den, suf))
                }
            }
            "COUPDAYS", "COUPDAYBS", "COUPDAYSNC", "COUPNUM", "COUPPCD", "COUPNCD" -> {
                if (args.size !in 3..4) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny()?.let { return it }
                val settle = numArg(0)?.toLong() ?: return CellValue.Err(CellErr.Err.VALUE)
                val mature = numArg(1)?.toLong() ?: return CellValue.Err(CellErr.Err.VALUE)
                val freq = numArg(2)?.toInt() ?: return CellValue.Err(CellErr.Err.VALUE)
                val basis = if (args.size == 4) (numArg(3)?.toInt() ?: return CellValue.Err(CellErr.Err.VALUE)) else 0
                if (settle >= mature || freq !in setOf(1, 2, 4) || basis !in 0..4) return CellValue.Err(CellErr.Err.NUM)
                val epoch = LocalDate.of(1899, 12, 30)
                val sDate = epoch.plusDays(settle)
                val mDate = epoch.plusDays(mature)
                val stepMonths = (12 / freq).toLong()
                var k = 0L
                var ncd: LocalDate
                while (k <= 10_000L) {
                    val prev = mDate.minusMonths(stepMonths * (k + 1))
                    if (!prev.isAfter(sDate)) {
                        val pcd = prev
                        ncd = mDate.minusMonths(stepMonths * k)
                        val coupNum = (k + 1).toDouble()
                        val daysInPeriod = if (basis == 0 || basis == 4) (360.0 / freq) else ChronoUnit.DAYS.between(pcd, ncd).toDouble()
                        val dayBs = if (basis == 0 || basis == 4) {
                            ((sDate.year - pcd.year) * 360 + (sDate.monthValue - pcd.monthValue) * 30 + (sDate.dayOfMonth.coerceAtMost(30) - pcd.dayOfMonth.coerceAtMost(30))).toDouble().coerceAtLeast(0.0)
                        } else ChronoUnit.DAYS.between(pcd, sDate).toDouble()
                        val dayNc = (daysInPeriod - dayBs).coerceAtLeast(0.0)
                        return when (name) {
                            "COUPDAYS" -> CellValue.Num(daysInPeriod)
                            "COUPDAYBS" -> CellValue.Num(dayBs)
                            "COUPDAYSNC" -> CellValue.Num(dayNc)
                            "COUPNUM" -> CellValue.Num(coupNum)
                            "COUPPCD" -> CellValue.Num(ChronoUnit.DAYS.between(epoch, pcd).toDouble())
                            else -> CellValue.Num(ChronoUnit.DAYS.between(epoch, ncd).toDouble())
                        }
                    }
                    k++
                }
                CellValue.Err(CellErr.Err.NUM)
            }
            "DURATION", "MDURATION" -> {
                if (args.size !in 5..6) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny()?.let { return it }
                val settle = numArg(0)?.toLong() ?: return CellValue.Err(CellErr.Err.VALUE)
                val mature = numArg(1)?.toLong() ?: return CellValue.Err(CellErr.Err.VALUE)
                val coupon = numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE)
                val yld = numArg(3) ?: return CellValue.Err(CellErr.Err.VALUE)
                val freq = numArg(4)?.toInt() ?: return CellValue.Err(CellErr.Err.VALUE)
                if (settle >= mature || coupon < 0.0 || yld < 0.0 || freq !in setOf(1, 2, 4)) return CellValue.Err(CellErr.Err.NUM)
                val years = (mature - settle).toDouble() / 365.0
                val n = kotlin.math.max(1, kotlin.math.ceil(years * freq).toInt())
                val c = 100.0 * coupon / freq
                val r = yld / freq
                var pvSum = 0.0
                var weightedSum = 0.0
                for (i in 1..n) {
                    val tYears = i.toDouble() / freq
                    val cf = if (i == n) c + 100.0 else c
                    val pv = cf / (1.0 + r).pow(i.toDouble())
                    pvSum += pv
                    weightedSum += tYears * pv
                }
                val macDur = weightedSum / pvSum
                CellValue.Num(normalizeNegZero(if (name == "DURATION") macDur else macDur / (1.0 + r)))
            }
            "BETA.DIST" -> {
                if (args.size !in 4..6) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny()?.let { return it }
                val x = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                val alpha = numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)
                val beta = numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE)
                val cum = evalExpr(args[3], env).let { (it as? CellValue.Bool)?.value ?: ((it as? CellValue.Num)?.value != 0.0) }
                val aBound = if (args.size >= 5) (numArg(4) ?: return CellValue.Err(CellErr.Err.VALUE)) else 0.0
                val bBound = if (args.size == 6) (numArg(5) ?: return CellValue.Err(CellErr.Err.VALUE)) else 1.0
                if (alpha <= 0.0 || beta <= 0.0 || x < aBound || x > bBound || aBound >= bBound) return CellValue.Err(CellErr.Err.NUM)
                val u = (x - aBound) / (bBound - aBound)
                val res = if (cum) incompleteBetaContinuedFraction(alpha, beta, u) else {
                    if (u <= 0.0 || u >= 1.0) 0.0
                    else exp((alpha - 1.0) * ln(u) + (beta - 1.0) * ln(1.0 - u) - (lnGammaLanczos(alpha) + lnGammaLanczos(beta) - lnGammaLanczos(alpha + beta))) / (bBound - aBound)
                }
                CellValue.Num(normalizeNegZero(res))
            }
            "TDIST.2T", "TDIST.RT" -> {
                if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(2)?.let { return it }
                val x = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                val df = floor(numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE))
                if (df < 1.0 || (name == "TDIST.2T" && x < 0.0)) return CellValue.Err(CellErr.Err.NUM)
                val ib = incompleteBetaContinuedFraction(df / 2.0, 0.5, df / (df + x * x))
                val p = if (name == "TDIST.2T") ib else if (x >= 0.0) 0.5 * ib else 1.0 - 0.5 * ib
                CellValue.Num(normalizeNegZero(p))
            }
            "F.DIST.RT" -> {
                if (args.size != 3) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(3)?.let { return it }
                val x = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                val d1 = floor(numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE))
                val d2 = floor(numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE))
                if (x < 0.0 || d1 < 1.0 || d2 < 1.0) return CellValue.Err(CellErr.Err.NUM)
                val u = (d1 * x) / (d1 * x + d2)
                CellValue.Num(normalizeNegZero(1.0 - incompleteBetaContinuedFraction(d1 / 2.0, d2 / 2.0, u)))
            }
            "FISHER" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(1)?.let { return it }
                val x = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                if (x <= -1.0 || x >= 1.0) return CellValue.Err(CellErr.Err.NUM)
                CellValue.Num(normalizeNegZero(0.5 * ln((1.0 + x) / (1.0 - x))))
            }
            "FISHERINV" -> {
                if (args.size != 1) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(1)?.let { return it }
                val y = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                CellValue.Num(normalizeNegZero(kotlin.math.tanh(y)))
            }
            "STANDARDIZE" -> {
                if (args.size != 3) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(3)?.let { return it }
                val x = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                val mean = numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)
                val sd = numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE)
                if (sd <= 0.0) return CellValue.Err(CellErr.Err.NUM)
                CellValue.Num(normalizeNegZero((x - mean) / sd))
            }
            "CONFIDENCE.T" -> {
                if (args.size != 3) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(3)?.let { return it }
                val alpha = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                val sd = numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)
                val n = floor(numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE))
                if (alpha <= 0.0 || alpha >= 1.0 || sd <= 0.0 || n < 1.0) return CellValue.Err(CellErr.Err.NUM)
                if (n == 1.0) return CellValue.Err(CellErr.Err.DIV0)
                val df = n - 1.0
                // Binary search t > 0 such that TDIST.2T(t, df) == alpha
                var lo = 0.0; var hi = 1e6
                repeat(80) {
                    val mid = 0.5 * (lo + hi)
                    val tail2 = incompleteBetaContinuedFraction(df / 2.0, 0.5, df / (df + mid * mid))
                    if (tail2 > alpha) lo = mid else hi = mid
                }
                val tCrit = 0.5 * (lo + hi)
                CellValue.Num(normalizeNegZero(tCrit * sd / sqrt(n)))
            }
            "HARMEAN", "DEVSQ", "AVEDEV", "MULTINOMIAL" -> {
                if (args.isEmpty()) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny()?.let { return it }
                val nums = collectAllNums() ?: return CellValue.Err(CellErr.Err.VALUE)
                if (nums.isEmpty()) return CellValue.Err(CellErr.Err.NUM)
                when (name) {
                    "HARMEAN" -> {
                        if (nums.any { it <= 0.0 }) return CellValue.Err(CellErr.Err.NUM)
                        CellValue.Num(normalizeNegZero(nums.size.toDouble() / nums.sumOf { 1.0 / it }))
                    }
                    "DEVSQ" -> {
                        val m = nums.average()
                        CellValue.Num(normalizeNegZero(nums.sumOf { (it - m) * (it - m) }))
                    }
                    "AVEDEV" -> {
                        val m = nums.average()
                        CellValue.Num(normalizeNegZero(nums.sumOf { abs(it - m) } / nums.size.toDouble()))
                    }
                    else -> {
                        if (nums.any { it < 0.0 }) return CellValue.Err(CellErr.Err.NUM)
                        val ints = nums.map { floor(it).toInt() }
                        val sumN = ints.sum()
                        var lnRes = lnGammaLanczos(sumN + 1.0)
                        for (v in ints) lnRes -= lnGammaLanczos(v + 1.0)
                        CellValue.Num(normalizeNegZero(round(exp(lnRes))))
                    }
                }
            }
            "TRIMMEAN" -> {
                if (args.size != 2) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(2)?.let { return it }
                val g = exprTo2DGrid(args[0], env) ?: return CellValue.Err(CellErr.Err.VALUE)
                val pct = numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)
                if (pct < 0.0 || pct >= 1.0) return CellValue.Err(CellErr.Err.NUM)
                val vals = g.flatten().mapNotNull { (it as? CellValue.Num)?.value }.sorted()
                if (vals.isEmpty()) return CellValue.Err(CellErr.Err.NUM)
                val dropPerSide = floor(vals.size * pct / 2.0).toInt()
                val kept = vals.subList(dropPerSide, vals.size - dropPerSide)
                if (kept.isEmpty()) return CellValue.Err(CellErr.Err.NUM)
                CellValue.Num(normalizeNegZero(kept.average()))
            }
            "SERIESSUM" -> {
                if (args.size != 4) return CellValue.Err(CellErr.Err.VALUE)
                errIfAny(4)?.let { return it }
                val x = numArg(0) ?: return CellValue.Err(CellErr.Err.VALUE)
                val n0 = numArg(1) ?: return CellValue.Err(CellErr.Err.VALUE)
                val step = numArg(2) ?: return CellValue.Err(CellErr.Err.VALUE)
                val coeffs = (exprTo2DGrid(args[3], env)?.flatten() ?: listOf(evalExpr(args[3], env))).map {
                    (it as? CellValue.Num)?.value ?: return CellValue.Err(CellErr.Err.VALUE)
                }
                var acc = 0.0
                for ((i, a) in coeffs.withIndex()) {
                    acc += a * x.pow(n0 + i * step)
                }
                CellValue.Num(normalizeNegZero(acc))
            }
            else -> CellValue.Err(CellErr.Err.NAME)
        }
    }

    // R127: formats a non-negative long with thousands separators (commas every 3 digits).
    private fun formatWithCommas(v: Long): String {
        val s = v.toString()
        if (s.length <= 3) return s
        val sb = StringBuilder()
        for (i in s.indices) {
            if (i > 0 && (s.length - i) % 3 == 0) sb.append(',')
            sb.append(s[i])
        }
        return sb.toString()
    }
}


