package app.standbyclock.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Why an update couldn't be downloaded or installed. */
enum class InstallError {
    /** Network failure or bad HTTP status while downloading. */
    Download,
    /** The downloaded file isn't the size GitHub reported. */
    SizeMismatch,
    /** Couldn't write the APK to the cache or the installer session. */
    Storage,
    /** The release is signed with a different key than this copy (e.g. a debug build is installed). */
    Signature,
    /** The user cancelled the system install dialog. */
    Aborted,
    /** Not enough space on the device. */
    NoSpace,
    /** Android refused the install, e.g. Play Protect blocks sideloaded apps with notification access. */
    Blocked,
    /** Any other installer failure; the system's message goes in the detail. */
    Failed,
}

class InstallException(val error: InstallError, message: String? = null, cause: Throwable? = null) : Exception(message, cause)

/** Downloads a release APK and hands it to the system installer. */
object UpdateInstaller {
    private const val TAG = "UpdateInstaller"
    private const val ACTION_STATUS = "app.standbyclock.update.INSTALL_STATUS"

    /** Whether "Install unknown apps" is allowed for this app. */
    fun canInstall(ctx: Context): Boolean = ctx.packageManager.canRequestPackageInstalls()

    /** Settings screen where the user can allow this app to install updates. */
    fun unknownSourcesIntent(ctx: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))

    /**
     * Downloads [update] to cacheDir/updates/, reporting progress in 0..1 (or null when the size is
     * unknown), and checks the size. Older downloads are removed.
     */
    suspend fun download(ctx: Context, update: UpdateCheck.Available, onProgress: (Float?) -> Unit): File =
        withContext(Dispatchers.IO) {
            val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
            val name = "StandByClock-v${update.version}.apk"
            dir.listFiles()?.forEach { if (it.name != name) it.delete() }
            val target = File(dir, name)
            if (update.sizeBytes > 0 && target.length() == update.sizeBytes) {
                onProgress(1f)
                return@withContext target
            }
            val part = File(dir, "$name.part")
            try {
                val conn = URL(update.apkUrl).openConnection() as HttpURLConnection
                conn.connectTimeout = 10_000
                conn.readTimeout = 30_000
                conn.instanceFollowRedirects = true
                conn.setRequestProperty("Accept", "application/octet-stream")
                conn.setRequestProperty("User-Agent", UpdateChecker.USER_AGENT)
                try {
                    if (conn.responseCode != 200) throw InstallException(InstallError.Download, "HTTP ${conn.responseCode}")
                    val total = update.sizeBytes.takeIf { it > 0 } ?: conn.contentLengthLong.takeIf { it > 0 }
                    var done = 0L
                    var lastReported = -1
                    onProgress(if (total != null) 0f else null)
                    conn.inputStream.use { input ->
                        part.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                ensureActive()
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                done += n
                                if (total != null) {
                                    val pct = (done * 100 / total).toInt()
                                    if (pct != lastReported) {
                                        lastReported = pct
                                        onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    conn.disconnect()
                }
            } catch (e: InstallException) {
                part.delete(); throw e
            } catch (e: IOException) {
                part.delete()
                if (e.message?.contains("ENOSPC") == true) throw InstallException(InstallError.NoSpace, e.message, e)
                throw InstallException(InstallError.Download, e.javaClass.simpleName, e)
            } catch (e: Exception) {
                part.delete(); throw e
            }
            if (update.sizeBytes > 0 && part.length() != update.sizeBytes) {
                val got = part.length()
                part.delete()
                throw InstallException(InstallError.SizeMismatch, "$got / ${update.sizeBytes} bytes")
            }
            target.delete()
            if (!part.renameTo(target)) throw InstallException(InstallError.Storage, "rename")
            target
        }

    /**
     * Fails early with [InstallError.Signature] when the APK is clearly signed with another key than
     * the installed app — the installer would reject it anyway, but only after the confirmation dialog.
     */
    suspend fun checkSignature(ctx: Context, apk: File) = withContext(Dispatchers.IO) {
        val pm = ctx.packageManager
        val info = try {
            if (Build.VERSION.SDK_INT >= 33) {
                pm.getPackageArchiveInfo(apk.path, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES)
            }
        } catch (e: Exception) {
            null
        } ?: return@withContext // Can't tell; let the installer decide.
        if (info.packageName != ctx.packageName) throw InstallException(InstallError.Failed, "package ${info.packageName}")
        val signing = info.signingInfo ?: return@withContext
        val certs: Array<Signature> = (if (signing.hasMultipleSigners()) signing.apkContentsSigners else signing.signingCertificateHistory)
            ?: return@withContext
        if (certs.isEmpty()) return@withContext
        val matches = certs.any { pm.hasSigningCertificate(ctx.packageName, it.toByteArray(), PackageManager.CERT_INPUT_RAW_X509) }
        if (!matches) throw InstallException(InstallError.Signature)
    }

    /**
     * Writes [apk] into a PackageInstaller session and commits it. The outcome arrives in
     * [InstallResultReceiver], which shows the system confirmation and reports to [UpdateManager].
     */
    suspend fun install(ctx: Context, apk: File) = withContext(Dispatchers.IO) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            setSize(apk.length())
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            // Lets Android skip the prompt once this app is the installer of record.
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            if (Build.VERSION.SDK_INT >= 33) setPackageSource(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE)
        }
        val sessionId = try {
            installer.createSession(params)
        } catch (e: IOException) {
            throw InstallException(InstallError.Storage, e.message, e)
        }
        try {
            installer.openSession(sessionId).use { session ->
                session.openWrite("base.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out, 64 * 1024) }
                    session.fsync(out)
                }
                val intent = Intent(ctx, InstallResultReceiver::class.java)
                    .setAction(ACTION_STATUS)
                    .setPackage(ctx.packageName)
                // Mutable: the installer fills in the status extras.
                val pending = PendingIntent.getBroadcast(
                    ctx, sessionId, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                session.commit(pending.intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(sessionId) }
            if (e is InstallException) throw e
            Log.w(TAG, "Writing the install session failed", e)
            throw InstallException(InstallError.Storage, e.message, e)
        }
    }

    /** Maps a PackageInstaller failure status to an [InstallError]. */
    internal fun errorFor(status: Int, message: String?): InstallError {
        val m = message.orEmpty()
        return when {
            m.contains("UPDATE_INCOMPATIBLE") || m.contains("signatures do not match", ignoreCase = true) ||
                m.contains("INCONSISTENT_CERTIFICATES") -> InstallError.Signature
            status == PackageInstaller.STATUS_FAILURE_CONFLICT -> InstallError.Signature
            status == PackageInstaller.STATUS_FAILURE_ABORTED -> InstallError.Aborted
            status == PackageInstaller.STATUS_FAILURE_STORAGE -> InstallError.NoSpace
            status == PackageInstaller.STATUS_FAILURE_BLOCKED -> InstallError.Blocked
            else -> InstallError.Failed
        }
    }
}

/** Receives PackageInstaller session results: asks for confirmation, then reports success or failure. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirm == null) {
                    UpdateManager.onInstallFailed(InstallError.Failed, message)
                    return
                }
                // Kept so the card can reopen it if Android blocked this launch (app in background).
                UpdateManager.onAwaitingConfirmation(confirm)
                try {
                    context.startActivity(Intent(confirm).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: Exception) {
                    Log.w("InstallResultReceiver", "Couldn't show the install confirmation", e)
                    UpdateManager.onInstallFailed(InstallError.Failed, e.message)
                }
            }
            PackageInstaller.STATUS_SUCCESS -> UpdateManager.onInstalled()
            else -> {
                Log.w("InstallResultReceiver", "Install failed: status=$status message=$message")
                UpdateManager.onInstallFailed(UpdateInstaller.errorFor(status, message), message)
            }
        }
    }
}
