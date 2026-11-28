package app.standbyclock.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.standbyclock.R
import app.standbyclock.data.PermissionsUi
import app.standbyclock.data.SettingsStore
import app.standbyclock.model.AppSettings

/** Brightness, screen care and when the screen may turn off. */
@Composable
fun ScreenSettingsScreen(settings: AppSettings, onBack: () -> Unit) {
    SettingsPage(title = stringResource(R.string.screen_title), onBack = onBack) {
        item {
            Section(null) {
                SliderRow(stringResource(R.string.appearance_brightness), settings.brightness) { v -> SettingsStore.update { it.copy(brightness = v) } }
                SliderRow(stringResource(R.string.appearance_night_brightness), settings.nightBrightness) { v -> SettingsStore.update { it.copy(nightBrightness = v) } }
            }
        }

        item {
            Section(stringResource(R.string.screen_section_care)) {
                SwitchRow(stringResource(R.string.appearance_burn_in), stringResource(R.string.appearance_burn_in_summary), settings.burnInProtection, { on ->
                    SettingsStore.update { it.copy(burnInProtection = on) }
                })
                SwitchRow(stringResource(R.string.appearance_low_refresh), stringResource(R.string.appearance_low_refresh_summary), settings.lowRefreshRate, { on ->
                    SettingsStore.update { it.copy(lowRefreshRate = on) }
                })
            }
        }

        item {
            Section(stringResource(R.string.screen_section_power)) {
                ChoiceRow(
                    stringResource(R.string.home_battery_sleep),
                    listOf(10, 30, 60, null),
                    settings.batterySleepMinutes,
                    { m ->
                        when {
                            m == null -> stringResource(R.string.home_never)
                            m < 60 -> stringResource(R.string.unit_minutes, m)
                            else -> stringResource(R.string.unit_hours, m / 60)
                        }
                    },
                ) { m -> SettingsStore.update { it.copy(batterySleepMinutes = m) } }
                SwitchRow(stringResource(R.string.screen_face_down), stringResource(R.string.screen_face_down_summary), settings.faceDownScreenOff, { on ->
                    SettingsStore.update { it.copy(faceDownScreenOff = on) }
                })
            }
        }
    }
}

/** What StandBy shows while the phone is locked, and notification banners. */
@Composable
fun PrivacyScreen(settings: AppSettings, permissions: PermissionsUi, onBack: () -> Unit) {
    SettingsPage(title = stringResource(R.string.privacy_section), onBack = onBack) {
        item { PrivacySection(settings, permissions) }
    }
}
