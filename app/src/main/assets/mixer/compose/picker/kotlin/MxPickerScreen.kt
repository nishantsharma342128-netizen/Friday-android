package __PKG__

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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

fun MxPickerDecode(ctx: Context, uri: Uri, maxSide: Int): Bitmap? {
    return try {
        val bounds = BitmapFactory.Options()
        bounds.inJustDecodeBounds = true
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > maxSide || bounds.outHeight / sample > maxSide) sample *= 2
        val opts = BitmapFactory.Options()
        opts.inSampleSize = sample
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    } catch (e: Exception) {
        null
    } catch (e: OutOfMemoryError) {
        null
    }
}

fun MxPickerInfo(ctx: Context, uri: Uri): Pair<String, Long> {
    var name = uri.lastPathSegment ?: "photo"
    var size = -1L
    try {
        ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val si = c.getColumnIndex(OpenableColumns.SIZE)
                if (ni >= 0 && !c.isNull(ni)) name = c.getString(ni)
                if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
            }
        }
    } catch (e: Exception) {
    }
    return Pair(name, size)
}

fun MxPickerSize(bytes: Long): String = when {
    bytes < 0 -> "size pata nahi"
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format("%.1f KB", bytes / 1024.0)
    else -> String.format("%.2f MB", bytes / (1024.0 * 1024.0))
}

@Composable
fun MxPickerScreen() {
    val ctx = LocalContext.current
    var img by remember { mutableStateOf<Bitmap?>(null) }
    var name by remember { mutableStateOf("") }
    var info by remember { mutableStateOf("") }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) {
            Toast.makeText(ctx, "Koi photo nahi chuni", Toast.LENGTH_SHORT).show()
        } else {
            val bmp = MxPickerDecode(ctx, uri, 1600)
            if (bmp == null) {
                Toast.makeText(ctx, "Ye photo khul nahi payi", Toast.LENGTH_LONG).show()
            } else {
                img = bmp
                val (n, size) = MxPickerInfo(ctx, uri)
                name = n
                info = "${MxPickerSize(size)} · ${bmp.width}×${bmp.height}"
            }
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
                val b = img
                if (b != null) {
                    Image(bitmap = b.asImageBitmap(), contentDescription = "Chuni hui photo", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                } else {
                    EmptyState("🖼️", "Koi photo nahi chuni", "Gallery se koi bhi photo chuno, yahan bada dikhega")
                }
            }
        }
        if (img != null) {
            AnimatedItem(0) {
                ListRow(title = name, subtitle = info, emoji = "🏞️", trailing = null)
            }
        }
        PrimaryButton(
            if (img == null) "🖼️ Gallery se chuno" else "🖼️ Dusri photo chuno",
            onClick = {
                try {
                    launcher.launch("image/*")
                } catch (e: Exception) {
                    Toast.makeText(ctx, "Gallery app nahi mila", Toast.LENGTH_LONG).show()
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}
