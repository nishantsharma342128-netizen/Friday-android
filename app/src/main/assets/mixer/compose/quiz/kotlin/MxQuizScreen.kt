package __PKG__

import android.content.Context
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MxQuizQuestion(val q: String, val options: List<String>, val answer: Int)

val MxQuizQuestions = listOf(
    MxQuizQuestion("Bharat ki rajdhani kya hai?", listOf("Mumbai", "New Delhi", "Kolkata", "Chennai"), 1),
    MxQuizQuestion("Ek saal mein kitne din hote hain (normal saal)?", listOf("360", "364", "365", "366"), 2),
    MxQuizQuestion("Sabse bada grah (planet) kaunsa hai?", listOf("Mangal", "Prithvi", "Shani", "Brihaspati (Jupiter)"), 3),
    MxQuizQuestion("Taj Mahal kis shehar mein hai?", listOf("Agra", "Jaipur", "Lucknow", "Delhi"), 0),
    MxQuizQuestion("Paani ka formula kya hai?", listOf("CO2", "H2O", "O2", "NaCl"), 1),
    MxQuizQuestion("Bharat ka rashtriya pashu kaunsa hai?", listOf("Sher", "Haathi", "Baagh (Tiger)", "Mor"), 2),
    MxQuizQuestion("Android kis company ne banaya (aaj ka maalik)?", listOf("Apple", "Google", "Microsoft", "Samsung"), 1),
    MxQuizQuestion("12 × 12 kitna hota hai?", listOf("124", "144", "132", "154"), 1)
)

@Composable
fun MxQuizOption(letter: String, text: String, state: Int, onClick: () -> Unit) {
    // state: 0 = normal, 1 = sahi, 2 = galat (chuna hua), 3 = baaki (dim)
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(Kit.Radius)
    val dark = cs.background.luminance() < 0.5f
    val accent = when (state) { 1 -> Kit.Success; 2 -> Kit.Danger; else -> cs.primary }
    val bg = when (state) { 1 -> Kit.Success.copy(alpha = 0.14f); 2 -> Kit.Danger.copy(alpha = 0.14f); else -> cs.surface }
    val stroke = when (state) { 1 -> Kit.Success; 2 -> Kit.Danger; else -> cs.outline.copy(alpha = 0.7f) }
    val src = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(src)
            .clip(shape)
            .background(bg)
            .border(if (state == 1 || state == 2) 2.dp else 1.dp, stroke, shape)
            .clickable(interactionSource = src, indication = androidx.compose.material3.ripple()) { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(if (state == 1 || state == 2) accent else if (dark) cs.surfaceVariant else cs.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Text(
                when (state) { 1 -> "✓"; 2 -> "✕"; else -> letter },
                style = MaterialTheme.typography.titleMedium,
                color = if (state == 1 || state == 2 || dark) Color.White else cs.primary
            )
        }
        Spacer(Modifier.width(14.dp))
        Text(
            text,
            style = MaterialTheme.typography.titleMedium,
            color = if (state == 3) cs.onSurfaceVariant else cs.onSurface,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
fun MxQuizScreen() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("app", Context.MODE_PRIVATE) }
    var best by remember { mutableStateOf(prefs.getInt("mx_quiz_best", 0)) }
    var index by remember { mutableStateOf(0) }
    var score by remember { mutableStateOf(0) }
    var picked by remember { mutableStateOf(-1) }
    var finished by remember { mutableStateOf(false) }
    val total = MxQuizQuestions.size
    val cs = MaterialTheme.colorScheme

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (finished) {
            AnimatedItem(0) {
                AppCard(padding = 24.dp) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(112.dp).clip(CircleShape).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
                            Text(if (score == total) "🏆" else if (score >= total / 2) "🎉" else "💪", fontSize = 54.sp)
                        }
                        Spacer(Modifier.height(16.dp))
                        Text("Quiz khatam!", style = MaterialTheme.typography.headlineMedium, color = cs.onSurface)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            when {
                                score == total -> "Ekdum perfect! 🔥"
                                score >= total / 2 -> "Badhiya! Thoda aur practice"
                                else -> "Koi baat nahi, phir se try karo"
                            },
                            style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant, textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(18.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            StatChip("$score / $total", "tumhara score", modifier = Modifier.weight(1f))
                            StatChip("$best / $total", "best score", modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
            PrimaryButton("🔁 Phir se khelo", onClick = { index = 0; score = 0; picked = -1; finished = false }, modifier = Modifier.fillMaxWidth())
        } else {
            val q = MxQuizQuestions[index]
            AppCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("SAWAL ${index + 1} / $total", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                        Spacer(Modifier.height(2.dp))
                        Text("Score $score  ·  Best $best", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                    }
                    Text("🎯", fontSize = 28.sp)
                }
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(
                    progress = { (index + 1).toFloat() / total },
                    color = cs.primary,
                    trackColor = cs.primaryContainer,
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50))
                )
            }
            key(index) {
                AnimatedItem(0) {
                    AppCard(padding = 20.dp) {
                        Text("❓", fontSize = 28.sp)
                        Spacer(Modifier.height(8.dp))
                        Text(q.q, style = MaterialTheme.typography.titleLarge, color = cs.onSurface)
                    }
                }
            }
            q.options.forEachIndexed { i, opt ->
                val state = when {
                    picked == -1 -> 0
                    i == q.answer -> 1
                    i == picked -> 2
                    else -> 3
                }
                key(index, i) {
                    AnimatedItem(i + 1) {
                        MxQuizOption(letter = "ABCD".getOrElse(i) { '•' }.toString(), text = opt, state = state) {
                            if (picked == -1) {
                                picked = i
                                if (i == q.answer) score += 1
                            }
                        }
                    }
                }
            }
            if (picked != -1) {
                val ok = picked == q.answer
                Text(
                    if (ok) "Sahi jawab! 👏" else "Galat. Sahi jawab: ${q.options[q.answer]}",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (ok) Kit.Success else Kit.Danger,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background((if (ok) Kit.Success else Kit.Danger).copy(alpha = 0.10f))
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                )
                PrimaryButton(
                    if (index + 1 < total) "Agla sawal ➜" else "Result dekho 🏁",
                    onClick = {
                        if (index + 1 < total) {
                            index += 1
                            picked = -1
                        } else {
                            if (score > best) {
                                best = score
                                prefs.edit().putInt("mx_quiz_best", score).apply()
                            }
                            finished = true
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
