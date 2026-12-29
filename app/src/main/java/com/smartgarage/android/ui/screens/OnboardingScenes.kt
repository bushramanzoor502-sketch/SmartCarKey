package com.smartgarage.android.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.RadialGradientShader
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.LocalGasStation
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorPainter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.smartgarage.android.R
import com.smartgarage.android.ui.components.Device
import com.smartgarage.android.ui.components.rememberArtBitmap
import com.smartgarage.android.ui.theme.G
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/*
 * Animated onboarding scenes. Everything is drawn live from one clock counting seconds, in a 360-wide space centred in
 * the canvas, so a scene looks the same on every phone.
 */

/** Seconds since the scene became [active]. With system animations turned off it stays at [rest], a finished-looking moment. */
@Composable
internal fun rememberSeconds(active: Boolean, rest: Float): State<Float> {
    val s = remember { mutableFloatStateOf(0f) }
    val context = LocalContext.current
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        if (coroutineContext[MotionDurationScale]?.scaleFactor == 0f) { s.floatValue = rest; return@LaunchedEffect }
        s.floatValue = 0f
        // Weak phones draw every other frame: an even 30 a second looks better than an uneven 60.
        val step = if (Device.isWeak(context)) 0.030f else 0f
        var last = withFrameNanos { it }
        while (true) withFrameNanos {
            val passed = (it - last) / 1_000_000_000f
            // After a hitch the scene goes on from where it was instead of jumping ahead.
            if (passed >= step) { s.floatValue += passed.coerceAtMost(0.1f); last = it }
        }
    }
    return s
}

/** Smooth 0→1 while [t] goes from [from] to [to]. */
private fun ease(t: Float, from: Float, to: Float): Float { val x = ((t - from) / (to - from)).coerceIn(0f, 1f); return x * x * (3 - 2 * x) }

/** 0→1 with a small overshoot, starting at [from]. */
private fun popAt(t: Float, from: Float, span: Float = 0.45f): Float { val u = ((t - from) / span).coerceIn(0f, 1f) - 1f; return 1f + 2.7f * u * u * u + 1.7f * u * u }

/** Up and down again: 0 outside [from]..[to], 1 in the middle. */
private fun bump(t: Float, from: Float, to: Float) = if (t <= from || t >= to) 0f else sin((t - from) / (to - from) * PI.toFloat())

/** Scale and origin of the 360 × [h] design space. */
private class Space(val u: Float, val o: Offset) { fun at(x: Float, y: Float) = Offset(o.x + x * u, o.y + y * u) }
private fun DrawScope.space(h: Float): Space { val u = min(size.width / 360f, size.height / h); return Space(u, Offset(center.x - 180 * u, center.y - h / 2 * u)) }

@Composable
private fun rememberCarTop(): ImageBitmap? = rememberArtBitmap(R.drawable.car_top)

private fun DrawScope.car(img: ImageBitmap?, at: Offset, height: Float, degrees: Float = 0f, alpha: Float = 1f) {
    if (img == null || alpha <= 0f) return
    val w = height * img.width / img.height
    rotate(degrees, at) {
        drawImage(
            img, dstOffset = IntOffset((at.x - w / 2).roundToInt(), (at.y - height / 2).roundToInt()), dstSize = IntSize(w.roundToInt(), height.roundToInt()),
            alpha = alpha, filterQuality = FilterQuality.Medium,
        )
    }
}

/** A soft light. Drawn from one small ready-made picture per colour, because building a new gradient for each light in each frame is slow. */
internal fun DrawScope.glow(at: Offset, r: Float, alpha: Float, color: Color = G.Amber) {
    if (alpha <= 0f || r < 0.5f) return
    val side = (r * 2).roundToInt()
    drawImage(
        glowSprite(color), dstOffset = IntOffset((at.x - r).roundToInt(), (at.y - r).roundToInt()), dstSize = IntSize(side, side),
        alpha = alpha.coerceAtMost(1f), filterQuality = FilterQuality.Low,
    )
}

private val glowSprites = HashMap<Color, ImageBitmap>()
private fun glowSprite(color: Color) = glowSprites.getOrPut(color) {
    val r = 128f
    ImageBitmap(256, 256).also { Canvas(it).drawCircle(Offset(r, r), r, Paint().apply { shader = RadialGradientShader(Offset(r, r), r, listOf(color, color.copy(alpha = 0f))) }) }
}

private fun DrawScope.icon(p: VectorPainter, at: Offset, side: Float, tint: Color) =
    translate(at.x - side / 2, at.y - side / 2) { with(p) { draw(Size(side, side), colorFilter = ColorFilter.tint(tint)) } }

/** Round badge with an icon; [scale] pops it in. */
private fun DrawScope.badge(p: VectorPainter, at: Offset, r: Float, scale: Float) {
    if (scale <= 0f) return
    drawCircle(G.Raised, r * scale, at)
    drawCircle(G.Amber.copy(alpha = 0.6f), r * scale, at, style = Stroke(r * 0.06f))
    icon(p, at, r * scale, G.Amber)
}

private fun DrawScope.label(m: TextMeasurer, text: String, at: Offset, px: Float, color: Color, weight: FontWeight = FontWeight.SemiBold) {
    val l = m.measure(text, TextStyle(color = color, fontSize = px.toSp(), fontWeight = weight), softWrap = false)
    drawText(l, topLeft = Offset(at.x - l.size.width / 2f, at.y - l.size.height / 2f))
}

// ---------------- 1. Everything in one place ----------------

/** The car drives in and keeps driving while its tools circle it, each sending its data to the car. */
@Composable
internal fun OrbitScene(active: Boolean, modifier: Modifier = Modifier) {
    val img = rememberCarTop()
    val time = rememberSeconds(active && img != null, 4f)
    val tools = listOf(Icons.Outlined.Lock, Icons.Outlined.LocationOn, Icons.Outlined.LocalGasStation, Icons.AutoMirrored.Outlined.ReceiptLong, Icons.Outlined.Build).map { rememberVectorPainter(it) }
    Canvas(modifier) {
        val t = time.value
        val s = space(360f); val u = s.u; val c = s.at(180f, 180f)
        glow(c, 175 * u, 0.20f * ease(t, 0f, 1f))
        // Lane markings running towards the viewer.
        val gap = 62 * u
        var y = -gap + (t * 150 * u) % gap
        while (y < size.height) {
            val a = (1f - abs(y + gap / 4 - center.y) / (size.height / 2)).coerceIn(0f, 1f) * 0.5f
            for (x in listOf(-70f, 70f)) drawLine(G.Muted.copy(alpha = a), Offset(c.x + x * u, y), Offset(c.x + x * u, y + gap / 2), 2.5f * u, StrokeCap.Round)
            y += gap
        }
        val orbit = 148 * u
        drawCircle(G.Amber.copy(alpha = 0.22f * ease(t, 0.5f, 1.2f)), orbit, c, style = Stroke(1.2f * u))
        val came = ease(t, 0f, 1.1f)
        val at = Offset(c.x + sin(t * 1.3f) * 2.5f * u, c.y + (1 - came) * 260 * u)
        headlights(at, 170 * u, ease(t, 0.9f, 1.3f))
        tools.forEachIndexed { i, p ->
            val pop = popAt(t, 0.9f + i * 0.14f)
            val a = (i * 72f - 90f + t * 16f) * PI.toFloat() / 180f
            val dir = Offset(cos(a), sin(a))
            val b = c + dir * orbit
            if (t > 1.8f) repeat(2) {
                // Data dots travelling from the tool to the car.
                val f = (t * 0.55f + i * 0.2f + it * 0.5f) % 1f
                drawCircle(G.Amber.copy(alpha = sin(f * PI.toFloat()) * 0.9f), 2.6f * u, c + dir * (orbit * (0.84f - 0.40f * f)))
            }
            badge(p, b, 23 * u, pop)
        }
        car(img, at, 170 * u)
    }
}

// ---------------- 2. Your phone, your key ----------------

/** A tap on the phone opens the lock, a signal runs to the car and its lights answer; then the same to lock it. */
@Composable
internal fun KeyScene(active: Boolean, modifier: Modifier = Modifier) {
    val img = rememberCarTop()
    val time = rememberSeconds(active && img != null, 3f)
    val text = rememberTextMeasurer()
    Canvas(modifier) {
        val t0 = time.value
        val t = t0 % 6.4f
        val s = space(330f); val u = s.u
        val carAt = s.at(262f, 175f)
        val phone = s.at(98f, 175f) + Offset(0f, (1 - ease(t0, 0f, 0.8f)) * 220 * u)
        val open = ease(t, 1.1f, 1.45f) * (1 - ease(t, 4.3f, 4.65f))
        // Two short flashes for unlocking, one for locking; in between the lights stay on.
        val lights = maxOf(bump(t, 2.15f, 2.4f), bump(t, 2.45f, 2.7f), ease(t, 2.7f, 2.9f) * (1 - ease(t, 5.3f, 5.7f)), bump(t, 5.3f, 5.6f))
        glow(carAt, 120 * u, 0.08f + 0.22f * lights)
        headlights(carAt, 190 * u, lights)
        for (start in listOf(2.1f, 5.25f)) {
            val r = (t - start) / 0.9f
            if (r in 0f..1f) drawRoundRect(
                G.Amber.copy(alpha = 0.7f * (1 - r)), carAt - Offset((46 + 26 * r) * u, (97 + 26 * r) * u), Size((92 + 52 * r) * u, (194 + 52 * r) * u),
                CornerRadius((44 + 20 * r) * u), style = Stroke(2 * u),
            )
        }
        car(img, carAt, 190 * u, alpha = ease(t0, 0.1f, 0.7f))
        // Signal arcs from the phone to the car.
        for (start in listOf(1.35f, 4.5f)) repeat(3) {
            val f = (t - start - it * 0.16f) / 0.75f
            if (f in 0f..1f) {
                val r = (62 + 62 * f) * u
                val from = phone + Offset(-6 * u, 30 * u)
                drawArc(G.Amber.copy(alpha = sin(f * PI.toFloat())), -32f, 64f, false, from - Offset(r, r), Size(r * 2, r * 2), style = Stroke(3 * u, cap = StrokeCap.Round))
            }
        }
        rotate(-6f, phone) {
            val w = 118 * u; val h = 236 * u
            val tl = phone - Offset(w / 2, h / 2)
            glow(phone, 150 * u, 0.12f)
            drawRoundRect(G.Strip, tl, Size(w, h), CornerRadius(22 * u))
            drawRoundRect(Brush.verticalGradient(listOf(G.Surface, G.Bg), tl.y, tl.y + h), tl + Offset(3 * u, 3 * u), Size(w - 6 * u, h - 6 * u), CornerRadius(19 * u))
            drawRoundRect(G.Strip, Offset(phone.x - 15 * u, tl.y + 9 * u), Size(30 * u, 6 * u), CornerRadius(3 * u))
            car(img, phone - Offset(0f, 48 * u), 92 * u)
            // The button: pressed at 0.9 and 4.1 s.
            val press = maxOf(bump(t, 0.85f, 1.15f), bump(t, 4.05f, 4.35f))
            val b = phone + Offset(0f, 44 * u); val r = 28 * u * (1 - 0.12f * press)
            for (start in listOf(0.95f, 4.15f)) { val f = (t - start) / 0.6f; if (f in 0f..1f) drawCircle(G.Amber.copy(alpha = 0.45f * (1 - f)), (28 + 22 * f) * u, b) }
            drawCircle(lerp(G.Raised, G.Amber, open), r, b)
            drawCircle(G.Amber, r, b, style = Stroke(1.6f * u))
            padlock(b, 24 * u, open, lerp(G.Amber, G.OnAmber, open))
            label(text, if (open > 0.5f) "Unlocked" else "Locked", phone + Offset(0f, 90 * u), 12 * u, if (open > 0.5f) G.Amber else G.Muted)
        }
    }
}

/** A padlock [side] tall whose shackle lifts and swings open. */
private fun DrawScope.padlock(at: Offset, side: Float, open: Float, color: Color) {
    val w = side * 0.72f
    val top = at.y - side * 0.02f
    val pen = Stroke(side * 0.11f, cap = StrokeCap.Round)
    rotate(24f * open, Offset(at.x + w * 0.28f, top)) {
        val lift = side * 0.10f * open
        val r = w * 0.28f
        val arc = Path().apply {
            moveTo(at.x - r, top - lift - if (open > 0.5f) side * 0.06f else 0f); lineTo(at.x - r, top - side * 0.20f - lift)
            arcTo(Rect(at.x - r, top - side * 0.20f - r - lift, at.x + r, top - side * 0.20f + r - lift), 180f, 180f, false)
            lineTo(at.x + r, top)
        }
        drawPath(arc, color, style = pen)
    }
    drawRoundRect(color, Offset(at.x - w / 2, top), Size(w, side * 0.5f), CornerRadius(side * 0.1f))
}

// ---------------- 3. See every mile ----------------

private val RouteCorners = listOf(48f to 262f, 48f to 190f, 142f to 190f, 142f to 112f, 236f to 112f, 236f to 190f, 312f to 190f, 312f to 84f)

/** The car follows a route through night streets while the distance counts up and stops appear along the way. */
@Composable
internal fun JourneyScene(active: Boolean, modifier: Modifier = Modifier) {
    val img = rememberCarTop()
    val time = rememberSeconds(active && img != null, 6.2f)
    val text = rememberTextMeasurer()
    val stops = listOf(Icons.Outlined.LocalGasStation, Icons.Outlined.Build, Icons.AutoMirrored.Outlined.ReceiptLong).map { rememberVectorPainter(it) }
    val pin = rememberVectorPainter(Icons.Outlined.LocationOn)
    val done = remember { Path() }
    val beam = remember { Path() }
    Spacer(modifier.drawWithCache {
        // The streets and the route only depend on the size, so they are built once and not in every frame.
        val u = min(size.width / 360f, size.height / 300f)
        val s = Space(u, Offset(size.width / 2 - 180 * u, size.height / 2 - 150 * u))
        val far = Brush.radialGradient(listOf(G.Strip.copy(alpha = 0.75f), G.Strip.copy(alpha = 0f)), s.at(180f, 165f), 215 * u)
        val wide = Path(); val thin = Path()
        fun street(a: Offset, b: Offset, main: Boolean) = (if (main) wide else thin).run { moveTo(a.x, a.y); lineTo(b.x, b.y) }
        for (x in listOf(-46f, 1f, 48f, 95f, 142f, 189f, 236f, 274f, 312f, 359f, 406f)) street(s.at(x, -30f), s.at(x, 330f), x in listOf(48f, 142f, 236f, 312f))
        for (y in listOf(34f, 73f, 112f, 151f, 190f, 226f, 262f)) street(s.at(-60f, y), s.at(420f, y), y == 112f || y == 190f)
        val pts = RouteCorners.map { s.at(it.first, it.second) }
        val full = Path().apply {
            moveTo(pts[0].x, pts[0].y)
            val bend = 20 * u
            for (i in 1 until pts.lastIndex) {
                fun towards(from: Offset, to: Offset): Offset { val d = to - from; return from + d * (bend / d.getDistance()) }
                val a = towards(pts[i], pts[i - 1]); val b = towards(pts[i], pts[i + 1])
                lineTo(a.x, a.y); quadraticTo(pts[i].x, pts[i].y, b.x, b.y)
            }
            lineTo(pts.last().x, pts.last().y)
        }
        val measure = PathMeasure().apply { setPath(full, false) }
        val dots = Stroke(2.5f * u, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(1f, 9 * u)))
        onDrawBehind {
        val t = time.value % 8f
        val show = ease(t, 0f, 0.5f) * (1 - ease(t, 7.5f, 8f))
        drawPath(wide, far, style = Stroke(9 * u))
        drawPath(thin, far, style = Stroke(3 * u))
        val f = ease(t, 0.6f, 5.4f)
        drawPath(full, G.Amber.copy(alpha = 0.35f * show), style = dots)
        done.reset(); measure.getSegment(0f, measure.length * f, done, true)
        drawPath(done, G.Amber.copy(alpha = 0.20f * show), style = Stroke(15 * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(done, G.Amber.copy(alpha = show), style = Stroke(4.5f * u, cap = StrokeCap.Round, join = StrokeJoin.Round))

        listOf(Triple(0.17f, 0f, 24f), Triple(0.46f, -4f, -30f), Triple(0.72f, 0f, 30f)).forEachIndexed { i, (part, dx, dy) ->
            val at = measure.getPosition(measure.length * part) + Offset(dx * u, dy * u)
            // Appears as the car goes by.
            val passed = ((f - part) / 0.07f).coerceIn(0f, 1f)
            badge(stops[i], at, 16 * u, popAt(passed, 0f, 1f).coerceAtLeast(0f) * show)
        }
        val end = pts.last()
        val arrived = popAt(t, 5.3f)
        val ring = (t - 5.4f) / 1.2f
        if (ring in 0f..1f) drawCircle(G.Amber.copy(alpha = 0.6f * (1 - ring)), (10 + 40 * ring) * u, end, style = Stroke(2 * u))
        glow(end, 34 * u, 0.35f * show)
        icon(pin, end - Offset(0f, (24 + 22 * arrived.coerceAtLeast(0f)) * u), (26 + 8 * arrived.coerceAtLeast(0f)) * u, G.Amber.copy(alpha = show))

        val p = measure.getPosition(measure.length * f); val v = measure.getTangent(measure.length * f)
        val angle = atan2(v.y, v.x) * 180f / PI.toFloat() + 90f
        glow(p, 40 * u, 0.30f * show)
        rotate(angle, p) {
            for (side in listOf(-1f, 1f)) {
                val nose = p + Offset(side * 6 * u, -24 * u)
                beam.apply { reset(); moveTo(nose.x - 2 * u, nose.y); lineTo(nose.x + 2 * u, nose.y); lineTo(nose.x + (side * 5 + 11) * u, nose.y - 40 * u); lineTo(nose.x + (side * 5 - 11) * u, nose.y - 40 * u); close() }
                drawPath(beam, Brush.verticalGradient(listOf(Color.Transparent, G.Amber.copy(alpha = 0.5f * show)), nose.y - 40 * u, nose.y))
            }
        }
        car(img, p, 56 * u, angle, show)
        label(text, String.format(Locale.getDefault(), "%.1f km", 24.6f * f), s.at(180f, 26f), 30 * u, G.Text.copy(alpha = show), FontWeight.Bold)
        }
    })
}

// ---------------- 4. Always know your car ----------------

/** A light bar scans the car from nose to tail; gauges fill up as it passes. */
@Composable
internal fun ScanScene(active: Boolean, modifier: Modifier = Modifier) {
    val img = rememberCarTop()
    val time = rememberSeconds(active && img != null, 4f)
    val text = rememberTextMeasurer()
    Canvas(modifier) {
        val t0 = time.value
        val t = t0 % 6.5f
        val s = space(330f); val u = s.u
        val c = s.at(180f, 165f)
        val out = 1 - ease(t, 6f, 6.5f)
        val f = ease(t, 0.4f, 2.8f)
        val top = c.y - 142 * u; val y = top + f * 284 * u
        glow(c, 170 * u, 0.06f + 0.16f * f * out)
        scannedCar(img, c, 270 * u, y, out)
        if (t in 0.4f..2.9f) {
            val a = bump(t, 0.3f, 3f).coerceIn(0f, 1f)
            clipRect(bottom = y.coerceIn(0f, size.height)) { glow(Offset(c.x, y), 92 * u, 0.42f * a) }
            drawLine(Brush.horizontalGradient(listOf(Color.Transparent, G.Amber.copy(alpha = a), Color.Transparent), c.x - 100 * u, c.x + 100 * u), Offset(c.x - 100 * u, y), Offset(c.x + 100 * u, y), 2.5f * u)
        }
        // Tyres light up one axle after the other.
        for ((ty, start) in listOf(-78f to 1.2f, 84f to 2.2f)) for (side in listOf(-1f, 1f)) {
            val at = c + Offset(side * 58 * u, ty * u)
            val on = popAt(t, start).coerceIn(0f, 1.2f) * out
            glow(at, 20 * u * on, 0.6f)
            drawRoundRect(G.Amber.copy(alpha = on.coerceAtMost(1f)), at - Offset(2.5f * u, 14 * u * on), Size(5 * u, 28 * u * on), CornerRadius(2.5f * u))
        }
        gauge(text, s.at(50f, 100f), u, 0.72f * ease(t, 1.1f, 2.3f), "%", 72, "Fuel", out)
        gauge(text, s.at(310f, 100f), u, 0.96f * ease(t, 1.4f, 2.6f), "%", 96, "Battery", out)
        gauge(text, s.at(50f, 236f), u, 0.80f * ease(t, 2.0f, 3.1f), "", 33, "Tires", out)
        gauge(text, s.at(310f, 236f), u, 0.64f * ease(t, 2.3f, 3.4f), "%", 64, "Oil life", out)
    }
}

/** The car dim, and at full brightness above [lit]. */
private fun DrawScope.scannedCar(img: ImageBitmap?, c: Offset, height: Float, lit: Float, alpha: Float = 1f) {
    car(img, c, height, alpha = 0.28f)
    if (alpha > 0f) clipRect(bottom = lit.coerceIn(0f, size.height)) { car(img, c, height, alpha = alpha) }
}

/** Ring filling to [part]; the number counts up with it to [value]. */
private fun DrawScope.gauge(m: TextMeasurer, at: Offset, u: Float, part: Float, unit: String, value: Int, name: String, alpha: Float) {
    val r = 29 * u
    val full = when (name) { "Fuel" -> 0.72f; "Battery" -> 0.96f; "Tires" -> 0.80f; else -> 0.64f }
    drawCircle(G.Surface, r, at)
    drawCircle(G.Line, r, at, style = Stroke(5 * u))
    val sweep = 360 * part * alpha
    if (sweep > 0f) drawArc(G.Amber, -90f, sweep, false, at - Offset(r, r), Size(r * 2, r * 2), style = Stroke(5 * u, cap = StrokeCap.Round))
    label(m, "${(value * part / full * alpha).roundToInt()}$unit", at, 15 * u, G.Text, FontWeight.Bold)
    label(m, name, at + Offset(0f, 45 * u), 12 * u, G.Muted)
}

// ---------------- Setting up / done ----------------

/** The car lights up from nose to tail with [progress], inside a ring that fills at the same pace. */
@Composable
internal fun BuildScene(progress: () -> Float, modifier: Modifier = Modifier) {
    val img = rememberCarTop()
    val time = rememberSeconds(img != null, 1f)
    Canvas(modifier) {
        val t = time.value; val f = progress()
        val s = space(330f); val u = s.u; val c = s.at(180f, 165f); val r = 146 * u
        glow(c, 165 * u, 0.08f + 0.20f * f)
        drawCircle(G.Line, r, c, style = Stroke(5 * u))
        drawArc(G.Amber, -90f, 360 * f, false, c - Offset(r, r), Size(r * 2, r * 2), style = Stroke(5 * u, cap = StrokeCap.Round))
        val a = (360 * f - 90) * PI.toFloat() / 180f
        glow(c + Offset(cos(a), sin(a)) * r, 20 * u, 0.9f)
        // Thin inner ticks turning slowly, so it never looks stuck.
        rotate(t * 24f, c) { repeat(60) { rotate(it * 6f, c) { drawLine(G.Amber.copy(alpha = if (it % 5 == 0) 0.5f else 0.18f), Offset(c.x, c.y - 134 * u), Offset(c.x, c.y - 128 * u), 1.5f * u) } } }
        val y = c.y - 112 * u + 224 * u * f
        scannedCar(img, c, 212 * u, y)
        if (f < 0.99f) drawLine(Brush.horizontalGradient(listOf(Color.Transparent, G.Amber, Color.Transparent), c.x - 75 * u, c.x + 75 * u), Offset(c.x - 75 * u, y), Offset(c.x + 75 * u, y), 2.5f * u)
    }
}

private class Bit(val angle: Float, val speed: Float, val spin: Float, val side: Float, val color: Color, val round: Boolean)

/** A tick draws itself in a green disc while confetti bursts out of it and falls. */
@Composable
internal fun DoneScene(modifier: Modifier = Modifier) {
    val time = rememberSeconds(true, 0.9f)
    val bits = remember {
        val r = Random(7)
        val colors = listOf(G.Amber, G.AmberDeep, G.Green, G.Text)
        List(54) { Bit(r.nextFloat() * 2 * PI.toFloat(), 130 + r.nextFloat() * 230, r.nextFloat() * 700 - 350, 5 + r.nextFloat() * 6, colors[it % 4], it % 3 == 0) }
    }
    Canvas(modifier) {
        val t = time.value
        val s = space(330f); val u = s.u; val c = s.at(180f, 165f)
        glow(c, 150 * u, 0.30f * ease(t, 0f, 0.4f), G.Green)
        repeat(2) { val f = (t - 0.1f - it * 0.22f) / 0.9f; if (f in 0f..1f) drawCircle(G.Green.copy(alpha = 0.6f * (1 - f)), (58 + 90 * f) * u, c, style = Stroke(2.5f * u)) }
        val k = t - 0.12f
        if (k > 0f) bits.forEach { b ->
            // Fast at first, slowed by air, pulled down.
            val d = b.speed * (1 - kotlin.math.exp(-2.6f * k)) / 1.7f
            val at = c + Offset(cos(b.angle) * d, sin(b.angle) * d + 95 * k * k) * u
            val color = b.color.copy(alpha = (1 - ease(k, 1.1f, 2.2f)))
            if (b.round) drawCircle(color, b.side * 0.45f * u, at)
            else rotate(b.spin * k, at) { drawRect(color, at - Offset(b.side / 2, b.side / 4) * u, Size(b.side, b.side / 2) * u) }
        }
        val r = 58 * u * popAt(t, 0f, 0.5f).coerceAtLeast(0f)
        drawCircle(G.Green, r, c)
        val tick = Path().apply { moveTo(c.x - 25 * u, c.y + 2 * u); lineTo(c.x - 7 * u, c.y + 20 * u); lineTo(c.x + 27 * u, c.y - 17 * u) }
        val part = Path()
        PathMeasure().apply { setPath(tick, false); getSegment(0f, length * ease(t, 0.25f, 0.6f), part, true) }
        drawPath(part, G.Bg, style = Stroke(9 * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** The finished car: it glides in, switches its headlights on, and lights keep running along the arch and the floor ring. */
@Composable
internal fun ReadyScene(modifier: Modifier = Modifier) {
    val picture = rememberArtBitmap(R.drawable.art_all_set)
    val time = rememberSeconds(picture != null, 2.6f)
    Canvas(modifier) {
        val t = time.value
        val img = picture ?: return@Canvas
        val k = min(size.width / img.width, size.height / img.height)
        val w = img.width * k; val h = img.height * k
        val came = ease(t, 0f, 0.9f)
        translate(center.x - w / 2 + (1 - came) * w * 0.35f, center.y - h / 2) {
            drawImage(img, dstSize = IntSize(w.roundToInt(), h.roundToInt()), alpha = came, filterQuality = FilterQuality.Medium)
            // Positions below are fractions of the picture's width, measured on the artwork.
            val on = maxOf(bump(t, 0.9f, 1.1f) * 0.7f, ease(t, 1.2f, 1.45f)) * (0.85f + 0.15f * sin(t * 2.2f))
            for (x in listOf(0.197f, 0.425f)) { val at = Offset(x * w, 0.297f * w); glow(at, 0.15f * w, 0.55f * on); glow(at, 0.045f * w, 0.8f * on, Color.White) }
            val live = ease(t, 1.2f, 1.8f)
            val arch = (t * 0.32f) % 1f
            repeat(14) {
                val f = arch - it * 0.012f
                if (f > 0f) {
                    val a = (201 + 131 * f) * PI.toFloat() / 180f
                    glow(Offset(0.488f * w + cos(a) * 0.336f * w, 0.361f * w + sin(a) * 0.336f * w), 0.03f * w, 0.55f * live * sin(arch * PI.toFloat()) * (1 - it / 14f))
                }
                val b = t * 1.5f - it * 0.05f
                glow(Offset((0.499f + 0.456f * cos(b)) * w, (0.471f + 0.020f * sin(b)) * w), 0.026f * w, 0.5f * live * (1 - it / 14f))
            }
        }
    }
}
