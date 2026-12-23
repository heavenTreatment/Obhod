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
import java.util.concurrent.atomic.AtomicInteger

// foreground service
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
        private const val STOP_JOIN_TIMEOUT_MS = 2_000L
        private const val STOP_ATTEMPTS = 2
    }

    private data class PendingStart(val args: Array<String>, val startId: Int)

    private val control = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "ByeDPI-control").apply { isDaemon = true }
    }

    @Volatile
    private var destroyed = false

    @Volatile
    private var latestStartId = 0
    private val pendingStartRequests = AtomicInteger(0)
    private var worker: Thread? = null
    private var pendingStart: PendingStart? = null
    private var workerGeneration = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        when (intent?.action) {
            ACTION_START -> {
                val args = intent.getStringArrayExtra(EXTRA_ARGS)
                if (intent.getBooleanExtra(EXTRA_FOREGROUND, false)) enterForeground()
                pendingStartRequests.incrementAndGet()
                if (!postControl { startEngine(args, startId) }) {
                    pendingStartRequests.decrementAndGet()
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

    // all engine operation in one flow
    //
    // yeah that's kinda weird idea but that's working though
    private fun postControl(task: () -> Unit): Boolean = try {
        control.execute(task)
        true
    } catch (_: RejectedExecutionException) {
        false
    }

    private fun startEngine(args: Array<String>?, startId: Int, counted: Boolean = true) {
        if (counted) pendingStartRequests.decrementAndGet()
        if (destroyed) {
            stopSelfResult(startId)
            return
        }
        if (args.isNullOrEmpty()) {
            AppLog.e(TAG, "ByeByeDPI engine received an empty argument list")
            if (worker == null && !hasPendingStart()) {
                if (stopSelfResult(latestStartId)) clearForeground()
            }
            return
        }
        val current = worker
        if (current != null) {
            if (current.isAlive && !stopWorker(current)) {
                pendingStart = PendingStart(args, startId)
                AppLog.w(TAG, "ByeByeDPI engine is busy; start queued")
                return
            }
            worker = null
            workerGeneration++
        }
        pendingStart = null
        val generation = ++workerGeneration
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
            postControl { handleWorkerExit(generation, result) }
        }, "ByeDPI-proxy").apply { isDaemon = true }
        worker = thread
        thread.start()
    }

    private fun handleWorkerExit(generation: Long, result: Int) {
        if (generation != workerGeneration) return
        worker = null
        AppLog.i(TAG, "ByeByeDPI proxy exited with code $result")
        if (destroyed) return
        val queued = pendingStart
        if (queued != null) {
            pendingStart = null
            startEngine(queued.args, queued.startId, counted = false)
            return
        }
        if (!hasPendingStart() && stopSelfResult(latestStartId)) clearForeground()
    }

    private fun hasPendingStart(): Boolean =
        pendingStartRequests.get() > 0 || pendingStart != null

    private fun stopEngine(startId: Int) {
        pendingStart = null
        val current = worker
        if (current == null) {
            if (!hasPendingStart() && stopSelfResult(startId)) clearForeground()
            return
        }
        val stopped = stopWorker(current)
        if (stopped) {
            worker = null
            workerGeneration++
            if (!hasPendingStart() && stopSelfResult(startId)) clearForeground()
        } else {
            AppLog.e(TAG, "ByeByeDPI worker is still running after stop timeout")
        }
    }

    private fun stopWorker(thread: Thread): Boolean {
        repeat(STOP_ATTEMPTS) { attempt ->
            if (!thread.isAlive) return true
            val status = runCatching { ByeDpiEngine.stopProxy() }
                .onFailure { AppLog.w(TAG, "Failed to signal ByeByeDPI shutdown", it) }
                .getOrElse { -1 }
            if (status != 0) {
                AppLog.w(TAG, "ByeByeDPI stop attempt ${attempt + 1} returned $status")
            }
            try {
                thread.join(STOP_JOIN_TIMEOUT_MS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return !thread.isAlive
            }
            if (!thread.isAlive) return true
        }
        return !thread.isAlive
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
        destroyed = true
        clearForeground()
        runCatching { ByeDpiEngine.setLogSink(null) }
        if (!postControl {
                pendingStart = null
                val current = worker
                if (current != null) {
                    if (stopWorker(current)) worker = null
                    workerGeneration++
                }
            }
        ) {
            Thread { runCatching { ByeDpiEngine.stopProxy() } }.apply {
                isDaemon = true
                start()
            }
        }
        control.shutdown()
        super.onDestroy()
    }
}
