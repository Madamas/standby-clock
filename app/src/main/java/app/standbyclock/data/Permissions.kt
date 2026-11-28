package app.standbyclock.data

import android.Manifest
import android.app.AppOpsManager
import android.os.Process
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.standbyclock.media.MediaListenerService
import app.standbyclock.model.AppPermission

object Permissions {

    fun isGranted(ctx: Context, p: AppPermission): Boolean = when (p) {
        AppPermission.Overlay -> Settings.canDrawOverlays(ctx)
        AppPermission.Notifications -> has(ctx, Manifest.permission.POST_NOTIFICATIONS)
        AppPermission.Calendar -> has(ctx, Manifest.permission.READ_CALENDAR)
        AppPermission.Location -> has(ctx, Manifest.permission.ACCESS_COARSE_LOCATION)
        AppPermission.Photos -> has(ctx, Manifest.permission.READ_MEDIA_IMAGES) ||
            has(ctx, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        AppPermission.NotificationAccess ->
            ctx.packageName in NotificationManagerCompat.getEnabledListenerPackages(ctx)
        AppPermission.Battery ->
            ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
        AppPermission.UsageAccess -> ctx.getSystemService(AppOpsManager::class.java)
            .unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName) == AppOpsManager.MODE_ALLOWED
    }

    fun granted(ctx: Context): Set<AppPermission> = AppPermission.entries.filter { isGranted(ctx, it) }.toSet()

    /** Runtime permissions asked with the system dialog; null = needs a Settings screen instead. */
    fun runtime(p: AppPermission): Array<String>? = when (p) {
        AppPermission.Notifications -> arrayOf(Manifest.permission.POST_NOTIFICATIONS)
        AppPermission.Calendar -> arrayOf(Manifest.permission.READ_CALENDAR)
        AppPermission.Location -> arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION)
        AppPermission.Photos -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
        )
        else -> null
    }

    fun settingsIntent(ctx: Context, p: AppPermission): Intent {
        val pkg = "package:${ctx.packageName}".toUri()
        return when (p) {
            AppPermission.Overlay -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg)
            AppPermission.NotificationAccess ->
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    ComponentName(ctx, MediaListenerService::class.java).flattenToString(),
                )
            AppPermission.Battery -> Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)
            // With the package, Pixels open this app's switch directly instead of the full list.
            AppPermission.UsageAccess -> Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, pkg)
            else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun has(ctx: Context, perm: String) =
        ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED
}

class PermissionsUi(val granted: Set<AppPermission>, val request: (AppPermission) -> Unit)

/** Live permission status (re-checked whenever the screen resumes) plus a way to ask for one. */
@Composable
fun rememberPermissions(): PermissionsUi {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(Permissions.granted(ctx)) }
    var asked by remember { mutableStateOf(emptySet<AppPermission>()) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = Permissions.granted(ctx)
    }
    LifecycleResumeEffect(Unit) {
        granted = Permissions.granted(ctx)
        onPauseOrDispose { }
    }
    return remember(granted, asked) {
        PermissionsUi(granted) { p ->
            val runtime = Permissions.runtime(p)
            if (runtime != null && p !in asked) {
                // First ask uses the system dialog; if that was refused, later taps open
                // the app's settings page, because Android stops showing the dialog.
                asked = asked + p
                launcher.launch(runtime)
            } else {
                runCatching { ctx.startActivity(Permissions.settingsIntent(ctx, p)) }
            }
        }
    }
}
