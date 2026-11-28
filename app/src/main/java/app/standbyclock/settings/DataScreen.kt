package app.standbyclock.settings

import android.app.LocaleManager
import android.os.Build
import android.os.LocaleList
import androidx.annotation.RequiresApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.standbyclock.R
import app.standbyclock.data.CalendarInfo
import app.standbyclock.data.CalendarSource
import app.standbyclock.data.PermissionsUi
import app.standbyclock.data.PhotoSource
import app.standbyclock.data.SettingsStore
import app.standbyclock.data.WeatherSource
import app.standbyclock.model.Albums
import app.standbyclock.model.AppPermission
import app.standbyclock.model.AppSettings
import app.standbyclock.model.TempUnit
import app.standbyclock.standby.albumName
import app.standbyclock.standby.appLocale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DataScreen(settings: AppSettings, permissions: PermissionsUi, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val calendarAllowed = AppPermission.Calendar in permissions.granted
    val photosAllowed = AppPermission.Photos in permissions.granted
    var calendars by remember { mutableStateOf(emptyList<CalendarInfo>()) }
    var albums by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(calendarAllowed) { calendars = withContext(Dispatchers.IO) { CalendarSource.calendars(ctx) } }
    LaunchedEffect(photosAllowed) { albums = PhotoSource.albums(ctx) }

    SettingsPage(title = stringResource(R.string.home_nav_data), onBack = onBack) {
        if (Build.VERSION.SDK_INT >= 33) {
            item { LanguageSection() }
        }

        item {
            Section(stringResource(R.string.data_units)) {
                SegmentedRow(stringResource(R.string.data_temperature), TempUnit.entries, settings.tempUnit, { it.label }) { u ->
                    SettingsStore.update { it.copy(tempUnit = u) }
                }
                SegmentedRow(stringResource(R.string.data_clock), listOf(true, false), settings.use24h, { stringResource(if (it) R.string.clock_24h else R.string.clock_12h) }) { v ->
                    SettingsStore.update { it.copy(use24h = v) }
                }
                SegmentedRow(stringResource(R.string.data_week_starts), listOf(true, false), settings.weekStartsMonday, { stringResource(if (it) R.string.week_monday_short else R.string.week_sunday_short) }) { v ->
                    SettingsStore.update { it.copy(weekStartsMonday = v) }
                }
            }
        }

        item { WeatherSection(settings, permissions) }

        item {
            Section(stringResource(R.string.data_calendars)) {
                if (!calendarAllowed) {
                    Hint(stringResource(R.string.data_calendar_needs_access))
                    FilledTonalButton(onClick = { permissions.request(AppPermission.Calendar) }, modifier = Modifier.padding(16.dp)) {
                        Text(stringResource(R.string.data_allow_calendar))
                    }
                } else {
                    if (calendars.isEmpty()) Hint(stringResource(R.string.data_no_calendars))
                    calendars.forEach { cal ->
                        CheckRow(cal.name, cal.account.ifBlank { null }, cal.id !in settings.hiddenCalendarIds, Color(cal.color)) { show ->
                            SettingsStore.update {
                                it.copy(hiddenCalendarIds = if (show) it.hiddenCalendarIds - cal.id else it.hiddenCalendarIds + cal.id)
                            }
                        }
                    }
                    RowDivider()
                    SwitchRow(stringResource(R.string.data_show_all_day), null, settings.showAllDayEvents, { on ->
                        SettingsStore.update { it.copy(showAllDayEvents = on) }
                    })
                }
            }
        }

        item {
            Section(stringResource(R.string.data_photos)) {
                if (!photosAllowed) {
                    FilledTonalButton(onClick = { permissions.request(AppPermission.Photos) }, modifier = Modifier.padding(16.dp)) {
                        Text(stringResource(R.string.data_allow_photos))
                    }
                } else {
                    ChoiceRow(stringResource(R.string.data_album), listOf(Albums.FAVOURITES, Albums.ALL) + albums, settings.photoAlbum, { albumName(it) }) { a ->
                        SettingsStore.update { it.copy(photoAlbum = a) }
                    }
                }
                ChoiceRow(
                    stringResource(R.string.data_photo_interval),
                    listOf(30, 60, 300),
                    settings.photoIntervalSeconds,
                    { if (it < 60) stringResource(R.string.unit_seconds, it) else stringResource(R.string.unit_minutes, it / 60) },
                ) { s ->
                    SettingsStore.update { it.copy(photoIntervalSeconds = s) }
                }
            }
        }

        item { WorldClockSection(settings) }

        item { PrivacySection(settings, permissions) }
    }
}

@Composable
private fun WeatherSection(settings: AppSettings, permissions: PermissionsUi) {
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val ctx = LocalContext.current
    var query by remember { mutableStateOf(settings.city) }
    var results by remember { mutableStateOf<List<WeatherSource.Place>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) } // string resource id

    fun search() {
        keyboard?.hide()
        searching = true
        error = null
        scope.launch {
            // City names come back in the app's language.
            val r = runCatching { WeatherSource.searchCity(query, ctx.appLocale().language) }
            searching = false
            results = r.getOrNull()
            if (r.isFailure) error = R.string.data_search_failed
            else if (results.isNullOrEmpty()) error = R.string.data_no_places
        }
    }

    Section(stringResource(R.string.data_weather)) {
        SwitchRow(stringResource(R.string.data_use_location), stringResource(R.string.data_use_location_summary), settings.useDeviceLocation, { on ->
            if (on && AppPermission.Location !in permissions.granted) permissions.request(AppPermission.Location)
            SettingsStore.update { it.copy(useDeviceLocation = on) }
        })
        if (!settings.useDeviceLocation) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(stringResource(R.string.data_city)) },
                placeholder = { Text(stringResource(R.string.data_city_placeholder)) },
                supportingText = {
                    Text(
                        if (settings.cityLat != null) stringResource(R.string.data_city_showing, settings.city)
                        else stringResource(R.string.data_city_hint),
                    )
                },
                singleLine = true,
                trailingIcon = {
                    if (searching) CircularProgressIndicator(Modifier.padding(12.dp))
                    else IconButton(onClick = ::search) { Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.action_search)) }
                },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            error?.let { Hint(stringResource(it)) }
            results?.forEach { place ->
                ListItem(
                    headlineContent = { Text(place.name) },
                    supportingContent = { Text(place.detail) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable {
                        SettingsStore.update { it.copy(city = place.name, cityLat = place.lat, cityLon = place.lon) }
                        query = place.name
                        results = null
                    },
                )
            }
        }
        Hint(stringResource(R.string.data_weather_credit))
        Spacer(Modifier.height(12.dp))
    }
}

/** Languages the app ships, as BCP 47 tags; "" means follow the system. Keep in step with res/xml/locales_config.xml. */
private val languages = listOf("", "en", "uk")

/**
 * App language (Android 13+). Android saves the choice itself and shows the same setting under
 * Settings → Apps → StandBy Clock → Language; picking one here recreates the screen in that language.
 */
@RequiresApi(33)
@Composable
private fun LanguageSection() {
    val ctx = LocalContext.current
    val localeManager = remember { ctx.getSystemService(LocaleManager::class.java) }
    var current by remember {
        mutableStateOf(localeManager.applicationLocales[0]?.language?.takeIf { it in languages } ?: "")
    }
    Section(null) {
        ChoiceRow(
            stringResource(R.string.data_language),
            languages,
            current,
            { tag ->
                when (tag) {
                    "en" -> stringResource(R.string.language_english)
                    "uk" -> stringResource(R.string.language_ukrainian)
                    else -> stringResource(R.string.language_system)
                }
            },
        ) { tag ->
            current = tag
            localeManager.applicationLocales =
                if (tag.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
        }
    }
}
