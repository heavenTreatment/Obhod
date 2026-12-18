package com.heaventreat.obhod.vpn.service
import com.heaventreat.obhod.vpn.VpnNetworkIdentity
import com.heaventreat.obhod.vpn.VpnPreferences

import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.system.OsConstants
import androidx.core.content.ContextCompat
import com.heaventreat.obhod.bridge.NativeBridge
import com.heaventreat.obhod.logging.AppLog
import com.heaventreat.obhod.network.NetworkCalibrator
import com.heaventreat.obhod.notification.ObhodNotifications
import com.heaventreat.obhod.proxy.NativeTelegramProxy
import com.heaventreat.obhod.proxy.TelegramProxyConfig
import com.heaventreat.obhod.root.NzapretManager
import com.heaventreat.obhod.strategy.ByeByeDpiManager
import com.heaventreat.obhod.strategy.StrategyProfiles
import java.io.File
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

class ObhodVpnService : VpnService() {
    companion object {
        const val ACTION_START = "com.heaventreat.obhod.vpn.START"
        const val ACTION_STOP = "com.heaventreat.obhod.vpn.STOP"
        const val ACTION_ROOT_RESELECT = "com.heaventreat.obhod.vpn.ROOT_RESELECT"
        const val ACTION_BYEBYEDPI_RESELECT = "com.heaventreat.obhod.vpn.BYEBYEDPI_RESELECT"
        const val ACTION_STATE_CHANGED = "com.heaventreat.obhod.vpn.STATE_CHANGED"
        const val EXTRA_PROFILE = "profile"
        private const val TAG = "ObhodVpnService"
        private const val NETWORK_REFRESH_DEBOUNCE_MS = 1500L
        private const val WATCHDOG_INTERVAL_MS = 10_000L
        private const val WATCHDOG_MAX_ENGINE_RESTARTS = 3
        private const val WATCHDOG_MAX_TUNNEL_RESTARTS = 3
    }

    @Volatile private var vpnInterface: ParcelFileDescriptor? = null
    @Volatile private var telegramProxyStarted = false
    @Volatile private var byedpiStarted = false
    @Volatile private var rootActive = false
    @Volatile private var starting = false
    @Volatile private var stopRequested = false
    @Volatile private var networkCallbackRegistered = false
    @Volatile private var networkRefreshQueued = false
    @Volatile private var configuredNetworkFingerprint = ""
    private var networkChangeGeneration = 0L
    private val vpnExecutor = Executors.newSingleThreadExecutor()
    private val watchdogExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "Obhod-watchdog").apply { isDaemon = true }
    }
    private val connectivity by lazy { getSystemService(ConnectivityManager::class.java) }
    private val networkIdentity by lazy { VpnNetworkIdentity(this, connectivity) }
    private val networkRefreshHandler by lazy { Handler(Looper.getMainLooper()) }
    private val networkRefreshRunnable = Runnable { processNetworkRefresh() }
    private val watchdogRunnable = Runnable { scheduleWatchdogCheck() }
    @Volatile private var watchdogActive = false
    @Volatile private var engineArguments: Array<String>? = null
    @Volatile private var tunnelConfigPath: String? = null
    private var engineRestartCount = 0
    private var tunnelRestartCount = 0
    private val byeDpiLogReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            val message = intent?.getStringExtra(ByeDpiEngineService.EXTRA_MESSAGE) ?: return
            val tag = "ByeDPI/" + intent.getStringExtra(ByeDpiEngineService.EXTRA_TAG).orEmpty()
            when (intent.getIntExtra(ByeDpiEngineService.EXTRA_PRIORITY, android.util.Log.INFO)) {
                android.util.Log.ERROR, android.util.Log.ASSERT -> AppLog.e(tag, message)
                android.util.Log.WARN -> AppLog.w(tag, message)
                android.util.Log.INFO -> AppLog.i(tag, message)
                else -> AppLog.d(tag, message)
            }
        }
    }
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = queueNetworkRefresh()
        override fun onLost(network: Network) = queueNetworkRefresh()
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) =
            queueNetworkRefresh()
        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) =
            queueNetworkRefresh()
    }

    override fun onCreate() {
        super.onCreate()
        ContextCompat.registerReceiver(
            this,
            byeDpiLogReceiver,
            IntentFilter(ByeDpiEngineService.ACTION_LOG),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        ObhodNotifications.createChannel(this)
    }

    override fun onStartCommand(intent: android.content.Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            if (vpnInterface != null || rootActive || starting) ensureForeground()
            return START_NOT_STICKY
        }
        if (intent.action == ACTION_STOP) {
            stopRequested = true
            starting = false
            vpnExecutor.execute {
                deactivateRootIfNeeded()
                shutdown()
                stopSelf()
            }
            return START_NOT_STICKY
        }
        if (intent.action == ACTION_ROOT_RESELECT) {
            if (!rootActive || starting) return START_NOT_STICKY
            starting = true
            ensureForeground()
            vpnExecutor.execute {
                try {
                    val result = NzapretManager.reselect(this, currentNetworkKey())
                    if (result.ok) AppLog.i(TAG, result.message)
                    else VpnPreferences.get(this).edit()
                        .putString(VpnPreferences.LAST_ERROR, result.message).apply()
                    sendBroadcast(android.content.Intent(ACTION_STATE_CHANGED).setPackage(packageName))
                } finally {
                    starting = false
                }
            }
            return START_NOT_STICKY
        }
        if (intent.action == ACTION_BYEBYEDPI_RESELECT) {
            if (currentProfile() != StrategyProfiles.BYEBYEDPI_ID || vpnInterface == null) {
                return START_NOT_STICKY
            }
            starting = true
            ObhodNotifications.markStarting(this)
            ensureForeground()
            vpnExecutor.execute {
                try {
                    val networkKey = currentNetworkKey()
                    AppLog.i(TAG, "Повторный авто-подбор ByeByeDPI для $networkKey")
                    unregisterNetworkCallback()
                    releaseNativeAndVpn()
                    val outcome = ByeByeDpiManager.reselect(
                        this,
                        networkKey,
                        isCancelled = { stopRequested }
                    ) { message ->
                        AppLog.i(TAG, message)
                    }
                    if (!outcome.ok) error(outcome.message)
                    AppLog.i(TAG, outcome.message)
                    configuredNetworkFingerprint = ""
                    startVpn(outcome.selection)
                } catch (error: Throwable) {
                    if (stopRequested) {
                        AppLog.i(TAG, "Повторный авто-подбор ByeByeDPI отменён")
                        shutdown()
                        stopSelf()
                        return@execute
                    }
                    AppLog.e(TAG, "Повторный авто-подбор ByeByeDPI не удался", error)
                    shutdown()
                    stopForeground(STOP_FOREGROUND_DETACH)
                    VpnPreferences.get(this).edit()
                        .putString(VpnPreferences.LAST_ERROR, "ByeByeDPI: не удалось подобрать стратегию")
                        .apply()
                    publishState(false, StrategyProfiles.BYEBYEDPI_ID)
                    stopSelf()
                } finally {
                    starting = false
                }
            }
            return START_NOT_STICKY
        }
        if (vpnInterface != null || starting || rootActive) {
            ensureForeground()
            return START_NOT_STICKY
        }

        val requestedProfile = intent.getStringExtra(EXTRA_PROFILE)
            ?: VpnPreferences.get(this)
                .getString(VpnPreferences.SELECTED_PROFILE, StrategyProfiles.DEFAULT_ID)
            ?: StrategyProfiles.DEFAULT_ID
        val profileId = if (StrategyProfiles.isValid(requestedProfile)) {
            StrategyProfiles.normalize(requestedProfile)
        } else {
            AppLog.w(TAG, "Неизвестный режим $requestedProfile; используется ByeByeDPI")
            StrategyProfiles.DEFAULT_ID
        }
        stopRequested = false
        ObhodNotifications.markStarting(this)
        ensureForeground()
        starting = true
        vpnExecutor.execute {
            try {
                if (profileId == StrategyProfiles.ROOT_ID) {
                    startRoot(profileId)
                } else {
                    val rootMode = NzapretManager.deactivate()
                    if (!rootMode.ok) {
                        VpnPreferences.get(this).edit()
                            .putString(VpnPreferences.LAST_ERROR, rootMode.message).apply()
                        shutdown()
                        stopSelf()
                    } else {
                        if (rootMode.message.isNotBlank()) AppLog.i(TAG, rootMode.message)
                        startVpn()
                    }
                }
            } finally {
                starting = false
            }
        }
        return START_NOT_STICKY
    }

    private fun ensureForeground() {
        val notification = ObhodNotifications.build(this)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    ObhodNotifications.NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(ObhodNotifications.NOTIFICATION_ID, notification)
            }
        }.onFailure { AppLog.w(TAG, "Не удалось обновить foreground-уведомление", it) }
    }

    private fun startRoot(profileId: String) {
        rootActive = true
        VpnPreferences.get(this).edit()
            .remove(VpnPreferences.LAST_ERROR)
            .apply()
        val networkKey = currentNetworkKey()
        AppLog.i(TAG, "Запуск режима Zapret Root через KernelSU-модуль nZAPRET ($networkKey)")
        val outcome = NzapretManager.activate(this, networkKey)
        if (!outcome.ok) {
            if (outcome.rebootRequired) AppLog.i(TAG, outcome.message)
            else AppLog.e(TAG, "nZAPRET не запустился: ${outcome.message}")
            rootActive = false
            shutdown()
            stopForeground(STOP_FOREGROUND_DETACH)
            VpnPreferences.get(this).edit()
                .putString(VpnPreferences.LAST_ERROR, outcome.message)
                .apply()
            publishState(false, profileId)
            stopSelf()
            return
        }
        AppLog.i(TAG, outcome.message)
        publishState(true, profileId)
        configuredNetworkFingerprint = currentUnderlyingNetworkFingerprint()
        registerNetworkCallback()
    }

    private fun deactivateRootIfNeeded() {
        rootActive = false
        val outcome = NzapretManager.deactivate()
        if (outcome.ok) AppLog.i(TAG, outcome.message)
        else AppLog.w(TAG, outcome.message)
    }

    private fun startVpn(selectionOverride: ByeByeDpiManager.Selection? = null) {
        VpnPreferences.get(this).edit()
            .putBoolean(VpnPreferences.STARTING, true).apply()
        val baseProfileId = StrategyProfiles.BYEBYEDPI_ID
        AppLog.i(TAG, "Запуск: ByeByeDPI")
        if (cancelStartIfRequested()) return
        try {
            NativeBridge.load()
            val network = underlyingNetwork()
            val networkKey = currentNetworkKey(network)
            val selection = selectionOverride ?: ByeByeDpiManager.select(
                this,
                networkKey,
                isCancelled = { stopRequested }
            ) { message ->
                AppLog.i(TAG, message)
            }
            if (cancelStartIfRequested()) return
            val calibration = NetworkCalibrator.resolve(this, networkKey, network)
            AppLog.i(
                TAG,
                "Калибровка сети: ${calibration.signal.storageValue}" +
                    if (calibration.fromCache) " (кэш)" else ""
            )
            AppLog.i(TAG, "DNS Discord/system-vs-DoH: ${calibration.dnsComparison.storageValue}")
            logNetworkDetails(calibration.networkDetails)
            AppLog.i(TAG, "ByeByeDPI CLI-стратегия: ${selection.winnerId}")
            if (cancelStartIfRequested()) return
            val engineArgs = ByeByeDpiManager.proxyArguments(selection)
            engineArguments = engineArgs
            ByeByeDpiManager.stopEngineService(this)
            if (cancelStartIfRequested()) return
            val ipv6Available = networkIdentity.hasUnderlyingIpv6Route()
            val mtu = underlyingMtu(ipv6Available)
            val resolverAddresses = network
                ?.let { connectivity.getLinkProperties(it)?.dnsServers }
                .orEmpty()
                .filter { ipv6Available || it !is Inet6Address }
                .ifEmpty {
                    listOf(InetAddress.getByName("1.1.1.1"), InetAddress.getByName("8.8.8.8"))
                }
            val vpnBuilder = Builder()
                .setSession("Obhod · ${StrategyProfiles.label(baseProfileId)}")
                .setMtu(mtu)
                .addAddress("198.18.0.1", 15)
                .addRoute("0.0.0.0", 0)
                .addDisallowedApplication(packageName)
            if (network != null) vpnBuilder.setUnderlyingNetworks(arrayOf(network))
            resolverAddresses.forEach { vpnBuilder.addDnsServer(it) }
            if (ipv6Available) {
                vpnBuilder
                    .allowFamily(OsConstants.AF_INET6)
                    .addAddress("fc00::1", 64)
                    .addRoute("::", 0)
            }
            AppLog.i(
                TAG,
                "IPv6 ${if (ipv6Available) "через VPN" else "в обход VPN"}, " +
                    "underlying network ${if (network != null) "привязана" else "не определена"}, TUN MTU $mtu"
            )
            val engineIntent = Intent(this, ByeDpiEngineService::class.java)
                .setAction(ByeDpiEngineService.ACTION_START)
                .putExtra(ByeDpiEngineService.EXTRA_ARGS, engineArgs)
                .putExtra(ByeDpiEngineService.EXTRA_FOREGROUND, true)
            ContextCompat.startForegroundService(this, engineIntent)
            byedpiStarted = true
            if (!waitForByeDpiSocket()) error("ByeByeDPI SOCKS5 не начал принимать соединения")
            vpnInterface = vpnBuilder
                .establish() ?: error("Android не создал VPN-интерфейс")

            val tunnelConfig = File(filesDir, "hev-socks5-tunnel.yml").apply {
                val ipv6Config = if (ipv6Available) "  ipv6: 'fc00::1'\n" else ""
                writeText(
                    """tunnel:
  name: tun0
  mtu: $mtu
  ipv4: 198.18.0.1
${ipv6Config}  icmp: 'off'
socks5:
  port: ${ByeByeDpiManager.SOCKS_PORT}
  address: 127.0.0.1
  udp: 'udp'
misc:
  connect-timeout: 10000
  tcp-read-write-timeout: 300000
  udp-read-write-timeout: 60000
"""
                )
            }
            tunnelConfigPath = tunnelConfig.absolutePath
            if (!NativeBridge.startTunnel(vpnInterface!!.fd, tunnelConfig.absolutePath)) {
                error("Не удалось запустить tun2socks")
            }
            if (!awaitTunnelRunning()) {
                error("Hev tun2socks завершился сразу после запуска")
            }
            AppLog.i(TAG, "Hev tun2socks передаёт TUN-трафик в ByeByeDPI SOCKS5")
            val telegramResult = NativeTelegramProxy.start(
                TelegramProxyConfig.HOST,
                TelegramProxyConfig.PORT,
                TelegramProxyConfig.getOrCreateSecret(this),
                cacheDir.absolutePath
            )
            if (telegramResult != 0) error("Не удалось запустить MTProxy ($telegramResult)")
            telegramProxyStarted = true
            AppLog.i(
                TAG,
                "TUN, SOCKS5 и MTProxy готовы: ${StrategyProfiles.label(baseProfileId)}"
            )
            publishState(true, baseProfileId)
            configuredNetworkFingerprint = currentUnderlyingNetworkFingerprint()
            registerNetworkCallback()
            engineRestartCount = 0
            tunnelRestartCount = 0
            watchdogActive = true
            networkRefreshHandler.removeCallbacks(watchdogRunnable)
            networkRefreshHandler.postDelayed(watchdogRunnable, WATCHDOG_INTERVAL_MS)
        } catch (error: Throwable) {
            if (stopRequested) {
                AppLog.i(TAG, "Запуск системного обхода отменён")
            } else {
                AppLog.e(TAG, "Не удалось запустить системный обход", error)
            }
            shutdown()
            publishState(false, StrategyProfiles.BYEBYEDPI_ID)
            stopSelf()
        }
    }

    private fun waitForByeDpiSocket(): Boolean {
        val deadline = System.currentTimeMillis() + 8_000L
        while (System.currentTimeMillis() < deadline && !stopRequested) {
            try {
                Socket().use { socket ->
                    socket.connect(
                        InetSocketAddress("127.0.0.1", ByeByeDpiManager.SOCKS_PORT),
                        250
                    )
                    socket.soTimeout = 500
                    val output = socket.getOutputStream()
                    output.write(byteArrayOf(5, 1, 0))
                    output.flush()
                    val input = socket.getInputStream()
                    return input.read() == 5 && input.read() == 0
                }
            } catch (_: Exception) {
                try {
                    Thread.sleep(80L)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return false
                }
            }
        }
        return false
    }

    private fun awaitTunnelRunning(): Boolean {
        val deadline = System.currentTimeMillis() + 1_500L
        val minimumStartupTime = System.currentTimeMillis() + 300L
        while (System.currentTimeMillis() < deadline) {
            if (!NativeBridge.isTunnelRunning()) return false
            if (System.currentTimeMillis() >= minimumStartupTime) return true
            try {
                Thread.sleep(50L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return false
            }
        }
        return NativeBridge.isTunnelRunning()
    }

    private fun cancelStartIfRequested(): Boolean {
        if (!stopRequested) return false
        AppLog.i(TAG, "Запуск системного обхода отменён")
        shutdown()
        stopSelf()
        return true
    }

    private fun shutdown() {
        watchdogActive = false
        starting = false
        networkRefreshHandler.removeCallbacks(watchdogRunnable)
        networkRefreshHandler.removeCallbacks(networkRefreshRunnable)
        networkRefreshQueued = false
        unregisterNetworkCallback()
        releaseNativeAndVpn()
        configuredNetworkFingerprint = ""
        stopForeground(STOP_FOREGROUND_DETACH)
        publishState(false, "")
    }

    private fun releaseNativeAndVpn() {
        if (telegramProxyStarted) {
            runCatching { NativeTelegramProxy.stop() }
                .onFailure { AppLog.w(TAG, "Не удалось остановить MTProxy", it) }
            telegramProxyStarted = false
        }
        if (NativeBridge.isLoaded()) {
            runCatching { NativeBridge.stopTunnel() }
                .onFailure { AppLog.w(TAG, "Не удалось остановить tun2socks", it) }
        }
        if (byedpiStarted) {
            runCatching { ByeByeDpiManager.stopEngineService(this) }
                .onFailure { AppLog.w(TAG, "Не удалось остановить ByeByeDPI", it) }
            byedpiStarted = false
        }
        engineArguments = null
        tunnelConfigPath = null
        runCatching { vpnInterface?.close() }
        vpnInterface = null
    }

    private fun scheduleWatchdogCheck() {
        if (!watchdogActive) return
        try {
            watchdogExecutor.execute {
                try {
                    if (stopRequested) return@execute
                    checkEngineHealth()
                } catch (error: Throwable) {
                    AppLog.e(TAG, "Не удалось проверить состояние движка", error)
                    failAndStop("ByeByeDPI: внутренняя ошибка проверки состояния")
                }
                if (watchdogActive) {
                    networkRefreshHandler.removeCallbacks(watchdogRunnable)
                    networkRefreshHandler.postDelayed(watchdogRunnable, WATCHDOG_INTERVAL_MS)
                }
            }
        } catch (_: RejectedExecutionException) {
            watchdogActive = false
        }
    }

    private fun checkEngineHealth() {
        if (!watchdogActive || stopRequested || starting || rootActive || vpnInterface == null) return
        if (!NativeBridge.isTunnelRunning()) {
            if (tunnelRestartCount >= WATCHDOG_MAX_TUNNEL_RESTARTS) {
                AppLog.e(TAG, "tun2socks перезапускался слишком часто")
                failAndStop("Hev tun2socks остановился и не восстановился")
                return
            }
            tunnelRestartCount++
            AppLog.w(TAG, "tun2socks остановился; перезапускаю")
            val descriptor = vpnInterface ?: return
            val configPath = tunnelConfigPath ?: return
            if (!NativeBridge.startTunnel(descriptor.fd, configPath)) {
                if (!stopRequested && watchdogActive) {
                    failAndStop("Hev tun2socks остановился и не восстановился")
                }
                return
            }
            val tunnelRunning = awaitTunnelRunning()
            if (stopRequested || !watchdogActive) {
                runCatching { NativeBridge.stopTunnel() }
                return
            }
            if (!tunnelRunning) {
                failAndStop("Hev tun2socks остановился и не восстановился")
                return
            }
        } else {
            tunnelRestartCount = 0
        }
        if (isByeDpiSocketAlive()) {
            engineRestartCount = 0
            return
        }
        if (!watchdogActive || stopRequested) return
        AppLog.w(TAG, "ByeByeDPI не отвечает; перезапускаю движок")
        if (!restartEngine() && !stopRequested && watchdogActive) {
            failAndStop("ByeByeDPI остановился и не восстановился")
        }
    }

    private fun restartEngine(): Boolean {
        val args = engineArguments ?: return false
        if (engineRestartCount >= WATCHDOG_MAX_ENGINE_RESTARTS) {
            AppLog.e(TAG, "Движок ByeByeDPI перезапускался слишком часто")
            return false
        }
        engineRestartCount++
        return try {
            ByeByeDpiManager.stopEngineService(this)
            byedpiStarted = false
            if (stopRequested || !watchdogActive) return false
            val intent = Intent(this, ByeDpiEngineService::class.java)
                .setAction(ByeDpiEngineService.ACTION_START)
                .putExtra(ByeDpiEngineService.EXTRA_ARGS, args)
                .putExtra(ByeDpiEngineService.EXTRA_FOREGROUND, true)
            ContextCompat.startForegroundService(this, intent)
            byedpiStarted = true
            if (stopRequested || !watchdogActive) {
                ByeByeDpiManager.stopEngineService(this)
                byedpiStarted = false
                return false
            }
            waitForByeDpiSocket()
        } catch (error: Throwable) {
            AppLog.e(TAG, "Не удалось перезапустить ByeByeDPI", error)
            false
        }
    }

    private fun isByeDpiSocketAlive(): Boolean {
        repeat(2) { attempt ->
            if (probeByeDpiSocket()) return true
            if (attempt == 0) {
                try {
                    Thread.sleep(250L)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return false
                }
            }
        }
        return false
    }

    private fun probeByeDpiSocket(): Boolean = runCatching {
        Socket().use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", ByeByeDpiManager.SOCKS_PORT), 400)
            socket.soTimeout = 600
            val output = socket.getOutputStream()
            output.write(byteArrayOf(5, 1, 0))
            output.flush()
            val input = socket.getInputStream()
            input.read() == 5 && input.read() == 0
        }
    }.getOrDefault(false)

    private fun failAndStop(message: String) {
        AppLog.e(TAG, message)
        VpnPreferences.get(this).edit()
            .putString(VpnPreferences.LAST_ERROR, message)
            .apply()
        shutdown()
        stopSelf()
    }

    private fun currentProfile(): String =
        StrategyProfiles.normalize(
            VpnPreferences.get(this).getString(VpnPreferences.SELECTED_PROFILE, "") ?: ""
        )

    private fun currentNetworkKey(network: Network? = underlyingNetwork()): String =
        networkIdentity.currentNetworkKey(network)

    private fun underlyingNetwork(): Network? = networkIdentity.underlyingNetwork()

    private fun logNetworkDetails(details: NetworkCalibrator.NetworkDetails) {
        val privateDns = details.privateDnsActive?.let { if (it) "active" else "inactive" }
            ?: "unknown"
        val ipv6Only = details.ipv6Only?.let { if (it) "yes" else "no" } ?: "unknown"
        AppLog.i(TAG, "Network diagnostics: Private DNS=$privateDns, IPv6-only=$ipv6Only")
    }

    @Synchronized
    private fun queueNetworkRefresh() {
        networkChangeGeneration++
        networkRefreshHandler.removeCallbacks(networkRefreshRunnable)
        networkRefreshHandler.postDelayed(
            networkRefreshRunnable,
            NETWORK_REFRESH_DEBOUNCE_MS
        )
    }

    private fun processNetworkRefresh() {
        try {
            vpnExecutor.execute {
                if (networkRefreshQueued) return@execute
                networkRefreshQueued = true
                try {
                    repeat(3) {
                        if (stopRequested) return@execute
                        val generation = synchronized(this) { networkChangeGeneration }
                        refreshUnderlyingNetwork()
                        synchronized(this) {
                            if (generation == networkChangeGeneration) {
                                networkRefreshQueued = false
                                return@execute
                            }
                        }
                    }
                    synchronized(this) { networkRefreshQueued = false }
                } catch (error: Throwable) {
                    AppLog.e(TAG, "Не удалось обновить сеть", error)
                    shutdown()
                    stopSelf()
                    synchronized(this) { networkRefreshQueued = false }
                }
            }
        } catch (error: RejectedExecutionException) {
            networkRefreshQueued = false
            AppLog.w(TAG, "Сетевое событие после остановки сервиса проигнорировано", error)
        }
    }

    private fun refreshUnderlyingNetwork() {
        if (rootActive) {
            val fingerprint = currentUnderlyingNetworkFingerprint()
            if (fingerprint == configuredNetworkFingerprint) return
            configuredNetworkFingerprint = fingerprint
            val networkKey = currentNetworkKey()
            AppLog.i(TAG, "Сеть изменилась; перезапускаю nZAPRET для $networkKey")
            val outcome = NzapretManager.reselect(this, networkKey)
            if (outcome.ok) AppLog.i(TAG, outcome.message)
            else AppLog.w(TAG, outcome.message)
            return
        }
        if (stopRequested || vpnInterface == null) return
        val fingerprint = currentUnderlyingNetworkFingerprint()
        if (fingerprint == configuredNetworkFingerprint) return
        configuredNetworkFingerprint = fingerprint

        val network = underlyingNetwork()
        val networkKey = currentNetworkKey(network)
        val storedProfile = currentProfile().ifBlank {
            VpnPreferences.get(this)
                .getString(VpnPreferences.SELECTED_PROFILE, StrategyProfiles.DEFAULT_ID)
                ?: StrategyProfiles.DEFAULT_ID
        }
        val profileId = if (StrategyProfiles.isValid(storedProfile)) {
            StrategyProfiles.normalize(storedProfile)
        } else {
            StrategyProfiles.DEFAULT_ID
        }
        AppLog.i(TAG, "Сеть изменилась; обновляю ByeByeDPI для $networkKey")
        releaseNativeAndVpn()
        starting = true
        try {
            startVpn()
        } finally {
            starting = false
        }
    }

    private fun currentUnderlyingNetworkFingerprint(): String =
        networkIdentity.currentFingerprint()

    private fun underlyingMtu(ipv6Enabled: Boolean): Int =
        networkIdentity.underlyingMtu(ipv6Enabled)

    private fun registerNetworkCallback() {
        if (networkCallbackRegistered) return
        runCatching {
            connectivity.registerDefaultNetworkCallback(networkCallback)
            networkCallbackRegistered = true
        }.onFailure { AppLog.w(TAG, "Не удалось подписаться на события сети", it) }
    }

    private fun unregisterNetworkCallback() {
        if (!networkCallbackRegistered) return
        runCatching { connectivity.unregisterNetworkCallback(networkCallback) }
            .onFailure { AppLog.w(TAG, "Не удалось отписаться от событий сети", it) }
        networkCallbackRegistered = false
    }

    private fun publishState(running: Boolean, profileId: String) {
        val prefs = VpnPreferences.get(this)
        val wasRunning = prefs.getBoolean(VpnPreferences.RUNNING, false)
        prefs.edit()
            .putBoolean(VpnPreferences.RUNNING, running)
            .putBoolean(VpnPreferences.STARTING, false)
            .putString(VpnPreferences.PROFILE, profileId)
            .apply()
        ObhodNotifications.refresh(this)
        if (wasRunning != running) {
            if (running) AppLog.i("VPN", "Системный обход включён: ${StrategyProfiles.label(profileId)}")
            else AppLog.i("VPN", "Системный обход выключен")
        }
        sendBroadcast(android.content.Intent(ACTION_STATE_CHANGED).setPackage(packageName))
    }

    override fun onDestroy() {
        stopRequested = true
        watchdogActive = false
        runCatching { unregisterReceiver(byeDpiLogReceiver) }
        shutdown()
        vpnExecutor.shutdownNow()
        watchdogExecutor.shutdownNow()
        super.onDestroy()
    }

    override fun onRevoke() {
        stopRequested = true
        runCatching {
            vpnExecutor.execute {
                deactivateRootIfNeeded()
                shutdown()
                stopSelf()
            }
        }.onFailure { AppLog.w(TAG, "Не удалось обработать отзыв VPN", it) }
    }
}
