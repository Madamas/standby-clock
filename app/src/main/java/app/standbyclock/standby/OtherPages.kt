package app.standbyclock.standby

import android.net.Uri
import android.util.Size
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.standbyclock.R
import app.standbyclock.data.PhotoSource
import app.standbyclock.data.Permissions
import app.standbyclock.data.WeatherState
import app.standbyclock.model.Albums
import app.standbyclock.model.AppPermission
import app.standbyclock.model.AppSettings
import app.standbyclock.model.ClockStyle
import app.standbyclock.model.TempUnit
import app.standbyclock.standby.widgets.AnalogClock
import app.standbyclock.standby.widgets.FitText
import app.standbyclock.standby.widgets.LocalStandByData
import app.standbyclock.standby.widgets.SText
import app.standbyclock.standby.widgets.OpenMeteoCredit
import app.standbyclock.standby.widgets.SystemBatteryIcon
import app.standbyclock.standby.widgets.displayTitle
import app.standbyclock.ui.theme.LocalStandByColors
import kotlinx.coroutines.delay
import java.time.LocalDateTime

/** Slideshow from the chosen album, with the time on top. Photos are hidden in night mode. */
@Composable
fun PhotosPage(settings: AppSettings, now: LocalDateTime) {
    val c = LocalStandByColors.current
    val ctx = LocalContext.current
    val locale = appLocale()
    val window = LocalWindowInfo.current.containerSize
    val allowed = Permissions.isGranted(ctx, AppPermission.Photos)
    var uris by remember { mutableStateOf<List<Uri>?>(null) }
    var photo by remember { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(settings.photoAlbum, allowed) {
        uris = if (allowed) PhotoSource.photos(ctx, settings.photoAlbum) else emptyList()
    }
    LaunchedEffect(uris, settings.photoIntervalSeconds) {
        val list = uris?.takeIf { it.isNotEmpty() } ?: return@LaunchedEffect
        val target = Size(window.width.coerceAtLeast(1), window.height.coerceAtLeast(1))
        var i = 0
        while (true) {
            PhotoSource.load(ctx, list[i % list.size], target)?.let { photo = it.asImageBitmap() }
            i++
            delay(settings.photoIntervalSeconds * 1000L)
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val demoPhoto = if (LocalDemo.current) remember { app.standbyclock.data.DemoData.photo.asImageBitmap() } else null
        val shown = (demoPhoto ?: photo).takeIf { !c.isNight }
        Crossfade(shown, animationSpec = tween(1200), label = "photo") { bmp ->
            if (bmp != null) {
                Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else if (!c.isNight) {
                val message = when {
                    !allowed -> stringResource(R.string.photos_no_access)
                    uris?.isEmpty() == true -> stringResource(R.string.photos_empty, albumName(settings.photoAlbum))
                    else -> stringResource(R.string.photos_loading)
                }
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(Icons.Outlined.Image, null, Modifier.size(56.dp), tint = c.textTertiary)
                    Spacer(Modifier.height(12.dp))
                    SText(message, 18.sp, c.textTertiary)
                }
            }
        }

        Column(
            Modifier
                .align(Alignment.BottomStart)
                .windowInsetsPadding(WindowInsets.displayCutout)
                .padding(start = 40.dp, bottom = 30.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Color.Black.copy(alpha = 0.55f))
                .padding(horizontal = 26.dp, vertical = 16.dp),
        ) {
            FitText(now.clock(settings.use24h), c.text, maxSize = 96.sp, minSize = 48.sp)
            SText(now.longDate(locale), 22.sp, c.textSecondary, Modifier.padding(start = 4.dp, top = 6.dp), FontWeight.Medium)
        }

        if (!c.isNight) {
            Row(
                Modifier
                    .align(Alignment.BottomEnd)
                    .windowInsetsPadding(WindowInsets.displayCutout)
                    .padding(end = 34.dp, bottom = 36.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.PhotoLibrary, null, Modifier.size(18.dp), tint = c.textSecondary)
                Spacer(Modifier.width(8.dp))
                SText(albumName(settings.photoAlbum), 17.sp, c.textSecondary)
            }
        }
    }
}

/** Display name for an album: the built-in choices are translated, folder names are shown as they are. */
@Composable
fun albumName(album: String): String = Albums.label(album)?.let { stringResource(it) } ?: album

/** Full-screen clock in the style chosen under Appearance. */
@Composable
fun BigClockPage(settings: AppSettings, now: LocalDateTime) {
    val c = LocalStandByColors.current
    val data = LocalStandByData.current
    val locale = appLocale()
    val f = settings.tempUnit == TempUnit.Fahrenheit
    val weatherLine = (data.weather as? WeatherState.Ready)?.info?.let { "${it.tempC.degrees(f)} ${stringResource(it.label)}" }
    val next = data.events?.firstOrNull { !it.allDay && it.start > now }
    val time = now.clock(settings.use24h)

    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout)) {
        if (weatherLine != null) OpenMeteoCredit()
        when (settings.clockStyle) {
            ClockStyle.Bold -> Column(
                Modifier.align(Alignment.Center).padding(horizontal = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                FitText(time, c.accent, maxSize = 300.sp, letterSpacing = (-0.05).em)
                Spacer(Modifier.height(20.dp))
                SText(listOfNotNull(now.shortDate(locale), weatherLine).joinToString(" · "), 26.sp, c.textSecondary, weight = FontWeight.Medium)
            }

            ClockStyle.Outline -> Column(
                Modifier.align(Alignment.Center).padding(horizontal = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                FitText(time, c.accent, maxSize = 300.sp, weight = FontWeight.Light, drawStyle = Stroke(width = 6f))
                Spacer(Modifier.height(20.dp))
                SText(now.longDate(locale), 26.sp, c.textSecondary, weight = FontWeight.Medium)
            }

            ClockStyle.Stacked -> Row(
                Modifier.fillMaxSize().padding(horizontal = 64.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(56.dp),
            ) {
                val (hh, mm) = time.split(":")
                Column {
                    FitText(hh, c.accent, maxSize = 190.sp)
                    FitText(mm, c.text, maxSize = 190.sp)
                }
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SText(now.dayOfWeek.upperName(locale), 24.sp, c.highlight, weight = FontWeight.Bold, letterSpacing = 0.12.em)
                    SText(now.format(formatter("d MMMM", locale)), 54.sp, c.text, weight = FontWeight.Bold)
                    next?.let {
                        val day = if (it.start.toLocalDate() == now.toLocalDate()) stringResource(R.string.day_today) else it.start.dayOfWeek.fullName(locale)
                        SText("$day: ${it.displayTitle()} · ${it.start.clock(settings.use24h)}", 24.sp, c.textSecondary)
                    }
                    data.nextAlarm?.let { SText(stringResource(R.string.big_clock_alarm, it.clock(settings.use24h)), 24.sp, c.textSecondary) }
                    weatherLine?.let { SText(it, 24.sp, c.textSecondary) }
                }
            }

            ClockStyle.Analog -> Row(
                Modifier.fillMaxSize().padding(24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(64.dp, Alignment.CenterHorizontally),
            ) {
                AnalogClock(now, Modifier.fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true), showFace = false)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SText(now.dayOfWeek.upperName(locale), 24.sp, c.highlight, weight = FontWeight.Bold, letterSpacing = 0.12.em)
                    SText(now.format(formatter("d MMM", locale)), 58.sp, c.text, weight = FontWeight.Bold)
                    weatherLine?.let { SText(it, 24.sp, c.textSecondary) }
                }
            }
        }

        SystemBatteryIcon(
            percent = data.battery.percent,
            charging = data.battery.charging,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 20.dp, end = 28.dp),
        )
    }
}
