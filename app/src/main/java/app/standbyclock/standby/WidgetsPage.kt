package app.standbyclock.standby

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.os.SystemClock
import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import app.standbyclock.R
import app.standbyclock.data.SettingsStore
import app.standbyclock.data.StandByData
import app.standbyclock.standby.widgets.LocalStandByData
import app.standbyclock.model.AppSettings
import app.standbyclock.model.StackSide
import app.standbyclock.model.WidgetStack
import app.standbyclock.model.WidgetType
import app.standbyclock.standby.widgets.SText
import app.standbyclock.standby.widgets.StandByWidget
import app.standbyclock.standby.widgets.WidgetCard
import app.standbyclock.standby.widgets.WidgetShape
import app.standbyclock.ui.ReorderableColumn
import app.standbyclock.ui.moved
import app.standbyclock.ui.theme.LocalStandByColors
import java.time.LocalDateTime

/** Two side-by-side widget stacks; swipe a stack up/down, long-press it to edit. */
@Composable
fun WidgetsPage(
    settings: AppSettings,
    now: LocalDateTime,
    editing: StackSide?,
    onEdit: (StackSide?) -> Unit,
) {
    Layout(
        modifier = Modifier
            .fillMaxSize()
            // Keep the stacks (and their dots) clear of the camera hole.
            .windowInsetsPadding(WindowInsets.displayCutout)
            .padding(16.dp),
        content = {
        StackSide.entries.forEach { side ->
            Box(Modifier.fillMaxSize()) {
                if (editing == side) {
                    StackEditor(side, settings.stack(side), onDone = { onEdit(null) })
                } else {
                    StackView(
                        stack = settings.stack(side),
                        settings = settings,
                        now = now,
                        dimmed = editing != null,
                        onLongPress = { onEdit(side) },
                    )
                }
            }
        }
        },
    ) { children, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val vertical = h > w
        val gap = 16.dp.roundToPx().coerceAtMost(if (vertical) h else w)
        val available = (if (vertical) h else w) - gap
        val first = available / 2
        val placeables = children.mapIndexed { index, child ->
            val size = if (index == 0) first else available - first
            child.measure(if (vertical) Constraints.fixed(w, size) else Constraints.fixed(size, h))
        }
        layout(w, h) {
            placeables.forEachIndexed { index, child ->
                val offset = if (index == 0) 0 else first + gap
                child.placeRelative(if (vertical) 0 else offset, if (vertical) offset else 0)
            }
        }
    }
}

@Composable
private fun StackView(
    stack: WidgetStack,
    settings: AppSettings,
    now: LocalDateTime,
    dimmed: Boolean,
    onLongPress: () -> Unit,
) {
    val c = LocalStandByColors.current
    Box(
        Modifier
            .fillMaxSize()
            .alpha(if (dimmed) 0.35f else 1f)
            .pointerInput(Unit) { detectTapGestures(onLongPress = { onLongPress() }) },
    ) {
        if (stack.widgets.isEmpty()) {
            WidgetCard {
                SText(stringResource(R.string.standby_long_press_to_add), 20.sp, c.textTertiary, Modifier.align(Alignment.Center))
            }
            return@Box
        }
        val pager = rememberPagerState { stack.widgets.size }
        if (stack.smartRotate) {
            val data = LocalStandByData.current
            val lastTouch by rememberUpdatedState(LocalLastTouch.current)
            val target = stack.widgets.indexOf(suggestWidget(stack.widgets, data, now))
            var first by rememberSaveable { mutableStateOf(true) }
            LaunchedEffect(target) {
                if (target < 0) return@LaunchedEffect
                val music = stack.widgets[target] == WidgetType.NowPlaying
                if (first) {
                    // Straight to the best widget when StandBy opens.
                    first = false
                    if (target != pager.currentPage) pager.scrollToPage(target)
                    if (!music) return@LaunchedEffect
                } else if (music) {
                    // Music started: show it now.
                    pager.animateScrollToPage(target)
                }
                if (music) {
                    // Hold it while it plays: if someone swipes to another widget, come back
                    // after a minute without a touch. Ends when the music stops (target changes).
                    while (true) {
                        delay(5_000)
                        if (pager.currentPage != target && SystemClock.elapsedRealtime() - lastTouch > MUSIC_RETURN_MS) {
                            pager.animateScrollToPage(target)
                        }
                    }
                }
                // Something else is now most useful (e.g. the music stopped). Wait 30 s so a short
                // pause between songs doesn't move it, then rotate once nobody has touched it for 2 min.
                delay(30_000)
                while (target != pager.currentPage) {
                    if (SystemClock.elapsedRealtime() - lastTouch > 120_000) {
                        pager.animateScrollToPage(target)
                        break
                    }
                    delay(10_000)
                }
            }
        }
        VerticalPager(
            state = pager,
            modifier = Modifier.fillMaxSize().clip(WidgetShape),
            userScrollEnabled = !dimmed,
            pageSpacing = 16.dp,
            key = { stack.widgets.getOrNull(it) ?: it },
        ) { page ->
            stack.widgets.getOrNull(page)?.let { StandByWidget(it, settings, now) }
        }
        if (stack.widgets.size > 1) {
            Column(
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 14.dp)
                    .alpha(LocalChromeAlpha.current),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                repeat(stack.widgets.size) { i ->
                    Box(
                        Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (i == pager.currentPage) c.text else c.track),
                    )
                }
            }
        }
    }
}

/** While music plays, a stack swiped away from Now playing returns to it after this long untouched. */
private const val MUSIC_RETURN_MS = 60_000L

/** "Smart rotate": the widget most worth showing right now, if the stack has it. */
internal fun suggestWidget(widgets: List<WidgetType>, data: StandByData, now: LocalDateTime): WidgetType? {
    fun first(vararg types: WidgetType) = types.firstOrNull { it in widgets }
    if (data.media?.playing == true) first(WidgetType.NowPlaying)?.let { return it }
    val eventSoon = data.events.orEmpty().any {
        !it.allDay && it.end > now && it.start < now.plusMinutes(60)
    }
    if (eventSoon) first(WidgetType.NextEvent, WidgetType.CalendarToday)?.let { return it }
    if (now.hour >= 21 && data.nextAlarm != null) first(WidgetType.Alarms)?.let { return it }
    if (now.hour in 6..9) first(WidgetType.WeatherNow, WidgetType.WeatherForecast)?.let { return it }
    return widgets.firstOrNull()
}

@Composable
private fun StackEditor(side: StackSide, stack: WidgetStack, onDone: () -> Unit) {
    val c = LocalStandByColors.current
    fun save(s: WidgetStack) = SettingsStore.update { it.withStack(side, s) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val available = WidgetType.entries - stack.widgets.toSet()

    Column(
        Modifier
            .fillMaxSize()
            .clip(WidgetShape)
            .background(Color(0xFF0C0C0C))
            .border(2.dp, c.accent, WidgetShape)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SText(stringResource(side.title), 20.sp, c.text, Modifier.weight(1f), FontWeight.Bold)
            SText(stringResource(R.string.smart_rotate), 16.sp, c.textSecondary)
            Checkbox(
                checked = stack.smartRotate,
                onCheckedChange = { save(stack.copy(smartRotate = it)) },
                colors = CheckboxDefaults.colors(checkedColor = c.accent, checkmarkColor = c.onAccent, uncheckedColor = c.textSecondary),
            )
            Spacer(Modifier.width(6.dp))
            Button(
                onClick = onDone,
                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
            ) { Text(stringResource(R.string.action_done), fontWeight = FontWeight.Bold) }
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            ReorderableColumn(
                items = stack.widgets,
                keyOf = { it },
                itemHeight = 56.dp,
                spacing = 8.dp,
                onMove = { from, to -> save(stack.copy(widgets = stack.widgets.moved(from, to))) },
            ) { type, handle, dragging ->
                Row(
                    Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(18.dp))
                        .background(if (dragging) Color(0xFF2A2A2A) else Color(0xFF1A1A1A))
                        .padding(start = 6.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(handle.size(44.dp), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.DragHandle, stringResource(R.string.cd_drag_to_reorder), tint = c.textTertiary)
                    }
                    val label = stringResource(type.label)
                    SText(label, 18.sp, c.text, Modifier.weight(1f), FontWeight.SemiBold)
                    IconButton(
                        onClick = { save(stack.copy(widgets = stack.widgets - type)) },
                        colors = IconButtonDefaults.iconButtonColors(containerColor = Color(0xFF2A2A2A), contentColor = c.text),
                    ) { Icon(Icons.Filled.Remove, stringResource(R.string.cd_remove, label)) }
                }
            }
        }

        Box {
            OutlinedButton(
                onClick = { adding = true },
                enabled = available.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                Icon(Icons.Filled.Add, null, tint = c.text)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.action_add_widget), color = c.text, fontWeight = FontWeight.SemiBold)
            }
            DropdownMenu(expanded = adding, onDismissRequest = { adding = false }) {
                available.forEach { type ->
                    DropdownMenuItem(
                        text = { Text(stringResource(type.label)) },
                        onClick = {
                            adding = false
                            save(stack.copy(widgets = stack.widgets + type))
                        },
                    )
                }
            }
        }
    }
}
