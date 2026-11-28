package app.standbyclock.standby.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.compositionLocalOf
import app.standbyclock.data.StandByData
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.standbyclock.model.AppSettings
import app.standbyclock.model.WidgetType
import app.standbyclock.ui.theme.LocalStandByColors
import java.time.LocalDateTime

val WidgetShape = RoundedCornerShape(36.dp)

/** Live data (battery, calendar, weather, alarm, media) for every widget on screen. */
val LocalStandByData = compositionLocalOf { StandByData() }

/** True while the phone is locked and the user chose to hide private details then. */
val LocalPrivate = compositionLocalOf { false }

/** Font family for big clock digits (null = default). */
val LocalClockFont = compositionLocalOf<androidx.compose.ui.text.font.FontFamily?> { null }

/** A quiet placeholder for a widget that has nothing to show yet. */
@Composable
fun WidgetMessage(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    val c = LocalStandByColors.current
    WidgetCard {
        androidx.compose.foundation.layout.Column(
            Modifier
                .align(androidx.compose.ui.Alignment.Center)
                .padding(32.dp),
            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
        ) {
            androidx.compose.material3.Icon(icon, null, Modifier.size(48.dp), tint = c.textTertiary)
            androidx.compose.foundation.layout.Spacer(Modifier.height(14.dp))
            Text(
                text,
                color = c.textSecondary,
                fontSize = 20.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                lineHeight = 26.sp,
            )
        }
    }
}

/** The rounded card every widget sits on. */
@Composable
fun WidgetCard(
    modifier: Modifier = Modifier,
    tinted: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val c = LocalStandByColors.current
    Box(
        modifier
            .fillMaxSize()
            .clip(WidgetShape)
            .background(if (tinted) c.cardTinted else c.card),
        content = content,
    )
}

/** Draws the widget of the given type, filling its card. */
@Composable
fun StandByWidget(type: WidgetType, settings: AppSettings, now: LocalDateTime) {
    when (type) {
        WidgetType.DigitalClock -> DigitalClockWidget(now, settings)
        WidgetType.AnalogClock -> AnalogClockWidget(now)
        WidgetType.CalendarToday -> CalendarTodayWidget(now, settings)
        WidgetType.CalendarMonth -> CalendarMonthWidget(now, settings)
        WidgetType.NextEvent -> NextEventWidget(now, settings)
        WidgetType.WeatherNow -> WeatherNowWidget(settings)
        WidgetType.WeatherForecast -> WeatherForecastWidget(settings)
        WidgetType.Battery -> BatteryWidget(settings)
        WidgetType.Alarms -> NextAlarmWidget(now, settings)
        WidgetType.NowPlaying -> NowPlayingWidget(now)
        WidgetType.WorldClock -> WorldClockWidget(now, settings)
        WidgetType.Date -> DateWidget(now)
    }
}

/** Plain text with explicit colour, so it never picks up the settings theme. */
@Composable
fun SText(
    text: String,
    size: TextUnit,
    color: Color,
    modifier: Modifier = Modifier,
    weight: FontWeight = FontWeight.Normal,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    maxLines: Int = 1,
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = size,
        fontWeight = weight,
        letterSpacing = letterSpacing,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        lineHeight = size * 1.15f,
    )
}

/** Big numerals that shrink to fit the space they're given. */
@Composable
fun FitText(
    text: String,
    color: Color,
    maxSize: TextUnit,
    modifier: Modifier = Modifier,
    minSize: TextUnit = 24.sp,
    weight: FontWeight = FontWeight.Bold,
    letterSpacing: TextUnit = (-0.03).em,
    drawStyle: DrawStyle? = null,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = TextStyle(
            color = color,
            fontWeight = weight,
            fontFamily = LocalClockFont.current,
            letterSpacing = letterSpacing,
            fontFeatureSettings = "tnum",
            lineHeight = 1.em,
            drawStyle = drawStyle,
        ),
        maxLines = 1,
        softWrap = false,
        autoSize = TextAutoSize.StepBased(minFontSize = minSize, maxFontSize = maxSize, stepSize = 2.sp),
    )
}
