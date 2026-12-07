package __PKG__

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object MxCounterUtil {
    fun vibrate(ctx: Context, ms: Long) {
        try {
            val v = ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
            else @Suppress("DEPRECATION") v.vibrate(ms)
        } catch (e: Exception) {
        }
    }
}

@Composable
private fun MxCounterChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier.height(40.dp).clip(RoundedCornerShape(50))
            .then(if (selected) Modifier.background(Kit.headerBrush) else Modifier.background(cs.primaryContainer))
            .clickable(onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, style = MaterialTheme.typography.labelLarge, color = if (selected) Color.White else if (cs.background.luminance() < 0.5f) cs.onSurface else cs.primary, maxLines = 1) }
}

@Composable
private fun MxCounterSoft(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val dk = cs.background.luminance() < 0.5f
    Box(
        modifier.height(52.dp).clip(RoundedCornerShape(Kit.ButtonRadius))
            .background(if (dk) cs.surfaceVariant else cs.primaryContainer)
            .then(if (dk) Modifier.border(1.dp, cs.outline, RoundedCornerShape(Kit.ButtonRadius)) else Modifier)
            .clickable(onClick = onClick).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, style = MaterialTheme.typography.labelLarge, color = if (dk) cs.onSurface else cs.primary, maxLines = 1) }
}

@Composable
private fun MxCounterStat(value: String, label: String, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val dk = cs.background.luminance() < 0.5f
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(if (dk) cs.surfaceVariant else cs.primaryContainer).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text(value, style = MaterialTheme.typography.titleLarge, color = if (dk) cs.onSurface else cs.primary)
        Text(label, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
    }
}

@Composable
fun MxCounterScreen() {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val prefs = remember { ctx.getSharedPreferences("app", Context.MODE_PRIVATE) }
    var count by remember { mutableIntStateOf(prefs.getInt("mx_counter_count", 0)) }
    var goal by remember { mutableIntStateOf(prefs.getInt("mx_counter_goal", 33)) }
    var rounds by remember { mutableIntStateOf(prefs.getInt("mx_counter_rounds", 0)) }
    var askReset by remember { mutableStateOf(false) }
    var askGoal by remember { mutableStateOf(false) }
    val save: () -> Unit = {
        prefs.edit().putInt("mx_counter_count", count).putInt("mx_counter_goal", goal).putInt("mx_counter_rounds", rounds).apply()
    }
    val change: (Int) -> Unit = { d ->
        count = (count + d).coerceAtLeast(0)
        if (d > 0 && goal > 0 && count % goal == 0) {
            rounds += 1
            MxCounterUtil.vibrate(ctx, 500)
            Toast.makeText(ctx, "🎉 Goal $goal poora!", Toast.LENGTH_SHORT).show()
        } else if (d > 0) {
            MxCounterUtil.vibrate(ctx, 20)
        }
        save()
    }
    val pop = remember { Animatable(1f) }
    LaunchedEffect(count) {
        pop.snapTo(1.12f)
        pop.animateTo(1f, spring(dampingRatio = 0.45f))
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val inRound = if (goal > 0) count % goal else count
        val shown = if (goal > 0 && count > 0 && inRound == 0) goal else inRound
        AppCard(padding = 16.dp) {
            SectionTitle("🎯 Goal chuno")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (g in listOf(33, 99, 100)) {
                    MxCounterChip("$g", goal == g, { goal = g; save() }, Modifier.weight(1f))
                }
                MxCounterChip(if (goal in listOf(33, 99, 100)) "Custom" else "✏ $goal", goal !in listOf(33, 99, 100), { askGoal = true }, Modifier.weight(1.5f))
            }
            Spacer(Modifier.height(14.dp))
            LinearProgressIndicator(
                progress = { if (goal > 0) shown.toFloat() / goal else 0f },
                modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(10.dp)),
                color = cs.primary,
                trackColor = cs.primaryContainer
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MxCounterStat("$shown / $goal", "Is round mein", Modifier.weight(1f))
                MxCounterStat("$rounds", "Round poore 🏆", Modifier.weight(1f))
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        val src = remember { MutableInteractionSource() }
        val shape = RoundedCornerShape(Kit.Radius + 12.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .pressScale(src)
                .shadow(Kit.Elevation + 4.dp, shape)
                .clip(shape)
                .background(Kit.headerBrush)
                .clickable(interactionSource = src, indication = androidx.compose.material3.ripple(color = Color.White)) { change(1) },
            contentAlignment = Alignment.Center
        ) {
            Box(Modifier.size(230.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f)))
            Box(Modifier.size(170.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$count", fontSize = if (count > 9999) 64.sp else 88.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.scale(pop.value))
                Text("👆 Tap karo  +1", style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.9f))
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            MxCounterSoft("−1", onClick = { change(-1) }, modifier = Modifier.weight(1f))
            OutlineButton("↺ Reset", onClick = { askReset = true }, modifier = Modifier.weight(1f))
        }
    }

    if (askReset) {
        AlertDialog(
            onDismissRequest = { askReset = false },
            shape = RoundedCornerShape(28.dp),
            containerColor = cs.surface,
            icon = { Text("↺", fontSize = 28.sp, color = cs.primary) },
            title = { Text("Counter 0 karein?", style = MaterialTheme.typography.titleLarge) },
            text = { Text("Count $count aur rounds $rounds dono 0 ho jayenge.", color = cs.onSurfaceVariant) },
            confirmButton = { TextButton(onClick = { count = 0; rounds = 0; save(); askReset = false }) { Text("Haan, reset", color = Kit.Danger, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { askReset = false }) { Text("Nahi") } }
        )
    }
    if (askGoal) {
        var txt by remember { mutableStateOf(goal.toString()) }
        AlertDialog(
            onDismissRequest = { askGoal = false },
            shape = RoundedCornerShape(28.dp),
            containerColor = cs.surface,
            icon = { Text("🎯", fontSize = 28.sp) },
            title = { Text("Apna goal daalo", style = MaterialTheme.typography.titleLarge) },
            text = {
                OutlinedTextField(
                    value = txt,
                    onValueChange = { v -> txt = v.filter { it.isDigit() }.take(6) },
                    singleLine = true,
                    label = { Text("Goal (1 se upar)") },
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = cs.primary, unfocusedBorderColor = cs.outline),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val g = txt.toIntOrNull() ?: 0
                    if (g > 0) { goal = g; save(); askGoal = false } else Toast.makeText(ctx, "Sahi number daalo", Toast.LENGTH_SHORT).show()
                }) { Text("Set karo", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { askGoal = false }) { Text("Cancel") } }
        )
    }
}
