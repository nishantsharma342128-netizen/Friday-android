package __PKG__

import android.content.Context
import android.widget.Toast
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.security.MessageDigest

object MxLoginHash {
    fun sha256(pin: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(("mx_login:" + pin).toByteArray(Charsets.UTF_8))
        val sb = StringBuilder()
        for (b in bytes) sb.append(String.format("%02x", b))
        return sb.toString()
    }
}

@Composable
private fun MxLoginField(value: String, onChange: (String) -> Unit, label: String, isError: Boolean, ime: ImeAction, onDone: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        isError = isError,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ime),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = cs.primary,
            unfocusedBorderColor = cs.outline,
            focusedContainerColor = cs.surface,
            unfocusedContainerColor = cs.surfaceVariant,
            errorContainerColor = cs.surface
        ),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
fun MxLoginScreen(onUnlock: () -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val prefs = remember { ctx.getSharedPreferences("app", Context.MODE_PRIVATE) }
    var saved by remember { mutableStateOf(prefs.getString("mx_login_pin", "") ?: "") }
    val firstTime = saved.isEmpty()
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var wrong by remember { mutableIntStateOf(0) }
    var askForgot by remember { mutableStateOf(false) }

    val submit: () -> Unit = {
        if (firstTime) {
            if (pin.length < 4 || pin.length > 6) {
                error = "PIN 4 se 6 digit ka rakho"
            } else if (pin != confirm) {
                error = "Dono PIN match nahi kar rahe"
            } else {
                val h = MxLoginHash.sha256(pin)
                prefs.edit().putString("mx_login_pin", h).apply()
                saved = h
                error = ""
                onUnlock()
            }
        } else {
            if (MxLoginHash.sha256(pin) == saved) {
                error = ""
                onUnlock()
            } else {
                wrong += 1
                error = "Galat PIN ❌ (koshish $wrong)"
                pin = ""
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Kit.headerBrush)) {
        // soft decorative bubbles
        Box(Modifier.size(260.dp).offset(x = 190.dp, y = (-70).dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f)))
        Box(Modifier.size(200.dp).align(Alignment.BottomStart).offset(x = (-70).dp, y = 60.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f)))
        Box(Modifier.size(90.dp).align(Alignment.CenterStart).offset(x = 24.dp, y = (-170).dp).clip(CircleShape).background(Color.White.copy(alpha = 0.07f)))
        Column(
            modifier = Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(24.dp))
            Box(Modifier.size(104.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Box(Modifier.size(78.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
                    Text(if (firstTime) "🔐" else "🔒", fontSize = 40.sp)
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium, color = Color.White, textAlign = TextAlign.Center)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                if (firstTime) "Pehli baar: apna 4–6 digit PIN banao" else "Wapas swagat hai 👋  PIN daalo",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.88f),
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(18.dp))
            // PIN dots
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (i in 0 until 6) {
                    val on = i < pin.length
                    Box(
                        Modifier.size(14.dp).clip(CircleShape)
                            .background(if (on) Color.White else Color.White.copy(alpha = 0.25f))
                    )
                }
            }
            Spacer(modifier = Modifier.height(22.dp))
            AppCard(padding = 20.dp) {
                Text(if (firstTime) "Naya PIN set karo" else "Unlock karo", style = MaterialTheme.typography.titleLarge, color = cs.onSurface)
                Spacer(Modifier.height(12.dp))
                MxLoginField(pin, { v -> pin = v.filter { it.isDigit() }.take(6); error = "" }, if (firstTime) "Naya PIN" else "PIN",
                    error.isNotEmpty(), if (firstTime) ImeAction.Next else ImeAction.Done, submit)
                if (firstTime) {
                    Spacer(modifier = Modifier.height(10.dp))
                    MxLoginField(confirm, { v -> confirm = v.filter { it.isDigit() }.take(6); error = "" }, "PIN dobara (confirm)",
                        error.isNotEmpty(), ImeAction.Done, submit)
                }
                if (error.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(error, style = MaterialTheme.typography.bodyMedium, color = cs.error,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Kit.Danger.copy(alpha = 0.10f)).padding(horizontal = 12.dp, vertical = 8.dp))
                }
                Spacer(modifier = Modifier.height(16.dp))
                PrimaryButton(if (firstTime) "✨ PIN set karo" else "🔓 Unlock", onClick = submit, modifier = Modifier.fillMaxWidth())
                if (!firstTime) {
                    Spacer(Modifier.height(4.dp))
                    TextButton(onClick = { askForgot = true }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text("PIN bhool gaye?", color = cs.primary, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            Spacer(modifier = Modifier.height(18.dp))
            Text("🛡️ PIN sirf is phone mein (hash karke) save hota hai, kisi server pe nahi.", style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.85f), textAlign = TextAlign.Center)
        }
    }

    if (askForgot) {
        AlertDialog(
            onDismissRequest = { askForgot = false },
            shape = RoundedCornerShape(28.dp),
            containerColor = cs.surface,
            icon = { Text("🔑", fontSize = 28.sp) },
            title = { Text("PIN bhool gaye?", style = MaterialTheme.typography.titleLarge) },
            text = { Text("Server nahi hai, isliye PIN wapas nahi mil sakta. Phone Settings → Apps → is app → Storage → Clear data karoge to PIN (aur app ka saara data) hat jayega.", color = cs.onSurfaceVariant) },
            confirmButton = { TextButton(onClick = { askForgot = false }) { Text("Theek hai", fontWeight = FontWeight.Bold) } }
        )
    }
}
