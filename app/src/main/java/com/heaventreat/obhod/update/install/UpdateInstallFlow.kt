package com.heaventreat.obhod.update.install

import android.app.ActivityOptions
import android.app.DownloadManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelFileDescriptor
import com.heaventreat.obhod.logging.AppLog
import com.heaventreat.obhod.update.model.ReleaseVersion
import com.heaventreat.obhod.update.notification.UpdateNotifications
import com.heaventreat.obhod.update.preferences.UpdatePreferences
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal object UpdateInstallFlow {
    private const val TAG = "AppUpdate"
    private const val STATUS_ACTION = "com.heaventreat.obhod.UPDATE_INSTALL_STATUS"
    private const val DOWNLOAD_ID_EXTRA = "download_id"
    private const val MAX_APK_BYTES = 512L * 1024 * 1024

    private val installLock = Any()
    private val inFlightDownloads = mutableSetOf<Long>()
    private val foregroundActive = AtomicBoolean(false)

    private val pendingConfirmationFlow = MutableStateFlow<Intent?>(null)
    val pendingConfirmation: StateFlow<Intent?> = pendingConfirmationFlow.asStateFlow()

    fun setForegroundActive(active: Boolean) {
        foregroundActive.set(active)
    }

    fun consumePendingConfirmation(): Intent? = synchronized(installLock) {
        val intent = pendingConfirmationFlow.value
        pendingConfirmationFlow.value = null
        intent
    }

    fun ensureInstallStarted(context: Context, downloadId: Long? = UpdatePreferences.downloadId(context)) {
        val targetId = downloadId?.takeIf { it >= 0L } ?: return
        if (UpdatePreferences.downloadId(context) != targetId) return
        if (UpdatePreferences.isInstallPrompted(context)) return
        if (UpdatePreferences.isInstallCommitted(context)) return

        synchronized(installLock) {
            if (UpdatePreferences.isInstallPrompted(context)) return
            if (UpdatePreferences.isInstallCommitted(context)) return
            if (!inFlightDownloads.add(targetId)) return
        }

        val appContext = context.applicationContext
        try {
            UpdatePreferences.setInstalling(appContext, true)
            installDownloadedApk(appContext, targetId)
        } catch (error: Exception) {
            val tag = UpdatePreferences.downloadTag(appContext).orEmpty()
            AppLog.e(TAG, "Could not prepare downloaded update", error)
            fail(appContext, targetId, tag, error.message ?: "Could not prepare downloaded update")
        } finally {
            UpdatePreferences.setInstalling(appContext, false)
            synchronized(installLock) {
                inFlightDownloads.remove(targetId)
            }
        }
    }

    fun installDownloadedApk(context: Context, downloadId: Long) {
        val tag = UpdatePreferences.downloadTag(context)
            ?: throw IOException("Update release tag is missing")
        val downloadManager = context.getSystemService(DownloadManager::class.java)
        val cursor = downloadManager.query(DownloadManager.Query().setFilterById(downloadId))
            ?: throw IOException("Downloaded APK record is unavailable")
        val downloadedSize = cursor.use {
            if (!it.moveToFirst()) throw IOException("Downloaded APK record is unavailable")
            it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
        }
        require(isAcceptableDownloadedSize(downloadedSize)) { "Downloaded APK size is invalid" }

        val apkFile = File(context.cacheDir, "obhod-update-$downloadId.apk")
        try {
            ParcelFileDescriptor.AutoCloseInputStream(
                downloadManager.openDownloadedFile(downloadId)
            ).use { input ->
                FileOutputStream(apkFile).use { output -> input.copyTo(output) }
            }
            verifyApk(context, apkFile, tag)
            commitInstall(context, apkFile, downloadId)
        } finally {
            apkFile.delete()
        }
    }

    private fun verifyApk(context: Context, apkFile: File, tag: String) {
        val flags = PackageManager.GET_SIGNING_CERTIFICATES

        @Suppress("DEPRECATION")
        val archive = context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, flags)
            ?: throw IOException("Downloaded file is not a valid APK")
        require(archive.packageName == context.packageName) {
            "Downloaded APK belongs to a different application"
        }
        @Suppress("DEPRECATION")
        val installed = context.packageManager.getPackageInfo(context.packageName, flags)
        val apkCertificates = archive.signingInfo?.apkContentsSigners
            ?.map { it.toByteArray().toList() }?.toSet()
        val installedCertificates = installed.signingInfo?.signingCertificateHistory
            ?.map { it.toByteArray().toList() }?.toSet()
        require(certificatesMatch(apkCertificates, installedCertificates)) {
            "Downloaded APK is signed with a different certificate"
        }
        validateApkVersion(tag, archive.versionName, installed.versionName)
    }

    internal fun isAcceptableDownloadedSize(size: Long): Boolean = size in 1..MAX_APK_BYTES

    internal fun installStatusPendingIntentFlags(): Int =
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    internal fun certificatesMatch(
        apkCertificates: Set<List<Byte>>?,
        installedCertificates: Set<List<Byte>>?
    ): Boolean = !apkCertificates.isNullOrEmpty() &&
            !installedCertificates.isNullOrEmpty() &&
            apkCertificates.all { it in installedCertificates }

    internal fun validateApkVersion(tag: String, apkVersionName: String?, installedVersionName: String?) {
        val expectedVersion = ReleaseVersion.parse(tag)
            ?: throw IOException("Invalid update release tag: $tag")
        val apkVersion = ReleaseVersion.parse(apkVersionName.orEmpty())
            ?: throw IOException("APK version does not match the release tag")
        require(!apkVersion.hasWildcard()) { "APK version must not contain wildcards" }
        require(expectedVersion.matches(apkVersion)) {
            "APK version $apkVersionName does not match $tag"
        }
        val installedVersion = installedVersionName?.let(ReleaseVersion::parse)
            ?: throw IOException("Installed application version is invalid")
        require(!installedVersion.hasWildcard()) {
            "Installed application version must not contain wildcards"
        }
        require(apkVersion > installedVersion) { "Downloaded APK is not newer than the installed app" }
    }

    private fun commitInstall(context: Context, apkFile: File, downloadId: Long) {
        val packageInstaller = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            .apply {
                setAppPackageName(context.packageName)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
                }
                setAppLabel(context.applicationInfo.loadLabel(context.packageManager))
            }
        val sessionId = packageInstaller.createSession(params)
        try {
            packageInstaller.openSession(sessionId).use { session ->
                session.openWrite("base.apk", 0, apkFile.length()).use { output ->
                    FileInputStream(apkFile).use { input -> input.copyTo(output) }
                    session.fsync(output)
                }
                val statusIntent = Intent(context, UpdateInstallStatusReceiver::class.java)
                    .setAction(STATUS_ACTION)
                    .putExtra(DOWNLOAD_ID_EXTRA, downloadId)
                val statusPendingIntent = PendingIntent.getBroadcast(
                    context,
                    downloadId.toInt(),
                    statusIntent,
                    installStatusPendingIntentFlags()
                )
                session.commit(statusPendingIntent.intentSender)
            }
            UpdatePreferences.markInstallCommitted(context)
        } catch (error: Exception) {
            packageInstaller.abandonSession(sessionId)
            throw error
        }
    }

    fun handleInstallStatus(context: Context, intent: Intent) {
        val downloadId = intent.getLongExtra(DOWNLOAD_ID_EXTRA, -1L)
        val tag = UpdatePreferences.downloadTag(context).orEmpty()
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                UpdatePreferences.markInstallPrompted(context)
                val confirmationIntent = getConfirmationIntent(intent)
                if (confirmationIntent == null) {
                    fail(context, downloadId, tag, "Installer confirmation intent is missing")
                    return
                }
                UpdateNotifications.showInstall(context, confirmationIntent, tag)
                pendingConfirmationFlow.value = confirmationIntent
                if (!foregroundActive.get()) {
                    try {
                        launchConfirmationActivity(context, confirmationIntent)
                    } catch (error: Exception) {
                        AppLog.w(TAG, "Could not launch installer UI; notification was posted", error)
                    }
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                pendingConfirmationFlow.value = null
                if (downloadId >= 0L) {
                    context.getSystemService(DownloadManager::class.java).remove(downloadId)
                }
                UpdatePreferences.clearDownload(context)
                UpdateNotifications.cancel(context)
                AppLog.i(TAG, "Version $tag installed")
            }

            else -> {
                pendingConfirmationFlow.value = null
                val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                    ?: "Package installer rejected the update"
                fail(context, downloadId, tag, message)
            }
        }
    }

    private fun getConfirmationIntent(intent: Intent): Intent? {
        @Suppress("DEPRECATION")
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
        }
    }

    private fun launchConfirmationActivity(context: Context, confirmationIntent: Intent) {
        val options = ActivityOptions.makeBasic().apply {
            if (Build.VERSION.SDK_INT >= 36) {
                pendingIntentCreatorBackgroundActivityStartMode =
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE
                pendingIntentBackgroundActivityStartMode =
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE
            } else if (Build.VERSION.SDK_INT >= 35) {
                pendingIntentCreatorBackgroundActivityStartMode =
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                pendingIntentBackgroundActivityStartMode =
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
            } else if (Build.VERSION.SDK_INT >= 34) {
                pendingIntentBackgroundActivityStartMode =
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
            }
        }
        val launchIntent = Intent(confirmationIntent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launchIntent, options.toBundle())
    }

    private fun fail(context: Context, downloadId: Long, tag: String, message: String) {
        AppLog.e(TAG, "Update installation failed: $message")
        UpdatePreferences.clearDismissedTag(context, tag)
        UpdatePreferences.clearDownload(context)
        if (downloadId >= 0L) {
            context.getSystemService(DownloadManager::class.java).remove(downloadId)
        }
        UpdateNotifications.showInstallError(context, tag)
    }
}
