package app.standbyclock.ui

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.zIndex

/**
 * A column of fixed-height rows that can be reordered by dragging each row's handle.
 * [itemContent] receives the modifier to put on the drag handle.
 */
@Composable
fun <T> ReorderableColumn(
    items: List<T>,
    keyOf: (T) -> Any,
    itemHeight: Dp,
    spacing: Dp,
    onMove: (from: Int, to: Int) -> Unit,
    modifier: Modifier = Modifier,
    itemContent: @Composable (item: T, handle: Modifier, dragging: Boolean) -> Unit,
) {
    val stepPx = with(LocalDensity.current) { (itemHeight + spacing).toPx() }
    var draggingKey by remember { mutableStateOf<Any?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val currentItems by rememberUpdatedState(items)
    val currentOnMove by rememberUpdatedState(onMove)

    Column(modifier, verticalArrangement = Arrangement.spacedBy(spacing)) {
        items.forEach { item ->
            val k = keyOf(item)
            key(k) {
                val dragging = draggingKey == k
                val handle = Modifier.pointerInput(k) {
                    detectDragGestures(
                        onDragStart = { draggingKey = k; dragOffset = 0f },
                        onDragEnd = { draggingKey = null; dragOffset = 0f },
                        onDragCancel = { draggingKey = null; dragOffset = 0f },
                        onDrag = { change, amount ->
                            change.consume()
                            dragOffset += amount.y
                            val list = currentItems
                            val index = list.indexOfFirst { keyOf(it) == k }
                            if (dragOffset > stepPx / 2 && index in 0 until list.lastIndex) {
                                currentOnMove(index, index + 1)
                                dragOffset -= stepPx
                            } else if (dragOffset < -stepPx / 2 && index > 0) {
                                currentOnMove(index, index - 1)
                                dragOffset += stepPx
                            }
                        },
                    )
                }
                Box(
                    Modifier
                        .height(itemHeight)
                        .zIndex(if (dragging) 1f else 0f)
                        .graphicsLayer { translationY = if (draggingKey == k) dragOffset else 0f },
                ) {
                    itemContent(item, handle, dragging)
                }
            }
        }
    }
}

fun <T> List<T>.moved(from: Int, to: Int): List<T> =
    toMutableList().apply { add(to, removeAt(from)) }
