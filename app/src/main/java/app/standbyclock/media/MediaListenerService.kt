package app.standbyclock.media

import android.service.notification.NotificationListenerService

/**
 * Exists only so the user can grant "Notification access", which is what Android requires
 * before an app may read other apps' media sessions (for the Now playing widget).
 * It doesn't read or store any notifications.
 */
class MediaListenerService : NotificationListenerService()
