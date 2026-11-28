package app.standbyclock.media

import android.app.Notification
import android.graphics.Bitmap
import android.graphics.Canvas
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.graphics.createBitmap
import app.standbyclock.data.SettingsStore
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** A new notification, as shown in the StandBy banner. */
data class NotificationBanner(
    val key: String,
    val app: String,
    val icon: Bitmap?,
    val title: String,
    val text: String,
)

/** New notifications for StandBy's banner. Nothing is stored; only the latest few are buffered. */
object NotificationBus {
    private val flow = MutableSharedFlow<NotificationBanner>(extraBufferCapacity = 4)
    val banners: SharedFlow<NotificationBanner> = flow.asSharedFlow()
    internal fun post(b: NotificationBanner) = flow.tryEmit(b)
}

/**
 * The user grants "Notification access" to this service. Android requires it before an app may
 * read other apps' media sessions (for Now playing). If the user turns on notification banners,
 * it also passes new notifications to StandBy; otherwise it ignores them. Nothing is saved.
 */
class MediaListenerService : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!SettingsStore.settings.value.notificationBanners) return
        val n = sbn.notification
        // Skip what isn't a fresh, user-facing message: our own, ongoing (music, timers),
        // group summaries, silent/low-priority and media-style notifications.
        if (sbn.packageName == packageName || sbn.isOngoing) return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (n.extras.getString(Notification.EXTRA_TEMPLATE)?.contains("MediaStyle") == true) return
        val ranking = Ranking()
        if (currentRanking?.getRanking(sbn.key, ranking) == true && ranking.importance < android.app.NotificationManager.IMPORTANCE_DEFAULT) return

        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: n.extras.getCharSequence(Notification.EXTRA_TEXT))
            ?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return
        val pm = packageManager
        val app = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(sbn.packageName, 0)).toString() }
            .getOrDefault(sbn.packageName)
        val icon = runCatching {
            val d = n.smallIcon?.loadDrawable(this) ?: return@runCatching null
            createBitmap(48, 48).also { bmp ->
                d.setBounds(0, 0, 48, 48)
                d.setTint(android.graphics.Color.WHITE)
                d.draw(Canvas(bmp))
            }
        }.getOrNull()
        NotificationBus.post(NotificationBanner(sbn.key, app, icon, title, text))
    }
}
