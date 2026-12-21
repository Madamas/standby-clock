package app.standbyclock.standby

import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import app.standbyclock.posture.FoldBounds
import app.standbyclock.posture.safePane
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.standbyclock.R
import app.standbyclock.media.NotificationBanner
import app.standbyclock.media.NotificationBus
import app.standbyclock.model.DoubleTapAction
import app.standbyclock.standby.widgets.LocalClockFont
import app.standbyclock.standby.widgets.LocalPrivate
import app.standbyclock.standby.widgets.LocalStandByData
import app.standbyclock.standby.widgets.SText
import java.time.Duration
import app.standbyclock.model.AppSettings
import app.standbyclock.model.NightMode
import app.standbyclock.model.PageType
import app.standbyclock.model.StackSide
import app.standbyclock.ui.theme.LocalStandByColors
import app.standbyclock.ui.theme.rememberStandByColors
import java.time.LocalDateTime
import java.time.LocalTime

/** Demo mode for README screenshots: made-up content only. */
val LocalDemo = compositionLocalOf { false }

/** SystemClock.elapsedRealtime() of the last touch on the StandBy screen. */
val LocalLastTouch = compositionLocalOf { 0L }

/** How long page/stack dots stay visible after a touch. They're static, so they fade to save the panel. */
private const val CHROME_MS = 5_000L

/**
 * The landscape StandBy screen: pages side by side (swipe left/right), with night mode,
 * burn-in shifting and brightness applied on top.
 */
@Composable
internal fun StandByScreen(
    settings: AppSettings,
    forceNight: Boolean,
    darkRoom: Boolean,
    dnd: Boolean,
    locked: Boolean,
    faceDown: Boolean,
    /** elapsedRealtime of the last touch or noticeable movement. */
    lastActivity: Long,
    onBrightness: (Float) -> Unit,
    /** true when nothing animates, so the display may slow its refresh rate. */
    onIdle: (Boolean) -> Unit,
    fold: FoldBounds? = null,
) {
    val now by rememberNow()
    val tick = now // read here so this scope re-checks timers every second
    val data = LocalStandByData.current

    // Sunrise: the last [sunriseMinutes] before the next alarm, progress 0 → 1.
    val sunrise = settings.sunriseMinutes?.let { window ->
        data.nextAlarm?.let { alarm ->
            val mins = Duration.between(tick, alarm).seconds / 60f
            if (mins in 0f..window.toFloat()) 1f - mins / window else null
        }
    }

    // Double-tap can flip night mode for this session, or blank the screen until the next touch.
    var nightOverride by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var blankedAt by rememberSaveable { mutableLongStateOf(0L) }
    val autoNight = when (settings.nightMode) {
        NightMode.Off -> false
        NightMode.Automatic -> darkRoom
        NightMode.Schedule -> isNightBySchedule(settings, tick.toLocalTime())
    } || (settings.nightFollowsDnd && dnd)
    // A double-tap choice wins over everything except sunrise (including the night preview).
    val night = sunrise == null && (nightOverride ?: (forceNight || autoNight))
    // The gesture handler below lives across recompositions, so it must read the current value.
    val currentNight by rememberUpdatedState(night)
    val lastTouch = LocalLastTouch.current
    val blankedByTap = blankedAt > lastTouch
    val idleMs = SystemClock.elapsedRealtime() - lastActivity
    val blackout = night && settings.nightBlackout && idleMs > settings.blackoutMinutes * 60_000L
    val dark = faceDown || blankedByTap || blackout

    val colors = rememberStandByColors(settings.accent, night, settings.widgetBackgrounds)
    val clockFont = remember(settings.clockFont) {
        settings.clockFont.deviceFamily?.let { FontFamily(Font(DeviceFontFamilyName(it), FontWeight.Bold), Font(DeviceFontFamilyName(it), FontWeight.Light, )) }
    }
    val pages = settings.pages.filter { it.enabled }.map { it.type }.ifEmpty { listOf(PageType.BigClock) }
    var editing by rememberSaveable { mutableStateOf<StackSide?>(null) }
    var recentlyTouched by remember { mutableStateOf(true) }
    LaunchedEffect(lastTouch) {
        recentlyTouched = true
        delay(CHROME_MS)
        recentlyTouched = false
    }
    val chromeAlpha by animateFloatAsState(if (recentlyTouched || editing != null) 1f else 0f, tween(600), label = "chrome")

    val base = if (night) settings.nightBrightness else settings.brightness
    val brightness = sunrise?.let { base + (1f - base) * it } ?: base
    LaunchedEffect(brightness) { onBrightness(brightness) }

    // Low refresh rate once nothing moves: no recent touch, no music wave, no sunrise fade.
    val idle = settings.lowRefreshRate && !recentlyTouched && editing == null &&
        data.media?.playing != true && sunrise == null
    LaunchedEffect(idle) { onIdle(idle) }

    // New-notification banner, shown for a few seconds.
    var banner by remember { mutableStateOf<NotificationBanner?>(null) }
    LaunchedEffect(settings.notificationBanners) {
        if (!settings.notificationBanners) return@LaunchedEffect
        NotificationBus.banners.collect { b ->
            banner = b
            delay(BANNER_MS)
            if (banner?.key == b.key) banner = null
        }
    }
    val hidePrivate = settings.hideDetailsWhenLocked && locked

    CompositionLocalProvider(
        LocalStandByColors provides colors,
        LocalChromeAlpha provides chromeAlpha,
        LocalPrivate provides hidePrivate,
        LocalClockFont provides clockFont,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .then(if (sunrise != null) Modifier.background(sunriseGlow(sunrise)) else Modifier)
                // Watch for double-taps without taking taps away from widgets underneath.
                .pointerInput(settings.doubleTap) {
                    if (settings.doubleTap == DoubleTapAction.None) return@pointerInput
                    var lastUp = 0L
                    var lastPos = Offset.Zero
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val up = waitForUpOrCancellation(PointerEventPass.Initial) ?: return@awaitEachGesture
                        val t = up.uptimeMillis
                        val near = (up.position - lastPos).getDistance() < 60.dp.toPx()
                        if (t - lastUp < 350 && near && (up.position - down.position).getDistance() < 30.dp.toPx()) {
                            lastUp = 0L
                            when (settings.doubleTap) {
                                DoubleTapAction.ToggleNight -> nightOverride = !currentNight
                                DoubleTapAction.BlankScreen -> blankedAt = SystemClock.elapsedRealtime()
                                DoubleTapAction.None -> Unit
                            }
                        } else {
                            lastUp = t
                            lastPos = up.position
                        }
                    }
                },
        ) {
            Box(Modifier.fillMaxSize().then(if (fold != null) Modifier.safeFoldPane(fold).clipToBounds() else Modifier)) {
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
            banner?.takeIf { !dark }?.let {
                NotificationBannerView(it, hidePrivate, Modifier.align(Alignment.TopCenter).padding(top = 12.dp))
            }

            }

            // Face-down, blanked by double-tap, or the night blackout: draw nothing (on OLED,
            // black pixels are off). A touch only wakes it; it doesn't reach the widgets below.
            if (dark) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown().consume()
                                do {
                                    val e = awaitPointerEvent()
                                    e.changes.forEach { it.consume() }
                                } while (e.changes.any { it.pressed })
                            }
                        },
                )
            }
        }
    }
}

private const val BANNER_MS = 6_000L

/** Warm light that grows from the bottom edge as the alarm gets closer. */
private fun sunriseGlow(progress: Float) = Brush.verticalGradient(
    0f to Color.Transparent,
    (1f - progress).coerceIn(0.05f, 0.9f) to Color(0xFF3A1606).copy(alpha = progress),
    1f to Color(0xFFFF9A3C).copy(alpha = 0.35f + 0.65f * progress),
)

@Composable
private fun NotificationBannerView(b: NotificationBanner, hidden: Boolean, modifier: Modifier) {
    val c = LocalStandByColors.current
    val icon = remember(b.icon) { b.icon?.asImageBitmap() }
    Row(
        modifier
            .widthIn(max = 640.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(if (c.isNight) Color.Black else Color(0xFF1E1E1E))
            .border(1.dp, c.track, RoundedCornerShape(24.dp))
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Image(icon, null, Modifier.size(22.dp), colorFilter = ColorFilter.tint(c.accent))
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f, fill = false)) {
            SText(b.app, 14.sp, c.textSecondary)
            if (hidden) {
                SText(stringResource(R.string.private_notification), 18.sp, c.text, weight = FontWeight.SemiBold)
            } else {
                if (b.title.isNotBlank()) SText(b.title, 18.sp, c.text, weight = FontWeight.SemiBold)
                if (b.text.isNotBlank()) SText(b.text, 16.sp, c.textSecondary, maxLines = 2)
            }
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
internal fun burnInShift(now: LocalDateTime): IntOffset {
    val steps = listOf(0 to 0, 3 to 1, 4 to -2, 1 to -4, -2 to -3, -4 to 0, -3 to 3, 0 to 4)
    val (x, y) = steps[(now.hour * 60 + now.minute) % steps.size]
    return IntOffset(x, y)
}

internal fun isNightBySchedule(settings: AppSettings, time: LocalTime): Boolean {
    val start = settings.nightStart
    val end = settings.nightEnd
    return if (start <= end) time >= start && time < end else time >= start || time < end
}

/** Constrain the existing pager to one safe pane without recreating its state. */
private fun Modifier.safeFoldPane(fold: FoldBounds?) = layout { measurable, constraints ->
    val pane = safePane(constraints.maxWidth, constraints.maxHeight, fold)
    val child = measurable.measure(Constraints.fixed(pane.width, pane.height))
    layout(constraints.maxWidth, constraints.maxHeight) {
        child.place(pane.left, pane.top)
    }
}
