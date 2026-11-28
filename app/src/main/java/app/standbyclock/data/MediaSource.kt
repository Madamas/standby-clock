package app.standbyclock.data

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.net.toUri
import app.standbyclock.media.MediaListenerService
import app.standbyclock.model.AppPermission
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.roundToInt

/** The currently playing (or most recent) media session from any app. */
object MediaSource {
    private const val TAG = "MediaSource"

    /** Long side of loaded album art: sharp at full-widget size without wasting memory. */
    private const val ART_MAX_PX = 1024
    private const val ART_MAX_BYTES = 8 * 1024 * 1024

    fun flow(ctx: Context): Flow<MediaInfo?> = callbackFlow {
        if (!Permissions.isGranted(ctx, AppPermission.NotificationAccess)) {
            trySend(null)
            awaitClose { }
            return@callbackFlow
        }
        val tracker = Tracker(ctx, this) { trySend(it) }
        tracker.start()
        awaitClose { tracker.stop() }
    }

    /** [scope] is the flow's producer scope, so art loads stop when nobody collects any more. */
    private class Tracker(
        private val ctx: Context,
        private val scope: CoroutineScope,
        private val emit: (MediaInfo?) -> Unit,
    ) {
        private val msm = ctx.getSystemService(MediaSessionManager::class.java)
        private val component = ComponentName(ctx, MediaListenerService::class.java)
        private val handler = Handler(Looper.getMainLooper())
        private var watched: MediaController? = null

        // Bigger art loaded from the metadata's URI. Only the current one is kept, and these are
        // only touched on the main thread (like the callbacks), so no locking is needed.
        private var artUri: String? = null
        private var artBig: Bitmap? = null
        private var artJob: Job? = null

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
            artJob?.cancel()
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
            val embedded = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: meta.getBitmap(MediaMetadata.METADATA_KEY_ART)
            emit(
                MediaInfo(
                    title = title,
                    artist = meta.getString(MediaMetadata.METADATA_KEY_ARTIST)
                        ?: meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: "",
                    app = app,
                    art = artFor(meta, embedded),
                    playing = state?.state == PlaybackState.STATE_PLAYING,
                    positionMs = state?.position ?: 0L,
                    durationMs = meta.getLong(MediaMetadata.METADATA_KEY_DURATION),
                    positionAt = state?.lastPositionUpdateTime ?: 0L,
                    speed = state?.playbackSpeed ?: 1f,
                    controller = c,
                ),
            )
        }

        /**
         * The best art we have right now: the loaded one once it's ready, else the embedded bitmap
         * (Spotify's is small and looks soft full-widget). A new URI starts a background load,
         * which publishes again when done; track info never waits for it.
         */
        private fun artFor(meta: MediaMetadata, embedded: Bitmap?): Bitmap? {
            val uri = listOf(
                MediaMetadata.METADATA_KEY_ALBUM_ART_URI,
                MediaMetadata.METADATA_KEY_ART_URI,
                MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI,
            ).firstNotNullOfOrNull { k -> meta.getString(k)?.takeIf { it.isNotBlank() } }
            // Nothing to gain: no URI, or the embedded art is already big enough.
            if (uri == null || (embedded != null && max(embedded.width, embedded.height) >= ART_MAX_PX)) {
                artJob?.cancel()
                artUri = null
                artBig = null
                return embedded
            }
            if (uri != artUri) {
                artJob?.cancel()
                artUri = uri
                artBig = null
                artJob = scope.launch(Dispatchers.Main) {
                    val bmp = withContext(Dispatchers.IO) {
                        runCatching { loadArt(uri) }.onFailure { Log.w(TAG, "Art load failed: $uri", it) }.getOrNull()
                    }
                    // On failure we keep showing the embedded art and don't retry this URI.
                    if (bmp != null && artUri == uri) {
                        artBig = bmp
                        publish()
                    }
                }
            }
            return artBig ?: embedded
        }

        private fun loadArt(uri: String): Bitmap {
            val u = uri.toUri()
            val source = when (u.scheme?.lowercase()) {
                "http", "https" -> ImageDecoder.createSource(ByteBuffer.wrap(download(uri)))
                // content://, android.resource:// and file:// all go through the resolver.
                else -> ImageDecoder.createSource(ctx.contentResolver, u)
            }
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                val scale = ART_MAX_PX.toFloat() / max(w, h)
                if (scale < 1f) {
                    decoder.setTargetSize((w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1))
                }
                // Software, so it can be drawn anywhere (hardware bitmaps can't be read back).
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }

        private fun download(url: String): ByteArray {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            conn.setRequestProperty("User-Agent", "StandByClock/0.1 (Android)")
            try {
                if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
                return conn.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        // Album art is a few hundred KB; anything huge isn't worth holding in memory.
                        if (out.size() > ART_MAX_BYTES) error("Art too large")
                    }
                    out.toByteArray()
                }
            } finally {
                conn.disconnect()
            }
        }
    }
}
