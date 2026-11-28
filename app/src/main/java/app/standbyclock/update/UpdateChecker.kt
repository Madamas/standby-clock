package app.standbyclock.update

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Result of asking GitHub for the latest release. */
sealed interface UpdateCheck {
    data object UpToDate : UpdateCheck

    data class Available(
        val version: String,
        val notes: String,
        val apkUrl: String,
        val sizeBytes: Long,
        val htmlUrl: String,
    ) : UpdateCheck

    data class Unavailable(val reason: Reason, val detail: String? = null) : UpdateCheck

    enum class Reason {
        /** 404: the repository is private or has no releases yet. */
        NotFound,
        /** GitHub's unauthenticated rate limit was hit. */
        RateLimited,
        /** No connection, timeout, DNS failure… */
        Network,
        /** The latest release has no APK attached. */
        NoApk,
        /** Unexpected status code or malformed JSON. */
        BadResponse,
    }
}

/** Checks the GitHub releases of the repo for a newer signed APK. */
object UpdateChecker {
    private const val REPO = "Madamas/screen-standby"
    private const val LATEST_URL = "https://api.github.com/repos/$REPO/releases/latest"
    const val USER_AGENT = "StandByClock-updater"

    /** The installed versionName, e.g. "1.2.3" or "1.0.0-dev" for local builds. */
    fun installedVersion(ctx: Context): String {
        val info = if (Build.VERSION.SDK_INT >= 33) {
            ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        }
        return info.versionName ?: "0.0.0"
    }

    suspend fun check(installed: String): UpdateCheck = withContext(Dispatchers.IO) {
        try {
            val conn = URL(LATEST_URL).openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            conn.setRequestProperty("User-Agent", USER_AGENT)
            try {
                when (val code = conn.responseCode) {
                    200 -> parse(conn.inputStream.bufferedReader().use { it.readText() }, installed)
                    404 -> UpdateCheck.Unavailable(UpdateCheck.Reason.NotFound)
                    403, 429 -> if (conn.getHeaderField("X-RateLimit-Remaining") == "0" || code == 429) {
                        UpdateCheck.Unavailable(UpdateCheck.Reason.RateLimited)
                    } else {
                        UpdateCheck.Unavailable(UpdateCheck.Reason.BadResponse, "HTTP $code")
                    }
                    else -> UpdateCheck.Unavailable(UpdateCheck.Reason.BadResponse, "HTTP $code")
                }
            } finally {
                conn.disconnect()
            }
        } catch (e: IOException) {
            UpdateCheck.Unavailable(UpdateCheck.Reason.Network, e.javaClass.simpleName)
        } catch (e: Exception) {
            UpdateCheck.Unavailable(UpdateCheck.Reason.BadResponse, e.javaClass.simpleName)
        }
    }

    private fun parse(body: String, installed: String): UpdateCheck {
        val j = JSONObject(body)
        val version = j.getString("tag_name").removePrefix("v").removePrefix("V")
        if (parse(version) == null) return UpdateCheck.Unavailable(UpdateCheck.Reason.BadResponse, "tag ${j.optString("tag_name")}")
        if (!isNewer(version, installed)) return UpdateCheck.UpToDate

        val assets = j.optJSONArray("assets")
        val apks = (0 until (assets?.length() ?: 0))
            .map { assets!!.getJSONObject(it) }
            .filter { it.optString("name").endsWith(".apk", ignoreCase = true) }
        val asset = apks.firstOrNull { it.optString("name") == "StandByClock-v$version.apk" } ?: apks.firstOrNull()
            ?: return UpdateCheck.Unavailable(UpdateCheck.Reason.NoApk)
        return UpdateCheck.Available(
            version = version,
            notes = j.optString("body").takeUnless { j.isNull("body") }.orEmpty().replace("\r\n", "\n").trim(),
            apkUrl = asset.getString("browser_download_url"),
            sizeBytes = asset.optLong("size", -1L),
            htmlUrl = j.optString("html_url"),
        )
    }

    private data class Version(val major: Int, val minor: Int, val patch: Int, val suffix: String?) : Comparable<Version> {
        override fun compareTo(other: Version): Int = compareValuesBy(
            this, other,
            { it.major }, { it.minor }, { it.patch },
            // Same MAJOR.MINOR.PATCH: a plain release is newer than any "-dev"/"-rc" build of it.
            { if (it.suffix == null) 1 else 0 },
        )
    }

    /** "v1.2.3", "1.2.3", "1.2.3-dev" → Version; null if it isn't MAJOR.MINOR.PATCH. */
    private fun parse(raw: String): Version? {
        val s = raw.trim().removePrefix("v").removePrefix("V")
        val core = s.substringBefore('-').substringBefore('+')
        val suffix = s.removePrefix(core).takeIf { it.isNotEmpty() }
        val parts = core.split('.').map { it.toIntOrNull() ?: return null }
        if (parts.isEmpty() || parts.size > 3) return null
        return Version(parts[0], parts.getOrElse(1) { 0 }, parts.getOrElse(2) { 0 }, suffix)
    }

    /** True when [remote] is a newer release than [installed]. */
    fun isNewer(remote: String, installed: String): Boolean {
        val r = parse(remote) ?: return false
        val i = parse(installed) ?: return true
        return r > i
    }
}
