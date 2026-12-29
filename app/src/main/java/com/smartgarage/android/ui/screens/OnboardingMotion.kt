package com.smartgarage.android.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.smartgarage.android.R
import com.smartgarage.android.ui.components.Art
import com.smartgarage.android.ui.theme.G
import kotlin.math.abs

internal typealias Clock = Animatable<Float, AnimationVector1D>

/** Drives the staggered entrance of one screen: a single 0→1 clock shared by all its [enter] elements. */
@Composable
internal fun rememberEnter(active: Boolean = true, millis: Int = 1000): Clock {
    val clock = remember { Animatable(0f) }
    LaunchedEffect(active) { if (active && clock.value < 1f) clock.animateTo(1f, tween(millis, easing = LinearEasing)) }
    return clock
}

/** Eased progress of the part of the clock that begins at [start] and lasts [span]. */
internal fun Clock.part(start: Float, span: Float): Float =
    FastOutSlowInEasing.transform(((value - start) / span).coerceIn(0f, 1f))

/** Fades and slides in; a higher [order] starts later. Runs once, so scrolling a list never replays it. */
internal fun Modifier.enter(clock: Clock, order: Int, dx: Dp = 0.dp, dy: Dp = 28.dp) = graphicsLayer {
    val f = clock.part(order.coerceAtMost(8) * 0.065f, 0.45f)
    alpha = f
    translationX = (1f - f) * dx.toPx()
    translationY = (1f - f) * dy.toPx()
}

/** Splash scene: a car seen from above on a night road, beams on, with signal rings spreading from it. */
@Composable
internal fun NightDrive(modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "drive")
    val road = t.animateFloat(0f, 1f, infiniteRepeatable(tween(650, easing = LinearEasing)), label = "road")
    val side = t.animateFloat(0f, 1f, infiniteRepeatable(tween(1900, easing = LinearEasing)), label = "side")
    val ring = t.animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "ring")
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            // Bottom glow.
            glow(Offset(center.x, size.height), size.width * 0.8f, 0.22f)
            // Everything on the ground fades towards the top and bottom edges.
            fun edge(y: Float) = (1f - abs(y - center.y) / (size.height * 0.5f)).coerceIn(0f, 1f)
            val block = 150.dp.toPx()
            var y = -block + side.value * block
            while (y < size.height) {
                val a = edge(y + block / 2)
                val w = (size.width / 2 - 130.dp.toPx()).coerceAtLeast(24.dp.toPx())
                val house = Size(w, block * 0.72f)
                val r = CornerRadius(10.dp.toPx())
                drawRoundRect(G.Surface.copy(alpha = a), Offset(-12.dp.toPx(), y), house, r)
                drawRoundRect(G.Surface.copy(alpha = a), Offset(size.width - w + 12.dp.toPx(), y + block * 0.2f), house, r)
                y += block
            }
            val gap = 76.dp.toPx()
            y = -gap + road.value * gap
            while (y < size.height) {
                for (x in listOf(-92.dp.toPx(), 92.dp.toPx())) {
                    drawLine(
                        G.Muted.copy(alpha = 0.55f * edge(y)), Offset(center.x + x, y), Offset(center.x + x, y + gap / 2),
                        3.dp.toPx(), StrokeCap.Round,
                    )
                }
                y += gap
            }
            repeat(3) {
                val p = (ring.value + it / 3f) % 1f
                drawCircle(G.Amber.copy(alpha = 0.4f * (1f - p)), 80.dp.toPx() + p * 170.dp.toPx(), center, style = Stroke(1.5.dp.toPx()))
            }
            headlights(center, CarHeight.toPx())
        }
        Art(R.drawable.car_top, Modifier.height(CarHeight))
    }
}

private val CarHeight = 220.dp

/** Both headlight cones of a [carHeight] tall car seen from above and centred on [at]; [power] 0..1 is their brightness. */
internal fun DrawScope.headlights(at: Offset, carHeight: Float, power: Float = 1f) {
    val u = carHeight / 220f
    val nose = at.y - carHeight / 2 + 20 * u
    val far = (nose - 190 * u).coerceAtLeast(0f) // Fades out before the drawing area ends.
    for (side in listOf(-1f, 1f)) {
        val x = at.x + side * 32 * u
        val cone = Path().apply {
            moveTo(x - 7 * u, nose)
            lineTo(x + 7 * u, nose)
            lineTo(x + (side * 14 + 42) * u, far)
            lineTo(x + (side * 14 - 42) * u, far)
            close()
        }
        drawPath(cone, Brush.verticalGradient(listOf(Color.Transparent, G.Amber.copy(alpha = 0.5f * power)), far, nose))
    }
}

/** A turning wheel, drawn so it can spin around its exact centre. */
@Composable
internal fun SpinningWheel(modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "wheel")
    val turn = t.animateFloat(0f, 360f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "turn")
    Canvas(modifier) {
        val r = size.minDimension / 2
        drawCircle(Brush.radialGradient(listOf(G.Amber.copy(alpha = 0.25f), Color.Transparent), center, r), r)
        val tyre = r * 0.72f
        drawCircle(G.Raised, tyre)
        rotate(turn.value) {
            // Tread marks make the turning visible on the tyre too.
            repeat(24) {
                rotate(it * 15f) {
                    drawLine(G.Bg, Offset(center.x, center.y - tyre), Offset(center.x, center.y - tyre * 0.93f), r * 0.03f)
                }
            }
            drawCircle(G.Bg, tyre * 0.78f)
            repeat(5) {
                rotate(it * 72f) {
                    val spoke = Path().apply {
                        moveTo(center.x - tyre * 0.07f, center.y)
                        lineTo(center.x - tyre * 0.15f, center.y - tyre * 0.74f)
                        lineTo(center.x + tyre * 0.15f, center.y - tyre * 0.74f)
                        lineTo(center.x + tyre * 0.07f, center.y)
                        close()
                    }
                    drawPath(spoke, Brush.verticalGradient(listOf(G.Amber, G.AmberDeep), center.y - tyre * 0.74f, center.y))
                    drawLine(G.Bg, Offset(center.x, center.y - tyre * 0.3f), Offset(center.x, center.y - tyre * 0.64f), tyre * 0.05f, StrokeCap.Round)
                }
            }
        }
        drawCircle(G.Amber, tyre * 0.78f, style = Stroke(tyre * 0.06f))
        drawCircle(G.Bg, tyre * 0.17f)
        drawCircle(G.Amber, tyre * 0.10f)
    }
}
