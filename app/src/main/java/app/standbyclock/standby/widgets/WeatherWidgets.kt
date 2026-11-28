package app.standbyclock.standby.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AcUnit
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.Dehaze
import androidx.compose.material.icons.outlined.NightsStay
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Thunderstorm
import androidx.compose.material.icons.outlined.Umbrella
import androidx.compose.material.icons.outlined.WbCloudy
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.standbyclock.R
import app.standbyclock.data.Condition
import app.standbyclock.data.WeatherInfo
import app.standbyclock.data.WeatherState
import app.standbyclock.model.AppSettings
import app.standbyclock.model.TempUnit
import app.standbyclock.standby.appLocale
import app.standbyclock.standby.capitalized
import app.standbyclock.standby.degrees
import app.standbyclock.ui.theme.LocalStandByColors
import java.time.LocalDate
import java.time.format.TextStyle

fun Condition.icon(): ImageVector = when (this) {
    Condition.Clear -> Icons.Outlined.WbSunny
    Condition.ClearNight -> Icons.Outlined.NightsStay
    Condition.PartlyCloudy -> Icons.Outlined.WbCloudy
    Condition.Cloudy -> Icons.Outlined.Cloud
    Condition.Fog -> Icons.Outlined.Dehaze
    Condition.Rain -> Icons.Outlined.Umbrella
    Condition.Snow -> Icons.Outlined.AcUnit
    Condition.Storm -> Icons.Outlined.Thunderstorm
}

/** The place name, or "Current location" when the device location has no name. */
@Composable
private fun WeatherInfo.placeName(): String = place.ifBlank { stringResource(R.string.weather_current_location) }

/** "Rain in 20 min" / "Rain stops in 35 min" / "Raining", or null when no rain is due within 2 h. */
@Composable
private fun WeatherInfo.rainLine(): String? {
    val inMin = rainInMinutes ?: return null
    val stops = rainStopsInMinutes
    return when {
        inMin > 0 -> pluralStringResource(R.plurals.weather_rain_in, inMin, inMin)
        stops != null -> pluralStringResource(R.plurals.weather_rain_stops_in, stops, stops)
        else -> stringResource(R.string.weather_raining)
    }
}

/** "Air quality · Good (23)", using the European AQI bands. */
@Composable
private fun airQualityLine(aqi: Int): String {
    val band = when {
        aqi <= 20 -> R.string.weather_aqi_good
        aqi <= 40 -> R.string.weather_aqi_fair
        aqi <= 60 -> R.string.weather_aqi_moderate
        aqi <= 80 -> R.string.weather_aqi_poor
        aqi <= 100 -> R.string.weather_aqi_very_poor
        else -> R.string.weather_aqi_extremely_poor
    }
    return stringResource(R.string.weather_air_quality, stringResource(band), aqi)
}

private val WeatherSecondary = Color(0xFFB9C7DA)
private val WeatherIcon = Color(0xFFDCE6F2)
private val WeatherBar = Color(0xFF7FB6FF)

/** Shows the weather, or a placeholder while it's loading or unavailable. */
@Composable
private fun WithWeather(content: @Composable (WeatherInfo) -> Unit) {
    when (val w = LocalStandByData.current.weather) {
        is WeatherState.Ready -> content(w.info)
        WeatherState.Loading -> WidgetMessage(Icons.Outlined.CloudQueue, stringResource(R.string.weather_loading))
        is WeatherState.Unavailable -> WidgetMessage(Icons.Outlined.CloudQueue, stringResource(w.message))
    }
}

@Composable
fun WeatherNowWidget(settings: AppSettings) = WithWeather { w ->
    val c = LocalStandByColors.current
    val f = settings.tempUnit == TempUnit.Fahrenheit
    val secondary = if (c.isNight) c.textSecondary else WeatherSecondary
    val iconTint = if (c.isNight) c.text else WeatherIcon
    val label = stringResource(w.label)

    WidgetCard(tinted = true) {
        OpenMeteoCredit()
        Column(
            Modifier
                .fillMaxSize()
                .padding(start = 36.dp, end = 36.dp, top = 28.dp, bottom = 22.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Place, null, Modifier.size(20.dp), tint = secondary)
                Spacer(Modifier.width(8.dp))
                SText(w.placeName(), 21.sp, secondary, weight = FontWeight.SemiBold)
            }
            Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    FitText(w.tempC.degrees(f), c.text, maxSize = 120.sp, weight = FontWeight.SemiBold)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Icon(w.condition.icon(), label, Modifier.size(60.dp), tint = iconTint)
                    SText(label, 22.sp, c.text, weight = FontWeight.SemiBold)
                    SText(stringResource(R.string.weather_high_low, w.highC.degrees(f), w.lowC.degrees(f)), 19.sp, secondary)
                    // Rain soon matters more than air quality, so it wins the one spare line.
                    val extra = w.rainLine() ?: w.aqi?.let { airQualityLine(it) }
                    // Capped and wrapping, so a long line ("Якість повітря · Задовільна (30)")
                    // doesn't squeeze the temperature.
                    if (extra != null) {
                        Text(
                            extra,
                            Modifier.widthIn(max = 210.dp),
                            color = secondary,
                            fontSize = 19.sp,
                            lineHeight = 19.sp * 1.15f,
                            textAlign = TextAlign.End,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            HorizontalDivider(color = c.cardTintedLine)
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth()) {
                w.hours.forEach { h ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        SText("%02d".format(h.hour), 17.sp, secondary)
                        Icon(h.condition.icon(), null, Modifier.padding(vertical = 6.dp).size(28.dp), tint = iconTint)
                        SText(h.tempC.degrees(f), 20.sp, c.text, weight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
fun WeatherForecastWidget(settings: AppSettings) = WithWeather { w ->
    val c = LocalStandByColors.current
    val f = settings.tempUnit == TempUnit.Fahrenheit
    val secondary = if (c.isNight) c.textSecondary else WeatherSecondary
    val iconTint = if (c.isNight) c.text else WeatherIcon
    val bar = if (c.isNight) c.textSecondary else WeatherBar
    val lo = w.days.minOfOrNull { it.lowC } ?: 0
    val hi = w.days.maxOfOrNull { it.highC } ?: 1
    val span = (hi - lo).coerceAtLeast(1).toFloat()
    val today = app.standbyclock.standby.LocalFixedTime.current?.toLocalDate() ?: LocalDate.now()
    val locale = appLocale()

    WidgetCard(tinted = true) {
        OpenMeteoCredit()
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 30.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            val header = pluralStringResource(R.plurals.weather_place_days, w.days.size, w.placeName(), w.days.size)
            SText(listOfNotNull(header, w.rainLine()).joinToString(" · "), 20.sp, secondary, weight = FontWeight.SemiBold)
            w.days.forEach { d ->
                val label = if (d.date == today) stringResource(R.string.day_today)
                else d.date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale).capitalized(locale)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    SText(label, 20.sp, c.text, Modifier.width(dimensionResource(R.dimen.forecast_day_width)), FontWeight.SemiBold)
                    Icon(d.condition.icon(), null, Modifier.size(28.dp), tint = iconTint)
                    SText(d.lowC.degrees(f), 20.sp, secondary, Modifier.padding(start = 10.dp).width(56.dp), FontWeight.SemiBold)
                    BoxWithConstraints(
                        Modifier
                            .weight(1f)
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(c.cardTintedLine),
                    ) {
                        val start = maxWidth * ((d.lowC - lo) / span)
                        val width = maxWidth * ((d.highC - d.lowC) / span)
                        Box(
                            Modifier
                                .offset(x = start)
                                .width(width)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(3.dp))
                                .background(bar),
                        )
                    }
                    SText(d.highC.degrees(f), 20.sp, c.text, Modifier.padding(start = 10.dp).width(56.dp), FontWeight.SemiBold)
                }
            }
        }
    }
}

/**
 * Open-Meteo's data is CC BY 4.0 and they ask for a credit wherever it's shown. A small, dim
 * label in the corner; the linked credits and licences are in Settings → Weather.
 */
@Composable
fun androidx.compose.foundation.layout.BoxScope.OpenMeteoCredit() {
    val c = LocalStandByColors.current
    Text(
        OPEN_METEO,
        Modifier
            .align(Alignment.BottomEnd)
            .padding(end = 18.dp, bottom = 6.dp),
        color = c.textTertiary.copy(alpha = 0.7f),
        fontSize = 11.sp,
    )
}

/** Brand name, not translated. */
const val OPEN_METEO = "Open-Meteo"
