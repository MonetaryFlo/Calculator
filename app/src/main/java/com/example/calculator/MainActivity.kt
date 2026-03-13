package com.example.calculator

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.RequiresApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.calculator.ui.theme.CalculatorTheme
import kotlin.math.*


data class HistoryEntry(val expression: String, val result: String)

enum class CalcMode { BASIC, SCIENTIFIC }


/*
   CALCULATOR ENGINE
*/
object CalcEngine {

    private val precedence = mapOf('+' to 1, '-' to 1, '*' to 2, '/' to 2, '^' to 3)

    fun applyOp(op: Char, a: Double, b: Double): Double = when (op) {
        '+' -> a + b
        '-' -> a - b
        '*' -> a * b
        '/' -> {
            if (b == 0.0) throw ArithmeticException("Division by zero")
            a / b
        }
        '^' -> a.pow(b)
        else -> throw IllegalArgumentException("Unknown operator: $op")
    }

    /** Evaluate a stack of operands and operators (left to right) */
    fun evaluate(operands: List<Double>, operators: List<Char>): Double {
        if (operands.isEmpty()) throw IllegalStateException("No operands")
        val nums = ArrayDeque(operands)
        val ops  = ArrayDeque(operators)
        while (ops.isNotEmpty()) {
            val op = ops.removeLast()
            val b  = nums.removeLast()
            val a  = nums.removeLast()
            nums.addLast(applyOp(op, a, b))
        }
        return nums.first()
    }

    fun factorial(n: Double): Double {
        val ni = n.roundToInt()
        if (ni !in 0..170) throw ArithmeticException("Out of range")
        var r = 1.0
        for (i in 2..ni) r *= i
        return r
    }

    fun format(n: Double): String {
        if (!n.isFinite()) return "Error"
        val precise = "%.12g".format(n).toDoubleOrNull() ?: n
        val s = precise.toBigDecimal().stripTrailingZeros().toPlainString()
        return if (s.replace("-", "").replace(".", "").length > 13)
            "%.4e".format(n)
        else s
    }

    fun precedence(op: Char) = precedence[op] ?: 0
    fun isRightAssoc(op: Char) = op == '^'
}

class CalculatorState {
    var current    by mutableStateOf("0")
    var operands   by mutableStateOf(listOf<Double>())
    var operators  by mutableStateOf(listOf<Char>())
    var justEvaled by mutableStateOf(false)
    var hasError   by mutableStateOf(false)
    var memory     by mutableDoubleStateOf(0.0)
    var history    by mutableStateOf(listOf<HistoryEntry>())
    var isDeg      by mutableStateOf(true)
    var mode       by mutableStateOf(CalcMode.BASIC)


    val expression: String get() {
        return operands.mapIndexed { i, n ->
            CalcEngine.format(n) + if (i < operators.size) " ${displayOp(operators[i])} " else ""
        }.joinToString("")
    }


    fun onDigit(v: String) {
        if (hasError) return
        if (justEvaled) {
            current = if (v == "0") "0" else v
            operands = emptyList(); operators = emptyList()
            justEvaled = false
        } else if (current == "0" && v != "0") {
            current = v
        } else if (current == "0" && v == "0") {
            // no-op
        } else {
            if (current.replace("-","").replace(".","").length >= 16) return
            current += v
        }
    }

    fun onDot() {
        if (hasError) return
        if (justEvaled) { current = "0."; operands = emptyList(); operators = emptyList(); justEvaled = false; return }
        if (!current.contains('.')) current += "."
    }

    // ── operator ──────────────────────────────────────────────
    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    fun onOperator(op: Char) {
        if (hasError) return
        justEvaled = false
        val cur = current.toDoubleOrNull() ?: return

        while (
            operators.isNotEmpty() &&
            CalcEngine.precedence(operators.last()) >= CalcEngine.precedence(op) &&
            !CalcEngine.isRightAssoc(op)
        ) {
            val mutableOps  = operators.toMutableList()
            val mutableNums = operands.toMutableList()
            mutableNums.add(cur)
            val b   = mutableNums.removeLast()
            val a   = mutableNums.removeLast()
            val prevOp = mutableOps.removeLast()
            val res = CalcEngine.applyOp(prevOp, a, b)
            mutableNums.add(res)
            mutableOps.add(op)
            operands  = mutableNums
            operators = mutableOps
            current   = CalcEngine.format(res)
            return
        }

        operands  = operands + cur
        operators = operators + op
        current   = "0"
    }

    // ── equals ────────────────────────────────────────────────
    fun onEquals() {
        if (hasError || justEvaled) return
        if (operators.isEmpty()) { justEvaled = true; return }

        val nums = operands + (current.toDoubleOrNull() ?: run { hasError = true; return })
        val ops  = operators

        val exprStr = nums.mapIndexed { i, n ->
            CalcEngine.format(n) + if (i < ops.size) " ${displayOp(ops[i])} " else ""
        }.joinToString("")

        try {
            val result = CalcEngine.evaluate(nums, ops)
            if (!result.isFinite()) throw ArithmeticException("Infinite result")
            val resultStr = CalcEngine.format(result)

            history = (listOf(HistoryEntry(exprStr, resultStr)) + history).take(10)
            current    = resultStr
            operands   = emptyList()
            operators  = emptyList()
            justEvaled = true
            hasError   = false
        } catch (e: Exception) {
            current   = e.message ?: "Error"
            hasError  = true
            operands  = emptyList()
            operators = emptyList()
        }
    }

    // ── clear / back ──────────────────────────────────────────
    fun onClear() {
        current = "0"; operands = emptyList(); operators = emptyList()
        justEvaled = false; hasError = false
    }

    fun onBack() {
        if (hasError || justEvaled) { onClear(); return }
        current = if (current.length <= 1 || current == "-") "0" else current.dropLast(1)
    }

    // ── memory ────────────────────────────────────────────────
    fun onMemory(action: String) {
        if (hasError) return
        val cur = current.toDoubleOrNull() ?: 0.0
        when (action) {
            "MC" -> memory = 0.0
            "MR" -> { current = CalcEngine.format(memory); justEvaled = false }
            "M+" -> memory += cur
            "M-" -> memory -= cur
        }
    }

    // ── percentages────────────────────────────

    fun onPercent() {
        if (hasError) return
        val x = current.toDoubleOrNull() ?: return
        val result = if (operands.isNotEmpty()) {
            // contextual: x% of the left-hand operand
            val base = operands.last()
            base * (x / 100.0)
        } else {
            x / 100.0
        }
        current    = CalcEngine.format(result)
        justEvaled = false
    }

    // ── scientific ────────────────────────────────────────────
    fun onScientific(fn: String) {
        if (hasError) return
        val x = current.toDoubleOrNull() ?: return
        val toR: (Double) -> Double = { if (isDeg) Math.toRadians(it) else it }
        val fromR: (Double) -> Double = { if (isDeg) Math.toDegrees(it) else it }
        try {
            val r = when (fn) {
                "sin"  -> sin(toR(x))
                "cos"  -> cos(toR(x))
                "tan"  -> {
                    if (isDeg && abs(x % 180) == 90.0) throw ArithmeticException("Undefined")
                    tan(toR(x))
                }
                "asin" -> fromR(asin(x))
                "acos" -> fromR(acos(x))
                "atan" -> fromR(atan(x))
                "log"  -> { if (x <= 0) throw ArithmeticException("log of non-positive"); log10(x) }
                "ln"   -> { if (x <= 0) throw ArithmeticException("log of non-positive"); ln(x) }
                "sqrt" -> { if (x < 0) throw ArithmeticException("√ of negative"); sqrt(x) }
                "cbrt" -> x.pow(1.0/3.0)
                "sq"   -> x * x
                "cube" -> x * x * x
                "inv"  -> { if (x == 0.0) throw ArithmeticException("Division by zero"); 1.0 / x }
                "abs"  -> abs(x)
                "fact" -> CalcEngine.factorial(x)
                "neg"  -> { current = if (current.startsWith("-")) current.drop(1) else "-$current"; return }
                "pi"   -> Math.PI
                "e"    -> Math.E
                else   -> return
            }
            if (!r.isFinite()) throw ArithmeticException("Error")
            current    = CalcEngine.format(r)
            justEvaled = true
            hasError   = false
        } catch (e: Exception) {
            current   = e.message ?: "Error"
            hasError  = true
            operands  = emptyList()
            operators = emptyList()
        }
    }

    private fun displayOp(op: Char) = when(op) {
        '*' -> "×"; '/' -> "÷"; '-' -> "−"; '^' -> "^"; else -> op.toString()
    }
}

/* ══════════════════════════════════════════════════════════════
   COLORS
══════════════════════════════════════════════════════════════ */

object CalcColors {
    val Background   = Color(0xFF111318)
    val Surface      = Color(0xFF1A1D26)
    val Border       = Color(0xFF2C3145)
    val TextPrimary  = Color(0xFFE4E8F5)
    val TextSecond   = Color(0xFF9AA3C4)
    val Muted        = Color(0xFF555E80)
    val Accent       = Color(0xFF5B8CFF)
    val AccentAlt    = Color(0xFF8B5CF6)
    val Danger       = Color(0xFFFF6B8A)
    val Green        = Color(0xFF4CD97B)
    val Amber        = Color(0xFFFFB545)
    val DigitBg      = Color(0xFF1F2330)
    val OpBg         = Color(0xFF262D45)
    val FnBg         = Color(0xFF1C2235)
}

/* ══════════════════════════════════════════════════════════════
   COMPOSABLES
══════════════════════════════════════════════════════════════ */

class MainActivity : ComponentActivity() {
    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CalculatorTheme {
                CalculatorApp()
            }
        }
    }
}

@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
@Composable
fun CalculatorApp() {
    val state = remember { CalculatorState() }
    var showHistory by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CalcColors.Background)
            .systemBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // ── Header ─────────────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "CALC",
                    color = CalcColors.Muted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 3.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    // Mode toggle
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(CalcColors.Surface)
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        listOf(CalcMode.BASIC to "Basic", CalcMode.SCIENTIFIC to "Sci").forEach { (m, label) ->
                            val active = state.mode == m
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(if (active) CalcColors.Accent else Color.Transparent)
                                    .clickable { state.mode = m }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    label,
                                    color = if (active) Color.White else CalcColors.Muted,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 1.sp
                                )
                            }
                        }
                    }
                    // History button
                    SmallIconBtn(label = "⏱", active = showHistory) { showHistory = !showHistory }
                }
            }

            // ── History ────────────────────────────────────
            if (showHistory) {
                HistoryPanel(history = state.history) { entry ->
                    state.current = entry.result
                    state.justEvaled = true
                    state.hasError   = false
                    showHistory = false
                }
            }

            // ── Display ────────────────────────────────────
            DisplayPanel(state = state)

            // ── Buttons ────────────────────────────────────
            if (state.mode == CalcMode.SCIENTIFIC) {
                ScientificPanel(state = state)
            }
            BasicPanel(state = state)
        }
    }
}

@Composable
fun SmallIconBtn(label: String, active: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) CalcColors.Accent else CalcColors.Surface)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (active) Color.White else CalcColors.TextSecond, fontSize = 13.sp)
    }
}

@Composable
fun HistoryPanel(history: List<HistoryEntry>, onRecall: (HistoryEntry) -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 160.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(CalcColors.Surface)
            .padding(8.dp)
    ) {
        if (history.isEmpty()) {
            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                Text("No history yet", color = CalcColors.Muted, fontSize = 12.sp)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(history) { entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onRecall(entry) }
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            entry.expression,
                            color = CalcColors.TextSecond,
                            fontSize = 11.sp,
                            modifier = Modifier.weight(1f),
                            overflow = TextOverflow.Ellipsis,
                            maxLines = 1
                        )
                        Text(
                            "= ${entry.result}",
                            color = CalcColors.Accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    HorizontalDivider(color = CalcColors.Border, thickness = 0.5.dp)
                }
            }
        }
    }
}

@Composable
fun DisplayPanel(state: CalculatorState) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CalcColors.Surface)
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.fillMaxWidth()) {
            // memory + angle tags
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (state.memory != 0.0) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(CalcColors.Accent)
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("M", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                } else Spacer(Modifier.width(1.dp))

                if (state.mode == CalcMode.SCIENTIFIC) {
                    Text(
                        if (state.isDeg) "DEG" else "RAD",
                        color = CalcColors.Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp
                    )
                }
            }

            Spacer(Modifier.height(4.dp))

            // expression
            Text(
                state.expression.ifEmpty { "\u00a0" },
                color = CalcColors.TextSecond,
                fontSize = 12.sp,
                textAlign = TextAlign.End,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )

            // main display
            val displayColor by animateColorAsState(
                targetValue = when {
                    state.hasError  -> CalcColors.Danger
                    state.justEvaled -> CalcColors.Green
                    else -> CalcColors.TextPrimary
                },
                animationSpec = tween(200), label = "displayColor"
            )

            val fontSize = when {
                state.current.length > 14 -> 18.sp
                state.current.length > 10 -> 24.sp
                state.current.length > 7  -> 30.sp
                else -> 38.sp
            }

            Text(
                state.current,
                color = displayColor,
                fontSize = fontSize,
                fontWeight = FontWeight.Light,
                textAlign = TextAlign.End,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
                letterSpacing = (-0.5).sp
            )
        }
    }
}

/* ── Memory row + basic grid ─────────────────────────── */
@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
@Composable
fun BasicPanel(state: CalculatorState) {
    val memLoaded = state.memory != 0.0

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Memory row
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("MC","MR","M−","M+").forEach { lbl ->
                CalcButton(
                    label = lbl,
                    modifier = Modifier.weight(1f),
                    style = ButtonStyle.Mem(memLoaded),
                    onClick = { state.onMemory(lbl.replace("−","-")) }
                )
            }
        }

        // Row: C  ⌫  %  ÷
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CalcButton("C",  Modifier.weight(1f), ButtonStyle.Clear) { state.onClear() }
            CalcButton("⌫", Modifier.weight(1f), ButtonStyle.Back)  { state.onBack() }
            CalcButton("%",  Modifier.weight(1f), ButtonStyle.Fn)    { state.onPercent() }
            CalcButton("÷",  Modifier.weight(1f), ButtonStyle.Op)    { state.onOperator('/') }
        }

        // Rows 7-9, ×, 4-6, −, 1-3, +
        val numRows = listOf(
            listOf("7","8","9","×"),
            listOf("4","5","6","−"),
            listOf("1","2","3","+"),
        )
        numRows.forEach { row ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { lbl ->
                    val isOp = lbl in listOf("×","−","+")
                    CalcButton(
                        label = lbl,
                        modifier = Modifier.weight(1f),
                        style = if (isOp) ButtonStyle.Op else ButtonStyle.Digit,
                        onClick = {
                            when (lbl) {
                                "×" -> state.onOperator('*')
                                "−" -> state.onOperator('-')
                                "+" -> state.onOperator('+')
                                else -> state.onDigit(lbl)
                            }
                        }
                    )
                }
            }
        }

        // 0  .  =
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CalcButton("0", Modifier.weight(2f), ButtonStyle.Digit) { state.onDigit("0") }
            CalcButton(".", Modifier.weight(1f), ButtonStyle.Digit) { state.onDot() }
            CalcButton("=", Modifier.weight(1f), ButtonStyle.Eq)    { state.onEquals() }
        }
    }
}

/* ── Scientific panel ──────────────────────────────── */
@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
@Composable
fun ScientificPanel(state: CalculatorState) {
    val sciRows = listOf(
        listOf("sin","cos","tan","log","ln"),
        listOf("sin⁻¹","cos⁻¹","tan⁻¹","√","∛"),
        listOf("x²","x³","xʸ","|x|","n!"),
        listOf("π","e","1/x","±","DEG"),
    )
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        sciRows.forEach { row ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                row.forEach { lbl ->
                    CalcButton(
                        label = lbl,
                        modifier = Modifier.weight(1f),
                        style = if (lbl == "DEG" || lbl == "RAD") ButtonStyle.FnActive else ButtonStyle.Fn,
                        fontSize = 11,
                        height = 46,
                        onClick = {
                            when (lbl) {
                                "sin"  -> state.onScientific("sin")
                                "cos"  -> state.onScientific("cos")
                                "tan"  -> state.onScientific("tan")
                                "log"  -> state.onScientific("log")
                                "ln"   -> state.onScientific("ln")
                                "sin⁻¹"-> state.onScientific("asin")
                                "cos⁻¹"-> state.onScientific("acos")
                                "tan⁻¹"-> state.onScientific("atan")
                                "√"   -> state.onScientific("sqrt")
                                "∛"   -> state.onScientific("cbrt")
                                "x²"  -> state.onScientific("sq")
                                "x³"  -> state.onScientific("cube")
                                "xʸ"  -> state.onOperator('^')
                                "|x|" -> state.onScientific("abs")
                                "n!"  -> state.onScientific("fact")
                                "π"   -> state.onScientific("pi")
                                "e"   -> state.onScientific("e")
                                "1/x" -> state.onScientific("inv")
                                "±"   -> state.onScientific("neg")
                                "DEG","RAD" -> state.isDeg = !state.isDeg
                            }
                        }
                    )
                }
            }
        }
    }
}

/* ══════════════════════════════════════════════════════════════
   BUTTON STYLES
══════════════════════════════════════════════════════════════ */

sealed class ButtonStyle {
    object Digit   : ButtonStyle()
    object Op      : ButtonStyle()
    object Fn      : ButtonStyle()
    object FnActive: ButtonStyle()
    object Clear   : ButtonStyle()
    object Back    : ButtonStyle()
    object Eq      : ButtonStyle()
    data class Mem(val loaded: Boolean) : ButtonStyle()
}

@Composable
fun CalcButton(
    label: String,
    modifier: Modifier = Modifier,
    style: ButtonStyle = ButtonStyle.Digit,
    fontSize: Int = 16,
    height: Int = 62,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(if (isPressed) 0.93f else 1f, label = "scale")

    val (bg, fg, gradientColors) = when (style) {
        is ButtonStyle.Digit    -> Triple(CalcColors.DigitBg, CalcColors.TextPrimary, null)
        is ButtonStyle.Op       -> Triple(CalcColors.OpBg, CalcColors.Accent, null)
        is ButtonStyle.Fn       -> Triple(CalcColors.FnBg, CalcColors.TextSecond, null)
        is ButtonStyle.FnActive -> Triple(CalcColors.FnBg, CalcColors.Accent, null)
        is ButtonStyle.Clear    -> Triple(Color(0x1AFF6B8A), CalcColors.Danger, null)
        is ButtonStyle.Back     -> Triple(Color(0x0FFF6B8A), CalcColors.Danger, null)
        is ButtonStyle.Eq       -> Triple(Color.Transparent, Color.White,
            listOf(CalcColors.Accent, CalcColors.AccentAlt))
        is ButtonStyle.Mem      -> Triple(
            Color.Transparent,
            if (style.loaded) CalcColors.Amber else CalcColors.Muted,
            null
        )
    }

    Box(
        modifier = modifier
            .height(height.dp)
            .scale(scale)
            .clip(RoundedCornerShape(12.dp))
            .then(
                if (gradientColors != null)
                    Modifier.background(Brush.linearGradient(gradientColors))
                else
                    Modifier.background(bg)
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = fontSize.sp,
            fontWeight = when (style) {
                is ButtonStyle.Eq    -> FontWeight.Medium
                is ButtonStyle.Clear -> FontWeight.Bold
                else                 -> FontWeight.Normal
            },
            textAlign = TextAlign.Center
        )
    }
}

@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
@Preview(showBackground = true, backgroundColor = 0xFF111318)
@Composable
fun CalculatorPreview() {
    CalculatorTheme {
        CalculatorApp()
    }
}
