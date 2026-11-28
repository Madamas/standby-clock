package app.standbyclock.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.standbyclock.R
import app.standbyclock.data.SettingsStore
import app.standbyclock.model.AccentChoice
import app.standbyclock.model.AppSettings
import app.standbyclock.model.ClockStyle
import app.standbyclock.model.ClockFont
import app.standbyclock.model.DoubleTapAction
import app.standbyclock.model.NightMode
import app.standbyclock.standby.clock
import app.standbyclock.standby.widgets.FitText
import app.standbyclock.ui.theme.swatch
import java.time.LocalTime

@Composable
fun AppearanceScreen(settings: AppSettings, onBack: () -> Unit, onPreviewNight: () -> Unit) {
    var editingTime by remember { mutableStateOf<Boolean?>(null) } // true = start, false = end
    val accent = settings.accent.swatch()

    SettingsPage(title = stringResource(R.string.appearance_title), onBack = onBack) {
        item {
            Section(stringResource(R.string.appearance_clock_style)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ClockStyle.entries.chunked(2).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { style ->
                                StyleOption(style, accent, settings.clockStyle == style, Modifier.weight(1f)) {
                                    SettingsStore.update { it.copy(clockStyle = style) }
                                }
                            }
                        }
                    }
                }
                ChoiceRow(
                    stringResource(R.string.appearance_clock_font),
                    ClockFont.entries,
                    settings.clockFont,
                    { stringResource(it.label) },
                ) { f -> SettingsStore.update { it.copy(clockFont = f) } }
            }
        }

        item {
            Section(stringResource(R.string.appearance_accent)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    AccentChoice.entries.forEach { choice ->
                        Swatch(choice, settings.accent == choice) {
                            SettingsStore.update { it.copy(accent = choice) }
                        }
                    }
                }
                val accentLabel = stringResource(settings.accent.label)
                Hint(if (settings.accent == AccentChoice.System) stringResource(R.string.appearance_accent_system_hint, accentLabel) else accentLabel)
                Spacer(Modifier.height(12.dp))
            }
        }

        item {
            Section(stringResource(R.string.appearance_night_mode)) {
                NightMode.entries.forEach { m ->
                    RadioRow(stringResource(m.title), m.summary?.let { stringResource(it) }, settings.nightMode == m) {
                        SettingsStore.update { it.copy(nightMode = m) }
                    }
                }
                if (settings.nightMode == NightMode.Schedule) {
                    RowDivider()
                    TimeRow(stringResource(R.string.appearance_night_starts), settings.nightStart, settings.use24h) { editingTime = true }
                    TimeRow(stringResource(R.string.appearance_night_ends), settings.nightEnd, settings.use24h) { editingTime = false }
                }
                RowDivider()
                SwitchRow(stringResource(R.string.appearance_follow_dnd), stringResource(R.string.appearance_follow_dnd_summary), settings.nightFollowsDnd, { on ->
                    SettingsStore.update { it.copy(nightFollowsDnd = on) }
                })
                SwitchRow(stringResource(R.string.appearance_blackout), stringResource(R.string.appearance_blackout_summary), settings.nightBlackout, { on ->
                    SettingsStore.update { it.copy(nightBlackout = on) }
                })
                if (settings.nightBlackout) {
                    ChoiceRow(
                        stringResource(R.string.appearance_blackout_after),
                        listOf(1, 5, 15, 30),
                        settings.blackoutMinutes,
                        { stringResource(R.string.unit_minutes, it) },
                    ) { m -> SettingsStore.update { it.copy(blackoutMinutes = m) } }
                }
                FilledTonalButton(onClick = onPreviewNight, modifier = Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.appearance_preview_night))
                }
            }
        }

        item {
            Section(stringResource(R.string.appearance_screen)) {
                SliderRow(stringResource(R.string.appearance_brightness), settings.brightness) { v -> SettingsStore.update { it.copy(brightness = v) } }
                SliderRow(stringResource(R.string.appearance_night_brightness), settings.nightBrightness) { v -> SettingsStore.update { it.copy(nightBrightness = v) } }
                RowDivider()
                SwitchRow(stringResource(R.string.appearance_widget_backgrounds), stringResource(R.string.appearance_widget_backgrounds_summary), settings.widgetBackgrounds, { on ->
                    SettingsStore.update { it.copy(widgetBackgrounds = on) }
                })
                SwitchRow(stringResource(R.string.appearance_burn_in), stringResource(R.string.appearance_burn_in_summary), settings.burnInProtection, { on ->
                    SettingsStore.update { it.copy(burnInProtection = on) }
                })
                SwitchRow(stringResource(R.string.appearance_low_refresh), stringResource(R.string.appearance_low_refresh_summary), settings.lowRefreshRate, { on ->
                    SettingsStore.update { it.copy(lowRefreshRate = on) }
                })
            }
        }

        item {
            Section(stringResource(R.string.appearance_section_bedside)) {
                ChoiceRow(
                    stringResource(R.string.appearance_sunrise),
                    listOf(null, 15, 30),
                    settings.sunriseMinutes,
                    { m -> if (m == null) stringResource(R.string.option_off) else stringResource(R.string.unit_minutes, m) },
                ) { m -> SettingsStore.update { it.copy(sunriseMinutes = m) } }
                Hint(stringResource(R.string.appearance_sunrise_summary))
                Spacer(Modifier.height(8.dp))
                RowDivider()
                ChoiceRow(
                    stringResource(R.string.appearance_double_tap),
                    DoubleTapAction.entries,
                    settings.doubleTap,
                    { stringResource(it.label) },
                ) { a -> SettingsStore.update { it.copy(doubleTap = a) } }
            }
        }
    }

    editingTime?.let { start ->
        TimeDialog(
            initial = if (start) settings.nightStart else settings.nightEnd,
            use24h = settings.use24h,
            onDismiss = { editingTime = null },
            onPick = { t ->
                SettingsStore.update { if (start) it.copy(nightStart = t) else it.copy(nightEnd = t) }
                editingTime = null
            },
        )
    }
}

@Composable
private fun StyleOption(style: ClockStyle, accent: Color, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f)
                .clip(shape)
                .background(Color.Black)
                .border(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, shape)
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                .padding(10.dp),
            contentAlignment = Alignment.Center,
        ) {
            when (style) {
                ClockStyle.Bold -> FitText("21:41", accent, maxSize = 34.sp, minSize = 12.sp)
                ClockStyle.Outline -> FitText("21:41", accent, maxSize = 34.sp, minSize = 12.sp, drawStyle = Stroke(2f))
                ClockStyle.Stacked -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("21", color = accent, fontSize = 18.sp, lineHeight = 18.sp)
                    Text("41", color = Color(0xFFF5F5F5), fontSize = 18.sp, lineHeight = 18.sp)
                }
                ClockStyle.Analog -> Box(
                    Modifier
                        .size(44.dp)
                        .border(2.dp, Color(0xFFF5F5F5), CircleShape),
                )
            }
        }
        Text(stringResource(style.label), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun Swatch(choice: AccentChoice, selected: Boolean, onClick: () -> Unit) {
    val ring = MaterialTheme.colorScheme.onSurface
    val label = stringResource(choice.label)
    Box(
        Modifier
            .size(44.dp)
            .then(if (selected) Modifier.border(3.dp, ring, CircleShape) else Modifier)
            .padding(if (selected) 6.dp else 0.dp)
            .clip(CircleShape)
            .background(choice.swatch())
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        if (choice == AccentChoice.System) {
            Icon(Icons.Outlined.Wallpaper, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onPrimary)
        }
    }
}

@Composable
private fun TimeRow(title: String, time: LocalTime, use24h: Boolean, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        trailingContent = { Text(time.clock(use24h), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(initial: LocalTime, use24h: Boolean, onDismiss: () -> Unit, onPick: (LocalTime) -> Unit) {
    val state = rememberTimePickerState(initial.hour, initial.minute, is24Hour = use24h)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onPick(LocalTime.of(state.hour, state.minute)) }) { Text(stringResource(R.string.action_ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
        text = { TimePicker(state = state) },
    )
}
