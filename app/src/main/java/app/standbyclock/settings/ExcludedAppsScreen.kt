package app.standbyclock.settings

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import app.standbyclock.R
import app.standbyclock.data.PermissionsUi
import app.standbyclock.data.SettingsStore
import app.standbyclock.model.AppPermission
import app.standbyclock.model.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** An app that can be picked: its package, name and launcher icon. */
class AppEntry(val pkg: String, val name: String, val icon: ImageBitmap?)

/** Apps with a launcher icon, sorted by name (this app left out). */
suspend fun launchableApps(ctx: Context): List<AppEntry> = withContext(Dispatchers.IO) {
    val pm = ctx.packageManager
    val size = (40 * ctx.resources.displayMetrics.density).toInt()
    pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .distinctBy { it.activityInfo.packageName }
        .filter { it.activityInfo.packageName != ctx.packageName }
        .map { info ->
            AppEntry(
                pkg = info.activityInfo.packageName,
                name = info.loadLabel(pm).toString(),
                icon = runCatching { info.loadIcon(pm).toBitmap(size, size).asImageBitmap() }.getOrNull(),
            )
        }
        .sortedBy { it.name.lowercase() }
}

/** The short "None" / "YouTube" / "3 apps" text for the row that opens this screen. */
@Composable
fun excludedAppsSummary(settings: AppSettings): String {
    val ctx = LocalContext.current
    val apps = settings.excludedApps
    return when (apps.size) {
        0 -> stringResource(R.string.excluded_none)
        1 -> remember(apps) {
            runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(apps.first(), 0)).toString() }
                .getOrDefault(apps.first())
        }
        else -> pluralStringResource(R.plurals.excluded_count, apps.size, apps.size)
    }
}

/**
 * "Don't start over these apps": auto-start waits while one of the picked apps is open (e.g. a
 * video or game used sideways). Finding the app on screen needs Android's "Usage access".
 */
@Composable
fun ExcludedAppsScreen(settings: AppSettings, permissions: PermissionsUi, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var apps by remember { mutableStateOf<List<AppEntry>?>(null) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { apps = launchableApps(ctx) }
    val hasAccess = AppPermission.UsageAccess in permissions.granted
    val clear = ListItemDefaults.colors(containerColor = Color.Transparent)

    // Picked apps first, so they're easy to find again; the order stays put while ticking boxes.
    val picked = remember(apps) { settings.excludedApps }
    val shown = apps.orEmpty()
        .filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }
        .sortedByDescending { it.pkg in picked }

    SettingsPage(title = stringResource(R.string.excluded_title), onBack = onBack) {
        item {
            Section(null) {
                Text(
                    stringResource(R.string.excluded_intro),
                    modifier = Modifier.padding(16.dp),
                )
                if (!hasAccess) {
                    Hint(stringResource(R.string.excluded_needs_access))
                    FilledTonalButton(onClick = { permissions.request(AppPermission.UsageAccess) }, modifier = Modifier.padding(16.dp)) {
                        Text(stringResource(R.string.excluded_allow_access))
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.excluded_search)) },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        item {
            Section(null) {
                if (apps == null) {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                shown.forEach { app ->
                    val checked = app.pkg in settings.excludedApps
                    ListItem(
                        headlineContent = { Text(app.name) },
                        leadingContent = {
                            if (app.icon != null) Image(app.icon, null, Modifier.size(40.dp)) else Box(Modifier.size(40.dp))
                        },
                        trailingContent = { Checkbox(checked = checked, onCheckedChange = null) },
                        colors = clear,
                        modifier = Modifier.toggleable(value = checked, role = Role.Checkbox) { on ->
                            if (on && !hasAccess) permissions.request(AppPermission.UsageAccess)
                            SettingsStore.update {
                                it.copy(excludedApps = if (on) it.excludedApps + app.pkg else it.excludedApps - app.pkg)
                            }
                        },
                    )
                }
            }
        }
    }
}
