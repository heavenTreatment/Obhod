package com.heaventreat.obhod.strategy

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import com.heaventreat.obhod.diagnostics.ActivityDiagnosticReport
import com.heaventreat.obhod.logging.AppLog
import com.heaventreat.obhod.vpn.VpnPreferences
import com.heaventreat.obhod.vpn.service.ByeDpiEngineService
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject

private typealias Candidate = AutoStrategyProbe.Candidate
private typealias Config = AutoStrategyProbe.Config

// stratagy picker and caching
internal object ByeByeDpiManager {
    private const val TAG = "ByeByeDPI"
    private const val PREFIX = "byebye_auto_"
    private const val LAST_KEY = "byebye_auto_last"
    private const val PROGRESS_KEY = "byebye_auto_progress"
    private const val PROGRESS_STATE_KEY = "byebye_auto_progress_state"
    private const val CACHE_TTL_MS = 12 * 60 * 60 * 1000L
    private const val DEAD_SITE_AFTER_CANDIDATES = 8
    internal const val SOCKS_PORT = 10800

    @Volatile
    private var probeRunActive = false
    private var probeEngineRunning = false
    private var activeProbePort = 0

    enum class OutcomeKind(val rank: Int) {
        FAILED(0),
        PARTIAL(1),
        GOOD(2)
    }

    data class CandidateEvaluation(
        val id: String,
        val cost: Int,
        val passed: Int,
        val total: Int,
        val rescued: Int,
        val preserved: Int,
        val degraded: Int,
        val latencyMs: Long,
        val kind: OutcomeKind,
        val arguments: List<String>
    ) {
        fun isBetterThan(other: CandidateEvaluation): Boolean {
            if (kind.rank != other.kind.rank) return kind.rank > other.kind.rank
            val selfRescuedAny = if (rescued > 0) 1 else 0
            val otherRescuedAny = if (other.rescued > 0) 1 else 0
            if (selfRescuedAny != otherRescuedAny) return selfRescuedAny > otherRescuedAny
            if (passed != other.passed) return passed > other.passed
            if (degraded != other.degraded) return degraded < other.degraded
            if (rescued != other.rescued) return rescued > other.rescued
            if (latencyMs != other.latencyMs) return latencyMs < other.latencyMs
            return cost < other.cost
        }
    }

    data class Outcome(
        val ok: Boolean,
        val message: String,
        val selection: Selection? = null
    )

    data class Progress(
        val totalCandidates: Int,
        val successfulCandidates: Int,
        val failedCandidates: Int,
        val currentCandidate: String?,
        val currentProgress: Float = 0f,
        val isRunning: Boolean
    ) {
        val total: Int get() = totalCandidates.coerceAtLeast(0)
        val successful: Int get() = successfulCandidates.coerceIn(0, total)
        val failed: Int get() = failedCandidates.coerceIn(0, total - successful)
        val checked: Int get() = successful + failed
        val active: Int get() = if (isRunning && currentCandidate != null && checked < total) 1 else 0
        val pending: Int get() = (total - checked - active).coerceAtLeast(0)
        val fraction: Float
            get() = if (total == 0) 0f else
                (checked + if (active == 1) currentProgress.coerceIn(0f, 1f) else 0f) / total
        val successPercent: Int get() = if (checked == 0) 0 else successful * 100 / checked
        val failurePercent: Int get() = if (checked == 0) 0 else failed * 100 / checked
    }

    internal fun requiredSites(availableSites: Int): Int {
        if (availableSites <= 0) return 0
        val quorum = (availableSites * 2 + 2) / 3
        return quorum.coerceAtLeast(minOf(2, availableSites)).coerceAtMost(availableSites)
    }

    internal fun classifyOutcome(
        passed: Int,
        required: Int,
        degraded: Int
    ): OutcomeKind = when {
        passed <= 0 -> OutcomeKind.FAILED
        degraded == 0 && passed >= required -> OutcomeKind.GOOD

        else -> OutcomeKind.PARTIAL
    }

    internal fun shouldStopEarly(fullAnalysis: Boolean, kind: OutcomeKind): Boolean =
        !fullAnalysis && kind == OutcomeKind.GOOD

    internal fun shouldRecoverInterruptedProbe(
        persistedRunning: Boolean,
        activeInProcess: Boolean
    ): Boolean =
        persistedRunning && !activeInProcess

    data class Selection(
        val version: Int,
        val networkKey: String,
        val winnerId: String,
        val score: Int,
        val total: Int,
        val selectedAt: Long,
        val arguments: List<String>,
        val scores: Map<String, Int>
    )

    fun status(context: Context): String {
        val store = prefs(context)
        store.getString(PROGRESS_KEY, "").orEmpty().takeIf(String::isNotBlank)?.let { return it }
        val config = runCatching { AutoStrategyProbe.loadConfig(context) }.getOrNull()
            ?: return "Авто-подбор ещё не выполнялся"
        val result = store.getString(LAST_KEY, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
            ?: return "Авто-подбор ещё не выполнялся"
        if (result.optInt("version", -1) != config.version) {
            return "Авто-подбор ещё не выполнялся для этой версии списка"
        }
        val scores = result.optJSONObject("scores") ?: return "Авто-подбор ещё не выполнялся"
        val total = result.optInt("total", 1).coerceAtLeast(1)
        val winner = result.optString("winnerId")
        val time = SimpleDateFormat("dd.MM HH:mm", Locale.ROOT).format(Date(result.optLong("selectedAt")))
        return if (winner.isBlank()) {
            "Рабочая стратегия не найдена · ${scores.length()}/${config.candidates.size} проверено · $time"
        } else {
            "ByeByeDPI: $winner · ${result.optInt("score")}/$total сайтов · $time"
        }
    }

    fun progress(context: Context): Progress? {
        val store = prefs(context)
        store.getString(PROGRESS_STATE_KEY, null)?.let { raw ->
            parseProgress(raw)?.takeIf { it.isRunning }?.let { return it }
        }

        val config = runCatching { AutoStrategyProbe.loadConfig(context) }.getOrNull() ?: return null
        val result = store.getString(LAST_KEY, null)?.let {
            runCatching { JSONObject(it) }.getOrNull()
        } ?: return null
        if (result.optInt("version", -1) != config.version) return null

        val scores = result.optJSONObject("scores") ?: return null
        val checked = scores.length()
        if (checked == 0) return null
        val outcomes = result.optJSONObject("outcomes")
        val totalSites = result.optInt("total", config.sites.size)
        val required = requiredSites(totalSites)
        val successful = if (outcomes != null) {
            outcomes.keys().asSequence().count { outcomes.optString(it) == OutcomeKind.GOOD.name }
        } else {
            scores.keys().asSequence().count { scores.optInt(it) >= required && required > 0 }
        }
        return Progress(
            totalCandidates = config.candidates.size,
            successfulCandidates = successful,
            failedCandidates = (checked - successful).coerceAtLeast(0),
            currentCandidate = null,
            isRunning = false
        )
    }

    fun recoverInterruptedProbe(context: Context) {
        val store = prefs(context)
        val raw = store.getString(PROGRESS_STATE_KEY, null) ?: return
        val wasRunning = parseProgress(raw)?.isRunning == true
        if (!shouldRecoverInterruptedProbe(wasRunning, probeRunActive)) return

        AppLog.w(TAG, "Обнаружен незавершённый подбор; сбрасываю сохранённое состояние")
        store.edit()
            .remove(PROGRESS_STATE_KEY)
            .putString(PROGRESS_KEY, "Авто-подбор прерван. Включите обход, чтобы запустить его заново.")
            .apply()
        VpnPreferences.get(context).edit()
            .putBoolean(VpnPreferences.RUNNING, false)
            .putBoolean(VpnPreferences.STARTING, false)
            .putString(VpnPreferences.PROFILE, "")
            .apply()
        runCatching {
            context.startService(
                Intent(context, ByeDpiEngineService::class.java)
                    .setAction(ByeDpiEngineService.ACTION_STOP)
            )
        }.onFailure { AppLog.w(TAG, "Не удалось остановить оставшийся ByeByeDPI", it) }
    }

    fun clear(context: Context) {
        val store = prefs(context)
        store.edit().apply {
            store.all.keys.filter { it.startsWith(PREFIX) }.forEach(::remove)
        }.apply()
    }

    // returns cached strategy
    fun select(
        context: Context,
        networkKey: String,
        isCancelled: () -> Boolean = { false },
        onProgress: (String) -> Unit = {}
    ): Selection {
        val config = AutoStrategyProbe.loadConfig(context)
        val fullAnalysis = prefs(context).getBoolean(VpnPreferences.BYEBYEDPI_FULL_ANALYSIS, false)
        if (!fullAnalysis) {
            cached(context, networkKey, config.version)?.let {
                report(context, onProgress, "ByeByeDPI: применяю сохранённую стратегию ${it.winnerId}")
                return it
            }
        }
        return runProbes(context, networkKey, config, fullAnalysis, isCancelled, onProgress)
            ?: error("ByeByeDPI: стратегии не прошли проверку на тестовых сайтах")
    }

    // Quick access to strategy of last pick without turning on
    // strategy engine
    fun quickSelection(context: Context, networkKey: String): Selection? {
        val version = runCatching { AutoStrategyProbe.loadConfig(context).version }
            .getOrNull() ?: return null
        return cached(context, networkKey, version)
            ?: prefs(context).getString(LAST_KEY, null)
                ?.let(::parse)
                ?.takeIf { it.version == version }
    }

    fun hasCachedSelection(context: Context): Boolean {
        val config = runCatching { AutoStrategyProbe.loadConfig(context) }.getOrNull() ?: return false
        val raw = prefs(context).getString(LAST_KEY, null) ?: return false
        val selection = parse(raw) ?: return false
        return selection.version == config.version &&
                System.currentTimeMillis() - selection.selectedAt <= CACHE_TTL_MS
    }

    fun proxyArguments(selection: Selection, port: Int = SOCKS_PORT): Array<String> =
        (listOf("byedpi", "--ip", "127.0.0.1", "--port", port.toString()) + selection.arguments).toTypedArray()

    fun stopEngineService(context: Context, port: Int = SOCKS_PORT) {
        runCatching {
            context.startService(
                Intent(context, ByeDpiEngineService::class.java)
                    .setAction(ByeDpiEngineService.ACTION_STOP)
            )
        }.onFailure { AppLog.w(TAG, "Не удалось отправить команду остановки движка", it) }
        if (port > 0) awaitPortClosed(port, 8_000L)
    }

    // fucking erase it when pressed erase (kiss or whatever)
    fun reselect(
        context: Context,
        networkKey: String,
        isCancelled: () -> Boolean = { false },
        onProgress: (String) -> Unit = {}
    ): Outcome {
        clear(context)
        return try {
            val selection = select(context, networkKey, isCancelled, onProgress)
            Outcome(
                true,
                "ByeByeDPI: выбрана ${selection.winnerId} (${selection.score}/${selection.total})",
                selection
            )
        } catch (error: Exception) {
            Outcome(false, error.message ?: "ByeByeDPI: не удалось подобрать стратегию")
        }
    }


    private fun runProbes(
        context: Context,
        networkKey: String,
        config: Config,
        fullAnalysis: Boolean,
        isCancelled: () -> Boolean,
        onProgress: (String) -> Unit
    ): Selection? {
        stopEngineService(context)
        val executor = Executors.newFixedThreadPool(config.concurrency.coerceIn(1, 8)) { runnable ->
            Thread(runnable, "byedpi-probe").apply { isDaemon = true }
        }
        val network = context.getSystemService(ConnectivityManager::class.java)
            ?.let(ActivityDiagnosticReport::underlyingNetwork)
        val dnsCache = ConcurrentHashMap<String, List<InetAddress>>()

        probeRunActive = true
        try {
            report(
                context,
                onProgress,
                "ByeByeDPI: замеряю базовую доступность ${config.sites.size} сайтов…"
            )
            val baselineReport = AutoStrategyProbe.checkSites(
                port = null,
                config = config,
                executor = executor,
                network = network,
                dnsCache = dnsCache,
                isCancelled = isCancelled
            )
            if (isCancelled()) return null
            val baselineStates = BooleanArray(config.sites.size) { index ->
                baselineReport.siteResults[index]?.passed == true
            }
            val baselinePassedCount = baselineStates.count { it }
            AppLog.i(TAG, "Базовая доступность без обхода: $baselinePassedCount/${config.sites.size}")

            val scores = LinkedHashMap<String, Int>()
            val outcomes = LinkedHashMap<String, OutcomeKind>()
            val everPassed = BooleanArray(config.sites.size)
            val failStreak = IntArray(config.sites.size)
            var best: CandidateEvaluation? = null

            for ((index, candidate) in config.candidates.withIndex()) {
                if (isCancelled()) return null
                val activeIndices = if (fullAnalysis) {
                    config.sites.indices.toList()
                } else {
                    config.sites.indices.filter { siteIdx ->
                        baselineStates[siteIdx] ||
                                everPassed[siteIdx] ||
                                failStreak[siteIdx] < DEAD_SITE_AFTER_CANDIDATES
                    }
                }
                val effectiveActive = activeIndices.ifEmpty { config.sites.indices.toList() }
                val required = requiredSites(effectiveActive.size)
                val baselineBlockedActive = effectiveActive.count { !baselineStates[it] }

                saveProgress(context, config.candidates.size, outcomes, candidate.id, 0f)
                report(
                    context,
                    onProgress,
                    "ByeByeDPI: ${index + 1}/${config.candidates.size} ${candidate.id}"
                )

                val probeReport = probeCandidate(
                    context = context,
                    candidate = candidate,
                    config = config,
                    executor = executor,
                    activeIndices = effectiveActive,
                    baselineStates = baselineStates,
                    requiredSites = required,
                    bestPassedSoFar = best?.passed ?: 0,
                    earlyStop = !fullAnalysis,
                    network = network,
                    dnsCache = dnsCache,
                    isCancelled = isCancelled
                ) { candidateProgress ->
                    saveProgress(
                        context,
                        config.candidates.size,
                        outcomes,
                        candidate.id,
                        candidateProgress
                    )
                }

                var rescued = 0
                var preserved = 0
                var degraded = 0
                for (siteIdx in config.sites.indices) {
                    val siteResult = probeReport.siteResults[siteIdx]
                    val passedSite = siteResult?.passed == true
                    val wasBaseline = baselineStates[siteIdx]
                    if (siteResult != null) {
                        if (passedSite) {
                            everPassed[siteIdx] = true
                            failStreak[siteIdx] = 0
                            if (wasBaseline) preserved++ else rescued++
                        } else {
                            failStreak[siteIdx]++
                            if (wasBaseline) degraded++
                        }
                    } else if (wasBaseline) { // that's fucking important. why? nocha business
                    }
                }

                val kind = classifyOutcome(
                    passed = probeReport.passedCount,
                    required = required,
                    degraded = degraded
                )
                val evaluation = CandidateEvaluation(
                    id = candidate.id,
                    cost = candidate.cost,
                    passed = probeReport.passedCount,
                    total = config.sites.size,
                    rescued = rescued,
                    preserved = preserved,
                    degraded = degraded,
                    latencyMs = probeReport.latencyMs,
                    kind = kind,
                    arguments = candidate.arguments
                )

                scores[candidate.id] = evaluation.passed
                outcomes[candidate.id] = kind
                saveProgress(context, config.candidates.size, outcomes, null, 0f)

                if (best == null || evaluation.isBetterThan(best)) {
                    best = evaluation
                }

                report(
                    context,
                    onProgress,
                    "ByeByeDPI: ${candidate.id} — ${evaluation.passed}/${config.sites.size} " +
                            "(проверено ${effectiveActive.size}, результат $kind; " +
                            "спасено $rescued, потерь $degraded)"
                )
                if (shouldStopEarly(fullAnalysis, kind)) break
            }

            val chosen = best?.takeIf { it.kind == OutcomeKind.GOOD } ?: run {
                saveResult(context, config.version, networkKey, config.sites.size, scores, outcomes)
                return null
            }
            val selection = Selection(
                version = config.version,
                networkKey = networkKey,
                winnerId = chosen.id,
                score = chosen.passed,
                total = config.sites.size,
                selectedAt = System.currentTimeMillis(),
                arguments = chosen.arguments,
                scores = scores
            )
            save(context, selection, outcomes)
            report(
                context,
                onProgress,
                "ByeByeDPI: выбрана ${chosen.id} (${chosen.passed}/${config.sites.size} сайтов)"
            )
            return selection
        } finally {
            executor.shutdownNow()
            prefs(context).edit()
                .remove(PROGRESS_KEY)
                .remove(PROGRESS_STATE_KEY)
                .apply()
            probeRunActive = false
        }
    }

    private fun probeCandidate(
        context: Context,
        candidate: Candidate,
        config: Config,
        executor: java.util.concurrent.ExecutorService,
        activeIndices: List<Int>,
        baselineStates: BooleanArray,
        requiredSites: Int,
        bestPassedSoFar: Int,
        earlyStop: Boolean,
        network: Network?,
        dnsCache: ConcurrentHashMap<String, List<InetAddress>>,
        isCancelled: () -> Boolean,
        onProgress: (Float) -> Unit
    ): AutoStrategyProbe.ProbeReport {
        stopEngine(context)
        val port = freePort()
        val args = listOf("byedpi", "--ip", "127.0.0.1", "--port", port.toString()) + candidate.probeArguments
        val intent = Intent(context, ByeDpiEngineService::class.java)
            .setAction(ByeDpiEngineService.ACTION_START)
            .putExtra(ByeDpiEngineService.EXTRA_ARGS, args.toTypedArray())
        return try {
            context.startService(intent) ?: error("Could not start ByeByeDPI process")
            probeEngineRunning = true
            activeProbePort = port
            if (!waitForSocks(port, 4_000)) {
                AppLog.w(TAG, "${candidate.id}: ByeByeDPI SOCKS5 did not become ready")
                AutoStrategyProbe.ProbeReport(emptyMap(), 0, 0, 0L)
            } else {
                AutoStrategyProbe.checkSites(
                    port = port,
                    config = config,
                    executor = executor,
                    siteIndices = activeIndices,
                    baselineStates = baselineStates,
                    requiredSites = requiredSites,
                    bestPassedSoFar = bestPassedSoFar,
                    earlyStop = earlyStop,
                    network = network,
                    dnsCache = dnsCache,
                    isCancelled = isCancelled,
                    onProgress = onProgress
                )
            }
        } catch (error: Exception) {
            AppLog.w(TAG, "${candidate.id}: probe failed", error)
            AutoStrategyProbe.ProbeReport(emptyMap(), 0, 0, 0L)
        } finally {
            stopEngine(context)
        }
    }

    private fun stopEngine(context: Context) {
        if (!probeEngineRunning) return
        stopEngineService(context, activeProbePort)
        probeEngineRunning = false
        activeProbePort = 0
    }

    private fun awaitPortClosed(port: Int, timeoutMs: Long): Boolean {
        if (port <= 0) return true
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (!isPortListening(port)) return true
            try {
                Thread.sleep(50)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return false
            }
        }
        return !isPortListening(port)
    }

    private fun isPortListening(port: Int): Boolean = runCatching {
        Socket().use { it.connect(InetSocketAddress("127.0.0.1", port), 100) }
        true
    }.getOrDefault(false)

    private fun waitForSocks(port: Int, timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress("127.0.0.1", port), 250)
                    socket.soTimeout = 250
                    val output = socket.getOutputStream()
                    output.write(byteArrayOf(5, 1, 0))
                    output.flush()
                    val input = socket.getInputStream()
                    return input.read() == 5 && input.read() == 0
                }
            } catch (_: Exception) {
                try {
                    Thread.sleep(80)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return false
                }
            }
        }
        return false
    }

    private fun freePort(): Int =
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }

    private fun report(context: Context, onProgress: (String) -> Unit, message: String) {
        AppLog.i(TAG, message)
        onProgress(message)
        prefs(context).edit().putString(PROGRESS_KEY, message).apply()
    }

    private fun saveProgress(
        context: Context,
        totalCandidates: Int,
        outcomes: Map<String, OutcomeKind>,
        currentCandidate: String?,
        currentProgress: Float
    ) {
        val successful = outcomes.values.count { it == OutcomeKind.GOOD }
        val progress = JSONObject().apply {
            put("totalCandidates", totalCandidates)
            put("successfulCandidates", successful)
            put("failedCandidates", outcomes.size - successful)
            put("currentCandidate", currentCandidate)
            put("currentProgress", currentProgress)
            put("isRunning", true)
        }
        prefs(context).edit().putString(PROGRESS_STATE_KEY, progress.toString()).apply()
    }

    private fun parseProgress(raw: String): Progress? = runCatching {
        val value = JSONObject(raw)
        val total = value.optInt("totalCandidates").coerceAtLeast(0)
        val successful = value.optInt("successfulCandidates").coerceIn(0, total)
        val failed = value.optInt("failedCandidates").coerceIn(0, total - successful)
        Progress(
            totalCandidates = total,
            successfulCandidates = successful,
            failedCandidates = failed,
            currentCandidate = value.optString("currentCandidate").takeIf(String::isNotBlank),
            currentProgress = value.optDouble("currentProgress", 0.0).toFloat(),
            isRunning = value.optBoolean("isRunning")
        )
    }.getOrNull()

    private fun cached(context: Context, networkKey: String, version: Int): Selection? {
        val raw = prefs(context).getString(PREFIX + networkKey, null) ?: return null
        val selection = parse(raw) ?: return null
        if (selection.version != version || System.currentTimeMillis() - selection.selectedAt > CACHE_TTL_MS) return null
        return selection
    }

    private fun save(
        context: Context,
        selection: Selection,
        outcomes: Map<String, OutcomeKind>
    ) {
        val value = resultJson(selection, outcomes).toString()
        prefs(context).edit()
            .putString(PREFIX + selection.networkKey, value)
            .putString(LAST_KEY, value)
            .apply()
    }

    private fun saveResult(
        context: Context,
        version: Int,
        networkKey: String,
        total: Int,
        scores: Map<String, Int>,
        outcomes: Map<String, OutcomeKind>
    ) {
        val value = JSONObject().apply {
            put("version", version)
            put("networkKey", networkKey)
            put("winnerId", "")
            put("score", 0)
            put("total", total)
            put("selectedAt", System.currentTimeMillis())
            put("scores", JSONObject(scores))
            put("outcomes", JSONObject(outcomes.mapValues { it.value.name }))
        }
        prefs(context).edit().putString(LAST_KEY, value.toString()).apply()
    }

    private fun resultJson(
        selection: Selection,
        outcomes: Map<String, OutcomeKind>
    ) = JSONObject().apply {
        put("version", selection.version)
        put("networkKey", selection.networkKey)
        put("winnerId", selection.winnerId)
        put("score", selection.score)
        put("total", selection.total)
        put("selectedAt", selection.selectedAt)
        put("arguments", JSONArray(selection.arguments))
        put("scores", JSONObject(selection.scores))
        put("outcomes", JSONObject(outcomes.mapValues { it.value.name }))
    }

    private fun parse(raw: String): Selection? = runCatching {
        val value = JSONObject(raw)
        val argsArray = value.optJSONArray("arguments") ?: return null
        val args = (0 until argsArray.length()).map { argsArray.getString(it) }
        val scoresJson = value.optJSONObject("scores") ?: JSONObject()
        val scores = buildMap {
            scoresJson.keys().forEach { put(it, scoresJson.optInt(it)) }
        }
        Selection(
            value.optInt("version"), value.optString("networkKey", "default"),
            value.optString("winnerId"), value.optInt("score"), value.optInt("total"),
            value.optLong("selectedAt"), args, scores
        ).takeIf { it.winnerId.isNotBlank() && it.arguments.isNotEmpty() }
    }.getOrNull()

    private fun prefs(context: Context) = VpnPreferences.get(context)
}
