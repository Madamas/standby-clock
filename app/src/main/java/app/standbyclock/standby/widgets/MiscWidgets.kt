package app.standbyclock.standby.widgets

import android.os.SystemClock
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Path
import kotlin.math.sin
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.AlarmOff
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.MusicOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.standbyclock.R
import app.standbyclock.model.AppSettings
import app.standbyclock.standby.appLocale
import app.standbyclock.standby.clock
import app.standbyclock.standby.fullName
import app.standbyclock.ui.theme.LocalStandByColors
import java.time.Duration
import java.time.LocalDateTime

@Composable
fun BatteryWidget(settings: AppSettings) {
    val c = LocalStandByColors.current
    val b = LocalStandByData.current.battery
    WidgetCard {
        Column(
            Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(220.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = size.minDimension * 0.09f
                    val inset = stroke / 2
                    val arcSize = Size(size.width - stroke, size.height - stroke)
                    drawArc(c.track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
                    drawArc(c.positive, -90f, 360f * b.percent / 100f, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                }
                SText("${b.percent}%", 50.sp, c.text, weight = FontWeight.Bold)
            }
            Spacer(Modifier.height(18.dp))
            val status = when {
                b.charging && b.percent >= 100 -> stringResource(R.string.battery_full)
                b.charging && b.fullAt != null -> stringResource(R.string.battery_charging_until, b.fullAt.clock(settings.use24h))
                b.charging -> stringResource(R.string.battery_charging)
                else -> stringResource(R.string.battery_on_battery)
            }
            SText(status, 22.sp, if (b.charging) c.positive else c.textSecondary, weight = FontWeight.SemiBold)
        }
    }
}

/** Android only shares the next alarm (from any clock app), so that's what this shows. */
@Composable
fun NextAlarmWidget(now: LocalDateTime, settings: AppSettings) {
    val c = LocalStandByColors.current
    val alarm = LocalStandByData.current.nextAlarm
        ?: return WidgetMessage(Icons.Outlined.AlarmOff, stringResource(R.string.alarm_none))
    val day = when (alarm.toLocalDate()) {
        now.toLocalDate() -> stringResource(R.string.day_today)
        now.toLocalDate().plusDays(1) -> stringResource(R.string.day_tomorrow)
        else -> alarm.dayOfWeek.fullName(appLocale())
    }
    val mins = Duration.between(now, alarm).toMinutes().coerceAtLeast(0).toInt()
    val inText = when {
        mins < 60 -> stringResource(R.string.in_minutes, mins)
        mins < 24 * 60 -> stringResource(R.string.in_hours_minutes, mins / 60, mins % 60)
        else -> stringResource(R.string.in_days_hours, mins / (24 * 60), (mins / 60) % 24)
    }
    WidgetCard {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 36.dp, vertical = 32.dp),
        ) {
            SText(stringResource(R.string.alarm_header), 20.sp, c.accent, weight = FontWeight.Bold, letterSpacing = 0.1.em)
            Spacer(Modifier.weight(1f))
            FitText(alarm.clock(settings.use24h), c.text, maxSize = 120.sp)
            Spacer(Modifier.height(8.dp))
            SText("$day · $inText", 22.sp, c.textSecondary)
            Spacer(Modifier.weight(1f))
        }
    }
}

/**
 * Media progress in the style of Android's own player: the played part is a travelling wave,
 * the rest a flat line. The wave flattens out smoothly when playback pauses.
 */
@Composable
fun SquigglyProgress(progress: Float, moving: Boolean, color: Color, modifier: Modifier = Modifier) {
    val amplitude by animateFloatAsState(if (moving) 1f else 0f, tween(500), label = "squiggle-amp")
    val phase = if (moving || amplitude > 0f) {
        val transition = rememberInfiniteTransition(label = "squiggle")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = (2 * Math.PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(2_000, easing = LinearEasing)),
            label = "squiggle-phase",
        ).value
    } else 0f
    Canvas(modifier) {
        val stroke = 3.dp.toPx()
        val mid = size.height / 2
        val waveLength = 20.dp.toPx()
        val waveHeight = 3.dp.toPx() * amplitude
        val end = size.width * progress.coerceIn(0f, 1f)
        val gap = 6.dp.toPx()

        if (end > 0f) {
            val path = Path().apply {
                moveTo(0f, mid)
                var x = 0f
                while (x <= end) {
                    lineTo(x, mid + waveHeight * sin(2 * Math.PI * x / waveLength - phase).toFloat())
                    x += 2f
                }
                lineTo(end, mid + waveHeight * sin(2 * Math.PI * end / waveLength - phase).toFloat())
            }
            drawPath(path, color, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        if (end + gap < size.width) {
            drawLine(color.copy(alpha = 0.3f), Offset(end + gap, mid), Offset(size.width, mid), stroke, StrokeCap.Round)
        }
        // Thumb: a short upright bar where playback is.
        drawLine(color, Offset(end, mid - 5.dp.toPx()), Offset(end, mid + 5.dp.toPx()), 4.dp.toPx(), StrokeCap.Round)
    }
}

/** Album art fills the whole widget, with title and controls over a dark fade at the bottom. */
@Composable
fun NowPlayingWidget(now: LocalDateTime) {
    val c = LocalStandByColors.current
    val t = LocalStandByData.current.media ?: return WidgetMessage(Icons.Outlined.MusicOff, stringResource(R.string.media_nothing_playing))
    val controls = t.controller.transportControls
    // Position moves on between updates while playing; [now] ticks every second, which redraws this.
    val elapsed = if (t.playing && t.positionAt > 0) ((SystemClock.elapsedRealtime() - t.positionAt) * t.speed).toLong() else 0L
    val progress = if (t.durationMs > 0) ((t.positionMs + elapsed).toFloat() / t.durationMs).coerceIn(0f, 1f) else 0f
    val artBitmap = remember(t.art) { t.art?.asImageBitmap() }
    val hidden = LocalPrivate.current
    val showArt = artBitmap != null && !c.isNight && !hidden
    val onArt = if (showArt) Color(0xFFF5F5F5) else c.text
    val onArtDim = if (showArt) Color(0xFFD0D0D0) else c.textSecondary
    @Suppress("UNUSED_VARIABLE") val tick = now

    WidgetCard {
        if (showArt) {
            Image(artBitmap!!, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.3f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.88f),
                        ),
                    ),
            )
        } else {
            Icon(
                Icons.Outlined.MusicNote, null,
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 40.dp)
                    .size(96.dp),
                tint = c.textTertiary,
            )
        }
        Column(
            Modifier
                .fillMaxSize()
                .padding(start = 30.dp, end = 30.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.Bottom,
        ) {
            if (hidden) {
                SText(stringResource(R.string.private_music), 28.sp, onArt, weight = FontWeight.Bold)
                SText(t.app, 18.sp, onArtDim)
            } else {
                SText(t.title, 28.sp, onArt, weight = FontWeight.Bold)
                SText(listOf(t.artist, t.app).filter { it.isNotBlank() }.joinToString(" · "), 18.sp, onArtDim)
            }
            Spacer(Modifier.height(8.dp))
            SquigglyProgress(
                progress = progress,
                moving = t.playing && !c.isNight,
                color = onArt,
                modifier = Modifier.fillMaxWidth().height(18.dp),
            )
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { controls.skipToPrevious() }, Modifier.size(60.dp)) {
                    Icon(Icons.Filled.SkipPrevious, stringResource(R.string.media_previous), Modifier.size(34.dp), tint = onArt)
                }
                IconButton(
                    onClick = { if (t.playing) controls.pause() else controls.play() },
                    Modifier.size(72.dp),
                    colors = IconButtonDefaults.iconButtonColors(containerColor = onArt, contentColor = Color.Black),
                ) {
                    Icon(
                        if (t.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        stringResource(if (t.playing) R.string.media_pause else R.string.media_play),
                        Modifier.size(36.dp),
                    )
                }
                IconButton(onClick = { controls.skipToNext() }, Modifier.size(60.dp)) {
                    Icon(Icons.Filled.SkipNext, stringResource(R.string.media_next), Modifier.size(34.dp), tint = onArt)
                }
            }
        }
    }
}
