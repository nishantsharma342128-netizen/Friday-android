package __PKG__

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

@Composable
fun MxCalcKey(k: String, modifier: Modifier = Modifier, onPress: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val dark = cs.background.luminance() < 0.5f
    val isOp = k in listOf("+", "−", "×", "÷")
    val isEq = k == "="
    val isFn = k in listOf("C", "⌫", "%")
    val shape = RoundedCornerShape(Kit.Radius)
    val src = remember { MutableInteractionSource() }
    var m = modifier.height(64.dp).pressScale(src).clip(shape)
    m = when {
        isEq -> m.background(Kit.headerBrush)
        isOp -> m.background(if (dark) cs.primary.copy(alpha = 0.45f) else cs.primaryContainer)
        isFn -> m.background(cs.surfaceVariant)
        else -> m.background(cs.surface).border(1.dp, cs.outline.copy(alpha = 0.6f), shape)
    }
    Box(
        modifier = m.clickable(interactionSource = src, indication = androidx.compose.material3.ripple()) { onPress(k) },
        contentAlignment = Alignment.Center
    ) {
        Text(
            k,
            fontSize = if (isOp || isEq) 28.sp else 24.sp,
            style = MaterialTheme.typography.titleLarge,
            color = when {
                isEq -> Color.White
                isOp -> if (dark) Color.White else cs.primary
                k == "C" -> Kit.Danger
                isFn -> cs.onSurfaceVariant
                else -> cs.onSurface
            }
        )
    }
}

fun MxCalcFormat(v: BigDecimal): String {
    val r = v.round(MathContext(12, RoundingMode.HALF_UP)).stripTrailingZeros()
    val s = if (r.abs() >= BigDecimal("1E12") || (r.signum() != 0 && r.abs() < BigDecimal("1E-9"))) r.toString() else r.toPlainString()
    return if (s == "-0") "0" else s
}

fun MxCalcApply(a: BigDecimal, b: BigDecimal, op: String): BigDecimal? = when (op) {
    "+" -> a.add(b)
    "−" -> a.subtract(b)
    "×" -> a.multiply(b)
    "÷" -> if (b.signum() == 0) null else a.divide(b, MathContext(20, RoundingMode.HALF_UP))
    else -> b
}

@Composable
fun MxCalcScreen() {
    var display by remember { mutableStateOf("0") }
    var acc by remember { mutableStateOf<BigDecimal?>(null) }
    var op by remember { mutableStateOf("") }
    var fresh by remember { mutableStateOf(true) }
    var history by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    fun current(): BigDecimal = try { BigDecimal(display) } catch (e: Exception) { BigDecimal.ZERO }

    fun clear() { display = "0"; acc = null; op = ""; fresh = true; history = ""; error = "" }

    fun commit(): Boolean {
        val a = acc
        if (a != null && op.isNotEmpty() && !fresh) {
            val r = MxCalcApply(a, current(), op)
            if (r == null) {
                clear()
                error = "Zero se divide nahi hota ⚠️"
                return false
            }
            display = MxCalcFormat(r)
            acc = r
        } else if (a == null) {
            acc = current()
        }
        return true
    }

    fun press(k: String) {
        if (error.isNotEmpty() && k != "C") error = ""
        when (k) {
            "C" -> clear()
            "⌫" -> {
                if (!fresh) {
                    display = if (display.length <= 1 || (display.length == 2 && display.startsWith("-"))) "0" else display.dropLast(1)
                    if (display == "0") fresh = true
                }
            }
            "." -> {
                if (fresh) { display = "0."; fresh = false } else if (!display.contains(".")) display += "."
            }
            "%" -> {
                val v = current()
                val a = acc
                val r = if (a != null && (op == "+" || op == "−")) a.multiply(v).divide(BigDecimal(100)) else v.divide(BigDecimal(100))
                display = MxCalcFormat(r)
                fresh = false
            }
            "+", "−", "×", "÷" -> {
                if (op.isNotEmpty() && fresh) {
                    op = k
                } else {
                    if (!commit()) return
                    op = k
                }
                history = display + " " + k
                fresh = true
            }
            "=" -> {
                val a = acc
                if (a != null && op.isNotEmpty()) {
                    val b = current()
                    val r = MxCalcApply(a, b, op)
                    if (r == null) {
                        clear()
                        error = "Zero se divide nahi hota ⚠️"
                        return
                    }
                    history = MxCalcFormat(a) + " " + op + " " + MxCalcFormat(b) + " ="
                    display = MxCalcFormat(r)
                    acc = null
                    op = ""
                    fresh = true
                }
            }
            else -> {
                if (fresh) { display = k; fresh = false } else if (display.length < 15) display = if (display == "0") k else display + k
                if (op.isEmpty() && acc != null) acc = null
            }
        }
    }

    val rows = listOf(
        listOf("C", "⌫", "%", "÷"),
        listOf("7", "8", "9", "×"),
        listOf("4", "5", "6", "−"),
        listOf("1", "2", "3", "+"),
        listOf("0", ".", "=")
    )
    var bump by remember { mutableStateOf(false) }
    val pop by animateFloatAsState(if (bump) 1.06f else 1f, spring(dampingRatio = 0.45f), label = "pop")
    LaunchedEffect(bump) { if (bump) bump = false }
    val cs = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        AppCard(modifier = Modifier.weight(1f), padding = 20.dp) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
                Column(horizontalAlignment = Alignment.End, modifier = Modifier.fillMaxWidth()) {
                    if (op.isNotEmpty()) {
                        Text(
                            op,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (cs.background.luminance() < 0.5f) Color.White else cs.primary,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(cs.primaryContainer).padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    Text(
                        if (error.isNotEmpty()) error else history,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (error.isNotEmpty()) cs.error else cs.onSurfaceVariant,
                        textAlign = TextAlign.End,
                        maxLines = 1
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        display,
                        style = MaterialTheme.typography.displayLarge,
                        fontSize = if (display.length > 10) 36.sp else 54.sp,
                        color = cs.onSurface,
                        textAlign = TextAlign.End,
                        maxLines = 1,
                        modifier = Modifier.scale(pop)
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        rows.forEach { row ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { k ->
                    MxCalcKey(k, modifier = Modifier.weight(if (k == "0") 2f else 1f)) {
                        press(it)
                        if (it == "=") bump = true
                    }
                }
            }
        }
    }
}
