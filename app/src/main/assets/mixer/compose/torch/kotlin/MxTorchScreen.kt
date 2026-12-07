package __PKG__

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

fun MxTorchFindCamera(cm: CameraManager?): String? {
    if (cm == null || Build.VERSION.SDK_INT < 23) return null
    return try {
        cm.cameraIdList.firstOrNull { id ->
            cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
    } catch (e: Exception) {
        null
    }
}

fun MxTorchSet(cm: CameraManager?, id: String?, on: Boolean): Boolean {
    if (cm == null || id == null || Build.VERSION.SDK_INT < 23) return false
    return try {
        cm.setTorchMode(id, on)
        true
    } catch (e: Exception) {
        false
    }
}

@Composable
fun MxTorchGlow(ring: Color) {
    // sirf torch ON hone par dheere dheere chamakti glow
    val pulse = rememberInfiniteTransition(label = "glow")
    val glow by pulse.animateFloat(0.9f, 1.08f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "g")
    Box(
        Modifier
            .size(290.dp)
            .scale(glow)
            .clip(CircleShape)
            .background(Brush.radialGradient(listOf(ring, ring.copy(alpha = 0f))))
    )
}

@Composable
fun MxTorchScreen() {
    val ctx = LocalContext.current
    val cm = remember { ctx.getSystemService(Context.CAMERA_SERVICE) as? CameraManager }
    val camId = remember { MxTorchFindCamera(cm) }
    var on by remember { mutableStateOf(false) }
    var sos by remember { mutableStateOf(false) }
    var flashLit by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { MxTorchSet(cm, camId, false) }
    }

    LaunchedEffect(sos) {
        if (sos) {
            // S = 3 short, O = 3 long, S = 3 short, phir ruko
            val pattern = listOf(200L, 200L, 200L, 600L, 600L, 600L, 200L, 200L, 200L)
            while (sos) {
                for ((i, len) in pattern.withIndex()) {
                    if (!sos) break
                    MxTorchSet(cm, camId, true); flashLit = true
                    delay(len)
                    MxTorchSet(cm, camId, false); flashLit = false
                    delay(if (i == 2 || i == 5) 500L else 200L)
                }
                delay(1200L)
            }
        } else {
            flashLit = on
            MxTorchSet(cm, camId, on)
        }
    }

    val toggle: () -> Unit = {
        if (camId == null) {
            Toast.makeText(ctx, "Is phone mein flashlight nahi mili", Toast.LENGTH_LONG).show()
        } else {
            sos = false
            val want = !on
            if (MxTorchSet(cm, camId, want)) {
                on = want
                flashLit = want
            } else {
                Toast.makeText(ctx, "Torch chalu nahi hui (camera busy ho sakta hai)", Toast.LENGTH_LONG).show()
            }
        }
    }
    val lit = flashLit
    val cs = MaterialTheme.colorScheme
    val ring by animateColorAsState(if (lit) Kit.Warning.copy(alpha = 0.22f) else cs.primaryContainer, label = "ring")
    val src = remember { MutableInteractionSource() }
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            // bahar ki glow rings
            if (lit) MxTorchGlow(ring) else Box(Modifier.size(290.dp).clip(CircleShape).background(Brush.radialGradient(listOf(ring, ring.copy(alpha = 0f)))))
            Box(Modifier.size(232.dp).clip(CircleShape).background(ring))
            Box(
                modifier = Modifier
                    .size(184.dp)
                    .pressScale(src)
                    .shadow(if (lit) 18.dp else 8.dp, CircleShape, ambientColor = Kit.Warning, spotColor = if (lit) Kit.Warning else Color.Black)
                    .clip(CircleShape)
                    .background(
                        if (lit) Brush.linearGradient(listOf(Kit.Warning.copy(alpha = 0.85f), Kit.Warning))
                        else Brush.linearGradient(listOf(cs.surface, cs.surfaceVariant))
                    )
                    .border(if (lit) 0.dp else 1.dp, cs.outline.copy(alpha = if (lit) 0f else 0.7f), CircleShape)
                    .clickable(interactionSource = src, indication = androidx.compose.material3.ripple()) { toggle() },
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("🔦", fontSize = 52.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (on && !sos) "ON" else if (sos) "SOS" else "OFF",
                        style = MaterialTheme.typography.headlineMedium,
                        color = if (lit) Color.Black.copy(alpha = 0.8f) else cs.onSurface
                    )
                }
            }
        }
        Text(
            if (camId == null) "⚠️ Is phone mein flashlight nahi mili"
            else if (sos) "🆘 SOS chal raha hai…"
            else if (on) "Torch jal rahi hai, band karne ke liye tap karo"
            else "Gole pe tap karke torch ON/OFF karo",
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            color = cs.onSurfaceVariant,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(cs.surfaceVariant)
                .padding(horizontal = 16.dp, vertical = 10.dp)
        )
        AppCard(padding = 14.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(46.dp).clip(CircleShape).background(Kit.Danger.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                    Text("🆘", fontSize = 20.sp)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("SOS blink", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                    Text("Emergency me light se signal do", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                }
                Switch(
                    checked = sos,
                    onCheckedChange = { v ->
                        if (camId == null) {
                            Toast.makeText(ctx, "Is phone mein flashlight nahi mili", Toast.LENGTH_LONG).show()
                        } else {
                            if (v) on = false
                            sos = v
                        }
                    },
                    colors = SwitchDefaults.colors(checkedTrackColor = cs.primary, checkedThumbColor = Color.White)
                )
            }
        }
    }
}
