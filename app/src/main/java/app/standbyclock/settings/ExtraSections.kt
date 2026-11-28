package app.standbyclock.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.standbyclock.R
import app.standbyclock.data.PermissionsUi
import app.standbyclock.data.SettingsStore
import app.standbyclock.data.WorldClocks
import app.standbyclock.model.AppPermission
import app.standbyclock.model.AppSettings
import app.standbyclock.standby.appLocale

/** Cities for the world clock widget: the current list plus a search to add more. */
@Composable
fun WorldClockSection(settings: AppSettings) {
    val locale = appLocale()
    var query by remember { mutableStateOf("") }
    val results = remember(query, locale) { WorldClocks.search(query, locale) }
    val clear = ListItemDefaults.colors(containerColor = Color.Transparent)

    Section(stringResource(R.string.worldclock_section)) {
        if (settings.worldClocks.isEmpty()) Hint(stringResource(R.string.worldclock_empty))
        settings.worldClocks.forEach { id ->
            val name = WorldClocks.cityName(id, locale)
            ListItem(
                headlineContent = { Text(name) },
                supportingContent = { Text(id.replace('_', ' ')) },
                trailingContent = {
                    IconButton(onClick = { SettingsStore.update { it.copy(worldClocks = it.worldClocks - id) } }) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cd_remove, name))
                    }
                },
                colors = clear,
            )
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(stringResource(R.string.worldclock_add)) },
            placeholder = { Text(stringResource(R.string.worldclock_search)) },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )
        results.filter { it.first !in settings.worldClocks }.forEach { (id, name) ->
            ListItem(
                headlineContent = { Text(name) },
                supportingContent = { Text(id.replace('_', ' ')) },
                colors = clear,
                modifier = Modifier.clickable {
                    SettingsStore.update { it.copy(worldClocks = it.worldClocks + id) }
                    query = ""
                },
            )
        }
    }
}

/** Hiding details while locked, and the notification banner. */
@Composable
fun PrivacySection(settings: AppSettings, permissions: PermissionsUi) {
    Section(stringResource(R.string.privacy_section)) {
        SwitchRow(stringResource(R.string.privacy_hide_locked), stringResource(R.string.privacy_hide_locked_summary), settings.hideDetailsWhenLocked, { on ->
            SettingsStore.update { it.copy(hideDetailsWhenLocked = on) }
        })
        SwitchRow(stringResource(R.string.privacy_banners), stringResource(R.string.privacy_banners_summary), settings.notificationBanners, { on ->
            // Banners come through notification access; ask for it when switching them on.
            if (on && AppPermission.NotificationAccess !in permissions.granted) permissions.request(AppPermission.NotificationAccess)
            SettingsStore.update { it.copy(notificationBanners = on) }
        })
    }
}
