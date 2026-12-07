package __PKG__

import android.content.ActivityNotFoundException
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
fun MxCameraScreen() {
    val ctx = LocalContext.current
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var count by remember { mutableStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
        if (bmp != null) {
            photo = bmp
            count += 1
        } else {
            Toast.makeText(ctx, "Photo nahi li gayi", Toast.LENGTH_SHORT).show()
        }
    }
    val open: () -> Unit = {
        try {
            launcher.launch(null)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(ctx, "Camera app nahi mila", Toast.LENGTH_LONG).show()
        } catch (e: SecurityException) {
            Toast.makeText(ctx, "Camera khul nahi paya", Toast.LENGTH_LONG).show()
        }
    }
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        AppCard(modifier = Modifier.weight(1f), padding = 10.dp) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(Kit.Radius - 4.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                val b = photo
                if (b != null) {
                    Image(
                        bitmap = b.asImageBitmap(),
                        contentDescription = "Li gayi photo",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    EmptyState("📷", "Abhi koi photo nahi", "Neeche wala button dabao, camera khulega aur photo yahan dikhegi")
                }
            }
        }
        if (count > 0) Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatChip("$count", "photos li", modifier = Modifier.weight(1f))
            val b = photo
            StatChip(if (b != null) "${b.width}×${b.height}" else "—", "photo size", modifier = Modifier.weight(1f))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PrimaryButton(if (photo == null) "📸 Photo lo" else "🔁 Phir se lo", onClick = open, modifier = Modifier.weight(1f))
            if (photo != null) {
                SoftButton("🗑️ Hatao", onClick = { photo = null }, modifier = Modifier.weight(1f))
            }
        }
    }
}
