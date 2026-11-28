package app.standbyclock.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import kotlin.math.min

/**
 * Photos from one Immich album, through the album's shared link. The link only opens that album,
 * so the app never needs the phone's photo library or an Immich account key.
 *
 * Immich API (v2.6+ and v3): `GET /api/shared-links/me?key=` describes the link; password-protected
 * links first `POST /api/shared-links/login`, which returns an `immich_shared_link_token` cookie.
 * Album photos are listed with `/api/timeline/buckets` + `/api/timeline/bucket?albumId=`, and each
 * one is shown from `/api/assets/{id}/thumbnail?size=preview` (about 1440 px, made by the server).
 */
object ImmichSource {

    /** A parsed shared link: the server address and either the link key or its custom slug. */
    data class Link(val server: String, val key: String? = null, val slug: String? = null) {
        /** The query parameter that authenticates every request. */
        val auth: String get() = if (key != null) "key=${enc(key)}" else "slug=${enc(slug!!)}"
        /** Identifies the link in the cache, so a different link doesn't reuse old photos. */
        val id: String get() = "$server|${key ?: "s:$slug"}"
    }

    sealed interface Result {
        data class Ok(val album: String, val ids: List<String>) : Result
        data object BadLink : Result
        data object NeedsPassword : Result
        data object WrongPassword : Result
        data object NotFound : Result
        data class Failed(val message: String) : Result
    }

    /** Accepts `https://server/share/KEY`, `https://server/s/SLUG` (also under a sub-path), with or without a trailing slash or query. */
    fun parse(text: String): Link? {
        val uri = runCatching { URI(text.trim()) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase()
        if (scheme != "https" && scheme != "http" || uri.host.isNullOrBlank()) return null
        val parts = uri.path.orEmpty().split('/').filter { it.isNotEmpty() }
        val i = parts.indexOfLast { it == "share" || it == "s" }
        if (i < 0 || i != parts.size - 2) return null
        val value = parts[i + 1]
        val port = if (uri.port != -1) ":${uri.port}" else ""
        val prefix = parts.take(i).joinToString("") { "/$it" }
        val server = "$scheme://${uri.host}$port$prefix"
        return if (parts[i] == "share") Link(server, key = value) else Link(server, slug = value)
    }

    private val json = Json { ignoreUnknownKeys = true }
    private const val REFRESH_MS = 6 * 60 * 60 * 1000L
    private const val MAX_PHOTOS = 5000
    private const val MAX_CACHED_IMAGES = 200

    /** Cookie for a password-protected link, kept for the life of the process. */
    @Volatile private var token: Pair<String, String>? = null // link id to cookie value

    @Serializable
    private data class Cached(val link: String, val album: String, val ids: List<String>, val fetchedAt: Long, val token: String? = null)

    /**
     * The album's photo ids. Uses the copy saved on the phone if it is less than 6 hours old
     * ([refresh] skips that), and falls back to it when the server can't be reached.
     */
    suspend fun album(ctx: Context, linkText: String, password: String, refresh: Boolean = false): Result = withContext(Dispatchers.IO) {
        val link = parse(linkText) ?: return@withContext Result.BadLink
        val cached = readCache(ctx)?.takeIf { it.link == link.id }
        cached?.token?.let { if (token == null) token = link.id to it }
        if (!refresh && cached != null && System.currentTimeMillis() - cached.fetchedAt < REFRESH_MS) {
            return@withContext Result.Ok(cached.album, cached.ids)
        }
        val fresh = runCatching { fetch(link, password) }.getOrElse { Result.Failed(it.message ?: it.javaClass.simpleName) }
        if (fresh is Result.Ok) {
            writeCache(ctx, Cached(link.id, fresh.album, fresh.ids, System.currentTimeMillis(), token?.takeIf { it.first == link.id }?.second))
            fresh
        } else if (fresh is Result.Failed && cached != null) {
            Result.Ok(cached.album, cached.ids) // offline: keep showing what we had
        } else {
            fresh
        }
    }

    private fun fetch(link: Link, password: String): Result {
        var me = get(link, "/api/shared-links/me")
        if (me.code == 401 && me.body.contains("password", ignoreCase = true)) {
            if (password.isEmpty()) return Result.NeedsPassword
            when (val r = login(link, password)) {
                null -> me = get(link, "/api/shared-links/me")
                else -> return r
            }
        }
        when (me.code) {
            200 -> Unit
            401, 403, 404 -> return Result.NotFound
            else -> return Result.Failed("HTTP ${me.code}")
        }
        val shared = json.parseToJsonElement(me.body).jsonObject
        val album = shared["album"] as? JsonObject
        val name = album?.get("albumName")?.jsonPrimitive?.contentOrNull.orEmpty()

        // A link to a few photos lists them itself; older servers also list an album's photos here.
        val listed = (shared["assets"] as? JsonArray).orEmpty() + (album?.get("assets") as? JsonArray).orEmpty()
        val ids = listed.mapNotNull { a ->
            val o = a.jsonObject
            o["id"]?.jsonPrimitive?.contentOrNull?.takeIf { o["type"]?.jsonPrimitive?.contentOrNull == "IMAGE" }
        }.toMutableList()
        val albumId = album?.get("id")?.jsonPrimitive?.contentOrNull
        if (ids.isEmpty() && albumId != null) ids += timeline(link, albumId)
        return Result.Ok(name, ids.distinct().take(MAX_PHOTOS))
    }

    /** Logs in to a password-protected link; null on success, or why it failed. */
    private fun login(link: Link, password: String): Result? {
        val body = JsonObject(mapOf("password" to JsonPrimitive(password))).toString()
        val r = request(link, "/api/shared-links/login", method = "POST", body = body)
        return when (r.code) {
            200, 201 -> {
                val cookie = r.cookies["immich_shared_link_token"] ?: return Result.Failed("No login cookie")
                token = link.id to cookie
                null
            }
            401 -> Result.WrongPassword
            else -> Result.Failed("HTTP ${r.code}")
        }
    }

    /** Photo ids of an album, newest month first, without videos. */
    private fun timeline(link: Link, albumId: String): List<String> {
        val album = "albumId=${enc(albumId)}"
        val buckets = get(link, "/api/timeline/buckets", album).ok()
        val ids = mutableListOf<String>()
        for (b in json.parseToJsonElement(buckets).jsonArray) {
            val bucket = b.jsonObject["timeBucket"]?.jsonPrimitive?.contentOrNull ?: continue
            val page = json.parseToJsonElement(get(link, "/api/timeline/bucket", "$album&timeBucket=${enc(bucket)}").ok()).jsonObject
            val pageIds = page["id"]?.jsonArray.orEmpty()
            val isImage = page["isImage"]?.jsonArray.orEmpty()
            pageIds.forEachIndexed { i, id ->
                if (isImage.getOrNull(i)?.jsonPrimitive?.boolean != false) ids += id.jsonPrimitive.content
            }
            if (ids.size >= MAX_PHOTOS) break
        }
        return ids
    }

    /** Downloads (or reads from the cache) the server's preview of a photo and scales it to the screen. */
    suspend fun load(ctx: Context, linkText: String, id: String, target: Size): Bitmap? = withContext(Dispatchers.IO) {
        val link = parse(linkText) ?: return@withContext null
        val dir = File(ctx.cacheDir, "immich").apply { mkdirs() }
        val file = File(dir, id.filter { it.isLetterOrDigit() || it == '-' })
        if (!file.exists()) {
            val r = runCatching { request(link, "/api/assets/${enc(id)}/thumbnail", "size=preview", binary = true) }.getOrNull()
            if (r == null || r.code != 200 || r.bytes == null) return@withContext null
            val tmp = File(dir, "${file.name}.part")
            tmp.writeBytes(r.bytes)
            tmp.renameTo(file)
            trimCache(dir)
        } else {
            file.setLastModified(System.currentTimeMillis())
        }
        runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                val scale = min(info.size.width / target.width.toFloat(), info.size.height / target.height.toFloat())
                if (scale > 1f) decoder.setTargetSize((info.size.width / scale).toInt(), (info.size.height / scale).toInt())
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }.getOrElse {
            file.delete() // a broken download: fetch it again next time
            null
        }
    }

    /** Keeps the most recently shown photos (about 50–100 MB at most). */
    private fun trimCache(dir: File) {
        val files = dir.listFiles { f -> !f.name.endsWith(".part") }?.sortedByDescending { it.lastModified() } ?: return
        files.drop(MAX_CACHED_IMAGES).forEach { it.delete() }
    }

    /** Forgets the saved album list and photos, e.g. when the link changes. */
    fun clearCache(ctx: Context) {
        token = null
        File(ctx.filesDir, "immich_album.json").delete()
        File(ctx.cacheDir, "immich").deleteRecursively()
    }

    private fun readCache(ctx: Context): Cached? =
        runCatching { json.decodeFromString<Cached>(File(ctx.filesDir, "immich_album.json").readText()) }.getOrNull()

    private fun writeCache(ctx: Context, c: Cached) {
        runCatching { File(ctx.filesDir, "immich_album.json").writeText(json.encodeToString(Cached.serializer(), c)) }
    }

    // --- HTTP ---

    private class Response(val code: Int, val body: String, val bytes: ByteArray?, val cookies: Map<String, String>) {
        fun ok(): String = if (code == 200) body else throw IOException("HTTP $code")
    }

    private fun get(link: Link, path: String, query: String = "") = request(link, path, query)

    private fun request(
        link: Link,
        path: String,
        query: String = "",
        method: String = "GET",
        body: String? = null,
        binary: Boolean = false,
    ): Response {
        val url = "${link.server}$path?${link.auth}" + if (query.isNotEmpty()) "&$query" else ""
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("Accept", if (binary) "image/*" else "application/json")
            token?.takeIf { it.first == link.id }?.let { conn.setRequestProperty("Cookie", "immich_shared_link_token=${it.second}") }
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val bytes = stream?.use { it.readBytes() }
            val cookies = conn.headerFields["Set-Cookie"].orEmpty().mapNotNull { header ->
                header.substringBefore(';').split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0].trim() to it[1].trim() }
            }.toMap()
            return Response(
                code,
                if (binary && code == 200) "" else bytes?.decodeToString().orEmpty(),
                if (binary) bytes else null,
                cookies,
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}
