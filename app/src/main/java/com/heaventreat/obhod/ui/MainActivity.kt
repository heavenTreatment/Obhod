package com.heaventreat.obhod.ui

import android.Manifest
import android.app.StatusBarManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.heaventreat.obhod.R
import com.heaventreat.obhod.diagnostics.ActivityDiagnosticReport
import com.heaventreat.obhod.logging.AppLog
import com.heaventreat.obhod.notification.ObhodTileService
import com.heaventreat.obhod.proxy.TelegramProxyConfig
import com.heaventreat.obhod.root.NzapretManager
import com.heaventreat.obhod.strategy.ByeByeDpiManager
import com.heaventreat.obhod.strategy.StrategyProfiles
import com.heaventreat.obhod.update.download.UpdateDownloader
import com.heaventreat.obhod.update.install.UpdateInstallFlow
import com.heaventreat.obhod.update.model.AppUpdate
import com.heaventreat.obhod.update.model.UpdateDownloadProgress
import com.heaventreat.obhod.update.model.UpdateDownloadStage
import com.heaventreat.obhod.update.preferences.UpdatePreferences
import com.heaventreat.obhod.update.repository.GitHubUpdateRepository
import com.heaventreat.obhod.vpn.VpnPreferences
import com.heaventreat.obhod.vpn.service.ObhodVpnService
import dalvik.system.InMemoryDexClassLoader
import java.io.IOException
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// loads grapelang part from 2.3
// used to be loader for kotlin code
// R.I.P kotlin ui lol
class MainActivity : ComponentActivity() {
    private var uiHost: ObhodUiHostApi? = null
    private var starting = false
    private var vpnRunning = false
    private var selectedStrategyIndex = 0
    private var batteryOptimizationIgnored = false
    private var pendingDiagnosticReport: String? = null
    private var autoSelectionStatus = ""
    private var autoSelectionProgress: ByeByeDpiManager.Progress? = null
    private var byeByeDpiFullAnalysis = false
    private var availableUpdate: AppUpdate? = null
    private var updateDownloadProgress: UpdateDownloadProgress? = null
    private var updateLaunchCount = 0
    private var pendingUpdateForPermission: AppUpdate? = null
    private var showEnableConfirmation = false
    private var enableConfirmationCached = false
    private var showRootInstallConfirmation = false
    private var showTacticHelp = false

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            continueVpnAndStart()
        } else {
            starting = false
            VpnPreferences.get(this).edit()
                .putBoolean(VpnPreferences.STARTING, false).apply()
            AppLog.w("UI", "Разрешение на уведомления не получено")
            Toast.makeText(
                this,
                "Без уведомлений обход не может работать в фоне",
                Toast.LENGTH_LONG
            ).show()
            pushUiState()
        }
    }

    private val updateNotificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            AppLog.w("AppUpdate", "Уведомления об обновлении запрещены")
        }
    }

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            startObhod()
        } else {
            AppLog.w("UI", "Разрешение VPN отклонено")
            Toast.makeText(this, "Для обхода нужно разрешение VPN", Toast.LENGTH_LONG).show()
        }
    }

    private val diagnosticReportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            if (uri == null) {
                pendingDiagnosticReport = null
            } else {
                val report = pendingDiagnosticReport ?: createDiagnosticReport("")
                pendingDiagnosticReport = null
                lifecycleScope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            val output = contentResolver.openOutputStream(uri, "wt")
                                ?: throw IOException("Не удалось открыть выбранный файл")
                            output.bufferedWriter(Charsets.UTF_8).use { it.write(report) }
                        }
                        Toast.makeText(this@MainActivity, "Отчёт сохранён", Toast.LENGTH_LONG).show()
                        AppLog.i("Diagnostics", "Отчёт сохранён в выбранное пользователем место")
                    } catch (error: IOException) {
                        AppLog.e("Diagnostics", "Не удалось сохранить отчёт", error)
                        Toast.makeText(
                            this@MainActivity,
                            "Не удалось сохранить отчёт",
                            Toast.LENGTH_LONG
                        ).show()
                    } catch (error: SecurityException) {
                        AppLog.e("Diagnostics", "Нет доступа к выбранному файлу", error)
                        Toast.makeText(
                            this@MainActivity,
                            "Нет доступа к выбранному файлу",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }

    private val installSourcePermissionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            val update = pendingUpdateForPermission
            pendingUpdateForPermission = null
            if (update != null && packageManager.canRequestPackageInstalls()) {
                beginUpdateDownload(update)
            } else if (update != null) {
                Toast.makeText(
                    this,
                    "Разрешите установку APK для Obhod, чтобы установить обновление.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshState()
        }
    }

    private val uiBridge = object : ObhodUiBridge {
        override fun iconHome(): Int = R.drawable.ic_home
        override fun iconAudit(): Int = R.drawable.ic_audit
        override fun iconGithub(): Int = R.drawable.ic_github
        override fun iconShield(): Int = R.drawable.ic_shield
        override fun iconPlay(): Int = R.drawable.ic_play
        override fun iconStop(): Int = R.drawable.ic_stop
        override fun iconCopy(): Int = R.drawable.ic_copy
        override fun iconDelete(): Int = R.drawable.ic_delete
        override fun iconTune(): Int = R.drawable.ic_m3_tune // why does it fucking red?
        override fun iconBattery(): Int = R.drawable.ic_m3_battery // why does it fucking red? x2
        override fun iconRestart(): Int = R.drawable.ic_m3_restart // why does it fucking red? x3
        override fun iconBook(): Int = R.drawable.ic_m3_book // why does it fucking red? x4
        override fun iconDashboard(): Int = R.drawable.ic_m3_dashboard // why does it fucking red? x5
        override fun iconCheck(): Int = R.drawable.ic_m3_check // why does it fucking red? x6
        override fun iconSave(): Int = R.drawable.ic_m3_save // why does it fucking red? x7
        override fun iconKey(): Int = R.drawable.ic_m3_key // why does it fucking red? x8
        override fun iconAdmin(): Int = R.drawable.ic_m3_admin // oh i see why

        override fun strategyCount(): Int = StrategyProfiles.options.size
        override fun strategyId(index: Int): String = StrategyProfiles.options[index].id
        override fun strategyTitle(index: Int): String = StrategyProfiles.options[index].title
        override fun strategyDescription(index: Int): String = StrategyProfiles.options[index].description
        override fun isRootStrategy(index: Int): Boolean =
            StrategyProfiles.options.getOrNull(index)?.id == StrategyProfiles.ROOT_ID

        override fun isByeByeDpiStrategy(index: Int): Boolean =
            StrategyProfiles.options.getOrNull(index)?.id == StrategyProfiles.BYEBYEDPI_ID

        override fun logCount(): Int = AppLog.entries.value.size
        override fun logId(index: Int): Long {
            val list = AppLog.entries.value
            return list[list.size - 1 - index].id
        }

        override fun logTime(index: Int): String {
            val list = AppLog.entries.value
            return list[list.size - 1 - index].time
        }

        override fun logLevel(index: Int): String {
            val list = AppLog.entries.value
            return list[list.size - 1 - index].level.toString()
        }

        override fun logTag(index: Int): String {
            val list = AppLog.entries.value
            return list[list.size - 1 - index].tag
        }

        override fun logMessage(index: Int): String {
            val list = AppLog.entries.value
            return list[list.size - 1 - index].message
        }

        override fun logAsLine(index: Int): String {
            val list = AppLog.entries.value
            return list[list.size - 1 - index].asLine()
        }

        override fun allLogsText(): String =
            AppLog.entries.value.joinToString("\n") { it.asLine() }

        override fun clearLogs() {
            AppLog.clear()
        }

        override fun proxyHost(): String = TelegramProxyConfig.HOST
        override fun proxyPort(): Int = TelegramProxyConfig.PORT
        override fun proxySecret(): String = TelegramProxyConfig.getOrCreateSecret(this@MainActivity)
        override fun proxyLink(): String = TelegramProxyConfig.getTelegramLink(this@MainActivity)

        override fun onToggle() {
            toggleObhod()
        }

        override fun onStrategySelected(index: Int) {
            selectStrategy(index)
        }

        override fun onEnableConfirmationDismissed() {
            showEnableConfirmation = false
            pushUiState()
        }

        override fun onEnableConfirmationAccepted() {
            showEnableConfirmation = false
            pushUiState()
            requestVpnAndStart()
        }

        override fun onRootInstallDismissed() {
            showRootInstallConfirmation = false
            pushUiState()
        }

        override fun onRootInstallAccepted() {
            showRootInstallConfirmation = false
            pushUiState()
            installTrustedRootModule()
        }

        override fun onTacticHelpAccepted() {
            acceptTacticHelp()
            showTacticHelp = false
            pushUiState()
        }

        override fun onRequestBatteryOptimization() {
            requestBatteryOptimizationExemption()
        }

        override fun onExportDiagnosticReport(operatorRegion: String) {
            requestDiagnosticReport(operatorRegion)
        }

        override fun onByeByeDpiFullAnalysisChanged(enabled: Boolean) {
            updateByeByeDpiFullAnalysis(enabled)
        }

        override fun onRunAutoSelection() {
            runAutoSelection()
        }

        override fun onRemindUpdateLater() {
            remindUpdateLater()
        }

        override fun onDownloadUpdate() {
            availableUpdate?.let { downloadUpdate(it) }
        }

        override fun onOpenUpdateGitHub() {
            availableUpdate?.let { openUpdateGitHub(it) }
        }

        override fun onDismissUpdateDownload() {
            dismissUpdateDownload()
        }

        override fun onCopyText(text: String) {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Obhod", text))
        }

        override fun onOpenUrl(url: String) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (_: Exception) {
                Toast.makeText(this@MainActivity, "Не удалось открыть ссылку", Toast.LENGTH_SHORT).show()
            }
        }

        override fun onRequestAddQuickTile() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                runCatching {
                    getSystemService(StatusBarManager::class.java)
                        ?.requestAddTileService(
                            ComponentName(this@MainActivity, ObhodTileService::class.java),
                            "Обход",
                            Icon.createWithResource(this@MainActivity, R.drawable.ic_shield),
                            mainExecutor
                        ) { _ -> }
                }.onFailure {
                    Toast.makeText(
                        this@MainActivity,
                        "Добавьте плитку \"Обход\" вручную в настройках шторки",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } else {
                Toast.makeText(
                    this@MainActivity,
                    "Добавьте плитку \"Обход\" вручную в настройках шторки",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val preferences = VpnPreferences.get(this)
        byeByeDpiFullAnalysis = preferences.getBoolean(VpnPreferences.BYEBYEDPI_FULL_ANALYSIS, false)
        updateLaunchCount = if (savedInstanceState == null) {
            UpdatePreferences.registerLaunch(this)
        } else {
            UpdatePreferences.launchCount(this)
        }
        showTacticHelp = !preferences.getBoolean(KEY_TACTIC_HELP_ACCEPTED, false)
        if (showTacticHelp) {
            preferences.edit()
                .putString(VpnPreferences.SELECTED_PROFILE, StrategyProfiles.DEFAULT_ID)
                .apply()
        }
        var savedProfile = preferences.getString(VpnPreferences.SELECTED_PROFILE, StrategyProfiles.DEFAULT_ID)
            ?: StrategyProfiles.DEFAULT_ID
        if (!StrategyProfiles.isValid(savedProfile)) {
            savedProfile = StrategyProfiles.DEFAULT_ID
            preferences.edit().putString(VpnPreferences.SELECTED_PROFILE, savedProfile).apply()
        }
        selectedStrategyIndex =
            StrategyProfiles.options.indexOfFirst { it.id == savedProfile }.coerceAtLeast(0)

        val host = loadGrapeLangUiHost()
        uiHost = host
        setContentView(host.createRootView(this, uiBridge))
        refreshState()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                AppLog.entries.collect {
                    uiHost?.updateLogs()
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                UpdateInstallFlow.pendingConfirmation.collect {
                    if (it != null) {
                        launchPendingUpdateConfirmation()
                    }
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    refreshState()
                    val progress = withContext(Dispatchers.IO) {
                        UpdateDownloader.progress(this@MainActivity)
                    }
                    updateDownloadProgress = progress
                    pushUiState()
                    if (progress?.stage == UpdateDownloadStage.INSTALLING) {
                        launch(Dispatchers.IO) {
                            UpdateInstallFlow.ensureInstallStarted(this@MainActivity)
                        }
                    }
                    delay(1000)
                }
            }
        }
        checkForAppUpdate()
        if (savedInstanceState == null) handleQuickSettingsIntent(intent)
        if (savedInstanceState == null) AppLog.i("UI", "Obhod запущен")
    }

    // load already loaded dex to disk (god help me, im not designer)
    private fun loadGrapeLangUiHost(): ObhodUiHostApi {
        val dexBytes = assets.open("obhod_ui.dex").use { it.readBytes() }
        val dexLoader = InMemoryDexClassLoader(ByteBuffer.wrap(dexBytes), classLoader)
        val hostClass = dexLoader.loadClass("com.heaventreat.obhod.gl.ObhodUiHost")
        return hostClass.getDeclaredConstructor().newInstance() as ObhodUiHostApi
    }

    // pushing ui state to grape
    private fun pushUiState() {
        val progress = autoSelectionProgress
        val download = updateDownloadProgress
        val stageCode = when (download?.stage) {
            UpdateDownloadStage.DOWNLOADING -> 1
            UpdateDownloadStage.INSTALLING -> 2
            UpdateDownloadStage.FAILED -> 3
            null -> 0
        }
        uiHost?.updateState(

            // holy fucking tower of babel
            vpnRunning = vpnRunning,
            starting = starting,
            selectedStrategyIndex = selectedStrategyIndex,
            batteryOptimizationIgnored = batteryOptimizationIgnored,
            autoSelectionStatus = autoSelectionStatus,
            progressTotal = progress?.total ?: 0,
            progressSuccess = progress?.successful ?: 0,
            progressFailed = progress?.failed ?: 0,
            progressCurrent = progress?.currentCandidate,
            progressFraction = progress?.fraction ?: 0f,
            progressRunning = progress?.isRunning == true,
            byeByeDpiFullAnalysis = byeByeDpiFullAnalysis,
            updateTag = availableUpdate?.tag,
            downloadStage = stageCode,
            downloadPercent = download?.percent ?: 0,
            downloadMessage = download?.message,
            showEnableConfirmation = showEnableConfirmation,
            enableConfirmationCached = enableConfirmationCached,
            showRootInstallConfirmation = showRootInstallConfirmation,
            rootInstallSummary = NzapretManager.TRUSTED_RELEASE_SUMMARY,
            showTacticHelp = showTacticHelp
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleQuickSettingsIntent(intent)
    }

    private fun handleQuickSettingsIntent(intent: Intent?) {
        if (!QuickSettingsIntent.consume(intent)) return
        toggleObhod()
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(ObhodVpnService.ACTION_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(this, stateReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        refreshState()
    }

    override fun onStop() {
        unregisterReceiver(stateReceiver)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        UpdateInstallFlow.setForegroundActive(true)
        refreshBatteryOptimizationState()
        refreshState()
        launchPendingUpdateConfirmation()
    }

    override fun onPause() {
        UpdateInstallFlow.setForegroundActive(false)
        super.onPause()
    }

    private fun launchPendingUpdateConfirmation() {
        val confirmationIntent = UpdateInstallFlow.consumePendingConfirmation() ?: return
        try {
            startActivity(Intent(confirmationIntent))
        } catch (error: Exception) {
            AppLog.e("AppUpdate", "Не удалось открыть системный установщик обновления", error)
            Toast.makeText(
                this,
                "Нажмите на уведомление об обновлении, чтобы установить APK",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun refreshBatteryOptimizationState() {
        val powerManager = getSystemService(PowerManager::class.java)
        batteryOptimizationIgnored = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                powerManager.isIgnoringBatteryOptimizations(packageName)
        pushUiState()
    }

    private fun requestBatteryOptimizationExemption() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || batteryOptimizationIgnored) return
        val request = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:$packageName")
        )
        try {
            startActivity(request)
        } catch (_: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        } catch (_: SecurityException) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun selectStrategy(index: Int) {
        selectedStrategyIndex = index
        val option = StrategyProfiles.options[index]
        VpnPreferences.get(this).edit()
            .putString(VpnPreferences.SELECTED_PROFILE, option.id).apply()
        AppLog.i("UI", "Выбрана стратегия: ${option.title}")
        pushUiState()
    }

    private fun acceptTacticHelp() {
        VpnPreferences.get(this).edit()
            .putBoolean(KEY_TACTIC_HELP_ACCEPTED, true)
            .apply()
    }

    private fun requestDiagnosticReport(operatorRegion: String) {
        val timestamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
        pendingDiagnosticReport = createDiagnosticReport(operatorRegion)
        diagnosticReportLauncher.launch("obhod-diagnostics-$timestamp.txt")
    }

    private fun createDiagnosticReport(operatorRegion: String): String =
        ActivityDiagnosticReport.create(this, operatorRegion, vpnRunning, starting)

    private fun checkForAppUpdate() {
        val currentVersion = ActivityDiagnosticReport.appVersionName(this)
        lifecycleScope.launch {
            try {
                val update = withContext(Dispatchers.IO) {
                    GitHubUpdateRepository.findUpdate(currentVersion)
                }
                if (update != null &&
                    UpdatePreferences.shouldPrompt(this@MainActivity, update.tag, updateLaunchCount)
                ) {
                    availableUpdate = update
                    pushUiState()
                }
            } catch (error: Exception) {
                AppLog.w("AppUpdate", "Не удалось проверить обновления", error)
            }
        }
    }

    private fun remindUpdateLater() {
        UpdatePreferences.remindLater(this, updateLaunchCount)
        availableUpdate = null
        pushUiState()
    }

    private fun openUpdateGitHub(update: AppUpdate) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(update.releasePageUrl)))
            UpdatePreferences.dismiss(this, update.tag)
            availableUpdate = null
            pushUiState()
        } catch (error: ActivityNotFoundException) {
            AppLog.w("AppUpdate", "Не найдено приложение для открытия страницы релиза", error)
            Toast.makeText(this, "Не удалось открыть GitHub", Toast.LENGTH_LONG).show()
        }
    }

    private fun downloadUpdate(update: AppUpdate) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            updateNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (update.apkUrl == null) {
            Toast.makeText(
                this,
                "В релизе нет APK. Скачайте обновление с GitHub.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        if (!packageManager.canRequestPackageInstalls()) {
            pendingUpdateForPermission = update
            try {
                installSourcePermissionLauncher.launch(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:$packageName")
                    )
                )
            } catch (error: ActivityNotFoundException) {
                pendingUpdateForPermission = null
                AppLog.e("AppUpdate", "Не удалось открыть настройки установки APK", error)
                Toast.makeText(
                    this,
                    "Разрешите установку APK для Obhod в настройках устройства.",
                    Toast.LENGTH_LONG
                ).show()
            }
            return
        }
        beginUpdateDownload(update)
    }

    private fun beginUpdateDownload(update: AppUpdate) {
        try {
            val existingId = UpdatePreferences.downloadId(this)
            if (existingId != null) {
                if (updateDownloadProgress?.stage != UpdateDownloadStage.FAILED &&
                    !UpdatePreferences.isInstallPrompted(this)
                ) {
                    return
                }
                UpdateDownloader.cancel(this)
            }
            UpdateDownloader.enqueue(this, update)
            UpdatePreferences.dismiss(this, update.tag)
            availableUpdate = null
            updateDownloadProgress = UpdateDownloadProgress(UpdateDownloadStage.DOWNLOADING, 0)
            pushUiState()
        } catch (error: Exception) {
            AppLog.e("AppUpdate", "Не удалось начать загрузку APK", error)
            Toast.makeText(this, "Не удалось начать загрузку обновления", Toast.LENGTH_LONG).show()
        }
    }

    private fun dismissUpdateDownload() {
        val tag = UpdatePreferences.downloadTag(this)
        UpdateDownloader.cancel(this)
        if (tag != null) {
            UpdatePreferences.clearDismissedTag(this, tag)
            UpdatePreferences.remindLater(this, updateLaunchCount)
        }
        updateDownloadProgress = null
        pushUiState()
    }

    private fun isServiceActive(): Boolean {
        val prefs = VpnPreferences.get(this)
        return prefs.getBoolean(VpnPreferences.RUNNING, false) || prefs.getBoolean(VpnPreferences.STARTING, false)
    }

    private fun selectedProfileId(): String =
        StrategyProfiles.options.getOrNull(selectedStrategyIndex)?.id
            ?: StrategyProfiles.DEFAULT_ID

    private fun currentAutoSelectionStatus(): String = when (selectedProfileId()) {
        StrategyProfiles.ROOT_ID -> NzapretManager.autoSelectionStatus()
        StrategyProfiles.BYEBYEDPI_ID -> ByeByeDpiManager.status(this)
        else -> ""
    }

    private fun refreshState() {
        ByeByeDpiManager.recoverInterruptedProbe(this)
        val vpnPrefs = VpnPreferences.get(this)
        vpnRunning = vpnPrefs.getBoolean(VpnPreferences.RUNNING, false)
        starting = vpnPrefs.getBoolean(VpnPreferences.STARTING, false)
        lifecycleScope.launch(Dispatchers.IO) {
            val status = currentAutoSelectionStatus()
            withContext(Dispatchers.Main) {
                autoSelectionStatus = status
                pushUiState()
            }
        }
        autoSelectionProgress = if (selectedProfileId() == StrategyProfiles.BYEBYEDPI_ID) {
            ByeByeDpiManager.progress(this)
        } else {
            null
        }
        val error = vpnPrefs.getString(VpnPreferences.LAST_ERROR, null)
        if (!error.isNullOrBlank()) {
            vpnPrefs.edit().remove(VpnPreferences.LAST_ERROR).apply()
            Toast.makeText(this, error, Toast.LENGTH_LONG).show()
        }
        pushUiState()
    }


    private fun runAutoSelection() {
        if (starting) return
        val profileId = selectedProfileId()
        if (profileId == StrategyProfiles.ROOT_ID) {
            if (!isServiceActive()) {
                requestVpnAndStart()
                return
            }

            starting = true
            VpnPreferences.get(this).edit()
                .putBoolean(VpnPreferences.STARTING, true).apply()
            autoSelectionStatus = "Перезапускаю nZAPRET…"
            pushUiState()
            ContextCompat.startForegroundService(
                this,
                Intent(this, ObhodVpnService::class.java)
                    .setAction(ObhodVpnService.ACTION_ROOT_RESELECT)
            )
            return
        }
        if (!isServiceActive()) {
            ByeByeDpiManager.clear(this)
            Toast.makeText(
                this,
                "Включите обход, чтобы ByeByeDPI заново подобрал тактику",
                Toast.LENGTH_LONG
            ).show()
            autoSelectionStatus = "Стратегия будет подобрана при следующем включении"
            pushUiState()
            return
        }
        starting = true
        VpnPreferences.get(this).edit()
            .putBoolean(VpnPreferences.STARTING, true).apply()
        autoSelectionStatus = "ByeByeDPI: подбираю тактику заново…"
        pushUiState()
        AppLog.i("UI", "Запуск повторного авто-подбора ByeByeDPI")
        ContextCompat.startForegroundService(
            this,
            Intent(this, ObhodVpnService::class.java)
                .setAction(ObhodVpnService.ACTION_BYEBYEDPI_RESELECT)
        )
    }

    private fun updateByeByeDpiFullAnalysis(enabled: Boolean) {
        byeByeDpiFullAnalysis = enabled
        VpnPreferences.get(this).edit()
            .putBoolean(VpnPreferences.BYEBYEDPI_FULL_ANALYSIS, enabled)
            .apply()
        pushUiState()
    }

    private fun toggleObhod() {
        if (isServiceActive() || starting) {
            stopObhod()
            return
        }
        val selected = StrategyProfiles.options.getOrNull(selectedStrategyIndex)
        if (selected?.id == StrategyProfiles.BYEBYEDPI_ID) {
            enableConfirmationCached = ByeByeDpiManager.hasCachedSelection(this)
            showEnableConfirmation = true
            pushUiState()
        } else {
            lifecycleScope.launch {
                val installed = withContext(Dispatchers.IO) {
                    NzapretManager.isModuleInstalled()
                }
                if (installed) {
                    requestVpnAndStart()
                } else {
                    showRootInstallConfirmation = true
                    pushUiState()
                }
            }
        }
    }

    private fun installTrustedRootModule() {
        autoSelectionStatus = "Установка nZAPRET…"
        pushUiState()
        lifecycleScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                NzapretManager.installTrustedModule(applicationContext)
            }
            autoSelectionStatus = outcome.message
            Toast.makeText(this@MainActivity, outcome.message, Toast.LENGTH_LONG).show()
            refreshState()
        }
    }

    private fun requestVpnAndStart() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        continueVpnAndStart()
    }

    private fun continueVpnAndStart() {
        val option = StrategyProfiles.options.getOrNull(selectedStrategyIndex)
        if (option?.id == StrategyProfiles.ROOT_ID) {
            startObhod()
            return
        }
        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent != null) {
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            startObhod()
        }
    }

    private fun startObhod() {
        val option = StrategyProfiles.options[selectedStrategyIndex]
        VpnPreferences.get(this).edit()
            .putString(VpnPreferences.SELECTED_PROFILE, option.id)
            .putBoolean(VpnPreferences.STARTING, true)
            .apply()
        starting = true
        pushUiState()
        AppLog.i("UI", "Запуск обхода: ${option.title}")
        ContextCompat.startForegroundService(this, Intent(this, ObhodVpnService::class.java).apply {
            action = ObhodVpnService.ACTION_START
            putExtra(ObhodVpnService.EXTRA_PROFILE, option.id)
        })
    }

    private fun stopObhod() {
        starting = false
        VpnPreferences.get(this).edit()
            .putBoolean(VpnPreferences.STARTING, false).apply()
        AppLog.i("UI", "Остановка обхода")
        ContextCompat.startForegroundService(
            this,
            Intent(this, ObhodVpnService::class.java).setAction(ObhodVpnService.ACTION_STOP)
        )
        refreshState()
    }

    companion object {
        private const val KEY_TACTIC_HELP_ACCEPTED = "tactic_help_accepted"
    }
}


/* Когда эта хуйня служила для реального котлин кода еще до 2.3 (до реворка интерфейса), она
содержала в себе 5к строк кода, потому что я весь интерфейс наебнул в один файл.

На момент 2.3 все с этим нормально (на удивление), но как фан факт на воспоминание */
