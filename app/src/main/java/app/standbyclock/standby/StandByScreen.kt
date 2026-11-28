package app.standbyclock.standby

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.windowInsetsPadding
import kotlinx.coroutines.delay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.standbyclock.model.AppSettings
import app.standbyclock.model.NightMode
import app.standbyclock.model.PageType
import app.standbyclock.model.StackSide
import app.standbyclock.ui.theme.LocalStandByColors
import app.standbyclock.ui.theme.rememberStandByColors
import java.time.LocalDateTime
import java.time.LocalTime

/** SystemClock.elapsedRealtime() of the last touch on the StandBy screen. */
val LocalLastTouch = compositionLocalOf { 0L }

/** How long page/stack dots stay visible after a touch. They're static, so they fade to save the panel. */
private const val CHROME_MS = 5_000L

/**
 * The landscape StandBy screen: pages side by side (swipe left/right), with night mode,
 * burn-in shifting and brightness applied on top.
 */
@Composable
fun StandByScreen(
    settings: AppSettings,
    forceNight: Boolean,
    darkRoom: Boolean,
    blank: Boolean,
    onBrightness: (Float) -> Unit,
) {
    val now by rememberNow()
    val night = forceNight || when (settings.nightMode) {
        NightMode.Off -> false
        NightMode.Automatic -> darkRoom
        NightMode.Schedule -> isNightBySchedule(settings, now.toLocalTime())
    }
    val colors = rememberStandByColors(settings.accent, night, settings.widgetBackgrounds)
    val pages = settings.pages.filter { it.enabled }.map { it.type }.ifEmpty { listOf(PageType.BigClock) }
    var editing by remember { mutableStateOf<StackSide?>(null) }
    val lastTouch = LocalLastTouch.current
    var recentlyTouched by remember { mutableStateOf(true) }
    LaunchedEffect(lastTouch) {
        recentlyTouched = true
        delay(CHROME_MS)
        recentlyTouched = false
    }
    val chromeAlpha by animateFloatAsState(if (recentlyTouched || editing != null) 1f else 0f, tween(600), label = "chrome")

    LaunchedEffect(night, settings.brightness, settings.nightBrightness) {
        onBrightness(if (night) settings.nightBrightness else settings.brightness)
    }

    CompositionLocalProvider(LocalStandByColors provides colors, LocalChromeAlpha provides chromeAlpha) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                // Keep content (stack dots especially) clear of the camera hole.
                .windowInsetsPadding(WindowInsets.displayCutout),
        ) {
            val pager = rememberPagerState { pages.size }
            val shift = if (settings.burnInProtection && editing == null) burnInShift(now) else IntOffset.Zero
            HorizontalPager(
                state = pager,
                modifier = Modifier
                    .fillMaxSize()
                    .offset { IntOffset(shift.x.dp.roundToPx(), shift.y.dp.roundToPx()) },
                userScrollEnabled = editing == null,
                key = { pages.getOrNull(it) ?: it },
            ) { index ->
                when (pages.getOrNull(index)) {
                    PageType.Widgets -> WidgetsPage(settings, now, editing, onEdit = { editing = it })
                    PageType.Photos -> PhotosPage(settings, now)
                    PageType.BigClock -> BigClockPage(settings, now)
                    null -> Unit
                }
            }
            if (pages.size > 1 && editing == null) {
                PageDots(
                    pages.size,
                    pager.currentPage,
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 5.dp)
                        .alpha(chromeAlpha),
                )
            }
            // Face-down: draw nothing. On OLED, black pixels are simply off.
            if (blank) Box(Modifier.fillMaxSize().background(Color.Black))
        }
    }
}

/** Opacity for static helpers (dots) that fade out a few seconds after the last touch. */
val LocalChromeAlpha = compositionLocalOf { 1f }

@Composable
private fun PageDots(count: Int, current: Int, modifier: Modifier) {
    val c = LocalStandByColors.current
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(count) { i ->
            Box(
                Modifier
                    .width(if (i == current) 18.dp else 5.dp)
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (i == current) c.textSecondary else c.track),
            )
        }
    }
}

/** Moves everything by a few dp once a minute, in a loop, so no pixel stays lit for hours. */
private fun burnInShift(now: LocalDateTime): IntOffset {
    val steps = listOf(0 to 0, 3 to 1, 4 to -2, 1 to -4, -2 to -3, -4 to 0, -3 to 3, 0 to 4)
    val (x, y) = steps[(now.hour * 60 + now.minute) % steps.size]
    return IntOffset(x, y)
}

private fun isNightBySchedule(settings: AppSettings, time: LocalTime): Boolean {
    val start = settings.nightStart
    val end = settings.nightEnd
    return if (start <= end) time >= start && time < end else time >= start || time < end
}
