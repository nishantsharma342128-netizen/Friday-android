package __PKG__

// edith-kit palette=__PALETTE_ID__ style=__STYLE_ID__

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * ISHA Design Kit for Jetpack Compose (__STYLE_NAME__ · __PALETTE_NAME__). ISHA rewrites this file.
 * Wrap the app in KitTheme { } and build screens from: GradientHeader, KitTopBar, AppCard, FeatureCard,
 * ListRow, PrimaryButton, SoftButton, OutlineButton, KitTextField, EmptyState, StatChip, KitFab,
 * KitBottomBar, SectionTitle, AnimatedItem. Colours: MaterialTheme.colorScheme / Kit.* only.
 */
object Kit {
    val Primary = Color(__C_PRIMARY__)
    val PrimaryDark = Color(__C_PRIMARY_D__)
    val GradStart = Color(__C_GRAD1__)
    val GradEnd = Color(__C_GRAD2__)
    val Success = Color(0xFF16A34A)
    val Danger = Color(0xFFE11D48)
    val Warning = Color(0xFFF59E0B)
    val Radius: Dp = __RADIUS__.dp
    val ButtonRadius: Dp = __BTN_RADIUS__.dp
    val HeaderRadius: Dp = __HEADER_RADIUS__.dp
    val Elevation: Dp = __ELEV__.dp
    const val Outlined: Boolean = __OUTLINED__
    const val Glass: Boolean = __GLASS__
    val headerBrush: Brush get() = Brush.linearGradient(listOf(GradStart, GradEnd))
    val S = 8.dp
    val M = 16.dp
    val L = 24.dp
}

private val KitLight = lightColorScheme(
    primary = Kit.Primary,
    onPrimary = Color(__C_ON_PRIMARY__),
    primaryContainer = Color(__C_SOFT_L__),
    onPrimaryContainer = Kit.Primary,
    secondary = Kit.GradEnd,
    background = Color(__C_BG_L__),
    onBackground = Color(0xFF0F172A),
    surface = Color(__C_SURF_L__),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(__C_SURF2_L__),
    onSurfaceVariant = Color(0xFF64748B),
    outline = Color(__C_OUTLINE_L__),
    outlineVariant = Color(__C_OUTLINE_L__),
    error = Kit.Danger
)

private val KitDarkScheme = darkColorScheme(
    primary = Kit.PrimaryDark,
    onPrimary = Color(__C_ON_PRIMARY_D__),
    primaryContainer = Color(__C_SOFT_D__),
    onPrimaryContainer = Kit.PrimaryDark,
    secondary = Kit.GradEnd,
    background = Color(__C_BG_D__),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(__C_SURF_D__),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(__C_SURF2_D__),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(__C_OUTLINE_D__),
    outlineVariant = Color(__C_OUTLINE_D__),
    error = Kit.Danger
)

private val KitFont: FontFamily = __FONT_FAMILY__

val KitTypography = Typography(
    displayLarge = TextStyle(fontFamily = KitFont, fontWeight = FontWeight.Bold, fontSize = 48.sp, lineHeight = 54.sp),
    headlineLarge = TextStyle(fontFamily = KitFont, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 36.sp),
    headlineMedium = TextStyle(fontFamily = KitFont, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 32.sp),
    titleLarge = TextStyle(fontFamily = KitFont, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = KitFont, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontFamily = KitFont, fontSize = 16.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontFamily = KitFont, fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontFamily = KitFont, fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
    labelMedium = TextStyle(fontFamily = KitFont, fontWeight = FontWeight.Medium, fontSize = 12.sp, letterSpacing = 0.6.sp)
)

val KitShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(Kit.Radius),
    large = RoundedCornerShape(Kit.Radius + 4.dp)
)

/** Dark if the user chose it (◐ saved in SharedPreferences "app"/"dark"), else follow the phone. */
fun kitDark(context: Context): Boolean {
    val p = context.getSharedPreferences("app", Context.MODE_PRIVATE)
    val system = (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
    return if (p.contains("dark")) p.getBoolean("dark", false) else system
}

@Composable
fun KitTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) KitDarkScheme else KitLight, typography = KitTypography, shapes = KitShapes) {
        Surface(color = MaterialTheme.colorScheme.background, content = content)
    }
}

/** Shrinks a little while pressed. */
@Composable
fun Modifier.pressScale(source: MutableInteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.96f else 1f, spring(dampingRatio = 0.5f), label = "press")
    return this.scale(s)
}

/** Fades + slides in, a little later for each index (lists, grids). */
@Composable
fun AnimatedItem(index: Int = 0, content: @Composable () -> Unit) {
    val state = remember { MutableTransitionState(false).apply { targetState = true } }
    AnimatedVisibility(
        visibleState = state,
        enter = fadeIn(tween(320, delayMillis = 40 * index.coerceAtMost(10))) +
            slideInVertically(tween(320, delayMillis = 40 * index.coerceAtMost(10))) { it / 4 }
    ) { content() }
}

@Composable
private fun cardShape(): Shape = RoundedCornerShape(Kit.Radius)

/** Big gradient header with rounded bottom corners: title, subtitle, optional emoji and actions (◐, ⚙…). */
@Composable
fun GradientHeader(
    title: String,
    subtitle: String? = null,
    emoji: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit = {}
) {
    Column(
        Modifier
            .fillMaxWidth()
            .shadow(Kit.Elevation, RoundedCornerShape(bottomStart = Kit.HeaderRadius, bottomEnd = Kit.HeaderRadius))
            .background(Kit.headerBrush, RoundedCornerShape(bottomStart = Kit.HeaderRadius, bottomEnd = Kit.HeaderRadius))
            .statusBarsPadding()
            .padding(start = 20.dp, end = 12.dp, top = 18.dp, bottom = 26.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (emoji != null) {
                Box(Modifier.size(48.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
                    Text(emoji, fontSize = 24.sp)
                }
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.headlineMedium, color = Color.White)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f))
            }
            actions()
        }
        content()
    }
}

/** Round translucent button for the header / top bar (emoji or a short symbol). */
@Composable
fun HeaderAction(symbol: String, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    Box(
        Modifier.size(44.dp).pressScale(src).clip(CircleShape).background(Color.White.copy(alpha = 0.18f))
            .clickable(interactionSource = src, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(symbol, color = Color.White, fontSize = 18.sp) }
}

/** Top bar for inner screens: gradient, back arrow, title, actions. */
@Composable
fun KitTopBar(title: String, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().background(Kit.headerBrush).statusBarsPadding().heightIn(min = 64.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) HeaderAction("←", onBack) else Spacer(Modifier.width(8.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, color = Color.White, modifier = Modifier.weight(1f).padding(start = 8.dp))
        actions()
    }
}

/** Rounded card with soft shadow (or a hairline outline in the Minimal style). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    padding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val src = remember { MutableInteractionSource() }
    val cs = MaterialTheme.colorScheme
    var m = modifier.fillMaxWidth()
    if (onClick != null || onLongClick != null) m = m.pressScale(src)
    m = m.shadow(if (Kit.Outlined) 0.dp else Kit.Elevation, cardShape(), clip = false)
        .clip(cardShape())
        .background(if (Kit.Glass) cs.surface.copy(alpha = 0.82f) else cs.surface)
        .border(1.dp, cs.outline.copy(alpha = if (Kit.Outlined) 1f else 0.6f), cardShape())
    if (onClick != null || onLongClick != null) m = m.combinedClickable(interactionSource = src, indication = androidx.compose.material3.ripple(), onClick = { onClick?.invoke() }, onLongClick = onLongClick)
    Column(m.padding(padding), content = content)
}

/** Grid tile: emoji in a soft circle + title + subtitle. */
@Composable
fun FeatureCard(emoji: String, title: String, subtitle: String? = null, modifier: Modifier = Modifier, onClick: () -> Unit) {
    AppCard(modifier = modifier, onClick = onClick) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Text(emoji, fontSize = 24.sp)
        }
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
    }
}

/** List row: emoji avatar circle, title, subtitle, trailing (default chevron). */
@Composable
fun ListRow(
    title: String,
    subtitle: String? = null,
    emoji: String? = null,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = { Text("›", fontSize = 24.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
) {
    AppCard(modifier = modifier, onClick = onClick, onLongClick = onLongClick, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (emoji != null) {
                Box(Modifier.size(46.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                    Text(emoji, fontSize = 20.sp)
                }
                Spacer(Modifier.width(14.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                if (!subtitle.isNullOrEmpty()) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (trailing != null) { Spacer(Modifier.width(8.dp)); trailing() }
        }
    }
}

/** Pill button with the kit gradient. */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val src = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(Kit.ButtonRadius)
    val bg = if (Kit.Outlined) Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primary)) else Kit.headerBrush
    Box(
        modifier.heightIn(min = 52.dp).pressScale(src)
            .shadow(if (enabled && !Kit.Outlined) 4.dp else 0.dp, shape)
            .clip(shape).background(bg)
            .clickable(interactionSource = src, indication = androidx.compose.material3.ripple(color = Color.White), enabled = enabled, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, style = MaterialTheme.typography.labelLarge, color = if (Kit.Outlined) MaterialTheme.colorScheme.onPrimary else Color.White) }
}

/** Tonal pill button (soft primary background). */
@Composable
fun SoftButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val src = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(Kit.ButtonRadius)
    Box(
        modifier.heightIn(min = 52.dp).pressScale(src).clip(shape).background(MaterialTheme.colorScheme.primaryContainer)
            .clickable(interactionSource = src, indication = androidx.compose.material3.ripple(), onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
}

/** Outlined pill button. */
@Composable
fun OutlineButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val src = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(Kit.ButtonRadius)
    Box(
        modifier.heightIn(min = 52.dp).pressScale(src).clip(shape).border(1.5.dp, MaterialTheme.colorScheme.primary, shape)
            .clickable(interactionSource = src, indication = androidx.compose.material3.ripple(), onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
}

/** Rounded outlined text field with a label. */
@Composable
fun KitTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    minLines: Int = 1,
    placeholder: String? = null
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = if (placeholder != null) ({ Text(placeholder) }) else null,
        singleLine = singleLine,
        minLines = minLines,
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
            focusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant
        ),
        modifier = modifier.fillMaxWidth()
    )
}

/** Empty state: big emoji in a soft circle, title and a hint. */
@Composable
fun EmptyState(emoji: String, title: String, text: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(112.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Text(emoji, fontSize = 52.sp)
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/** Small stat: value over label, on a soft pill (use on headers or cards). */
@Composable
fun StatChip(value: String, label: String, modifier: Modifier = Modifier, onHeader: Boolean = false) {
    val bg = if (onHeader) Color.White.copy(alpha = 0.2f) else MaterialTheme.colorScheme.primaryContainer
    val fg = if (onHeader) Color.White else MaterialTheme.colorScheme.primary
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(bg).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text(value, style = MaterialTheme.typography.titleLarge, color = fg)
        Text(label, style = MaterialTheme.typography.labelMedium, color = fg.copy(alpha = 0.85f))
    }
}

/** Section label (small caps, muted). */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(top = 8.dp, bottom = 8.dp, start = 4.dp))
}

/** Round gradient floating action button. */
@Composable
fun KitFab(onClick: () -> Unit, symbol: String = "+", modifier: Modifier = Modifier) {
    val src = remember { MutableInteractionSource() }
    Box(
        modifier.size(60.dp).pressScale(src).shadow(8.dp, CircleShape).clip(CircleShape).background(Kit.headerBrush)
            .clickable(interactionSource = src, indication = androidx.compose.material3.ripple(color = Color.White), onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(symbol, color = Color.White, fontSize = 28.sp) }
}

/** Bottom navigation: (emoji, label) pairs; the selected one sits on a soft pill. */
@Composable
fun KitBottomBar(items: List<Pair<String, String>>, selected: Int, onSelect: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .shadow(12.dp, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            .background(cs.surface)
            .navigationBarsPadding()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceAround
    ) {
        items.forEachIndexed { i, (emoji, label) ->
            val on = i == selected
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(if (on) cs.primaryContainer else Color.Transparent)
                    .clickable { onSelect(i) }.padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(emoji, fontSize = 20.sp)
                Text(label, style = MaterialTheme.typography.labelMedium, color = if (on) cs.primary else cs.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

/** Default padding for scrolling screen content. */
val KitContentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp)
