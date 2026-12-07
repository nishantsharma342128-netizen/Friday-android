package __PKG__

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlinx.coroutines.delay

object MxTimerUtil {
    fun clock(ms: Long, withCenti: Boolean): String {
        val total = ms / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        val base = if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%02d:%02d", m, s)
        return if (withCenti) base + String.format(Locale.US, ".%02d", (ms % 1000) / 10) else base
    }

    fun vibrate(ctx: Context, ms: Long) {
        try {
            val v = ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
            else @Suppress("DEPRECATION") v.vibrate(ms)
        } catch (e: Exception) {
        }
    }
}

/** Gradient progress ring with content in the middle. */
@Composable
private fun MxTimerRing(progress: Float, content: @Composable () -> Unit) {
    val track = MaterialTheme.colorScheme.primaryContainer
    val brush = Kit.headerBrush
    Box(Modifier.size(250.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(8.dp)) {
            val w = 16.dp.toPx()
            drawArc(color = track, startAngle = 0f, sweepAngle = 360f, useCenter = false, style = Stroke(width = w))
            if (progress > 0f) {
                drawArc(brush = brush, startAngle = -90f, sweepAngle = 360f * progress.coerceIn(0f, 1f), useCenter = false,
                    style = Stroke(width = w, cap = StrokeCap.Round))
            }
        }
        Box(
            Modifier.size(196.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface),
            contentAlignment = Alignment.Center
        ) { content() }
    }
}

@Composable
private fun MxTimerPill(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(50)
    Box(
        modifier.height(44.dp).clip(shape)
            .then(if (selected) Modifier.background(Kit.headerBrush) else Modifier.background(cs.surface))
            .clickable(onClick = onClick).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, style = MaterialTheme.typography.labelLarge, color = if (selected) Color.White else cs.onSurfaceVariant, maxLines = 1) }
}

@Composable
private fun MxTimerSoft(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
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
fun MxTimerScreen() {
    var tab by remember { mutableIntStateOf(0) }
    val cs = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp).fillMaxWidth().clip(RoundedCornerShape(50))
                .background(cs.surfaceVariant).border(1.dp, cs.outline.copy(alpha = 0.6f), RoundedCornerShape(50)).padding(4.dp)
        ) {
            MxTimerPill("⏳ Countdown", tab == 0, { tab = 0 }, Modifier.weight(1f))
            MxTimerPill("⏱️ Stopwatch", tab == 1, { tab = 1 }, Modifier.weight(1f))
        }
        if (tab == 0) MxTimerCountdown() else MxTimerStopwatch()
    }
}

@Composable
fun MxTimerCountdown() {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val prefs = remember { ctx.getSharedPreferences("app", Context.MODE_PRIVATE) }
    var minText by remember { mutableStateOf(prefs.getInt("mx_timer_min", 1).toString()) }
    var secText by remember { mutableStateOf(prefs.getInt("mx_timer_sec", 0).toString()) }
    var totalMs by remember { mutableLongStateOf(0L) }
    var leftMs by remember { mutableLongStateOf(0L) }
    var running by remember { mutableStateOf(false) }

    LaunchedEffect(running) {
        if (running) {
            var last = SystemClock.elapsedRealtime()
            while (running && leftMs > 0) {
                delay(100)
                val now = SystemClock.elapsedRealtime()
                leftMs = (leftMs - (now - last)).coerceAtLeast(0)
                last = now
            }
            if (running && leftMs <= 0L) {
                running = false
                MxTimerUtil.vibrate(ctx, 800)
                Toast.makeText(ctx, "⏰ Time khatam!", Toast.LENGTH_LONG).show()
            }
        }
    }
    val idle = !running && leftMs == 0L
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = cs.primary, unfocusedBorderColor = cs.outline,
        focusedContainerColor = cs.surface, unfocusedContainerColor = cs.surfaceVariant
    )

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val progress = if (totalMs > 0) leftMs.toFloat() / totalMs.toFloat() else 0f
        MxTimerRing(if (idle) 1f else progress) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val shownMs = if (leftMs > 0 || running) leftMs else ((minText.toLongOrNull() ?: 0L) * 60L + (secText.toLongOrNull() ?: 0L).coerceAtMost(59)) * 1000L
                val shownTxt = MxTimerUtil.clock(shownMs, false)
                Text(shownTxt, style = if (shownTxt.length > 5) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.displayLarge, color = cs.onSurface, fontFamily = FontFamily.Monospace)
                Text(if (running) "chal raha hai" else if (leftMs > 0) "ruka hua ⏸" else "set karo",
                    style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        AppCard(padding = 14.dp, modifier = Modifier.alpha(if (idle) 1f else 0.55f)) {
            Row {
                OutlinedTextField(
                    value = minText,
                    onValueChange = { v -> minText = v.filter { it.isDigit() }.take(3) },
                    label = { Text("Minute") }, singleLine = true, enabled = idle,
                    shape = RoundedCornerShape(16.dp), colors = fieldColors,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(10.dp))
                OutlinedTextField(
                    value = secText,
                    onValueChange = { v -> secText = v.filter { it.isDigit() }.take(2) },
                    label = { Text("Second") }, singleLine = true, enabled = idle,
                    shape = RoundedCornerShape(16.dp), colors = fieldColors,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (preset in listOf(1, 5, 10, 25)) {
                    val sel = idle && minText == preset.toString() && (secText == "0" || secText.isEmpty())
                    Box(
                        Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(50))
                            .then(if (sel) Modifier.background(Kit.headerBrush) else Modifier.background(cs.primaryContainer))
                            .clickable { if (!running) { minText = preset.toString(); secText = "0"; leftMs = 0L; totalMs = 0L } },
                        contentAlignment = Alignment.Center
                    ) { Text("${preset}m", style = MaterialTheme.typography.labelLarge, color = if (sel) Color.White else if (cs.background.luminance() < 0.5f) cs.onSurface else cs.primary) }
                }
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            PrimaryButton(if (running) "⏸ Pause" else if (leftMs > 0) "▶ Resume" else "▶ Start", onClick = {
                if (running) {
                    running = false
                } else {
                    var ok = true
                    if (leftMs <= 0L) {
                        val m = minText.toIntOrNull() ?: 0
                        val s = (secText.toIntOrNull() ?: 0).coerceAtMost(59)
                        val ms = (m * 60L + s) * 1000L
                        if (ms <= 0L) {
                            Toast.makeText(ctx, "Pehle time daalo", Toast.LENGTH_SHORT).show()
                            ok = false
                        } else {
                            prefs.edit().putInt("mx_timer_min", m).putInt("mx_timer_sec", s).apply()
                            totalMs = ms
                            leftMs = ms
                        }
                    }
                    if (ok) running = true
                }
            }, modifier = Modifier.weight(1.4f))
            MxTimerSoft("↺ Reset", onClick = { running = false; leftMs = 0L; totalMs = 0L }, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
fun MxTimerStopwatch() {
    val cs = MaterialTheme.colorScheme
    var elapsed by remember { mutableLongStateOf(0L) }
    var running by remember { mutableStateOf(false) }
    val laps = remember { mutableStateListOf<Long>() }

    LaunchedEffect(running) {
        if (running) {
            var last = SystemClock.elapsedRealtime()
            while (running) {
                delay(30)
                val now = SystemClock.elapsedRealtime()
                elapsed += now - last
                last = now
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        MxTimerRing((elapsed % 60000L) / 60000f) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val swTxt = MxTimerUtil.clock(elapsed, false)
                Text(swTxt, style = if (swTxt.length > 5) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.displayLarge, color = cs.onSurface, fontFamily = FontFamily.Monospace)
                Text(String.format(Locale.US, ".%02d", (elapsed % 1000) / 10), style = MaterialTheme.typography.titleLarge, color = cs.primary, fontFamily = FontFamily.Monospace)
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            PrimaryButton(if (running) "⏸ Pause" else if (elapsed > 0) "▶ Resume" else "▶ Start", onClick = { running = !running }, modifier = Modifier.weight(1.3f))
            MxTimerSoft("🏁 Lap", onClick = { if (running) laps.add(0, elapsed) }, modifier = Modifier.weight(1f).alpha(if (running) 1f else 0.5f))
            OutlineButton("↺", onClick = { running = false; elapsed = 0L; laps.clear() }, modifier = Modifier.weight(0.7f))
        }
        Spacer(modifier = Modifier.height(16.dp))
        if (laps.isEmpty()) {
            Text("🏁 Laps yahan dikhenge", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
        } else {
            AppCard(padding = 0.dp, modifier = Modifier.weight(1f)) {
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    itemsIndexed(laps) { index, lap ->
                        val prev = if (index + 1 < laps.size) laps[index + 1] else 0L
                        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(32.dp).clip(CircleShape).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
                                Text("${laps.size - index}", style = MaterialTheme.typography.labelLarge, color = cs.primary)
                            }
                            Spacer(Modifier.width(12.dp))
                            Text("+" + MxTimerUtil.clock(lap - prev, true), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                            Text(MxTimerUtil.clock(lap, true), style = MaterialTheme.typography.titleMedium, color = cs.onSurface, fontFamily = FontFamily.Monospace)
                        }
                        if (index < laps.size - 1) HorizontalDivider(color = cs.outline.copy(alpha = 0.5f), modifier = Modifier.padding(horizontal = 16.dp))
                    }
                }
            }
        }
    }
}
