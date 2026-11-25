package com.solumcrabro.dongfengadbtool.adb

import dadb.AdbKeyPair
import dadb.AdbShellPacket
import dadb.Dadb
import dadb.InstallResult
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

data class DeviceInfo(val model: String, val android: String, val product: String, val sdk: Int)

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

class NotConnectedException : IllegalStateException("Нет подключения к ГУ")

/** Single ADB connection to the head unit over TCP, implemented with dadb (no adb binary). */
class AdbManager(private val filesDir: File, private val cacheDir: File) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectMutex = Mutex()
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

    suspend fun connect(host: String, port: Int): Boolean = withContext(Dispatchers.IO) {
        connectMutex.withLock {
            val address = "$host:$port"
            closeCurrent()
            _state.value = ConnectionState.Connecting(address)
            try {
                val d = Dadb.create(host, port, keyPair, connectTimeout = CONNECT_TIMEOUT_MS, keepAlive = true)
                val probe = withTimeoutOrNull(PROBE_TIMEOUT_MS) {
                    scope.async { d.shell(PROBE_COMMAND) }.await()
                }
                if (probe == null) {
                    runCatching { d.close() }
                    _state.value = ConnectionState.Failed(address, "ГУ не ответила за ${PROBE_TIMEOUT_MS / 1000} с")
                    return@withLock false
                }
                val lines = probe.output.lines()
                val info = DeviceInfo(
                    model = lines.getOrElse(0) { "" }.trim(),
                    android = lines.getOrElse(1) { "" }.trim(),
                    product = lines.getOrElse(2) { "" }.trim(),
                    sdk = lines.getOrElse(3) { "" }.trim().toIntOrNull() ?: 0,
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

    suspend fun disconnect() = withContext(Dispatchers.IO) {
        connectMutex.withLock {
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

    /** Pings the head unit; a dead socket would otherwise block reads forever. */
    private fun startWatchdog(d: Dadb, address: String) {
        watchdog = scope.launch {
            while (isActive) {
                delay(WATCHDOG_PERIOD_MS)
                val alive = withTimeoutOrNull(WATCHDOG_TIMEOUT_MS) {
                    scope.async { runCatching { d.shell("echo 1").exitCode == 0 }.getOrDefault(false) }.await()
                } ?: false
                if (!alive && dadb === d) {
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

    suspend fun install(apk: File): CommandResult = withContext(Dispatchers.IO) {
        when (val result = requireDadb().install(apk, "-r", "-d")) {
            is InstallResult.Success -> CommandResult("Success", 0)
            is InstallResult.Failure -> CommandResult("", 1, result.reason)
            else -> CommandResult(result.toString(), 1)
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

    private companion object {
        const val CONNECT_TIMEOUT_MS = 5_000
        const val PROBE_TIMEOUT_MS = 8_000L
        const val WATCHDOG_PERIOD_MS = 5_000L
        const val WATCHDOG_TIMEOUT_MS = 6_000L
        const val PROBE_COMMAND =
            "getprop ro.product.model; getprop ro.build.version.release; getprop ro.build.product; getprop ro.build.version.sdk"
    }
}

fun Throwable.describe(): String {
    val chain = generateSequence(this) { it.cause }.mapNotNull { it.message?.takeIf(String::isNotBlank) }.toList()
    return chain.distinct().joinToString(" → ").ifBlank { javaClass.simpleName }
}
