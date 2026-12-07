package __PKG__

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun SnRatingBar(rating: Int, max: Int = 5, onRate: (Int) -> Unit) {
    Row {
        for (i in 1..max) {
            Text(
                if (i <= rating) "★" else "☆",
                fontSize = 36.sp,
                color = androidx.compose.ui.graphics.Color(0xFFF59E0B),
                modifier = Modifier.clickable { onRate(i) }.padding(4.dp)
            )
        }
    }
}
