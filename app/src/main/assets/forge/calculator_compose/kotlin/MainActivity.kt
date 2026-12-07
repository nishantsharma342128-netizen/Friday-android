package __PKG__

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("app", Context.MODE_PRIVATE)
        setContent {
            val start = kitDark(LocalContext.current)
            var dark by remember { mutableStateOf(start) }
            KitTheme(dark = dark) {
                CalculatorScreen(onToggleTheme = {
                    dark = !dark
                    prefs.edit().putBoolean("dark", dark).apply()
                })
            }
        }
    }
}

private const val OPS = "+-*/%"

@Composable
fun CalculatorScreen(onToggleTheme: () -> Unit) {
    var expr by rememberSaveable { mutableStateOf("") }
    var history by rememberSaveable { mutableStateOf("") }
    var justEvaluated by rememberSaveable { mutableStateOf(false) }
    var results by remember { mutableIntStateOf(0) }
    val cs = MaterialTheme.colorScheme

    fun press(key: String) {
        val k = key.replace("×", "*").replace("÷", "/").replace("−", "-")
        val op = k in OPS
        var e = if (justEvaluated && !op) "" else expr
        justEvaluated = false
        if (op && e.isNotEmpty() && e.last() in OPS) e = e.dropLast(1)
        if (op && e.isEmpty() && k != "-") return
        expr = e + k
    }

    fun evaluate() {
        if (expr.isEmpty()) return
        try {
            val r = Parser(expr).parse()
            history = pretty(expr) + " ="
            expr = formatNumber(r)
            justEvaluated = true
            results++
        } catch (e: Exception) {
            history = "Galat input"
        }
    }

    val pop = remember { Animatable(1f) }
    LaunchedEffect(results) {
        if (results > 0) {
            pop.snapTo(1.08f)
            pop.animateTo(1f, spring(dampingRatio = 0.45f))
        }
    }

    Column(Modifier.fillMaxSize().background(cs.background)) {
        GradientHeader(
            title = "Calculator",
            subtitle = "Smart hisaab, ek tap mein",
            emoji = "🧮",
            actions = { HeaderAction("◐", onToggleTheme) }
        ) {
            Spacer(Modifier.height(26.dp))
        }
        AppCard(
            modifier = Modifier.padding(horizontal = 16.dp).offset(y = (-30).dp).weight(1f),
            padding = 20.dp
        ) {
            Text(
                "🧮 Result",
                style = MaterialTheme.typography.labelMedium,
                color = cs.primary,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(cs.primaryContainer)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
            Spacer(Modifier.weight(1f))
            Text(
                history,
                style = MaterialTheme.typography.bodyLarge,
                fontSize = 20.sp,
                color = cs.onSurfaceVariant,
                textAlign = TextAlign.End,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )
            val shown = if (expr.isEmpty()) "0" else pretty(expr)
            Text(
                shown,
                style = MaterialTheme.typography.displayLarge,
                fontSize = when {
                    shown.length > 14 -> 32.sp
                    shown.length > 9 -> 42.sp
                    else -> 54.sp
                },
                fontWeight = FontWeight.Bold,
                color = cs.onSurface,
                maxLines = 2,
                textAlign = TextAlign.End,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                    .graphicsLayer(scaleX = pop.value, scaleY = pop.value)
            )
        }
        val rows = listOf(
            listOf("C", "⌫", "%", "÷"),
            listOf("7", "8", "9", "×"),
            listOf("4", "5", "6", "−"),
            listOf("1", "2", "3", "+"),
            listOf("0", ".", "=")
        )
        Column(
            Modifier.fillMaxWidth().offset(y = (-18).dp).navigationBarsPadding().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            for (row in rows) {
                Row(Modifier.fillMaxWidth().height(74.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (key in row) {
                        val w = if (key == "0") 2f else 1f
                        CalcKey(key, w) {
                            when (key) {
                                "C" -> { expr = ""; history = "" }
                                "⌫" -> if (expr.isNotEmpty()) expr = expr.dropLast(1)
                                "=" -> evaluate()
                                else -> press(key)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RowScope.CalcKey(label: String, weight: Float, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val src = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(22.dp)
    val isOp = label in listOf("÷", "×", "−", "+")
    val isFn = label in listOf("C", "⌫", "%")
    var m = Modifier.weight(weight).fillMaxHeight().pressScale(src).clip(shape)
    m = when {
        label == "=" -> m.background(Kit.headerBrush)
        isOp -> m.background(cs.primaryContainer)
        else -> m.background(cs.surface).border(1.dp, cs.outline.copy(alpha = 0.7f), shape)
    }
    val fg = when {
        label == "=" -> Color.White
        label == "C" -> Kit.Danger
        isOp || isFn -> cs.primary
        else -> cs.onSurface
    }
    Box(
        m.clickable(interactionSource = src, indication = androidx.compose.material3.ripple(), onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            fontSize = if (isOp || label == "=") 28.sp else 26.sp,
            fontWeight = if (isOp || isFn || label == "=") FontWeight.SemiBold else FontWeight.Normal,
            color = fg
        )
    }
}

fun pretty(s: String): String = s.replace("*", "×").replace("/", "÷")

fun formatNumber(d: Double): String {
    if (d.isNaN() || d.isInfinite()) return "0"
    if (d == Math.rint(d) && Math.abs(d) < 1e15) return d.toLong().toString()
    return String.format(Locale.US, "%.8f", d).trimEnd('0').trimEnd('.')
}

/** Chhota parser: + - * / % aur unary minus. */
class Parser(private val s: String) {
    private var pos = 0

    fun parse(): Double {
        val v = expr()
        if (pos != s.length) throw IllegalArgumentException("bad input")
        return v
    }

    private fun expr(): Double {
        var v = term()
        while (pos < s.length) {
            when (s[pos]) {
                '+' -> { pos++; v += term() }
                '-' -> { pos++; v -= term() }
                else -> return v
            }
        }
        return v
    }

    private fun term(): Double {
        var v = factor()
        while (pos < s.length) {
            when (s[pos]) {
                '*' -> { pos++; v *= factor() }
                '/' -> {
                    pos++
                    val d = factor()
                    if (d == 0.0) throw ArithmeticException("div0")
                    v /= d
                }
                '%' -> { pos++; v /= 100.0 }
                else -> return v
            }
        }
        return v
    }

    private fun factor(): Double {
        if (pos < s.length && s[pos] == '-') {
            pos++
            return -factor()
        }
        val start = pos
        while (pos < s.length && (s[pos].isDigit() || s[pos] == '.')) pos++
        if (start == pos) throw IllegalArgumentException("number expected")
        return s.substring(start, pos).toDouble()
    }
}
