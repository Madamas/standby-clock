package app.standbyclock.data

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import app.standbyclock.media.MediaListenerService
import app.standbyclock.model.AppPermission
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** The currently playing (or most recent) media session from any app. */
object MediaSource {

    fun flow(ctx: Context): Flow<MediaInfo?> = callbackFlow {
        if (!Permissions.isGranted(ctx, AppPermission.NotificationAccess)) {
            trySend(null)
            awaitClose { }
            return@callbackFlow
        }
        val tracker = Tracker(ctx) { trySend(it) }
        tracker.start()
        awaitClose { tracker.stop() }
    }

    private class Tracker(private val ctx: Context, private val emit: (MediaInfo?) -> Unit) {
        private val msm = ctx.getSystemService(MediaSessionManager::class.java)
        private val component = ComponentName(ctx, MediaListenerService::class.java)
        private val handler = Handler(Looper.getMainLooper())
        private var watched: MediaController? = null

        private val callback = object : MediaController.Callback() {
            override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
            override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
            override fun onSessionDestroyed() = pick(runCatching { msm.getActiveSessions(component) }.getOrNull())
        }
        private val listener = MediaSessionManager.OnActiveSessionsChangedListener { pick(it) }

        fun start() {
            runCatching {
                msm.addOnActiveSessionsChangedListener(listener, component, handler)
                pick(msm.getActiveSessions(component))
            }.onFailure { emit(null) }
        }

        fun stop() {
            runCatching { msm.removeOnActiveSessionsChangedListener(listener) }
            watched?.unregisterCallback(callback)
            watched = null
        }

        private fun pick(sessions: List<MediaController>?) {
            val list = sessions.orEmpty()
            val best = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.firstOrNull()
            if (best?.sessionToken != watched?.sessionToken) {
                watched?.unregisterCallback(callback)
                watched = best
                best?.registerCallback(callback, handler)
            }
            publish()
        }

        private fun publish() {
            val c = watched
            val meta = c?.metadata
            val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            if (c == null || meta == null || title.isNullOrBlank()) {
                emit(null)
                return
            }
            val state = c.playbackState
            val pm = ctx.packageManager
            val app = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(c.packageName, 0)).toString() }
                .getOrDefault(c.packageName)
            emit(
                MediaInfo(
                    title = title,
                    artist = meta.getString(MediaMetadata.METADATA_KEY_ARTIST)
                        ?: meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: "",
                    app = app,
                    art = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: meta.getBitmap(MediaMetadata.METADATA_KEY_ART),
                    playing = state?.state == PlaybackState.STATE_PLAYING,
                    positionMs = state?.position ?: 0L,
                    durationMs = meta.getLong(MediaMetadata.METADATA_KEY_DURATION),
                    positionAt = state?.lastPositionUpdateTime ?: 0L,
                    speed = state?.playbackSpeed ?: 1f,
                    controller = c,
                ),
            )
        }
    }
}
