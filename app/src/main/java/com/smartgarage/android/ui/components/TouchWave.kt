package com.smartgarage.android.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.dp
import com.smartgarage.android.ui.theme.G
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Touch feedback of the dashboard: a light in the card's own shape grows from its middle until it fills the card exactly,
 * edges glowing, with a softer second outline behind it. The same wherever the finger lands. A quick tap still plays the
 * whole wave; holding keeps the card lit.
 */
data class TouchWave(private val color: Color, private val shape: Shape) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = WaveNode(interactionSource, color, shape)
}

private class Wave { val spread = Animatable(0f); val fade = Animatable(1f) }

private class WaveNode(private val source: InteractionSource, private val color: Color, private val shape: Shape) : Modifier.Node(), DrawModifierNode {
    private val waves = mutableListOf<Wave>()
    private val held = mutableMapOf<PressInteraction.Press, Wave>()

    override fun onAttach() {
        coroutineScope.launch {
            source.interactions.collect { i ->
                when (i) {
                    is PressInteraction.Press -> start(i)
                    is PressInteraction.Release -> held.remove(i.press)?.let(::finish)
                    is PressInteraction.Cancel -> held.remove(i.press)?.let(::finish)
                }
            }
        }
    }

    private fun CoroutineScope.play(block: suspend () -> Unit) = launch { block() }

    private fun start(press: PressInteraction.Press) {
        val w = Wave()
        waves += w; held[press] = w
        coroutineScope.play { w.spread.animateTo(1f, tween(300, easing = FastOutSlowInEasing)) { invalidateDraw() } }
    }

    private fun finish(w: Wave) {
        coroutineScope.play {
            delay(((1f - w.spread.value) * 300).toLong().coerceAtLeast(0)) // Let a quick tap be seen before it fades.
            w.fade.animateTo(0f, tween(260, easing = LinearEasing)) { invalidateDraw() }
            waves -= w
            invalidateDraw()
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (waves.isEmpty()) return
        val card = shape.createOutline(size, layoutDirection, this)
        waves.forEach { w ->
            val s = w.spread.value; val a = w.fade.value
            drawOutline(card, color.copy(alpha = 0.10f * s * a))
            scale(0.25f + 0.75f * s) {
                drawOutline(card, color.copy(alpha = 0.20f * a))
                // The outline is clipped to the card, so its inner half stays visible when the wave has filled it.
                drawOutline(card, color.copy(alpha = 0.95f * a), style = Stroke(4.dp.toPx()))
            }
            val second = ((s - 0.25f) / 0.75f).coerceIn(0f, 1f)
            if (second > 0f) scale(0.25f + 0.6f * second) { drawOutline(card, color.copy(alpha = 0.5f * a * (1f - second)), style = Stroke(2.dp.toPx())) }
        }
    }
}

/** How long a tap waits before it acts, so the wave has filled the card first. */
const val WaveLead = 140L

/** Clickable card that answers with a [TouchWave] and a springy press. [onClick] waits a moment so the wave is seen. */
fun Modifier.waveClickable(shape: Shape, color: Color = G.Amber, onClick: () -> Unit) = composed {
    val touch = remember { MutableInteractionSource() }
    val wave = remember(color, shape) { TouchWave(color, shape) }
    val scope = rememberCoroutineScope()
    val pressed by touch.collectIsPressedAsState()
    val size by animateFloatAsState(if (pressed) 0.94f else 1f, spring(dampingRatio = 0.42f, stiffness = 480f), label = "press")
    graphicsLayer { scaleX = size; scaleY = size }.clip(shape).clickable(touch, wave) { scope.launch { delay(WaveLead); onClick() } }
}
