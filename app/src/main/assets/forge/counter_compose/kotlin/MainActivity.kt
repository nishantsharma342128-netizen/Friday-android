package __PKG__

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val GOALS = listOf(11, 21, 51, 108, 1000)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("app", Context.MODE_PRIVATE)
        setContent {
            val start = kitDark(LocalContext.current)
            var dark by remember { mutableStateOf(start) }
            KitTheme(dark = dark) {
                CounterScreen(prefs, onToggleTheme = {
                    dark = !dark
                    prefs.edit().putBoolean("dark", dark).apply()
                })
            }
        }
    }
}

@Suppress("DEPRECATION")
fun vibrate(context: Context) {
    try {
        val v = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        if (Build.VERSION.SDK_INT >= 26) {
            v.vibrate(VibrationEffect.createOneShot(400, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            v.vibrate(400)
        }
    } catch (e: Exception) {
    }
}

@Composable
fun CounterScreen(prefs: SharedPreferences, onToggleTheme: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var count by remember { mutableIntStateOf(prefs.getInt("count", 0)) }
    var goal by remember { mutableIntStateOf(prefs.getInt("goal", 108)) }
    var taps by remember { mutableIntStateOf(0) }

    fun save() {
        prefs.edit().putInt("count", count).putInt("goal", goal).apply()
    }

    fun change(d: Int) {
        count = maxOf(0, count + d)
        if (d > 0 && count == goal) vibrate(context)
        taps++
        save()
    }

    val pop = remember { Animatable(1f) }
    LaunchedEffect(taps) {
        if (taps > 0) {
            pop.snapTo(1.12f)
            pop.animateTo(1f, spring(dampingRatio = 0.4f))
        }
    }
    val fraction by animateFloatAsState(if (goal > 0) minOf(1f, count.toFloat() / goal) else 0f, label = "goal")
    val left = maxOf(0, goal - count)

    Column(Modifier.fillMaxSize().background(cs.background)) {
        GradientHeader(
            title = "Counter",
            subtitle = "Har ginti, sukoon ke saath ✨",
            emoji = "🔢",
            actions = { HeaderAction("◐", onToggleTheme) }
        ) {
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth().padding(end = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatChip(count.toString(), "ho gaye", Modifier.weight(1f), onHeader = true)
                StatChip(goal.toString(), "goal", Modifier.weight(1f), onHeader = true)
                StatChip(left.toString(), "baaki", Modifier.weight(1f), onHeader = true)
            }
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier.fillMaxWidth().padding(end = 8.dp).height(8.dp).clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.25f))
            ) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).clip(RoundedCornerShape(50)).background(Color.White))
            }
        }

        Column(
            Modifier.fillMaxWidth().weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            val src = remember { MutableInteractionSource() }
            Box(
                Modifier.size(244.dp).pressScale(src).clip(CircleShape).background(cs.primaryContainer).padding(12.dp)
                    .clip(CircleShape).background(Kit.headerBrush).padding(12.dp)
                    .clip(CircleShape).background(cs.surface)
                    .clickable(interactionSource = src, indication = androidx.compose.material3.ripple()) { change(1) },
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        count.toString(),
                        style = MaterialTheme.typography.displayLarge,
                        fontSize = if (count >= 10000) 56.sp else 80.sp,
                        fontWeight = FontWeight.Bold,
                        color = cs.primary,
                        maxLines = 1,
                        modifier = Modifier.graphicsLayer(scaleX = pop.value, scaleY = pop.value)
                    )
                    Text("tap karo", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(14.dp))
            AnimatedVisibility(visible = goal > 0 && count >= goal, enter = scaleIn() + fadeIn(), exit = fadeOut()) {
                Text(
                    "🎉 Goal poora!",
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.primary,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(cs.primaryContainer)
                        .padding(horizontal = 18.dp, vertical = 8.dp)
                )
            }
            if (!(goal > 0 && count >= goal)) {
                Text("Number pe tap karo ya + dabao", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            }
        }

        Column(Modifier.navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 20.dp)) {
            SectionTitle("🎯 Goal chuno")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (g in GOALS) {
                    val on = g == goal
                    Box(
                        Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(50))
                            .background(if (on) Kit.headerBrush else androidx.compose.ui.graphics.SolidColor(cs.primaryContainer))
                            .clickable {
                                goal = g
                                save()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(g.toString(), style = MaterialTheme.typography.labelLarge, color = if (on) Color.White else cs.primary)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            AppCard(padding = 12.dp) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SoftButton("−", onClick = { change(-1) }, modifier = Modifier.weight(1f))
                    OutlineButton("↺ Reset", onClick = {
                        count = 0
                        taps++
                        save()
                    }, modifier = Modifier.weight(1.4f))
                    PrimaryButton("＋ 1", onClick = { change(1) }, modifier = Modifier.weight(1.6f))
                }
            }
        }
    }
}
