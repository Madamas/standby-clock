package app.standbyclock.standby.widgets

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Public
import androidx.compose.runtime.remember
import app.standbyclock.data.WorldClocks
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.standbyclock.R
import app.standbyclock.model.AppSettings
import app.standbyclock.standby.appLocale
import app.standbyclock.standby.clock
import app.standbyclock.standby.longDate
import app.standbyclock.standby.standaloneName
import app.standbyclock.standby.upperName
import app.standbyclock.ui.theme.LocalStandByColors
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.IsoFields

@Composable
fun DigitalClockWidget(now: LocalDateTime, settings: AppSettings) {
    val c = LocalStandByColors.current
    WidgetCard {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 36.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            FitText(now.clock(settings.use24h), c.accent, maxSize = 170.sp, letterSpacing = (-0.04).em)
            Spacer(Modifier.height(12.dp))
            SText(now.longDate(appLocale()), 24.sp, c.textSecondary, Modifier.padding(start = 4.dp), FontWeight.Medium)
        }
    }
}

@Composable
fun AnalogClockWidget(now: LocalDateTime) {
    WidgetCard {
        AnalogClock(
            now,
            Modifier
                .align(Alignment.Center)
                .padding(24.dp)
                .fillMaxHeight()
                .aspectRatio(1f, matchHeightConstraintsFirst = true),
            showFace = true,
        )
    }
}

/** Analog face drawn on a canvas; hands follow [now] to the second. */
@Composable
fun AnalogClock(now: LocalDateTime, modifier: Modifier = Modifier, showFace: Boolean) {
    val c = LocalStandByColors.current
    val measurer = rememberTextMeasurer()
    val face = if (c.isNight) Color.Black else Color(0xFF1C1C1C)
    val tick = if (c.isNight) c.textTertiary else Color(0xFF5A5A5A)
    Canvas(modifier) {
        val r = size.minDimension / 2
        val center = Offset(size.width / 2, size.height / 2)
        if (showFace) drawCircle(face, r, center)

        for (i in 0 until 60) {
            val major = i % 5 == 0
            if (!major && showFace) continue
            val len = if (i % 15 == 0) r * 0.1f else if (major) r * 0.06f else r * 0.025f
            rotate(i * 6f, center) {
                drawLine(
                    tick,
                    Offset(center.x, center.y - r * 0.94f),
                    Offset(center.x, center.y - r * 0.94f + len),
                    strokeWidth = if (major) r * 0.02f else r * 0.01f,
                    cap = StrokeCap.Round,
                )
            }
        }

        if (showFace) {
            val style = TextStyle(color = c.textSecondary, fontSize = (r / 7).toSp(), fontWeight = FontWeight.SemiBold)
            listOf(12 to 0f, 3 to 90f, 6 to 180f, 9 to 270f).forEach { (n, deg) ->
                val layout = measurer.measure(n.toString(), style)
                val rad = Math.toRadians(deg.toDouble())
                val d = r * 0.66f
                val x = center.x + (d * Math.sin(rad)).toFloat() - layout.size.width / 2
                val y = center.y - (d * Math.cos(rad)).toFloat() - layout.size.height / 2
                drawText(layout, topLeft = Offset(x, y))
            }
        }

        val h = now.hour % 12 + now.minute / 60f
        val m = now.minute + now.second / 60f
        fun hand(deg: Float, length: Float, width: Float, color: Color, tail: Float = 0f) =
            rotate(deg, center) {
                drawLine(
                    color,
                    Offset(center.x, center.y + tail),
                    Offset(center.x, center.y - length),
                    strokeWidth = width,
                    cap = StrokeCap.Round,
                )
            }
        hand(h * 30f, r * 0.5f, r * 0.07f, c.text)
        hand(m * 6f, r * 0.78f, r * 0.045f, c.text)
        hand(now.second * 6f, r * 0.86f, r * 0.018f, c.accent, tail = r * 0.14f)
        drawCircle(c.accent, r * 0.05f, center)
    }
}

@Composable
fun WorldClockWidget(now: LocalDateTime, settings: AppSettings) {
    val c = LocalStandByColors.current
    val locale = appLocale()
    val local = ZonedDateTime.of(now, ZoneId.systemDefault())
    // Up to four cities fit; names come from the zone in the app's language.
    val cities = remember(settings.worldClocks, locale) {
        settings.worldClocks.mapNotNull { id ->
            runCatching { ZoneId.of(id) }.getOrNull()?.let { WorldClocks.cityName(id, locale) to it }
        }.take(4)
    }
    if (cities.isEmpty()) return WidgetMessage(Icons.Outlined.Public, stringResource(R.string.worldclock_empty))
    WidgetCard {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 34.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.SpaceEvenly,
        ) {
            cities.forEach { (cityName, zone) ->
                val there = local.withZoneSameInstant(zone)
                val diffH = Duration.between(local.toLocalDateTime(), there.toLocalDateTime()).toMinutes() / 60f
                val day = stringResource(
                    when (there.toLocalDate().compareTo(local.toLocalDate())) {
                        0 -> R.string.day_today
                        in 1..Int.MAX_VALUE -> R.string.day_tomorrow
                        else -> R.string.day_yesterday
                    },
                )
                val diff = if (diffH == 0f) stringResource(R.string.world_clock_same_time)
                else stringResource(R.string.unit_hours_signed, diffH.toInt()).replace("-", "−")
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        SText(cityName, 24.sp, c.text, weight = FontWeight.Bold)
                        SText("$day · $diff", 17.sp, c.textSecondary)
                    }
                    SText(there.toLocalTime().clock(settings.use24h), 46.sp, c.text, weight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
fun DateWidget(now: LocalDateTime) {
    val c = LocalStandByColors.current
    val locale = appLocale()
    WidgetCard {
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            SText(now.dayOfWeek.upperName(locale), 26.sp, c.highlight, weight = FontWeight.Bold, letterSpacing = 0.12.em)
            Box(Modifier.height(190.dp), contentAlignment = Alignment.Center) {
                FitText(now.dayOfMonth.toString(), c.text, maxSize = 190.sp)
            }
            val month = now.month.standaloneName(locale)
            SText(stringResource(R.string.date_month_week, month, now.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)), 24.sp, c.textSecondary)
        }
    }
}
