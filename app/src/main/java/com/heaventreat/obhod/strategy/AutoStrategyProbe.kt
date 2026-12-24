package com.heaventreat.obhod.strategy

import android.content.Context
import android.net.Network
import com.heaventreat.obhod.diagnostics.ConnectivitySelfTest
import com.heaventreat.obhod.network.DnsOverHttpsResolver
import java.io.BufferedInputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import org.json.JSONObject

internal object AutoStrategyProbe {
    private const val MAX_REDIRECTS = 3
    private const val MAX_HTTP_LINE_BYTES = 8192
    private const val MAX_HTTP_HEADER_BYTES = 65536
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"

    data class Candidate(
        val id: String,
        val cost: Int,
        val arguments: List<String>,
        val probeArguments: List<String>
    )

    data class Config(
        val version: Int,
        val requests: Int,
        val timeoutMs: Int,
        val concurrency: Int,
        val minBytes: Long,
        val maxBytes: Long,
        val sites: List<String>,
        val desyncHosts: List<String>,
        val candidates: List<Candidate>
    )

    data class SiteResult(
        val siteIndex: Int,
        val passed: Boolean,
        val latencyMs: Long
    )

    data class ProbeReport(
        val siteResults: Map<Int, SiteResult>,
        val passedCount: Int,
        val degradedCount: Int,
        val latencyMs: Long
    )

    private data class BodyReadOutcome(
        val actualBytes: Long,
        val eofReached: Boolean
    )

    fun loadConfig(context: Context): Config {
        val settings = context.assets.open("strategies/autotest.json")
            .bufferedReader().use { it.readText() }
        val root = JSONObject(settings)
        val rawCandidates = context.assets.open("strategies/proxytest_strategies.list")
            .bufferedReader().use { it.readLines() }
            .map(String::trim)
            .filter(String::isNotEmpty)
        val sites = mutableListOf<String>()
        root.optJSONArray("sites")?.let { list ->
            for (index in 0 until list.length()) {
                list.optString(index).takeIf(String::isNotBlank)?.let(sites::add)
            }
        }
        require(sites.isNotEmpty()) { "autotest.json has no test sites" }
        val desyncHosts = mutableListOf<String>()
        root.optJSONArray("desync_hosts")?.let { list ->
            for (index in 0 until list.length()) {
                list.optString(index).trim().lowercase()
                    .takeIf(String::isNotBlank)?.let(desyncHosts::add)
            }
        }
        require(desyncHosts.isNotEmpty()) { "autotest.json has no desync hosts" }
        val candidates = rawCandidates.mapIndexed { index, raw ->
            val arguments = shellWords(raw.replace("{sni}", "google.com"))
            val probeArguments = scopeCandidateArguments(arguments, desyncHosts)
            Candidate("byedpi-%02d".format(index + 1), index + 1, arguments, probeArguments)
        }
        require(candidates.isNotEmpty()) { "ByeByeDPI strategy list is empty" }
        return Config(
            version = root.optInt("version", 1),
            requests = root.optInt("requests", 2),
            timeoutMs = root.optInt("timeout_ms", 3000),
            concurrency = root.optInt("concurrency", 6),
            minBytes = root.optLong("min_bytes", 8192),
            maxBytes = root.optLong("max_bytes", 262144),
            sites = sites,
            desyncHosts = desyncHosts.distinct(),
            candidates = candidates
        )
    }

    internal fun scopeCandidateArguments(
        arguments: List<String>,
        desyncHosts: List<String>
    ): List<String> {
        require(desyncHosts.isNotEmpty())
        val hostList = ":${desyncHosts.joinToString(" ")}"
        val scoped = mutableListOf<String>()
        var index = 0
        while (index < arguments.size) {
            val argument = arguments[index]
            when {
                argument == "-a" -> index += 2
                argument.matches(Regex("-a\\d+")) -> index++
                else -> {
                    if (argument == "-A" || argument.startsWith("-A") ||
                        argument == "--auto" || argument.startsWith("--auto=")
                    ) {
                        scoped += listOf("-H", hostList)
                    }
                    scoped += argument
                    index++
                }
            }
        }
        scoped += listOf("-H", hostList)
        return scoped
    }

    internal fun isRedirectStatus(code: Int): Boolean =
        code == 301 || code == 302 || code == 303 || code == 307 || code == 308

    internal fun resolveHttpsRedirect(currentUrl: String, location: String?): String? {
        val raw = location?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return try {
            val base = URI(currentUrl)
            val target = base.resolve(raw)
            if (target.scheme.equals("https", ignoreCase = true) && !target.host.isNullOrBlank()) {
                target.toASCIIString()
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    internal fun isBodyAcceptable(
        statusCode: Int,
        contentLength: Long?,
        actualBytes: Long,
        eofReached: Boolean,
        minBytes: Long,
        maxBytes: Long
    ): Boolean {
        val requiredBytes = minBytes.coerceAtLeast(1L)
        return when {
            statusCode == 204 || statusCode == 205 -> true
            statusCode in 200..299 -> when {
                contentLength != null && contentLength > 0L ->
                    actualBytes >= minOf(contentLength, requiredBytes, maxBytes)

                else -> actualBytes >= requiredBytes || (eofReached && actualBytes > 0L)
            }

            else -> false
        }
    }

    private fun shellWords(source: String): List<String> {
        val words = mutableListOf<String>()
        val current = StringBuilder()
        var quote: Char? = null
        var escaped = false
        for (char in source) {
            when {
                escaped -> {
                    current.append(char)
                    escaped = false
                }

                char == '\\' && quote != '\'' -> escaped = true
                quote != null && char == quote -> quote = null
                quote == null && (char == '\'' || char == '"') -> quote = char
                quote == null && char.isWhitespace() -> {
                    if (current.isNotEmpty()) {
                        words += current.toString()
                        current.setLength(0)
                    }
                }

                else -> current.append(char)
            }
        }
        if (escaped) current.append('\\')
        if (current.isNotEmpty()) words += current.toString()
        return words
    }

    fun checkSites(
        port: Int?,
        config: Config,
        executor: ExecutorService,
        siteIndices: List<Int> = config.sites.indices.toList(),
        baselineStates: BooleanArray? = null,
        requiredSites: Int = 0,
        bestPassedSoFar: Int = 0,
        earlyStop: Boolean = false,
        network: Network? = null,
        dnsCache: ConcurrentHashMap<String, List<InetAddress>> = ConcurrentHashMap(),
        isCancelled: () -> Boolean = { false },
        onProgress: (Float) -> Unit = {}
    ): ProbeReport {
        if (siteIndices.isEmpty()) {
            return ProbeReport(emptyMap(), 0, 0, 0L)
        }
        val startedNanos = System.nanoTime()
        val completions = ExecutorCompletionService<SiteResult>(executor)
        val futures = siteIndices.map { siteIndex ->
            val url = config.sites[siteIndex]
            completions.submit { checkSite(siteIndex, port, url, config, network, dnsCache, isCancelled) }
        }
        val attempts = config.requests.coerceIn(1, 4).toLong()
        val budgetMs = config.timeoutMs.toLong()
            .coerceAtLeast(500L)
            .times(attempts)
            .times(2L)
            .plus(1_000L)
            .coerceAtMost(120_000L)
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(budgetMs)
        val results = LinkedHashMap<Int, SiteResult>(siteIndices.size)
        var passed = 0
        var degraded = 0
        var completed = 0
        val baselineBlockedActive = if (baselineStates != null) {
            siteIndices.count { !baselineStates.getOrElse(it) { false } }
        } else {
            0
        }
        var rescued = 0
        val baselineTotalActive = if (baselineStates != null) {
            siteIndices.count { baselineStates.getOrElse(it) { false } }
        } else {
            0
        }
        var baselineChecked = 0

        while (completed < futures.size) {
            if (isCancelled()) break
            val remainingNs = deadline - System.nanoTime()
            if (remainingNs <= 0L) break
            val finished = try {
                completions.poll(remainingNs, TimeUnit.NANOSECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            } ?: break
            completed++
            val outcome = try {
                finished.get()
            } catch (_: ExecutionException) {
                null
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                null
            } catch (_: CancellationException) {
                null
            }
            if (outcome != null) {
                results[outcome.siteIndex] = outcome
                val wasBaseline = baselineStates?.getOrNull(outcome.siteIndex) == true
                if (wasBaseline) baselineChecked++
                if (outcome.passed) {
                    passed++
                    if (baselineStates != null && !wasBaseline) rescued++
                } else if (wasBaseline) {
                    degraded++
                }
            }
            onProgress(completed.toFloat() / futures.size)

            if (earlyStop && baselineStates != null && requiredSites > 0) {
                val remainingSites = futures.size - completed
                val baselinePending = baselineTotalActive - baselineChecked
                val goodReached = passed >= requiredSites &&
                        degraded == 0 &&
                        baselinePending == 0 &&
                        (baselineBlockedActive == 0 || rescued > 0)
                val cannotBeatBest = bestPassedSoFar >= requiredSites &&
                        passed + remainingSites < requiredSites
                val deadCandidate = passed == 0 && remainingSites < minOf(2, requiredSites)
                if (goodReached || cannotBeatBest || deadCandidate) {
                    break
                }
            }
        }
        if (completed < futures.size) {
            futures.forEach { it.cancel(true) }
            onProgress(1f)
        }
        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos)
        return ProbeReport(
            siteResults = results,
            passedCount = passed,
            degradedCount = degraded,
            latencyMs = elapsedMs
        )
    }

    private fun checkSite(
        siteIndex: Int,
        port: Int?,
        url: String,
        config: Config,
        network: Network?,
        dnsCache: ConcurrentHashMap<String, List<InetAddress>>,
        isCancelled: () -> Boolean
    ): SiteResult {
        val attempts = config.requests.coerceIn(1, 4)
        val startedNanos = System.nanoTime()
        for (attempt in 1..attempts) {
            if (Thread.currentThread().isInterrupted || isCancelled()) break
            if (probeOnceWithRedirects(port, url, config, network, dnsCache)) {
                val latency = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos)
                return SiteResult(siteIndex, passed = true, latencyMs = latency)
            }
            if (attempt < attempts) {
                try {
                    Thread.sleep(60)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
        }
        val latency = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos)
        return SiteResult(siteIndex, passed = false, latencyMs = latency)
    }

    private fun probeOnceWithRedirects(
        port: Int?,
        initialUrl: String,
        config: Config,
        network: Network?,
        dnsCache: ConcurrentHashMap<String, List<InetAddress>>
    ): Boolean {
        var currentUrl = initialUrl
        for (hop in 0..MAX_REDIRECTS) {
            if (Thread.currentThread().isInterrupted) return false
            val uri = try {
                URI(currentUrl)
            } catch (_: Exception) {
                return false
            }
            if (!uri.scheme.equals("https", ignoreCase = true)) return false
            val host = uri.host?.takeIf { it.isNotBlank() } ?: return false
            val targetPort = if (uri.port > 0) uri.port else 443
            val path = buildString {
                append(uri.rawPath?.takeIf { it.isNotEmpty() } ?: "/")
                uri.rawQuery?.let { append('?').append(it) }
            }

            val addresses = resolveAddresses(host, network, dnsCache)
            if (addresses.isEmpty()) return false
            val deadlineNanos = System.nanoTime() +
                    TimeUnit.MILLISECONDS.toNanos(config.timeoutMs.toLong().coerceAtLeast(500L))

            var outcome: HttpProbeResponse? = null
            for (address in addresses) {
                if (Thread.currentThread().isInterrupted) return false
                outcome = executeHttpsRequest(
                    proxyPort = port,
                    host = host,
                    address = address,
                    targetPort = targetPort,
                    path = path,
                    config = config,
                    deadlineNanos = deadlineNanos
                )
                if (outcome != null) break
                if (remainingMsOrNull(deadlineNanos) == null) break
            }
            if (outcome == null) return false

            if (isRedirectStatus(outcome.statusCode)) {
                val nextUrl = resolveHttpsRedirect(currentUrl, outcome.location) ?: return false
                currentUrl = nextUrl
                continue
            }
            return isBodyAcceptable(
                statusCode = outcome.statusCode,
                contentLength = outcome.contentLength,
                actualBytes = outcome.actualBytes,
                eofReached = outcome.eofReached,
                minBytes = config.minBytes,
                maxBytes = config.maxBytes
            )
        }
        return false
    }

    private data class HttpProbeResponse(
        val statusCode: Int,
        val contentLength: Long?,
        val location: String?,
        val actualBytes: Long,
        val eofReached: Boolean
    )

    private fun executeHttpsRequest(
        proxyPort: Int?,
        host: String,
        address: InetAddress,
        targetPort: Int,
        path: String,
        config: Config,
        deadlineNanos: Long
    ): HttpProbeResponse? {
        val rawSocket = Socket()
        var activeSocket: Socket = rawSocket
        return try {
            rawSocket.tcpNoDelay = true
            val connectTimeout = remainingMsOrNull(deadlineNanos)?.coerceAtMost(config.timeoutMs) ?: return null
            if (proxyPort != null) {
                rawSocket.connect(InetSocketAddress("127.0.0.1", proxyPort), connectTimeout)
                rawSocket.soTimeout = remainingMsOrNull(deadlineNanos)?.coerceAtMost(config.timeoutMs) ?: return null
                val input = BufferedInputStream(rawSocket.getInputStream())
                val output = rawSocket.getOutputStream()
                output.write(byteArrayOf(5, 1, 0))
                output.flush()
                val greeting = readExact(input, rawSocket, deadlineNanos, 2) ?: return null
                if (greeting[0] != 5.toByte() || greeting[1] != 0.toByte()) return null
                output.write(ConnectivitySelfTest.socksConnectRequest(address, targetPort))
                output.flush()
                val reply = readExact(input, rawSocket, deadlineNanos, 4) ?: return null
                if (reply[0] != 5.toByte() || reply[1] != 0.toByte()) return null
                val boundAddrLen = when (reply[3].toInt() and 0xff) {
                    1 -> 4
                    3 -> (readExact(input, rawSocket, deadlineNanos, 1)?.get(0)?.toInt() ?: return null) and 0xff
                    4 -> 16
                    else -> return null
                }
                readExact(input, rawSocket, deadlineNanos, boundAddrLen + 2) ?: return null
            } else {
                rawSocket.connect(InetSocketAddress(address, targetPort), connectTimeout)
            }

            val tlsSocket = SSLContext.getDefault().socketFactory
                .createSocket(rawSocket, host, targetPort, true) as SSLSocket
            activeSocket = tlsSocket
            tlsSocket.soTimeout = remainingMsOrNull(deadlineNanos)?.coerceAtMost(config.timeoutMs) ?: return null
            val params = tlsSocket.sslParameters
            params.endpointIdentificationAlgorithm = "HTTPS"
            params.serverNames = listOf(SNIHostName(host))
            tlsSocket.sslParameters = params
            tlsSocket.startHandshake()

            val request = "GET $path HTTP/1.1\r\n" +
                    "Host: $host\r\n" +
                    "User-Agent: $USER_AGENT\r\n" +
                    "Accept: */*\r\n" +
                    "Accept-Encoding: identity\r\n" +
                    "Connection: close\r\n\r\n"
            tlsSocket.outputStream.write(request.toByteArray(StandardCharsets.US_ASCII))
            tlsSocket.outputStream.flush()

            val reader = BufferedInputStream(tlsSocket.inputStream)
            val statusLine = readHttpLine(reader, tlsSocket, deadlineNanos) ?: return null
            val statusCode = statusLine.split(' ').getOrNull(1)?.toIntOrNull() ?: return null
            if (statusCode !in 100..599) return null

            var contentLength: Long? = null
            var chunked = false
            var location: String? = null
            var headerBytes = statusLine.length + 2
            while (true) {
                val line = readHttpLine(reader, tlsSocket, deadlineNanos) ?: return null
                headerBytes += line.length + 2
                if (headerBytes > MAX_HTTP_HEADER_BYTES) return null
                if (line.isEmpty()) break
                val sep = line.indexOf(':')
                if (sep <= 0) continue
                val name = line.substring(0, sep).trim().lowercase()
                val value = line.substring(sep + 1).trim()
                when (name) {
                    "content-length" -> contentLength = value.toLongOrNull()?.takeIf { it >= 0L }
                    "transfer-encoding" -> if (value.contains("chunked", ignoreCase = true)) chunked = true
                    "location" -> if (location == null) location = value
                }
            }

            if (isRedirectStatus(statusCode) || statusCode == 204 || statusCode == 205) {
                return HttpProbeResponse(statusCode, contentLength, location, 0L, true)
            }
            if (statusCode !in 200..299) {
                return HttpProbeResponse(statusCode, contentLength, location, 0L, false)
            }

            val readLimit = if (contentLength != null && contentLength > 0L) {
                minOf(contentLength, config.maxBytes)
            } else {
                config.maxBytes
            }
            val body = if (chunked) {
                readChunked(reader, tlsSocket, deadlineNanos, readLimit, config.minBytes)
            } else {
                readPlainBody(reader, tlsSocket, deadlineNanos, readLimit, contentLength, config.minBytes)
            } ?: return null

            HttpProbeResponse(statusCode, contentLength, location, body.actualBytes, body.eofReached)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { activeSocket.close() }
        }
    }

    private fun readPlainBody(
        input: BufferedInputStream,
        socket: Socket,
        deadlineNanos: Long,
        limit: Long,
        contentLength: Long?,
        minBytes: Long
    ): BodyReadOutcome? {
        val buffer = ByteArray(8192)
        var actual = 0L
        val sufficientBytes = minBytes.coerceAtLeast(1L).coerceAtMost(limit)
        val targetGoal = if (contentLength != null && contentLength > 0L) {
            minOf(contentLength, sufficientBytes)
        } else {
            sufficientBytes
        }
        while (actual < limit && !Thread.currentThread().isInterrupted) {
            val remaining = remainingMsOrNull(deadlineNanos)
            if (remaining == null) {
                return if (actual >= targetGoal && targetGoal > 0L) BodyReadOutcome(actual, false) else null
            }
            socket.soTimeout = remaining
            val want = minOf(buffer.size.toLong(), limit - actual).toInt()
            val read = try {
                input.read(buffer, 0, want)
            } catch (_: IOException) {
                return if (actual >= targetGoal && targetGoal > 0L) {
                    BodyReadOutcome(actual, false)
                } else {
                    null
                }
            }
            if (read < 0) return BodyReadOutcome(actual, true)
            actual += read
            if (actual >= targetGoal) {
                return BodyReadOutcome(actual, contentLength != null && actual >= contentLength)
            }
        }
        return BodyReadOutcome(actual, contentLength != null && actual >= contentLength)
    }

    private fun readChunked(
        input: BufferedInputStream,
        socket: Socket,
        deadlineNanos: Long,
        limit: Long,
        minBytes: Long
    ): BodyReadOutcome? {
        val buffer = ByteArray(8192)
        var actual = 0L
        val targetGoal = minBytes.coerceAtLeast(1L).coerceAtMost(limit)
        while (actual < limit && !Thread.currentThread().isInterrupted) {
            val sizeLine = readHttpLine(input, socket, deadlineNanos) ?: return null
            val chunkSize = sizeLine.substringBefore(';').trim().toLongOrNull(16) ?: return null
            if (chunkSize == 0L) return BodyReadOutcome(actual, true)
            var left = chunkSize
            while (left > 0L && actual < limit && !Thread.currentThread().isInterrupted) {
                val remaining = remainingMsOrNull(deadlineNanos)
                if (remaining == null) {
                    return if (actual >= targetGoal && targetGoal > 0L) BodyReadOutcome(actual, false) else null
                }
                socket.soTimeout = remaining
                val want = minOf(buffer.size.toLong(), left, limit - actual).toInt()
                val read = input.read(buffer, 0, want)
                if (read < 0) return null
                actual += read
                left -= read
                if (actual >= targetGoal) return BodyReadOutcome(actual, false)
            }
            if (left == 0L) {
                val crlf = readExact(input, socket, deadlineNanos, 2) ?: return null
                if (crlf[0] != '\r'.code.toByte() || crlf[1] != '\n'.code.toByte()) return null
            }
        }
        return BodyReadOutcome(actual, false)
    }

    private fun readHttpLine(
        input: BufferedInputStream,
        socket: Socket,
        deadlineNanos: Long
    ): String? {
        val line = StringBuilder()
        while (line.length < MAX_HTTP_LINE_BYTES) {
            val remaining = remainingMsOrNull(deadlineNanos) ?: return null
            socket.soTimeout = remaining
            val b = input.read()
            if (b < 0) return if (line.isEmpty()) null else line.toString()
            if (b == '\n'.code) {
                if (line.isNotEmpty() && line.last() == '\r') line.setLength(line.length - 1)
                return line.toString()
            }
            line.append(b.toChar())
        }
        return null
    }

    private fun readExact(
        input: BufferedInputStream,
        socket: Socket,
        deadlineNanos: Long,
        count: Int
    ): ByteArray? {
        val out = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val remaining = remainingMsOrNull(deadlineNanos) ?: return null
            socket.soTimeout = remaining
            val read = input.read(out, offset, count - offset)
            if (read < 0) return null
            offset += read
        }
        return out
    }

    private fun remainingMsOrNull(deadlineNanos: Long): Int? {
        val ms = TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime())
        return if (ms <= 0L) null else ms.toInt()
    }

    private fun resolveAddresses(
        host: String,
        network: Network?,
        cache: ConcurrentHashMap<String, List<InetAddress>>
    ): List<InetAddress> {
        cache[host]?.let { return it }
        val resolved = mutableListOf<InetAddress>()
        if (network != null) {
            listOfNotNull(
                DnsOverHttpsResolver.createAQuery(host),
                DnsOverHttpsResolver.createAaaaQuery(host)
            ).forEach { query ->
                val response = DnsOverHttpsResolver.resolve(query, network) { true } ?: return@forEach
                DnsOverHttpsResolver.ipAnswers(response)
                    .mapNotNull(::parseNumericIp)
                    .forEach(resolved::add)
            }
        }
        if (resolved.isEmpty()) {
            runCatching { InetAddress.getAllByName(host).toList() }
                .getOrDefault(emptyList())
                .forEach(resolved::add)
        }
        val ordered = resolved.distinct().sortedBy { if (it is Inet4Address) 0 else 1 }
        if (ordered.isNotEmpty()) {
            cache[host] = ordered
        }
        return ordered
    }

    private fun parseNumericIp(value: String): InetAddress? = runCatching {
        if (value.contains(':')) {
            if (!value.matches(Regex("[0-9a-fA-F:]+"))) return null
            InetAddress.getByName(value)
        } else {
            val octets = value.split('.').map { it.toIntOrNull() ?: return null }
            if (octets.size != 4 || octets.any { it !in 0..255 }) return null
            InetAddress.getByAddress(octets.map(Int::toByte).toByteArray())
        }
    }.getOrNull()
}
