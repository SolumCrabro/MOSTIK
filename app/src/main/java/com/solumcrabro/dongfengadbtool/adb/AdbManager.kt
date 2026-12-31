package com.solumcrabro.dongfengadbtool.adb

import dadb.AdbKeyPair
import dadb.AdbShellPacket
import dadb.Dadb
import dadb.UninstallResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

data class DeviceInfo(val model: String, val android: String, val product: String, val sdk: Int, val root: Boolean = false)

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data class Connecting(val address: String) : ConnectionState
    data class Connected(val address: String, val info: DeviceInfo) : ConnectionState
    data class Failed(val address: String, val message: String) : ConnectionState
}

data class CommandResult(val output: String, val exitCode: Int, val error: String = "") {
    val ok get() = exitCode == 0
    val text get() = listOf(output, error).filter { it.isNotBlank() }.joinToString("\n")
}

sealed interface ShellEvent {
    data class Out(val text: String) : ShellEvent
    data class Err(val text: String) : ShellEvent
    data class Exit(val code: Int) : ShellEvent
}

/** Used and free space in KiB. */
data class Usage(val usedKb: Long, val freeKb: Long, val totalKb: Long) {
    val fraction get() = if (totalKb > 0) (usedKb.toFloat() / totalKb).coerceIn(0f, 1f) else 0f
}

data class DeviceStats(val ram: Usage?, val storage: Usage?)

/** App name and launcher icon (PNG) as rendered on the head unit. */
class AppMeta(val label: String, val icon: ByteArray?)

class NotConnectedException : IllegalStateException("Нет подключения к устройству")

/** Single ADB connection to the head unit over TCP, implemented with dadb (no adb binary). */
class AdbManager(private val filesDir: File, private val cacheDir: File) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectMutex = Mutex()
    private val helperMutex = Mutex()
    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val state: StateFlow<ConnectionState> = _state.asStateFlow()

    @Volatile
    private var dadb: Dadb? = null
    private var watchdog: Job? = null

    private val keyPair: AdbKeyPair by lazy {
        val dir = File(filesDir, "adb").apply { mkdirs() }
        val private = File(dir, "adbkey")
        val public = File(dir, "adbkey.pub")
        if (!private.exists() || !public.exists()) AdbKeyPair.generate(private, public)
        AdbKeyPair.read(private, public)
    }

    val isConnected get() = _state.value is ConnectionState.Connected

    /** Set by an explicit "Отключить" (in the app or the notification); auto-reconnect leaves the device alone then. */
    @Volatile
    var userDisconnected = false
        private set

    suspend fun connect(host: String, port: Int): Boolean = withContext(Dispatchers.IO) {
        connectMutex.withLock {
            val address = "$host:$port"
            userDisconnected = false
            closeCurrent()
            _state.value = ConnectionState.Connecting(address)
            try {
                val d = Dadb.create(host, port, keyPair, connectTimeout = CONNECT_TIMEOUT_MS, keepAlive = true)
                val probe = withTimeoutOrNull(PROBE_TIMEOUT_MS) {
                    scope.async { d.shell(PROBE_COMMAND) }.await()
                }
                if (probe == null) {
                    runCatching { d.close() }
                    _state.value = ConnectionState.Failed(address, "Устройство не ответило за ${PROBE_TIMEOUT_MS / 1000} с")
                    return@withLock false
                }
                val lines = probe.output.lines()
                val info = DeviceInfo(
                    model = lines.getOrElse(0) { "" }.trim(),
                    android = lines.getOrElse(1) { "" }.trim(),
                    product = lines.getOrElse(2) { "" }.trim(),
                    sdk = lines.getOrElse(3) { "" }.trim().toIntOrNull() ?: 0,
                    root = lines.getOrElse(4) { "" }.trim() == "0",
                )
                dadb = d
                _state.value = ConnectionState.Connected(address, info)
                startWatchdog(d, address)
                true
            } catch (e: Exception) {
                _state.value = ConnectionState.Failed(address, e.describe())
                false
            }
        }
    }

    /**
     * Same as `adb root` / `adb unroot`: adbd answers one line and, if it agrees, restarts itself with
     * the new uid, which drops the session; then the same address is reconnected.
     */
    suspend fun setRoot(enable: Boolean): String = withContext(Dispatchers.IO) {
        val d = requireDadb()
        val address = (_state.value as? ConnectionState.Connected)?.address ?: throw NotConnectedException()
        val reply = withTimeoutOrNull(PROBE_TIMEOUT_MS) {
            scope.async {
                runCatching { d.open(if (enable) "root:" else "unroot:").use { it.source.readUtf8Line() } }.getOrNull()
            }.await()
        }.orEmpty().trim()
        if (reply.isNotEmpty() && !reply.startsWith("restarting")) return@withContext reply
        val ours = connectMutex.withLock {
            // The user may have disconnected or switched devices while adbd was answering.
            (dadb === d).also { if (it) { closeCurrent(); _state.value = ConnectionState.Connecting(address) } }
        }
        if (!ours) return@withContext reply.ifEmpty { "Отключено" }
        val host = address.substringBeforeLast(':')
        val port = address.substringAfterLast(':').toInt()
        // In the manager's scope: leaving the screen mustn't strand the state at Connecting.
        scope.async {
            repeat(ROOT_RECONNECT_TRIES) {
                delay(ROOT_RECONNECT_DELAY_MS)
                if (userDisconnected) {
                    _state.compareAndSet(ConnectionState.Connecting(address), ConnectionState.Disconnected)
                    return@async "Отключено"
                }
                if (connect(host, port)) {
                    val root = (_state.value as? ConnectionState.Connected)?.info?.root == true
                    return@async when {
                        root == enable -> reply.ifEmpty { "adbd перезапущен" }
                        enable -> "adbd перезапустился, но остался без root"
                        else -> "adbd перезапустился, но остался root"
                    }
                }
            }
            "Не удалось переподключиться после перезапуска adbd"
        }.await()
    }

    suspend fun disconnect(byUser: Boolean = true) = withContext(Dispatchers.IO) {
        connectMutex.withLock {
            if (byUser) userDisconnected = true
            closeCurrent()
            _state.value = ConnectionState.Disconnected
        }
    }

    private fun closeCurrent() {
        watchdog?.cancel()
        watchdog = null
        dadb?.let { runCatching { it.close() } }
        dadb = null
    }

    /** Pings the head unit; a dead socket would otherwise block reads forever. One missed ping is tolerated. */
    private fun startWatchdog(d: Dadb, address: String) {
        watchdog = scope.launch {
            var missed = 0
            while (isActive) {
                delay(WATCHDOG_PERIOD_MS)
                val alive = withTimeoutOrNull(WATCHDOG_TIMEOUT_MS) {
                    scope.async { runCatching { d.shell("echo 1").exitCode == 0 }.getOrDefault(false) }.await()
                } ?: false
                missed = if (alive) 0 else missed + 1
                if (missed >= WATCHDOG_MISSES && dadb === d) {
                    runCatching { d.close() }
                    dadb = null
                    _state.value = ConnectionState.Failed(address, "Связь с ГУ потеряна")
                    break
                }
            }
        }
    }

    private fun requireDadb(): Dadb = dadb ?: throw NotConnectedException()

    suspend fun run(command: String): CommandResult = withContext(Dispatchers.IO) {
        val response = requireDadb().shell(command)
        CommandResult(response.output.trimEnd(), response.exitCode, response.errorOutput.trimEnd())
    }

    /** Streams a command's output until it exits or the collector is cancelled (which kills the remote process). */
    fun stream(command: String): Flow<ShellEvent> = callbackFlow {
        val shell = withContext(Dispatchers.IO) { requireDadb().openShell(command) }
        val reader = launch(Dispatchers.IO) {
            val out = Utf8Decoder()
            val err = Utf8Decoder()
            try {
                while (isActive) {
                    when (val packet = shell.read()) {
                        is AdbShellPacket.StdOut -> send(ShellEvent.Out(out.decode(packet.payload)))
                        is AdbShellPacket.StdError -> send(ShellEvent.Err(err.decode(packet.payload)))
                        is AdbShellPacket.Exit -> {
                            send(ShellEvent.Exit(packet.payload.firstOrNull()?.toInt()?.and(0xff) ?: 0))
                            break
                        }
                    }
                }
                channel.close()
            } catch (e: Exception) {
                channel.close(e)
            }
        }
        awaitClose {
            reader.cancel()
            runCatching { shell.close() }
        }
    }

    /**
     * Uploads the APK through `exec:cat` and runs `pm install`. dadb's own push/install send data
     * without flow control, and the head unit's Android 8 adbd resets the connection under such a flood.
     */
    suspend fun install(
        apk: File,
        name: String = "app.apk",
        onProgress: (sent: Long, total: Long) -> Unit = { _, _ -> },
    ): CommandResult =
        withContext(Dispatchers.IO) {
            val d = requireDadb()
            val remote = "/data/local/tmp/dfadb-${System.currentTimeMillis()}.apk"
            try {
                upload(d, apk, remote, onProgress)
                installWithFallbacks(d, remote, name)
            } finally {
                runCatching { d.shell("rm -f '$remote'") }
            }
        }

    /**
     * Some vendor firmwares refuse `pm install` from adb (e.g. "Not allowed to install apk.") while installs started
     * on the device itself go through. So after plain `pm install` this tries, in order: `cmd package install`
     * (bypasses pm.jar), as the system installer's own uid via `su` (silent, like an on-device install), claiming the system installer from the shell, streaming
     * through stdin like newer `adb install`, and without the downgrade flag. Every attempt is reported.
     * As a last resort the APK is left in Download and, with `su`, the device's installer screen is opened for it.
     */
    private fun installWithFallbacks(d: Dadb, remote: String, name: String): CommandResult {
        val first = d.shell("pm install -r -d '$remote'")
        if (installSucceeded(first.exitCode, first.allOutput)) return CommandResult(first.allOutput.trimEnd(), 0)

        val installer = d.shell("pm list packages packageinstaller").output.lines()
            .map { it.removePrefix("package:").trim() }
            .let { pkgs -> SYSTEM_INSTALLERS.firstOrNull { it in pkgs } ?: pkgs.firstOrNull { it.isNotEmpty() } }
        val su = d.shell("su 0 id -u 2>/dev/null").output.trim() == "0"
        val i = installer?.let { "-i $it " }.orEmpty()
        val attempts = buildList {
            // Goes straight to system_server, skipping pm.jar where some firmwares put their install ban.
            add("cmd package install -r -d -S <size> < <apk>" to "cmd package install -r -d -S \$(stat -c %s '$remote') < '$remote'")
            if (su && installer != null) {
                add(
                    "su <uid $installer> pm install -r -d $i<apk>" to
                        "u=\$(dumpsys package $installer 2>/dev/null | grep -m1 -o 'userId=[0-9]*' | cut -d= -f2); " +
                        "chmod 644 '$remote' 2>/dev/null; su \$u pm install -r -d $i'$remote'",
                )
            }
            if (installer != null) add("pm install -r -d $i<apk>" to "pm install -r -d $i'$remote'")
            add("pm install -r -d $i-S <size> < <apk>" to "pm install -r -d $i-S \$(stat -c %s '$remote') < '$remote'")
            add("pm install -r $i<apk>" to "pm install -r $i'$remote'")
        }
        val log = StringBuilder("$ pm install -r -d <apk>\n${first.allOutput.trim()}")
        for ((label, cmd) in attempts) {
            val r = d.shell(cmd)
            log.append("\n\n$ ").append(label).append('\n').append(r.allOutput.trim())
            if (installSucceeded(r.exitCode, r.allOutput)) return CommandResult(log.toString(), 0)
        }
        val logcat = runCatching {
            d.shell("logcat -d -t 400 | grep -iE 'install|PackageManager' | tail -n 15").output.trim()
        }.getOrDefault("")
        if (logcat.isNotEmpty()) log.append("\n\nlogcat:\n").append(logcat)

        // Kept on purpose: the user installs it from here by hand.
        // Own prefix and timestamp so a file the user keeps in Download is never overwritten.
        val shared = "/sdcard/Download/dfadb-${System.currentTimeMillis()}-" + name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        // No chmod: on FUSE-backed /sdcard it fails while the file is already readable to every app.
        val copied = d.shell("cp '$remote' '$shared'").exitCode == 0
        log.append("\n\n")
        if (!copied) return CommandResult(log.append("Не удалось скопировать APK в $shared").toString(), 1)
        val ui = su && installer != null && d.shell(
            "su 0 am start -n $installer/com.android.packageinstaller.PackageInstallerActivity " +
                "-a android.intent.action.VIEW -d 'file://$shared' -t application/vnd.android.package-archive -f 0x10000000",
        ).allOutput.let { !it.contains("Error") && !it.contains("Exception") }
        log.append(
            if (ui) "APK скопирован в $shared. На экране ГУ открыт системный установщик: подтверди установку там."
            else "APK скопирован в $shared. Открой его на ГУ в файловом менеджере и установи.",
        )
        return CommandResult(log.toString(), 1)
    }

    /**
     * Sends the file in segments, waiting after each one until it has fully landed on the device.
     *
     * dadb checksums its whole per-stream packet buffer instead of only the bytes sent, which Android 8
     * adbd rejects for a short packet following a longer one. So every stream carries packets of one
     * size only, and the short tail goes through its own fresh stream. A segment that stops growing on
     * the device restarts the upload into a fresh file with smaller segments.
     */
    private fun upload(d: Dadb, file: File, remote: String, onProgress: (Long, Long) -> Unit) {
        val size = file.length()
        val buf = ByteArray(UPLOAD_PACKET)
        var sent = 0L
        var perSegment = UPLOAD_SEGMENT_PACKETS
        onProgress(0, size)
        java.io.RandomAccessFile(file, "r").use { input ->
            while (sent < size) {
                val packets = minOf((size - sent) / UPLOAD_PACKET, perSegment.toLong()).toInt()
                val packetSize = if (packets > 0) UPLOAD_PACKET else (size - sent).toInt()
                val count = if (packets > 0) packets else 1
                val target = sent + count.toLong() * packetSize
                input.seek(sent)
                val landed = d.open("exec:cat >> '$remote'").use { stream ->
                    repeat(count) {
                        input.readFully(buf, 0, packetSize)
                        stream.sink.write(buf, 0, packetSize)
                        stream.sink.flush()
                    }
                    // adbd drops data still queued for `cat` once the stream is closed.
                    awaitRemoteSize(d, remote, target)
                }
                if (landed == target) {
                    sent = target
                    onProgress(sent, size)
                    continue
                }
                // Some adbd builds (seen on an Android TV box) lose data when many packets arrive unacknowledged:
                // start over with smaller segments. The stalled `cat` may still flush late bytes into its open fd,
                // so the file is unlinked and recreated rather than truncated.
                if (perSegment == 1) throw IllegalStateException("APK не дошёл до устройства целиком ($landed из $target байт)")
                perSegment = maxOf(1, perSegment / 4)
                val cleared = d.shell("rm -f '$remote' && [ ! -e '$remote' ] && echo ok").output.trim()
                if (cleared != "ok") throw IllegalStateException("APK не дошёл до устройства целиком ($landed из $target байт)")
                sent = 0
                onProgress(sent, size)
            }
        }
    }

    /** Waits until the remote file has [expected] bytes; returns its size, or the size it got stuck at. */
    private fun awaitRemoteSize(d: Dadb, remote: String, expected: Long): Long {
        var last = -1L
        var lastChange = System.currentTimeMillis()
        while (true) {
            val actual = d.shell("stat -c %s '$remote' 2>/dev/null").output.trim().toLongOrNull() ?: 0
            if (actual == expected) return actual
            val now = System.currentTimeMillis()
            if (actual != last) {
                last = actual
                lastChange = now
            } else if (now - lastChange > SEGMENT_STALL_MS) {
                return actual
            }
            Thread.sleep(30)
        }
    }

    suspend fun uninstall(packageName: String): CommandResult = withContext(Dispatchers.IO) {
        when (val result = requireDadb().uninstall(packageName)) {
            is UninstallResult.Success -> CommandResult("Success", 0)
            is UninstallResult.Failure -> CommandResult("", result.exitCode, result.reason)
            else -> CommandResult(result.toString(), 1)
        }
    }

    /** Raw PNG bytes of the head unit screen via `exec:screencap -p` (binary-safe, no shell mangling). */
    suspend fun screenshotPng(): ByteArray = withContext(Dispatchers.IO) {
        requireDadb().open("exec:screencap -p").use { it.source.readByteArray() }
    }

    fun tempFile(name: String) = File(cacheDir, name)

    /**
     * Labels and icons of [packages], rendered on the head unit by the bundled helper started via `app_process`,
     * so only small PNGs travel instead of whole APKs. [helper] is uploaded once per content version.
     */
    suspend fun appMeta(helper: File, packages: List<String>, sizePx: Int): Map<String, AppMeta> =
        withContext(Dispatchers.IO) {
            if (packages.isEmpty()) return@withContext emptyMap()
            val d = requireDadb()
            val remote = helperMutex.withLock { ensureUploaded(d, helper) }
            val args = packages.joinToString(" ") { "'" + it.replace("'", "'\\''") + "'" }
            val r = d.shell("CLASSPATH='$remote' app_process / $ICON_HELPER_CLASS $sizePx $args")
            if (r.exitCode != 0 && r.output.isBlank()) error(r.errorOutput.trim().ifEmpty { "app_process: код ${r.exitCode}" })
            parseAppMeta(r.output)
        }

    private fun ensureUploaded(d: Dadb, file: File): String {
        val crc = java.util.zip.CRC32().apply { update(file.readBytes()) }.value
        val remote = "/data/local/tmp/dfadb-${file.nameWithoutExtension}-${crc.toString(16)}.${file.extension}"
        val size = d.shell("stat -c %s '$remote' 2>/dev/null").output.trim().toLongOrNull()
        if (size != file.length()) {
            d.shell("rm -f /data/local/tmp/dfadb-${file.nameWithoutExtension}-*")
            upload(d, file, remote) { _, _ -> }
        }
        return remote
    }

    suspend fun stats(): DeviceStats {
        val out = run("cat /proc/meminfo; echo $STATS_SPLIT; stat -f -c '%S %b %f %a' /data").output
        return DeviceStats(parseMemInfo(out.substringBefore(STATS_SPLIT)), parseStatFs(out.substringAfter(STATS_SPLIT, "")))
    }

    companion object {
        private const val STATS_SPLIT = "--dfadb--"

        fun parseMemInfo(text: String): Usage? {
            val kb = text.lineSequence().mapNotNull { line ->
                val key = line.substringBefore(':', "").trim()
                line.substringAfter(':').trim().substringBefore(' ').toLongOrNull()?.let { key to it }
            }.toMap()
            val total = kb["MemTotal"] ?: return null
            val free = kb["MemAvailable"] ?: ((kb["MemFree"] ?: 0) + (kb["Buffers"] ?: 0) + (kb["Cached"] ?: 0))
            return Usage(total - free, free, total)
        }

        /** Output of `stat -f -c '%S %b %f %a'`: block size, total, free and available-to-apps blocks. */
        fun parseStatFs(text: String): Usage? {
            val n = text.trim().lineSequence().lastOrNull()?.trim()?.split(Regex("\\s+"))?.map { it.toLongOrNull() ?: return null }
            if (n == null || n.size < 4 || n[0] <= 0) return null
            val (size, total, free, avail) = n
            return Usage((total - free) * size / 1024, avail * size / 1024, total * size / 1024)
        }

        private const val ICON_HELPER_CLASS = "com.solumcrabro.dongfengadbtool.helper.IconDump"

        /** Parses `package\tlabel\tbase64 PNG` lines; packages the helper couldn't resolve get empty metadata. */
        fun parseAppMeta(output: String): Map<String, AppMeta> = output.lineSequence()
            .map { it.trimEnd('\r').split('\t') }
            .filter { it.size == 3 && it[0].isNotBlank() }
            .associate { (pkg, label, icon) ->
                pkg to AppMeta(label, icon.takeIf { it.isNotEmpty() }?.let { runCatching { java.util.Base64.getDecoder().decode(it) }.getOrNull() })
            }

        private const val UPLOAD_PACKET = 4000
        private val SYSTEM_INSTALLERS = listOf("com.android.packageinstaller", "com.google.android.packageinstaller")

        fun installSucceeded(exitCode: Int, output: String) = exitCode == 0 && output.contains("Success")
        private const val UPLOAD_SEGMENT_PACKETS = 64
        private const val SEGMENT_STALL_MS = 3_000L
        private const val CONNECT_TIMEOUT_MS = 5_000
        private const val PROBE_TIMEOUT_MS = 8_000L
        private const val WATCHDOG_PERIOD_MS = 5_000L
        private const val WATCHDOG_TIMEOUT_MS = 6_000L
        private const val WATCHDOG_MISSES = 2
        private const val ROOT_RECONNECT_TRIES = 10
        private const val ROOT_RECONNECT_DELAY_MS = 1_500L
        private const val PROBE_COMMAND =
            "getprop ro.product.model; getprop ro.build.version.release; getprop ro.build.product; getprop ro.build.version.sdk; id -u"
    }
}

fun Throwable.describe(): String {
    val parts = mutableListOf<String>()
    generateSequence(this) { it.cause }
        .mapNotNull { it.message?.takeIf(String::isNotBlank) }
        .forEach { msg -> if (parts.none { msg in it }) parts += msg }
    return parts.joinToString(" → ").ifBlank { javaClass.simpleName }
}
