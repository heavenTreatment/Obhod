package com.heaventreat.obhod.ui

import android.app.Activity
import android.view.View

// im tired to write something.
// i just pray that i'll finish this shit under one day
interface ObhodUiHostApi {
    fun createRootView(activity: Activity, bridge: ObhodUiBridge): View

    fun updateState(
        vpnRunning: Boolean,
        starting: Boolean,
        selectedStrategyIndex: Int,
        batteryOptimizationIgnored: Boolean,
        autoSelectionStatus: String,
        progressTotal: Int,
        progressSuccess: Int,
        progressFailed: Int,
        progressCurrent: String?,
        progressFraction: Float,
        progressRunning: Boolean,
        byeByeDpiFullAnalysis: Boolean,
        updateTag: String?,
        downloadStage: Int,
        downloadPercent: Int,
        downloadMessage: String?,
        showEnableConfirmation: Boolean,
        enableConfirmationCached: Boolean,
        showRootInstallConfirmation: Boolean,
        rootInstallSummary: String,
        showTacticHelp: Boolean
    )

    fun updateLogs()
}

interface ObhodUiBridge {
    fun iconHome(): Int
    fun iconAudit(): Int
    fun iconGithub(): Int
    fun iconShield(): Int
    fun iconPlay(): Int
    fun iconStop(): Int
    fun iconCopy(): Int
    fun iconDelete(): Int
    fun iconTune(): Int
    fun iconBattery(): Int
    fun iconRestart(): Int
    fun iconBook(): Int
    fun iconDashboard(): Int
    fun iconCheck(): Int
    fun iconSave(): Int
    fun iconKey(): Int
    fun iconAdmin(): Int

    fun strategyCount(): Int
    fun strategyId(index: Int): String
    fun strategyTitle(index: Int): String
    fun strategyDescription(index: Int): String
    fun isRootStrategy(index: Int): Boolean
    fun isByeByeDpiStrategy(index: Int): Boolean

    fun logCount(): Int
    fun logId(index: Int): Long
    fun logTime(index: Int): String
    fun logLevel(index: Int): String
    fun logTag(index: Int): String
    fun logMessage(index: Int): String
    fun logAsLine(index: Int): String
    fun allLogsText(): String
    fun clearLogs()

    fun proxyHost(): String
    fun proxyPort(): Int
    fun proxySecret(): String
    fun proxyLink(): String

    fun onToggle()
    fun onStrategySelected(index: Int)
    fun onEnableConfirmationDismissed()
    fun onEnableConfirmationAccepted()
    fun onRootInstallDismissed()
    fun onRootInstallAccepted()
    fun onTacticHelpAccepted()
    fun onRequestBatteryOptimization()
    fun onExportDiagnosticReport(operatorRegion: String)
    fun onByeByeDpiFullAnalysisChanged(enabled: Boolean)
    fun onRunAutoSelection()
    fun onRemindUpdateLater()
    fun onDownloadUpdate()
    fun onOpenUpdateGitHub()
    fun onDismissUpdateDownload()
    fun onCopyText(text: String)
    fun onOpenUrl(url: String)
    fun onRequestAddQuickTile()
}
