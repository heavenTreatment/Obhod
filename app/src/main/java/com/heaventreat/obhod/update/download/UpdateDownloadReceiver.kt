package com.heaventreat.obhod.update.download

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.heaventreat.obhod.logging.AppLog
import com.heaventreat.obhod.update.install.UpdateInstallFlow
import com.heaventreat.obhod.update.model.UpdateDownloadStage
import com.heaventreat.obhod.update.preferences.UpdatePreferences

// makes sure download finishes
class UpdateDownloadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val downloadId = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
        if (downloadId < 0L || UpdatePreferences.downloadId(context) != downloadId) return

        val pendingResult = goAsync()
        Thread {
            try {
                if (UpdateDownloader.progress(context)?.stage == UpdateDownloadStage.FAILED) {
                    AppLog.w(TAG, "Update APK download failed")
                    return@Thread
                }
                UpdateInstallFlow.ensureInstallStarted(context, downloadId)
            } finally {
                pendingResult.finish()
            }
        }.start()
    }

    private companion object {
        const val TAG = "AppUpdate"
    }
}
