package de.maass.nasmixes.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * "Pull the screen down to close it", started only from a given area (e.g. a header) and only
 * when [canStart] says so (e.g. the list is scrolled to the top). Everything else scrolls normally.
 */
@Stable
class PullDownToDismissState internal constructor(private val scope: CoroutineScope) {
    var offset by mutableFloatStateOf(0f)
        internal set
    internal var height by mutableIntStateOf(1)
    internal var dismissed = false

    internal fun settle(velocity: Float, onDismiss: () -> Unit) {
        if (offset > height * 0.2f || velocity > 1500f) {
            if (!dismissed) { dismissed = true; onDismiss() }
        } else {
            scope.launch {
                animate(offset, 0f, animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy)) { v, _ -> offset = v }
            }
        }
    }
}

@Composable
fun rememberPullDownToDismissState(): PullDownToDismissState {
    val scope = rememberCoroutineScope()
    return remember { PullDownToDismissState(scope) }
}

/** Put on the (non-moving) container: detects the gesture before children see it. */
fun Modifier.pullDownToDismiss(
    state: PullDownToDismissState,
    startArea: () -> Float,
    canStart: () -> Boolean,
    onDismiss: () -> Unit,
): Modifier = this
    .onSizeChanged { state.height = it.height.coerceAtLeast(1) }
    .pointerInput(state) {
        val tracker = VelocityTracker()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (state.dismissed || !canStart() || down.position.y > startArea()) return@awaitEachGesture
            tracker.resetTracking()
            tracker.addPosition(down.uptimeMillis, down.position)
            val slop = viewConfiguration.touchSlop
            var dx = 0f
            var dy = 0f
            var dragging = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                tracker.addPosition(change.uptimeMillis, change.position)
                val delta = change.positionChange()
                if (!dragging) {
                    dx += delta.x; dy += delta.y
                    when {
                        dy > slop && dy > abs(dx) -> { dragging = true; state.offset = dy - slop; change.consume() }
                        dy < -slop || abs(dx) > slop -> return@awaitEachGesture // scroll / swipe: not ours
                    }
                } else {
                    state.offset = (state.offset + delta.y).coerceAtLeast(0f)
                    change.consume()
                }
            }
            if (dragging) state.settle(tracker.calculateVelocity().y, onDismiss)
        }
    }

/** Put on the content that should move with the finger. */
fun Modifier.pullDownToDismissContent(state: PullDownToDismissState): Modifier = graphicsLayer {
    val progress = (state.offset / state.height).coerceIn(0f, 1f)
    translationY = state.offset
    val scale = 1f - 0.08f * progress
    scaleX = scale; scaleY = scale
    shape = RoundedCornerShape((progress * 200).coerceAtMost(28f).dp)
    clip = progress > 0f
}
