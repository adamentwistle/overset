package app.overset

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * How everything you can press answers: a grey smudge under the finger, and a blue frame when a
 * keyboard has reached it. Both colours hold up on ink and on paper.
 */
object Smudge : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = Mark(interactionSource)
    override fun equals(other: Any?) = other === this
    override fun hashCode() = 1

    private class Mark(private val source: InteractionSource) : Modifier.Node(), DrawModifierNode {
        private var pressed = false
        private var focused = false
        private var fade: Job? = null

        override fun onAttach() {
            coroutineScope.launch {
                source.interactions.collect {
                    when (it) {
                        is PressInteraction.Press -> press()
                        is PressInteraction.Release, is PressInteraction.Cancel -> lift()
                        is FocusInteraction.Focus -> focused = true
                        is FocusInteraction.Unfocus -> focused = false
                    }
                    invalidateDraw()
                }
            }
        }

        private fun press() {
            fade?.cancel()
            pressed = true
        }

        /** A quick tap still leaves a mark for long enough to be seen. */
        private fun lift() {
            fade?.cancel()
            fade = coroutineScope.launch {
                delay(70)
                pressed = false
                invalidateDraw()
            }
        }

        override fun ContentDrawScope.draw() {
            if (pressed) drawRect(Color(0x33808890))
            drawContent()
            if (focused) {
                val line = 2.dp.toPx()
                drawRect(Color(0xFF3B8FD6), Offset(line / 2, line / 2), Size(size.width - line, size.height - line), style = Stroke(line))
            }
        }
    }
}
