package com.heaventreat.obhod.vpn.service

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.heaventreat.obhod.logging.AppLog
import com.heaventreat.obhod.notification.ObhodNotifications
import com.heaventreat.obhod.proxy.ByeDpiEngine
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

class ByeDpiEngineService : Service() {
    companion object {
        const val ACTION_START = "com.heaventreat.obhod.byedpi.START"
        const val ACTION_STOP = "com.heaventreat.obhod.byedpi.STOP"
        const val ACTION_LOG = "com.heaventreat.obhod.byedpi.LOG"
        const val EXTRA_ARGS = "args"
        const val EXTRA_FOREGROUND = "foreground"
        const val EXTRA_PRIORITY = "priority"
        const val EXTRA_TAG = "tag"
        const val EXTRA_MESSAGE = "message"
        private const val TAG = "ByeDpiEngine"
        private const val START_JOIN_TIMEOUT_MS = 100L
        private const val STOP_JOIN_TIMEOUT_MS = 2_500L
    }

    private val control = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "ByeDPI-control").apply { isDaemon = true }
    }

    private val workerLock = Any()
    @Volatile private var stopping = false
    @Volatile private var destroyed = false
    @Volatile private var worker: Thread? = null
    private var pendingStarts = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val args = intent.getStringArrayExtra(EXTRA_ARGS)
                if (intent.getBooleanExtra(EXTRA_FOREGROUND, false)) enterForeground()
                synchronized(workerLock) { pendingStarts++ }
                if (!postControl { startEngine(args, startId) }) {
                    synchronized(workerLock) { pendingStarts-- }
                    stopSelfResult(startId)
                }
            }
            ACTION_STOP -> {
                if (!postControl { stopEngine(startId) }) stopSelfResult(startId)
            }
            else -> stopSelfResult(startId)
        }
        return START_NOT_STICKY
    }

    private fun postControl(task: () -> Unit): Boolean = try {
        control.execute(task)
        true
    } catch (_: RejectedExecutionException) {
        false
    }

    private fun startEngine(args: Array<String>?, startId: Int) {
        synchronized(workerLock) {
            if (pendingStarts > 0) pendingStarts--
        }
        val current = worker
        if (current != null && current.isAlive) {
            try {
                current.join(START_JOIN_TIMEOUT_MS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return
            }
            if (current.isAlive) return
        }
        if (args.isNullOrEmpty()) {
            AppLog.e(TAG, "ByeByeDPI engine received an empty argument list")
            if (synchronized(workerLock) { pendingStarts == 0 }) clearForeground()
            stopSelfResult(startId)
            return
        }
        if (destroyed) {
            stopSelfResult(startId)
            return
        }
        stopping = false
        ByeDpiEngine.setLogSink { priority, tag, message ->
            sendBroadcast(
                Intent(ACTION_LOG)
                    .setPackage(packageName)
                    .putExtra(EXTRA_PRIORITY, priority)
                    .putExtra(EXTRA_TAG, tag)
                    .putExtra(EXTRA_MESSAGE, message)
            )
        }
        val thread = Thread({
            val result = try {
                ByeDpiEngine.startProxy(args)
            } catch (error: Throwable) {
                AppLog.e(TAG, "ByeByeDPI native engine crashed", error)
                -1
            }
            AppLog.i(TAG, "ByeByeDPI proxy exited with code $result")
            val shouldStop = synchronized(workerLock) {
                worker = null
                !destroyed && !stopping && pendingStarts == 0
            }
            if (shouldStop) {
                clearForeground()
                stopSelf()
            }
        }, "ByeDPI-proxy").apply { isDaemon = true }
        synchronized(workerLock) {
            if (destroyed) {
                ByeDpiEngine.setLogSink(null)
                stopSelfResult(startId)
                return
            }
            worker = thread
            thread.start()
        }
    }

    private fun stopEngine(startId: Int) {
        if (stopping) {
            stopSelfResult(startId)
            return
        }
        stopping = true
        if (synchronized(workerLock) { pendingStarts == 0 }) clearForeground()
        val runningWorker = worker
        if (runningWorker == null) {
            stopSelfResult(startId)
            return
        }
        runCatching { ByeDpiEngine.stopProxy() }
            .onFailure { AppLog.w(TAG, "Failed to signal ByeByeDPI shutdown", it) }
        try {
            runningWorker.join(STOP_JOIN_TIMEOUT_MS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        if (runningWorker.isAlive) {
            AppLog.w(TAG, "ByeByeDPI не остановился за $STOP_JOIN_TIMEOUT_MS мс, повторяю сигнал")
            runCatching { ByeDpiEngine.stopProxy() }
                .onFailure { AppLog.w(TAG, "Повторный сигнал остановки не отправлен", it) }
            try {
                runningWorker.join(STOP_JOIN_TIMEOUT_MS * 2)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        if (runningWorker.isAlive) {
            AppLog.e(TAG, "ByeByeDPI не завершился после повторного сигнала")
        }
        synchronized(workerLock) { worker = null }
        stopSelfResult(startId)
    }

    private fun enterForeground() {
        ObhodNotifications.createChannel(this)
        val notification = ObhodNotifications.buildEngine(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                ObhodNotifications.ENGINE_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(ObhodNotifications.ENGINE_NOTIFICATION_ID, notification)
        }
    }

    private fun clearForeground() {
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
    }

    override fun onDestroy() {
        clearForeground()
        runCatching { ByeDpiEngine.setLogSink(null) }
        synchronized(workerLock) {
            destroyed = true
            if (!stopping && worker?.isAlive == true) {
                stopping = true
                runCatching { ByeDpiEngine.stopProxy() }
            }
        }
        control.shutdownNow()
        super.onDestroy()
    }
}
