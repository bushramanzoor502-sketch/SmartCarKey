package com.smartgarage.android.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import com.smartgarage.android.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.annotation.DrawableRes
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.smartgarage.android.ui.theme.G

private val CardShape = RoundedCornerShape(20.dp)

/** Standard screen: header (back chevron, or large title for top-level), scrolling body, pinned footer. */
@Composable
fun AppScreen(
    title: String,
    onBack: (() -> Unit)? = null,
    action: (@Composable () -> Unit)? = null,
    scroll: Boolean = true,
    subtitle: String? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        Modifier.fillMaxSize().background(G.Bg).windowInsetsPadding(WindowInsets.statusBars).imePadding(),
    ) {
        ScreenHeader(title, onBack, action, subtitle)
        Column(
            Modifier.weight(1f).fillMaxWidth()
                .then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Spacer(Modifier.height(4.dp))
            content()
            Spacer(Modifier.height(12.dp))
        }
        if (footer != null) {
            Column(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                content = footer,
            )
        }
    }
}

/**
 * Body that is exactly as tall as the space it gets, so [content] can share it with weights and never needs scrolling.
 * Only a window shorter than [min] (landscape, split screen, very large text) falls back to scrolling. Receives its height.
 */
@Composable
fun FitColumn(
    min: Dp, modifier: Modifier = Modifier, spacing: Dp = 0.dp, align: Alignment.Horizontal = Alignment.Start,
    content: @Composable ColumnScope.(Dp) -> Unit,
) {
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
        val scaledMin = min * androidx.compose.ui.platform.LocalDensity.current.fontScale
        val h = if (maxHeight > scaledMin) maxHeight else scaledMin
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).height(h),
            verticalArrangement = Arrangement.spacedBy(spacing), horizontalAlignment = align,
        ) { content(h) }
    }
}

@Composable
fun ScreenHeader(title: String, onBack: (() -> Unit)?, action: (@Composable () -> Unit)? = null, subtitle: String? = null) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Back", tint = G.Amber) }
            Spacer(Modifier.width(2.dp))
        } else {
            Spacer(Modifier.width(8.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title, style = if (onBack == null) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
                color = G.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) Subtle(subtitle)
        }
        action?.invoke()
    }
}

@Composable
fun Subtle(text: String, modifier: Modifier = Modifier, color: Color = G.Muted, align: TextAlign? = null) =
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = color, textAlign = align)

/** Dark list card: title + subtitle, trailing amber value or chevron. */
@Composable
fun RowCard(
    title: String,
    subtitle: String? = null,
    trailing: String? = null,
    trailingColor: Color = G.Amber,
    icon: ImageVector? = null,
    chevron: Boolean = true,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().clip(CardShape).background(G.Surface).border(1.dp, G.Line, CardShape)
            .then(if (onClick != null && enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 64.dp).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (enabled) G.Text else G.Faint)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = G.Muted)
        }
        if (trailing != null) Text(trailing, style = MaterialTheme.typography.labelLarge, color = trailingColor)
        if (icon != null) Icon(icon, null, tint = G.Amber, modifier = Modifier.size(18.dp))
        if (trailing == null && icon == null && chevron && onClick != null) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = G.Muted, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
fun ToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) =
    SwitchCard(null, title, subtitle, checked, onChange = onChange)

/** Card with an optional icon badge and a switch; the whole card toggles. */
@Composable
fun SwitchCard(icon: ImageVector?, title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(CardShape).background(G.Surface)
            .border(1.dp, if (checked) G.Amber.copy(alpha = 0.55f) else G.Line, CardShape)
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { IconBadge(icon); Spacer(Modifier.width(14.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = G.Text)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = G.Muted)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked, onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = G.OnAmber, checkedTrackColor = G.Amber, checkedBorderColor = G.Amber,
                uncheckedThumbColor = G.Muted, uncheckedTrackColor = G.Raised, uncheckedBorderColor = G.Line,
            ),
        )
    }
}

@Composable
fun IconBadge(icon: ImageVector, modifier: Modifier = Modifier) {
    Box(modifier.size(44.dp).clip(CircleShape).background(G.Amber.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = G.Amber, modifier = Modifier.size(22.dp))
    }
}

/** Small uppercase heading above a group of cards. */
@Composable
fun GroupLabel(text: String, modifier: Modifier = Modifier) = Text(
    text.uppercase(), modifier.padding(top = 14.dp, bottom = 2.dp),
    style = MaterialTheme.typography.labelLarge, color = G.Muted,
)

/** One rounded card holding several rows separated by hairlines. */
@Composable
fun GroupCard(rows: List<GroupRow>) {
    Column(Modifier.fillMaxWidth().clip(CardShape).background(G.Surface).border(1.dp, G.Line, CardShape)) {
        rows.forEachIndexed { i, row ->
            Row(
                Modifier.fillMaxWidth().clickable(onClick = row.onClick).heightIn(min = 64.dp).padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (row.icon != null) { Icon(row.icon, null, tint = G.Amber, modifier = Modifier.size(24.dp)); Spacer(Modifier.width(16.dp)) }
                Text(row.title, style = MaterialTheme.typography.titleMedium, color = G.Text)
                Text(row.value, Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium,
                    color = G.Muted, textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (i < rows.lastIndex) Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp).height(1.dp).background(G.Line))
        }
    }
}

data class GroupRow(val title: String, val value: String = "", val icon: ImageVector? = null, val onClick: () -> Unit)

/** Project artwork; its edges fade into [G.Bg], so place it on that color. */
@Composable
fun Art(@DrawableRes id: Int, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Fit) =
    Image(rememberArt(id), null, modifier, contentScale = scale)

/** Decoded artwork, kept so moving between screens never waits for a decode. Takes at most a tenth of the app's memory. */
private object ArtCache : android.util.LruCache<Int, ImageBitmap>((Runtime.getRuntime().maxMemory() / 1024 / 10).toInt().coerceIn(12 * 1024, 48 * 1024)) {
    override fun sizeOf(key: Int, value: ImageBitmap) = value.width * value.height * 4 / 1024
}

/** Loads [id] with mipmaps, which keeps thin lines smooth when the picture is drawn much smaller than it is. Slow: not on the main thread. */
suspend fun loadArt(context: android.content.Context, @DrawableRes id: Int): ImageBitmap = ArtCache.get(id) ?: withContext(Dispatchers.Default) {
    val res = context.resources
    // On low-density screens half the pixels are still more than the screen shows.
    val options = android.graphics.BitmapFactory.Options().apply { inSampleSize = if (res.displayMetrics.widthPixels <= 720 && artSize(res, id).width >= 1400) 2 else 1 }
    android.graphics.BitmapFactory.decodeResource(res, id, options).run {
        setHasMipMap(true)
        prepareToDraw()
        asImageBitmap()
    }.also { ArtCache.put(id, it) }
}

private val artSizes = java.util.concurrent.ConcurrentHashMap<Int, Size>()

/** Size of the picture without decoding it, so its place on the screen is right from the start. */
private fun artSize(res: android.content.res.Resources, @DrawableRes id: Int): Size = artSizes.getOrPut(id) {
    val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeResource(res, id, o)
    Size(o.outWidth.toFloat(), o.outHeight.toFloat())
}

/** The picture, or null for the short moment until it has been decoded in the background. */
@Composable
fun rememberArtBitmap(@DrawableRes id: Int): ImageBitmap? {
    val context = LocalContext.current.applicationContext
    var image by remember(id) { mutableStateOf(ArtCache.get(id)) }
    LaunchedEffect(id) { if (image == null) image = loadArt(context, id) }
    return image
}

/** Keeps the picture's place while it loads, then fades it in. A picture already in memory shows at once. */
@Composable
private fun rememberArt(@DrawableRes id: Int): Painter {
    val res = LocalContext.current.resources
    val image = rememberArtBitmap(id)
    val painter = remember(id) { ArtPainter(artSize(res, id), if (image != null) 1f else 0f) }
    painter.image = image
    LaunchedEffect(image) { if (image != null && painter.shown.value < 1f) painter.shown.animateTo(1f, tween(180)) }
    return painter
}

private class ArtPainter(override val intrinsicSize: Size, start: Float) : Painter() {
    var image by mutableStateOf<ImageBitmap?>(null)
    val shown = Animatable(start)
    override fun DrawScope.onDraw() {
        val i = image ?: return
        drawImage(i, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), alpha = shown.value, filterQuality = FilterQuality.Medium)
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, padding: Dp = 14.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(CardShape).background(G.Surface)
            .border(1.dp, G.Line, CardShape).padding(padding),
        content = content,
    )
}

@Composable
private fun pressScale(source: MutableInteractionSource): Float {
    val pressed by source.collectIsPressedAsState()
    return animateFloatAsState(if (pressed) 0.96f else 1f, tween(120), label = "press").value
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, busy: Boolean = false) {
    val src = remember { MutableInteractionSource() }
    val haptic = LocalHapticFeedback.current
    Box(
        modifier.fillMaxWidth().height(56.dp).scale(pressScale(src)).clip(CircleShape)
            .background(if (enabled) G.Amber else G.Amber.copy(alpha = 0.35f))
            .clickable(src, null, enabled = enabled && !busy) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = G.OnAmber, strokeWidth = 2.dp)
        else Text(text, style = MaterialTheme.typography.titleMedium, color = G.OnAmber)
    }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val src = remember { MutableInteractionSource() }
    Box(
        modifier.fillMaxWidth().height(56.dp).scale(pressScale(src)).clip(CircleShape)
            .background(G.Raised).border(1.dp, G.Line, CircleShape)
            .clickable(src, null, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = MaterialTheme.typography.labelLarge, color = if (enabled) G.Text else G.Faint) }
}

@Composable
fun LinkText(text: String, onClick: () -> Unit) =
    Text(text, Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick).padding(6.dp),
        style = MaterialTheme.typography.bodySmall, color = G.Muted)

@Composable
fun FieldLabel(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = G.Muted,
    modifier = Modifier.padding(top = 6.dp))

@Composable
fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String = "",
    password: Boolean = false,
    keyboard: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldLabel(label)
        TextField(
            value = value, onValueChange = onChange, singleLine = singleLine,
            placeholder = { Text(placeholder, color = G.Faint) },
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboard),
            shape = RoundedCornerShape(10.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = G.Surface, unfocusedContainerColor = G.Surface,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                cursorColor = G.Amber, focusedTextColor = G.Text, unfocusedTextColor = G.Text,
            ),
            modifier = Modifier.fillMaxWidth().border(1.dp, G.Line, RoundedCornerShape(10.dp)),
        )
    }
}

/** A field that cycles/opens a choice: "Until revoked ›". */
@Composable
fun PickerField(label: String, value: String, onClick: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldLabel(label)
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(G.Surface)
                .border(1.dp, G.Line, RoundedCornerShape(10.dp)).clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("$value  ›", style = MaterialTheme.typography.bodyMedium, color = G.Text)
        }
    }
}

/** Round icon button used in the Home quick-controls cluster. */
@Composable
fun QuickControl(icon: ImageVector, label: String, active: Boolean, enabled: Boolean = true, busy: Boolean = false, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val haptic = LocalHapticFeedback.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(62.dp).scale(pressScale(src)).clip(CircleShape)
                .background(if (active) Brush.verticalGradient(listOf(G.Amber, G.AmberDeep)) else Brush.verticalGradient(listOf(G.Raised, G.Surface)))
                .border(1.dp, if (active) Color.Transparent else G.Line, CircleShape)
                .clickable(src, null, enabled = enabled && !busy) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress); onClick()
                },
            contentAlignment = Alignment.Center,
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = if (active) G.OnAmber else G.Amber, strokeWidth = 2.dp)
            else Icon(icon, label, tint = when { active -> G.OnAmber; enabled -> G.Text; else -> G.Faint }, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (enabled) G.Text else G.Faint)
    }
}

/** Grid tile used on Remote controls. */
@Composable
fun ControlTile(
    icon: ImageVector, label: String, modifier: Modifier = Modifier,
    active: Boolean = false, enabled: Boolean = true, busy: Boolean = false, onClick: () -> Unit,
) {
    val src = remember { MutableInteractionSource() }
    val haptic = LocalHapticFeedback.current
    Column(
        modifier.height(76.dp).scale(pressScale(src)).clip(CardShape)
            .background(if (active) G.Amber else G.Surface)
            .border(1.dp, if (active) G.Amber else G.Line, CardShape)
            .clickable(src, null, enabled = enabled && !busy) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onClick() }
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val c = when { active -> G.OnAmber; enabled -> G.Text; else -> G.Faint }
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = c, strokeWidth = 2.dp)
        else Icon(icon, null, tint = if (active) G.OnAmber else if (enabled) G.Amber else G.Faint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = c)
        if (!enabled) Text("Unavailable", style = MaterialTheme.typography.labelSmall, color = G.Faint)
    }
}

/** Vehicle name + connection line under a screen header. */
@Composable
fun VehicleHeader(name: String, connectionLabel: String, connected: Boolean) {
    Column {
        Text(name, style = MaterialTheme.typography.titleMedium, color = G.Text)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(if (connected) G.Green else G.Muted))
            Spacer(Modifier.width(5.dp))
            Text(connectionLabel, style = MaterialTheme.typography.bodySmall, color = if (connected) G.Green else G.Muted)
        }
    }
}

@Composable
fun Banner(title: String, body: String, color: Color = G.Amber) {
    Column(
        Modifier.fillMaxWidth().clip(CardShape).background(color.copy(alpha = 0.08f))
            .border(1.dp, color.copy(alpha = 0.25f), CardShape).padding(12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = color)
        Text(body, style = MaterialTheme.typography.bodySmall, color = G.Muted)
    }
}

/** Centered result layout (Command success / failed / Vehicle connected / Connection failed …). */
@Composable
fun StatusResult(
    title: String,
    body: String,
    icon: ImageVector,
    iconTint: Color = G.Amber,
    onBack: (() -> Unit)?,
    header: String,
    primary: String,
    onPrimary: () -> Unit,
    secondary: String? = null,
    onSecondary: () -> Unit = {},
    busy: Boolean = false,
    @DrawableRes art: Int? = null,
) {
    AppScreen(header, onBack = onBack, footer = {
        PrimaryButton(primary, onPrimary, busy = busy)
        if (secondary != null) SecondaryButton(secondary, onSecondary)
    }) {
        Spacer(Modifier.height(if (art == null) 120.dp else 12.dp))
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            if (art != null) Art(art, Modifier.fillMaxWidth().height(320.dp)) else GlowIcon(icon, iconTint, pulsing = busy)
            Spacer(Modifier.height(22.dp))
            Text(title, style = MaterialTheme.typography.headlineSmall, color = G.Text, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Subtle(body, align = TextAlign.Center, modifier = Modifier.widthIn(max = 300.dp))
        }
    }
}

@Composable
fun GlowIcon(icon: ImageVector, tint: Color = G.Amber, pulsing: Boolean = false) {
    val t = rememberInfiniteTransition(label = "glow")
    val pulse by t.animateFloat(1f, if (pulsing) 1.12f else 1f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "p")
    Box(
        Modifier.size(72.dp).scale(pulse).clip(CircleShape).background(G.Raised).border(1.dp, G.Line, CircleShape),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = tint, modifier = Modifier.size(30.dp)) }
}

@Composable
fun SectionTitle(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleLarge, color = G.Text, modifier = Modifier.weight(1f))
        if (action != null) Text("$action  ›", style = MaterialTheme.typography.labelLarge, color = G.Amber,
            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onAction).padding(4.dp))
    }
}

// ---------- Charts ----------

@Composable
fun BarChart(values: List<Float>, modifier: Modifier = Modifier, highlight: Int = values.lastIndex) {
    val max = (values.maxOrNull() ?: 0f).coerceAtLeast(1f)
    Canvas(modifier.fillMaxWidth().height(90.dp)) {
        if (values.isEmpty()) return@Canvas
        val gap = 12.dp.toPx()
        val w = (size.width - gap * (values.size - 1)) / values.size
        values.forEachIndexed { i, v ->
            val h = (v / max).coerceAtLeast(0.06f) * size.height
            drawRoundRect(
                if (i == highlight) G.Amber else G.Amber.copy(alpha = 0.38f),
                topLeft = Offset(i * (w + gap), size.height - h), size = Size(w, h),
                cornerRadius = CornerRadius(4.dp.toPx()),
            )
        }
    }
}

// ---------- Car artwork (from the project's design file, design/App UI.png) ----------

/** Top-down car used on Home and Window controls. */
@Composable
fun CarTopView(modifier: Modifier = Modifier, glow: Boolean = false) {
    Box(modifier, contentAlignment = Alignment.Center) {
        if (glow) Canvas(Modifier.fillMaxSize()) {
            drawCircle(Brush.radialGradient(listOf(G.Amber.copy(0.14f), Color.Transparent), center, size.minDimension * 0.75f), size.minDimension * 0.75f)
            drawCircle(Color.White.copy(0.06f), size.minDimension * 0.52f, style = Stroke(1.5f))
        }
        Image(rememberArt(R.drawable.car_top), null, Modifier.fillMaxHeight().padding(vertical = 4.dp), contentScale = ContentScale.Fit)
    }
}

/** Three-quarter side view used for hero images (Splash, Welcome, Remote controls …). */
@Composable
fun CarSideView(modifier: Modifier = Modifier, glow: Boolean = true) {
    Image(rememberArt(R.drawable.car_side), null, modifier, contentScale = ContentScale.Fit)
}

/** Hero area holding the side-view car on a soft vignette. */
@Composable
fun CarHero(modifier: Modifier = Modifier, height: Dp = 170.dp, content: @Composable BoxScope.() -> Unit = {}) {
    Box(
        modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(14.dp))
            .background(G.Bg),
        contentAlignment = Alignment.Center,
    ) {
        CarSideView(Modifier.fillMaxSize())
        content()
    }
}

@Composable
fun MetricBar(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(G.Raised)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(5.dp).clip(RoundedCornerShape(3.dp)).background(G.Amber))
    }
}

@Composable
fun EmptyNote(text: String) = Subtle(text, Modifier.fillMaxWidth().padding(vertical = 24.dp), align = TextAlign.Center)

@Composable
fun OutlinedChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(20.dp)).background(if (selected) G.Amber else G.Surface)
            .border(BorderStroke(1.dp, if (selected) G.Amber else G.Line), RoundedCornerShape(20.dp))
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    ) { Text(text, style = MaterialTheme.typography.labelLarge, color = if (selected) G.OnAmber else G.Text, fontWeight = FontWeight.SemiBold) }
}
