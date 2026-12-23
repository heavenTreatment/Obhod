/* Эту часть кода я должен полностью удалить по идее, но мне так лень
переписывать рут модуль с nZapret базы на byedpi, что это может
затянутся к 2.5.

Именно поэтому я оставляю тут этот комментарий */


package com.heaventreat.obhod.root

import android.content.Context
import android.os.Build
import com.heaventreat.obhod.logging.AppLog
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipFile
import org.json.JSONObject


// nzapret cfg
object NzapretManager {
    private const val TAG = "Nzapret"
    private const val MODULE_ID = "nzapret"
    private const val MODULE_DIR = "/data/adb/modules/$MODULE_ID"
    private const val MODULE_UPDATE_DIR = "/data/adb/modules_update/$MODULE_ID"
    private const val CLI = "$MODULE_DIR/system/bin/nzapret"
    private const val RELEASE_API = "https://api.github.com/repos/nikitos4683/nzapret/releases/latest"
    private const val LEGACY_MODULE_ID = "sulinux"
    private const val LEGACY_MODULE_DIR = "/data/adb/modules/$LEGACY_MODULE_ID"
    private const val MAX_DOWNLOAD_BYTES = 120L * 1024 * 1024
    private const val STATUS_TTL_MS = 5_000L
    private const val MAX_REDIRECTS = 5
    private const val PINNED_RELEASE_TAG = "v4.0.0"
    private const val PINNED_ASSET_NAME = "nzapret-v4.0.0.zip"
    private const val PINNED_ASSET_SIZE = 18_171_098L
    private const val PINNED_ASSET_SHA256 =
        "32ee2305a96878769ffaf210d9671bf158f5c3f21ad68b14fe92b068c5aa3679"
    private val TRUSTED_KSUD_PATHS = listOf(
        "/data/adb/ksud",
        "/data/adb/ksu/bin/ksud",
        "/system/bin/ksud"
    )
    val TRUSTED_RELEASE_SUMMARY =
        "nikitos4683/nzapret $PINNED_RELEASE_TAG ($PINNED_ASSET_NAME), SHA-256: $PINNED_ASSET_SHA256"
    private var statusCache: Pair<Long, String>? = null
    private val ALLOWED_HOSTS = setOf(
        "api.github.com",
        "github.com",
        "objects.githubusercontent.com",
        "raw.githubusercontent.com"
    )

    data class Outcome(
        val ok: Boolean,
        val message: String,
        val rebootRequired: Boolean = false
    )

    private data class ReleaseAsset(
        val tag: String,
        val url: String,
        val size: Long,
        val sha256: String
    )

    fun isTrustedKsudPath(path: String): Boolean = path in TRUSTED_KSUD_PATHS

    fun quote(value: String): String = RootShell.quote(value)

    internal fun isAllowedHost(host: String): Boolean {
        val lower = host.lowercase(Locale.ROOT)
        return lower in ALLOWED_HOSTS || lower.endsWith(".githubusercontent.com")
    }

    // only allows to download from github.com repo
    internal fun isAllowedAssetUrl(value: String): Boolean {
        val url = runCatching { URL(value) }.getOrNull() ?: return false
        return url.protocol == "https" &&
                url.host.equals("github.com", ignoreCase = true) &&
                url.path == "/nikitos4683/nzapret/releases/download/" +
                PINNED_RELEASE_TAG + "/" + PINNED_ASSET_NAME
    }

    internal fun pinnedDigest(value: String?): String? {
        val raw = value
            ?.takeIf { it.startsWith("sha256:") }
            ?.removePrefix("sha256:")
            ?.takeIf { it.matches(Regex("(?i)[0-9a-f]{64}")) }
            ?: return null
        return raw.lowercase(Locale.ROOT).takeIf { it == PINNED_ASSET_SHA256 }
    }

    // turns on module
    // pls someone make it simpler
    fun activate(context: Context, networkKey: String = "default"): Outcome {
        synchronized(this) { statusCache = null }
        if (!isRootAvailable()) {
            return Outcome(false, "Для режима Zapret Root предоставьте приложению root-доступ.")
        }
        val ksud = findKsud()
            ?: return Outcome(false, "Не найден ksud KernelSU; автоматическая установка недоступна.")

        val legacy = removeLegacyModule(ksud)
        if (!legacy.ok) return legacy

        if (!moduleInstalled()) {
            return Outcome(
                false,
                "Модуль nZAPRET не установлен. Установите доверенную версию $PINNED_RELEASE_TAG вручную."
            )
        }

        if (legacy.rebootRequired || moduleNeedsReboot()) {
            return Outcome(
                false,
                "nZAPRET установлен через ksud. Перезагрузите устройство, затем включите режим снова.",
                rebootRequired = true
            )
        }

        if (moduleDisabled()) {
            val enabled = root("${quote(ksud)} module enable ${quote(MODULE_ID)}", timeoutMs = 30_000)
            if (!enabled.ok) {
                return Outcome(false, "Не удалось включить модуль nZAPRET: " + enabled.output.trim().takeLast(500))
            }
        }

        AppLog.i(TAG, "Запуск nZAPRET для сети " + networkKey)
        val start = root("${quote(CLI)} start", timeoutMs = 90_000)
        if (!start.ok) {
            return Outcome(false, "nZAPRET не запустился: " + start.output.trim().takeLast(500))
        }
        val status = statusOutput()
        AppLog.i(TAG, start.output.trim().ifBlank { "nZAPRET start завершился" })
        return Outcome(true, status.ifBlank { "nZAPRET активен" })
    }

    fun deactivate(): Outcome {
        synchronized(this) { statusCache = null }
        if (!isRootAvailable()) return Outcome(true, "Root-модуль не менялся: root-доступ недоступен.")
        if (!moduleFilesExist()) return Outcome(true, "Модуль nZAPRET не установлен.")
        val ksud = findKsud()
            ?: return Outcome(false, "Не найден ksud: не удалось остановить модуль nZAPRET.")

        if (moduleInstalled()) {
            val stop = root("${quote(CLI)} stop", timeoutMs = 90_000)
            if (!stop.ok) AppLog.w(TAG, "nZAPRET stop: " + stop.output.trim().takeLast(500))
        }

        if (!moduleDisabled()) {
            val disable = root("${quote(ksud)} module disable ${quote(MODULE_ID)}", timeoutMs = 30_000)
            if (!disable.ok) {
                return Outcome(false, "Не удалось отключить автозапуск nZAPRET: " + disable.output.trim().takeLast(500))
            }
        }
        return Outcome(true, "nZAPRET остановлен и отключён для следующей загрузки.")
    }

    fun isRootAvailable(): Boolean = RootShell.isRootAvailable()

    fun isModuleInstalled(): Boolean = moduleInstalled()

    fun installTrustedModule(context: Context): Outcome {
        synchronized(this) { statusCache = null }
        if (!isRootAvailable()) {
            return Outcome(false, "Для установки nZAPRET предоставьте приложению root-доступ.")
        }
        val ksud = findKsud()
            ?: return Outcome(false, "Не найден ksud KernelSU; установка отменена.")
        return installPinnedModule(context, ksud)
    }

    fun autoSelectionStatus(): String {
        val now = System.currentTimeMillis()
        synchronized(this) {
            statusCache?.let { (at, value) ->
                if (now - at in 0..STATUS_TTL_MS) return value
            }
        }
        val status = computeAutoSelectionStatus()
        synchronized(this) { statusCache = now to status }
        return status
    }

    private fun computeAutoSelectionStatus(): String {
        if (!isRootAvailable()) return "Для установки и управления nZAPRET нужен root-доступ."
        if (moduleNeedsReboot()) return "nZAPRET установлен, перезагрузите устройство."
        if (!moduleInstalled()) return "Модуль nZAPRET не установлен. Требуется подтверждение установки."
        return statusOutput().ifBlank { "Состояние nZAPRET недоступно." }
    }

    fun reselect(context: Context, networkKey: String = "default"): Outcome {
        synchronized(this) { statusCache = null }
        if (!isRootAvailable()) return Outcome(false, "Нет root-доступа для перезапуска nZAPRET.")
        if (!moduleInstalled()) {
            return Outcome(false, "Модуль nZAPRET не установлен; автоматическая установка отключена.")
        }
        if (moduleNeedsReboot()) {
            return Outcome(false, "nZAPRET ожидает перезагрузки устройства.", rebootRequired = true)
        }
        val ksud = findKsud() ?: return Outcome(false, "Не найден ksud KernelSU.")
        if (moduleDisabled()) {
            val enable = root("${quote(ksud)} module enable ${quote(MODULE_ID)}", timeoutMs = 30_000)
            if (!enable.ok) {
                return Outcome(false, "Не удалось включить nZAPRET: " + enable.output.trim().takeLast(500))
            }
        }
        val result = root("${quote(CLI)} restart", timeoutMs = 90_000)
        val output = result.output.trim()
        AppLog.i(TAG, output.ifBlank { "nZAPRET перезапущен" })
        return if (result.ok) Outcome(true, output.ifBlank { "nZAPRET перезапущен" })
        else Outcome(false, "Не удалось перезапустить nZAPRET: " + output.takeLast(500))
    }

    private fun installPinnedModule(context: Context, ksud: String): Outcome {
        val asset = try {
            pinnedReleaseAsset()
        } catch (error: Exception) {
            return Outcome(false, "Не удалось получить закреплённый ZIP-релиз nZAPRET: " + error.message)
        }
        val zip = File(context.cacheDir, "nzapret-" + asset.tag + ".zip")
        try {
            downloadAsset(asset, zip)
            validateModuleArchive(zip)
            val install = root(
                "${quote(ksud)} module install ${quote(zip.absolutePath)}",
                timeoutMs = 240_000
            )
            if (!install.ok) {
                return Outcome(false, "ksud не установил nZAPRET: " + install.output.trim().takeLast(1000))
            }
            if (!moduleFilesExist()) {
                return Outcome(false, "ksud завершился без ошибки, но каталог nZAPRET не найден.")
            }
            AppLog.i(TAG, "ZIP nZAPRET " + asset.tag + " проверен и передан ksud")
            return Outcome(
                true,
                "nZAPRET " + asset.tag + " подготовлен к установке. Перезагрузите устройство.",
                rebootRequired = true
            )
        } catch (error: Exception) {
            return Outcome(false, "Установка nZAPRET прервана: " + error.message)
        } finally {
            zip.delete()
        }
    }

    private fun openValidated(
        url: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        json: Boolean = false
    ): HttpURLConnection {
        val initial = URL(url)
        require(initial.protocol == "https" && isAllowedHost(initial.host)) {
            "неразрешённый адрес загрузки"
        }
        var current = url
        var redirects = 0
        while (true) {
            val connection = URL(current).openConnection() as HttpURLConnection
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "Obhod-Android")
            if (json) connection.setRequestProperty("Accept", "application/vnd.github+json")
            val code = connection.responseCode
            if (code in 300..399) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                require(location != null && redirects < MAX_REDIRECTS) {
                    "слишком много перенаправлений при загрузке"
                }
                redirects++
                val next = URL(location)
                require(next.protocol == "https" && isAllowedHost(next.host)) {
                    "перенаправление на неразрешённый хост"
                }
                current = next.toString()
                continue
            }
            return connection
        }
    }

    private fun pinnedReleaseAsset(): ReleaseAsset {
        val connection = openValidated(RELEASE_API, 15_000, 20_000, json = true)
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                error("GitHub API вернул HTTP " + connection.responseCode)
            }
            val release = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            require(!release.optBoolean("draft") && !release.optBoolean("prerelease")) {
                "последний релиз не является стабильным"
            }
            val tag = release.optString("tag_name")
            require(tag == PINNED_RELEASE_TAG) {
                "релиз " + tag.take(40) + " не разрешён; закреплён " + PINNED_RELEASE_TAG
            }
            val assets = release.optJSONArray("assets") ?: error("в релизе нет ZIP-архива")
            val candidates = (0 until assets.length())
                .mapNotNull(assets::optJSONObject)
                .filter { it.optString("name") == PINNED_ASSET_NAME }
                .mapNotNull { asset ->
                    val size = asset.optLong("size", -1L)
                    val url = asset.optString("browser_download_url")
                    val digest = pinnedDigest(asset.optString("digest"))
                    if (size == PINNED_ASSET_SIZE &&
                        digest != null &&
                        isAllowedAssetUrl(url)
                    ) {
                        ReleaseAsset(tag, url, size, digest)
                    } else {
                        null
                    }
                }
            require(candidates.isNotEmpty()) {
                "в закреплённом релизе нет ZIP с ожидаемым SHA-256 и ссылкой на официальный релиз"
            }
            return candidates.first()
        } finally {
            connection.disconnect()
        }
    }

    private fun downloadAsset(asset: ReleaseAsset, destination: File) {
        val connection = openValidated(asset.url, 20_000, 45_000)
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                error("сервер ZIP ответил HTTP " + connection.responseCode)
            }
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            connection.inputStream.use { input ->
                FileOutputStream(destination).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_DOWNLOAD_BYTES && total <= asset.size) {
                            "размер загрузки превышает объявленный размер"
                        }
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                }
            }
            require(total == asset.size) { "размер ZIP не совпал с релизом" }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            require(
                actual.equals(asset.sha256, ignoreCase = true) &&
                        actual.equals(PINNED_ASSET_SHA256, ignoreCase = true)
            ) {
                "SHA-256 ZIP не совпал с закреплённым значением"
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun elfMachine(abi: String): Int? = when (abi) {
        "arm64-v8a" -> 183
        "armeabi-v7a" -> 40
        "x86_64" -> 62
        else -> null
    }

    // validating module structure
    internal fun validateModuleArchive(
        zip: File,
        supportedAbis: List<String> = Build.SUPPORTED_ABIS.toList()
    ) {
        ZipFile(zip).use { archive ->
            val properties = archive.getEntry("module.prop") ?: error("в ZIP отсутствует module.prop")
            val moduleId = archive.getInputStream(properties).bufferedReader().useLines { lines ->
                lines.firstOrNull { it.startsWith("id=") }?.substringAfter('=')?.trim()
            }
            require(moduleId == MODULE_ID) {
                "ZIP содержит модуль '" + moduleId + "', ожидался '" + MODULE_ID + "'"
            }
            val cli = archive.getEntry("system/bin/nzapret")
                ?: error("в ZIP отсутствует CLI system/bin/nzapret")
            require(archive.getEntry("service.sh") != null) {
                "в ZIP отсутствует служба автозапуска nZAPRET"
            }
            val header = ByteArray(20)
            archive.getInputStream(cli).use { input ->
                var read = 0
                while (read < header.size) {
                    val count = input.read(header, read, header.size - read)
                    if (count < 0) break
                    read += count
                }
                require(read == header.size) { "CLI бинарник слишком короткий" }
            }
            require(
                header[0] == 0x7f.toByte() &&
                        header[1] == 'E'.code.toByte() &&
                        header[2] == 'L'.code.toByte() &&
                        header[3] == 'F'.code.toByte()
            ) { "CLI не является ELF-бинарником" }
            val machine = (header[18].toInt() and 0xff) or ((header[19].toInt() and 0xff) shl 8)
            val supported = supportedAbis.mapNotNull(::elfMachine).toSet()
            require(supported.isNotEmpty() && machine in supported) {
                "CLI собран для неподдерживаемой архитектуры"
            }
        }
    }

    private fun removeLegacyModule(ksud: String): Outcome {
        val legacyProp = "$LEGACY_MODULE_DIR/module.prop"
        val legacyUpdateProp = "/data/adb/modules_update/$LEGACY_MODULE_ID/module.prop"
        val exists = root(
            "[ -f ${quote(legacyProp)} ] || [ -f ${quote(legacyUpdateProp)} ]"
        ).ok
        if (!exists) return Outcome(true, "")
        val legacyRemove = "$LEGACY_MODULE_DIR/remove"
        val legacyUpdateRemove = "/data/adb/modules_update/$LEGACY_MODULE_ID/remove"
        val alreadyMarked = root(
            "[ -e ${quote(legacyRemove)} ] || [ -e ${quote(legacyUpdateRemove)} ]"
        ).ok
        if (alreadyMarked) {
            return Outcome(true, "Старый модуль уже помечен к удалению.", rebootRequired = true)
        }

        val oldScript = "$LEGACY_MODULE_DIR/sulinux.sh"
        val restore = root(
            "[ -f ${quote(oldScript)} ] && sh ${quote(oldScript)} restore",
            timeoutMs = 60_000
        )
        if (!restore.ok) {
            AppLog.w(TAG, "Не удалось восстановить правила старого SULinux: " + restore.output.trim().takeLast(500))
        }
        val uninstall = root(
            "${quote(ksud)} module uninstall ${quote(LEGACY_MODULE_ID)}",
            timeoutMs = 30_000
        )
        if (!uninstall.ok) {
            return Outcome(false, "Не удалось удалить прежний модуль SULinux: " + uninstall.output.trim().takeLast(500))
        }
        AppLog.i(TAG, "Старый модуль SULinux помечен к удалению через ksud")
        return Outcome(true, "Старый модуль SULinux удалится после перезагрузки.", rebootRequired = true)
    }

    private fun findKsud(): String? {
        TRUSTED_KSUD_PATHS.firstOrNull { path ->
            val file = File(path)
            file.isFile && file.canExecute()
        }?.let { return it }
        val probe = TRUSTED_KSUD_PATHS.joinToString(" ") { path ->
            "if [ -f ${quote(path)} ] && [ -x ${quote(path)} ]; then echo ${quote(path)}; fi;"
        }
        val result = root(probe, timeoutMs = 5_000)
        return result.output.lineSequence().map(String::trim)
            .firstOrNull { it in TRUSTED_KSUD_PATHS }
    }

    private fun statusRoot(command: String, timeoutMs: Long = 2_000): RootShell.Result =
        RootShell.run(command, timeoutMs = timeoutMs, killOnTimeout = false)

    private fun moduleInstalled(): Boolean =
        statusRoot("[ -x ${quote(CLI)} ] && [ -f ${quote("$MODULE_DIR/module.prop")} ]").ok

    private fun moduleFilesExist(): Boolean =
        root(
            "[ -f ${quote("$MODULE_DIR/module.prop")} ] || " +
                    "[ -f ${quote("$MODULE_UPDATE_DIR/module.prop")} ]"
        ).ok

    private fun moduleNeedsReboot(): Boolean =
        statusRoot(
            "[ -e ${quote("$MODULE_DIR/update")} ] || " +
                    "[ -f ${quote("$MODULE_UPDATE_DIR/module.prop")} ]"
        ).ok

    private fun moduleDisabled(): Boolean =
        root("[ -e ${quote("$MODULE_DIR/disable")} ]").ok

    private fun statusOutput(): String {
        val result = statusRoot("${quote(CLI)} status --json")
        if (result.ok && result.output.isNotBlank()) return "nZAPRET: " + result.output.trim().take(800)
        val fallback = statusRoot("${quote(CLI)} status")
        return fallback.output.trim().take(800)
    }

    private fun root(command: String, timeoutMs: Long = 20_000): RootShell.Result =
        RootShell.run(command, timeoutMs = timeoutMs)
}
