package app.standbyclock.settings

import android.app.StatusBarManager
import android.content.ComponentName
import android.graphics.drawable.Icon
import androidx.compose.ui.platform.LocalContext
import app.standbyclock.R
import app.standbyclock.service.StandByTileService
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Nightlight
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.standbyclock.update.UpdateManager
import app.standbyclock.data.PermissionsUi
import app.standbyclock.data.SettingsStore
import app.standbyclock.data.StandByControls
import app.standbyclock.model.AppPermission
import app.standbyclock.model.AppSettings
import app.standbyclock.model.PauseDuration
import app.standbyclock.model.StandByMode
import app.standbyclock.model.StartTrigger

@Composable
fun HomeScreen(
    settings: AppSettings,
    permissions: PermissionsUi,
    onNavigate: (Screen) -> Unit,
    onShowStandBy: () -> Unit,
) {
    val ctx = LocalContext.current
    val missing = AppPermission.entries.count { it !in permissions.granted }
    val needsOverlay = settings.isAuto && AppPermission.Overlay !in permissions.granted
    val tileLabel = stringResource(R.string.tile_label)

    // Each time the settings app comes to the front: update check (at most every 12 h), and pick
    // up an install that was waiting for the "Install unknown apps" permission.
    LifecycleResumeEffect(Unit) {
        UpdateManager.onResume(ctx)
        onPauseOrDispose { }
    }

    SettingsPage(title = stringResource(R.string.app_name), onBack = null) {
        item { StatusCard(settings) }

        if (needsOverlay) {
            item {
                Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.errorContainer) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.WarningAmber, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            stringResource(R.string.home_overlay_warning),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        FilledTonalButton(onClick = { permissions.request(AppPermission.Overlay) }) { Text(stringResource(R.string.action_allow)) }
                    }
                }
            }
        }

        item {
            Section(stringResource(R.string.home_section_mode)) {
                StandByMode.entries.forEach { m ->
                    RadioRow(stringResource(m.title), stringResource(m.summary), settings.mode == m) {
                        SettingsStore.update { it.copy(mode = m) }
                    }
                }
            }
        }

        if (settings.isAuto) {
            item {
                Section(stringResource(R.string.home_section_auto_start)) {
                    StartTrigger.entries.forEach { t ->
                        RadioRow(stringResource(t.title), stringResource(t.summary), settings.trigger == t) {
                            SettingsStore.update { it.copy(trigger = t) }
                        }
                    }
                    RowDivider()
                    ChoiceRow(stringResource(R.string.home_hold_sideways), listOf(1, 2, 5), settings.holdSeconds, { stringResource(R.string.unit_seconds, it) }) { s ->
                        SettingsStore.update { it.copy(holdSeconds = s) }
                    }
                    ChoiceRow(stringResource(R.string.home_tile_pause_lasts), PauseDuration.entries, settings.pauseDuration, { stringResource(it.label) }) { d ->
                        SettingsStore.update { it.copy(pauseDuration = d) }
                    }
                }
            }
        }

        item {
            Section(null) {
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
                if (settings.isAuto) {
                    SwitchRow(
                        stringResource(R.string.home_show_notification),
                        stringResource(R.string.home_show_notification_required),
                        checked = true,
                        onChange = {},
                        enabled = false,
                    )
                } else {
                    SwitchRow(stringResource(R.string.home_show_notification), stringResource(R.string.home_show_notification_summary), settings.showNotification, { on ->
                        SettingsStore.update { it.copy(showNotification = on) }
                    })
                }
            }
        }

        item {
            Section(null) {
                NavRow(stringResource(R.string.home_nav_pages)) { onNavigate(Screen.Pages) }
                NavRow(stringResource(R.string.home_nav_appearance)) { onNavigate(Screen.Appearance) }
                NavRow(stringResource(R.string.home_nav_data)) { onNavigate(Screen.Data) }
                NavRow(
                    stringResource(R.string.home_nav_permissions),
                    trailing = if (missing > 0) pluralStringResource(R.plurals.home_permissions_missing, missing, missing) else null,
                ) { onNavigate(Screen.Setup) }
                // Asking to add the tile needs Android 13; older versions add it from the tile editor.
                if (android.os.Build.VERSION.SDK_INT >= 33) {
                    NavRow(stringResource(R.string.home_add_tile), summary = stringResource(R.string.home_add_tile_summary)) {
                        ctx.getSystemService(StatusBarManager::class.java).requestAddTileService(
                            ComponentName(ctx, StandByTileService::class.java),
                            tileLabel,
                            Icon.createWithResource(ctx, R.drawable.ic_standby),
                            ctx.mainExecutor,
                        ) { }
                    }
                }
            }
        }

        item { UpdatesSection() }

        item {
            Button(onClick = onShowStandBy, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                Text(stringResource(R.string.home_show_standby_now))
            }
        }
    }
}

@Composable
private fun StatusCard(settings: AppSettings) {
    val pauseLabel = StandByControls.pauseLabel(LocalContext.current, settings)
    val (title, hint) = when {
        pauseLabel != null -> pauseLabel to stringResource(R.string.status_paused_hint)
        settings.mode == StandByMode.AutoLandscape -> stringResource(settings.mode.title) to stringResource(R.string.status_landscape_hint)
        settings.mode == StandByMode.AutoCharging -> stringResource(settings.mode.title) to stringResource(R.string.status_charging_hint)
        else -> stringResource(R.string.status_on_demand) to stringResource(R.string.status_on_demand_hint)
    }
    val icon = when {
        pauseLabel != null -> Icons.Outlined.PauseCircle
        settings.mode == StandByMode.OnDemand -> Icons.Outlined.Nightlight
        else -> Icons.Outlined.ScreenRotation
    }
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.primaryContainer) {
        Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Spacer(Modifier.height(2.dp))
                Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            if (settings.isAuto) {
                TextButton(onClick = StandByControls::togglePause) {
                    Text(stringResource(if (pauseLabel != null) R.string.action_resume else R.string.action_pause))
                }
            }
        }
    }
}
