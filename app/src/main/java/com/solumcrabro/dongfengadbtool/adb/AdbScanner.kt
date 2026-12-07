package com.solumcrabro.dongfengadbtool.adb

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.DataInputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger

/** A local IPv4 network of this phone; at most a /24 around [self] is scanned. */
data class Subnet(val iface: String, val self: String, val prefix: Int) {
    val hosts: List<String>
        get() {
            val bits = prefix.coerceIn(MIN_PREFIX, 30)
            val mask = -1 shl (32 - bits)
            val base = ipToInt(self) and mask
            return (1 until (1 shl (32 - bits)) - 1).map { intToIp(base + it) }
        }

    val label get() = "$iface: ${intToIp(ipToInt(self) and (-1 shl (32 - prefix.coerceIn(MIN_PREFIX, 30))))}/${prefix.coerceIn(MIN_PREFIX, 30)}"

    private companion object {
        const val MIN_PREFIX = 24
        fun ipToInt(ip: String) = ip.split('.').fold(0) { acc, s -> (acc shl 8) or s.toInt() }
        fun intToIp(v: Int) = (3 downTo 0).joinToString(".") { ((v ushr (it * 8)) and 0xff).toString() }
    }
}

data class FoundDevice(val host: String, val port: Int, val kind: Kind, val model: String, val self: Boolean) {
    enum class Kind { Ready, NeedsAuth, Tls }

    val address get() = "$host:$port"
}

sealed interface ScanEvent {
    data class Progress(val done: Int, val total: Int) : ScanEvent
    data class Found(val device: FoundDevice) : ScanEvent
}

/** Finds ADB-over-TCP servers in the phone's local networks by connecting and checking the ADB handshake. */
object AdbScanner {
    private const val CONNECT_TIMEOUT_MS = 600
    private const val READ_TIMEOUT_MS = 1_500
    private const val PROBE_MS = 2_500L
    private const val PARALLEL = 96
    private const val A_CNXN = 0x4e584e43
    private const val A_AUTH = 0x48545541
    private const val A_STLS = 0x534c5453
    private const val A_VERSION = 0x01000000
    private const val MAX_DATA = 4096

    /** Mobile data, VPN and emulator radio links: never a place for nearby devices. */
    private val SKIPPED = listOf("rmnet", "ccmni", "radio", "tun", "ppp", "dummy", "ipsec", "clat", "v4-", "lo")

    fun subnets(): List<Subnet> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { ni -> ni.isUp && !ni.isLoopback && SKIPPED.none { ni.name.startsWith(it) } }
            .flatMap { ni ->
                ni.interfaceAddresses.mapNotNull { ia ->
                    (ia.address as? Inet4Address)?.let { Subnet(ni.name, it.hostAddress ?: return@let null, ia.networkPrefixLength.toInt()) }
                }
            }
            .distinctBy { it.label }
    }.getOrDefault(emptyList())

    fun parsePorts(text: String): List<Int> =
        text.split(',', ' ', ';').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..65535 }.distinct()

    fun scan(subnets: List<Subnet>, ports: List<Int>): Flow<ScanEvent> = channelFlow {
        val targets = subnets.flatMap { s -> s.hosts.map { it to s.self } }.distinctBy { it.first }
            .flatMap { (host, self) -> ports.map { Triple(host, it, host == self) } }
        val done = AtomicInteger()
        send(ScanEvent.Progress(0, targets.size))
        val gate = Semaphore(PARALLEL)
        coroutineScope {
            for ((host, port, self) in targets) launch {
                gate.withPermit { probe(host, port, self)?.let { send(ScanEvent.Found(it)) } }
                report(done.incrementAndGet(), targets.size)
            }
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun ProducerScope<ScanEvent>.report(done: Int, total: Int) {
        if (done == total || done % 16 == 0) send(ScanEvent.Progress(done, total))
    }

    /** Bounded by [PROBE_MS] in total and closes the socket on cancellation, so a slow or silent peer can't stall the scan. */
    suspend fun probe(host: String, port: Int, self: Boolean = false): FoundDevice? = coroutineScope {
        val socket = Socket()
        val watchdog = launch(Dispatchers.Default) {
            try {
                delay(PROBE_MS)
            } finally {
                socket.close()
            }
        }
        try {
            probe(socket, host, port, self)
        } finally {
            watchdog.cancel()
        }
    }

    private fun probe(socket: Socket, host: String, port: Int, self: Boolean): FoundDevice? = try {
        socket.use { s ->
            s.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            s.soTimeout = READ_TIMEOUT_MS
            s.getOutputStream().apply { write(connectPacket()); flush() }
            val input = DataInputStream(s.getInputStream())
            val header = ByteArray(24).also(input::readFully)
            val h = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            val command = h.getInt(0)
            when (command) {
                A_CNXN -> {
                    val len = h.getInt(12).coerceIn(0, MAX_DATA)
                    val banner = String(ByteArray(len).also(input::readFully))
                    FoundDevice(host, port, FoundDevice.Kind.Ready, modelFromBanner(banner), self)
                }
                A_AUTH -> FoundDevice(host, port, FoundDevice.Kind.NeedsAuth, "", self)
                A_STLS -> FoundDevice(host, port, FoundDevice.Kind.Tls, "", self)
                else -> null
            }
        }
    } catch (_: Exception) {
        null
    }

    /** `device::ro.product.name=x;ro.product.model=y;ro.product.device=z;features=…` → `y`. */
    fun modelFromBanner(banner: String): String {
        val props = banner.substringAfter("::", "").split(';')
            .mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }
            .toMap()
        return (props["ro.product.model"] ?: props["ro.product.name"] ?: props["ro.product.device"] ?: "").trim()
    }

    private fun connectPacket(): ByteArray {
        val payload = "host::\u0000".toByteArray()
        return ByteBuffer.allocate(24 + payload.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(A_CNXN).putInt(A_VERSION).putInt(MAX_DATA).putInt(payload.size)
            .putInt(payload.sumOf { it.toInt() and 0xff }).putInt(A_CNXN.inv())
            .put(payload).array()
    }
}
