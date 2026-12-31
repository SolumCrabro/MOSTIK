package com.solumcrabro.dongfengadbtool.ui.screens

import android.app.Application
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.solumcrabro.dongfengadbtool.AdbToolApp
import com.solumcrabro.dongfengadbtool.adb.AdbScanner
import com.solumcrabro.dongfengadbtool.adb.ConnectionState
import com.solumcrabro.dongfengadbtool.adb.DeviceStats
import com.solumcrabro.dongfengadbtool.adb.FoundDevice
import com.solumcrabro.dongfengadbtool.adb.ScanEvent
import com.solumcrabro.dongfengadbtool.adb.Subnet
import com.solumcrabro.dongfengadbtool.adb.Usage
import com.solumcrabro.dongfengadbtool.adb.describe
import com.solumcrabro.dongfengadbtool.data.SavedDevice
import com.solumcrabro.dongfengadbtool.ui.Bad
import com.solumcrabro.dongfengadbtool.ui.BigButton
import com.solumcrabro.dongfengadbtool.ui.BtnBg
import com.solumcrabro.dongfengadbtool.ui.BtnBorder
import com.solumcrabro.dongfengadbtool.ui.ButtonShape
import com.solumcrabro.dongfengadbtool.ui.CardBg
import com.solumcrabro.dongfengadbtool.ui.ConfirmDialog
import com.solumcrabro.dongfengadbtool.ui.DeepBg
import com.solumcrabro.dongfengadbtool.ui.DialogShape
import com.solumcrabro.dongfengadbtool.ui.Mono
import com.solumcrabro.dongfengadbtool.ui.MostikSwitch
import com.solumcrabro.dongfengadbtool.ui.MostikTextField
import com.solumcrabro.dongfengadbtool.ui.Muted
import com.solumcrabro.dongfengadbtool.ui.Ok
import com.solumcrabro.dongfengadbtool.ui.SectionCard
import com.solumcrabro.dongfengadbtool.ui.TextPrimary
import com.solumcrabro.dongfengadbtool.ui.Warn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.Locale

data class DisplaySettings(val physical: Int?, val density: Int?, val fontScale: Float)

class ConnectViewModel(app: Application) : AndroidViewModel(app) {
    private val tool = app as AdbToolApp
    val state = tool.adb.state

    var host by mutableStateOf(tool.prefs.host)
    var port by mutableStateOf(tool.prefs.port.toString())
    var autoConnect by mutableStateOf(tool.prefs.autoConnect)
        private set

    var devices by mutableStateOf(tool.prefs.devices)
        private set
    var stats by mutableStateOf<DeviceStats?>(null)
        private set
    var statsLoading by mutableStateOf(false)
        private set
    var display by mutableStateOf<DisplaySettings?>(null)
        private set
    var displayBusy by mutableStateOf(false)
        private set

    var scanPorts by mutableStateOf(tool.prefs.scanPorts)
        private set
    var subnets by mutableStateOf<List<Subnet>>(emptyList())
        private set
    var scanProgress by mutableStateOf<Pair<Int, Int>?>(null)
        private set
    var scanned by mutableStateOf(false)
        private set
    val found = mutableStateListOf<FoundDevice>()
    private var scanJob: Job? = null

    init {
        viewModelScope.launch {
            state.map { (it as? ConnectionState.Connected)?.address }.distinctUntilChanged().collect { address ->
                stats = null
                display = null
                if (address != null) {
                    refreshStats()
                    changeDisplay(null)
                }
            }
        }
        subnets = AdbScanner.subnets()
    }

    fun updateScanPorts(value: String) {
        scanPorts = value
        tool.prefs.scanPorts = value
    }

    fun connect() {
        viewModelScope.launch { connectNow(host, port) }
    }

    fun connectTo(host: String, port: Int) {
        this.host = host
        this.port = port.toString()
        connect()
    }

    private suspend fun connectNow(host: String, port: String) {
        val p = port.trim().toIntOrNull() ?: return
        val h = host.trim()
        if (h.isEmpty()) return
        tool.prefs.host = h
        tool.prefs.port = p
        tool.adb.connect(h, p)
    }

    var rootBusy by mutableStateOf(false)
        private set
    var rootMessage by mutableStateOf<String?>(null)
        private set

    /** `target` is empty for a normal reboot or `recovery`. adbd goes down with the device; auto-connect brings it back. */
    fun reboot(target: String) {
        rootMessage = null
        viewModelScope.launch {
            rootMessage = runCatching { tool.adb.run("reboot $target".trim()) }
                .fold({ "Перезагружаю…" }, { "Перезагружаю… (${it.describe()})" })
        }
    }

    fun setRoot(enable: Boolean) {
        if (rootBusy) return
        rootBusy = true
        rootMessage = null
        viewModelScope.launch {
            rootMessage = runCatching { tool.adb.setRoot(enable) }.getOrElse { it.describe() }
            rootBusy = false
        }
    }

    fun disconnect() {
        viewModelScope.launch { tool.adb.disconnect(byUser = true) }
    }

    fun updateAutoConnect(value: Boolean) {
        autoConnect = value
        tool.prefs.autoConnect = value
        // A failed connection is only kept for retries; without them drop it so ConnectionService stops.
        if (!value && state.value is ConnectionState.Failed) viewModelScope.launch { tool.adb.disconnect(byUser = false) }
    }

    fun refreshStats() {
        viewModelScope.launch {
            statsLoading = true
            try {
                stats = tool.adb.stats()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                stats = null
            } finally {
                statsLoading = false
            }
        }
    }

    /** Runs `command` (if any) on the device, then re-reads its DPI and font scale. */
    fun changeDisplay(command: String?) {
        viewModelScope.launch {
            displayBusy = true
            val address = (state.value as? ConnectionState.Connected)?.address
            try {
                command?.let { tool.adb.run(it) }
                val r = tool.adb.run("wm density; echo '---'; settings get system font_scale").output
                val (physical, override) = parseDensity(r.substringBefore("---"))
                // Another device may have been connected meanwhile.
                if ((state.value as? ConnectionState.Connected)?.address != address) return@launch
                display = DisplaySettings(physical, override ?: physical, r.substringAfter("---").trim().toFloatOrNull() ?: 1f)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                display = null
            } finally {
                displayBusy = false
            }
        }
    }

    fun setDensity(value: Int?) = changeDisplay(if (value == null) "wm density reset" else "wm density $value")

    fun setFontScale(value: Float) = changeDisplay("settings put system font_scale ${String.format(Locale.US, "%.2f", value)}")

    /** Opens an already saved address for editing, keeping its name, instead of adding a duplicate. */
    fun editFor(host: String, port: Int, name: String): Pair<Int?, SavedDevice> {
        val index = devices.indexOfFirst { it.host == host && it.port == port }
        return if (index >= 0) index to devices[index] else null to SavedDevice(name, host, port)
    }

    /** Replaces the device at [index] (or adds a new one when null); a null [device] deletes it. */
    fun saveDevice(index: Int?, device: SavedDevice?) {
        val list = devices.toMutableList()
        if (device == null) {
            index?.let(list::removeAt)
        } else {
            if (index == null) list += device else list[index] = device
            list.removeAll { it !== device && it.address == device.address }
        }
        devices = list
        tool.prefs.devices = list
    }

    fun toggleScan() {
        if (scanJob?.isActive == true) {
            scanJob?.cancel()
            return
        }
        tool.prefs.scanPorts = scanPorts
        subnets = AdbScanner.subnets()
        val ports = AdbScanner.parsePorts(scanPorts)
        found.clear()
        scanned = false
        if (ports.isEmpty() || subnets.isEmpty()) {
            scanned = true
            return
        }
        scanJob = viewModelScope.launch {
            try {
                AdbScanner.scan(subnets, ports).collect { e ->
                    when (e) {
                        is ScanEvent.Progress -> scanProgress = e.done to e.total
                        is ScanEvent.Found -> {
                            found += e.device
                            found.sortWith(compareBy({ it.self }, { it.host.split('.').map(String::toInt).fold(0L) { a, b -> a * 256 + b } }, { it.port }))
                        }
                    }
                }
            } finally {
                scanProgress = null
                scanned = true
            }
        }
    }

    val scanning get() = scanProgress != null

    companion object {
        /** `wm density` prints "Physical density: 160" and, when changed, "Override density: 200". */
        fun parseDensity(text: String): Pair<Int?, Int?> {
            fun find(label: String) = Regex("""$label density:\s*(\d+)""").find(text)?.groupValues?.get(1)?.toIntOrNull()
            return find("Physical") to find("Override")
        }
    }
}

@Composable
fun ConnectScreen(vm: ConnectViewModel) {
    val state by vm.state.collectAsState()
    val busy = state is ConnectionState.Connecting
    val current = when (val s = state) {
        is ConnectionState.Connected -> s.address
        is ConnectionState.Connecting -> s.address
        else -> null
    }
    var editing by remember { mutableStateOf<Pair<Int?, SavedDevice>?>(null) }
    var rebootTarget by remember { mutableStateOf<String?>(null) }
    var scanOpen by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (val s = state) {
            is ConnectionState.Connected -> {
                val saved = vm.devices.any { it.address == s.address }
                val host = s.address.substringBeforeLast(':')
                val port = s.address.substringAfterLast(':').toIntOrNull()
                SectionCard {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            s.info.model.ifBlank { s.address },
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                        )
                        val meta = buildList {
                            if (s.info.android.isNotBlank()) add("Android ${s.info.android} (API ${s.info.sdk})")
                            if (s.info.product.isNotBlank()) add(s.info.product)
                            add("права ${if (s.info.root) "root" else "shell"}")
                        }.joinToString(", ")
                        Text(meta, fontSize = 13.sp, color = Muted)
                        Text(s.address, fontSize = 13.sp, color = Muted, fontFamily = Mono)
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ActionTile(
                            glyph = "#",
                            label = if (s.info.root) "Shell" else "Root",
                            active = s.info.root,
                            loading = vm.rootBusy,
                            enabled = !vm.rootBusy,
                            onClick = { vm.setRoot(!s.info.root) },
                            modifier = Modifier.weight(1f),
                        )
                        ActionTile(
                            glyph = "⟳",
                            label = "Перезагр.",
                            enabled = !vm.rootBusy,
                            onClick = { rebootTarget = "" },
                            modifier = Modifier.weight(1f),
                        )
                        ActionTile(
                            glyph = "⚡",
                            label = "Recovery",
                            enabled = !vm.rootBusy,
                            onClick = { rebootTarget = "recovery" },
                            modifier = Modifier.weight(1f),
                        )
                        ActionTile(
                            glyph = if (saved) "★" else "☆",
                            label = "В избр.",
                            active = saved,
                            enabled = port != null,
                            onClick = { if (port != null) editing = vm.editFor(host, port, s.info.model) },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    vm.rootMessage?.let {
                        Text(it, fontFamily = Mono, color = Muted, fontSize = 12.sp)
                    }

                    BigButton(
                        text = "Отключить",
                        onClick = vm::disconnect,
                        modifier = Modifier.fillMaxWidth(),
                        danger = true,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    UsageCard("ОЗУ", vm.stats?.ram, vm.statsLoading, vm::refreshStats, Modifier.weight(1f))
                    UsageCard("Память", vm.stats?.storage, vm.statsLoading, vm::refreshStats, Modifier.weight(1f))
                }
                DisplayCard(vm)
            }

            is ConnectionState.Connecting -> {
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp, color = MaterialTheme.colorScheme.primary)
                        Column {
                            Text(
                                if (vm.rootBusy) "Перезапускаю adbd…" else "Подключаюсь…",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary,
                            )
                            Text(s.address, fontFamily = Mono, fontSize = 13.sp, color = Muted)
                        }
                    }
                    BigButton("Отмена", vm::disconnect, Modifier.fillMaxWidth(), danger = true)
                }
            }

            is ConnectionState.Failed -> {
                SectionCard {
                    Text("Ошибка подключения", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Bad)
                    Text(s.address, fontFamily = Mono, fontSize = 13.sp, color = Muted)
                    Text(s.message, fontFamily = Mono, fontSize = 12.sp, color = TextPrimary)
                    if (vm.autoConnect) {
                        Text("Повторю через 5 секунд", color = Muted, fontSize = 12.sp)
                    }
                }
            }

            ConnectionState.Disconnected -> Unit
        }

        SectionCard("Избранные устройства") {
            if (vm.devices.isEmpty()) {
                Text(
                    "Список пуст. Введи адрес ниже и нажми «В избранное», либо найди устройство в локальной сети.",
                    color = Muted,
                    fontSize = 13.sp,
                )
            } else {
                vm.devices.forEachIndexed { i, d ->
                    DeviceRow(
                        device = d,
                        active = d.address == current,
                        enabled = !busy,
                        onConnect = { vm.connectTo(d.host, d.port) },
                        onEdit = { editing = i to d },
                    )
                }
                Text(
                    "Долгое нажатие по устройству — изменить название, адрес или удалить.",
                    color = Muted,
                    fontSize = 12.sp,
                )
            }
        }

        SectionCard("Адрес вручную") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(2f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("IP", fontSize = 12.sp, color = Muted)
                    MostikTextField(
                        value = vm.host,
                        onValueChange = { vm.host = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = "192.168.1.100",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Порт", fontSize = 12.sp, color = Muted)
                    MostikTextField(
                        value = vm.port,
                        onValueChange = { vm.port = it.filter(Char::isDigit) },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = "5555",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
            }

            BigButton(
                text = if (state is ConnectionState.Connected) "Переподключить" else "Подключить",
                onClick = vm::connect,
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy && vm.host.isNotBlank() && vm.port.toIntOrNull() in 1..65535,
                height = 52.dp,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BigButton(
                    text = "Найти в сети",
                    onClick = { scanOpen = true },
                    modifier = Modifier.weight(1f),
                    tonal = true,
                )
                BigButton(
                    text = "В избранное",
                    onClick = {
                        val h = vm.host.trim()
                        val p = vm.port.trim().toIntOrNull()
                        if (h.isNotEmpty() && p != null) editing = vm.editFor(h, p, "")
                    },
                    modifier = Modifier.weight(1f),
                    enabled = vm.host.isNotBlank() && vm.port.toIntOrNull() in 1..65535,
                    tonal = true,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Подключаться автоматически", Modifier.weight(1f), fontSize = 15.sp, color = TextPrimary)
                MostikSwitch(vm.autoConnect, vm::updateAutoConnect)
            }
        }
    }

    if (scanOpen) {
        ScanDialog(
            vm = vm,
            busy = busy,
            onConnect = { host, port ->
                scanOpen = false
                vm.connectTo(host, port)
            },
            onSave = { d -> editing = vm.editFor(d.host, d.port, d.model) },
            onDismiss = { scanOpen = false },
        )
    }

    rebootTarget?.let { target ->
        ConfirmDialog(
            title = if (target.isEmpty()) "Перезагрузить устройство?" else "Перезагрузить в recovery?",
            text = if (target.isEmpty()) "Связь пропадёт, после загрузки приложение переподключится само, если включено автоподключение."
            else "Устройство загрузится в меню recovery. Там есть сброс до заводских настроек (Wipe data / factory reset). " +
                "Управление в recovery обычно кнопками устройства, а не через ADB.",
            confirm = "Перезагрузить",
            onConfirm = { vm.reboot(target) },
            onDismiss = { rebootTarget = null },
        )
    }

    editing?.let { (index, device) ->
        DeviceDialog(
            device,
            canDelete = index != null,
            onSave = { vm.saveDevice(index, it); editing = null },
            onDelete = { vm.saveDevice(index, null); editing = null },
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun ActionTile(
    glyph: String,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    loading: Boolean = false,
    enabled: Boolean = true,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(68.dp),
        shape = ButtonShape,
        color = if (active) MaterialTheme.colorScheme.primaryContainer else BtnBg,
        border = BorderStroke(1.dp, if (active) MaterialTheme.colorScheme.primary else BtnBorder),
    ) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (loading) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.primary)
            } else {
                Text(
                    glyph,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (active) MaterialTheme.colorScheme.primary else TextPrimary,
                )
            }
            Text(
                label,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = if (active) MaterialTheme.colorScheme.primary else TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ScanDialog(
    vm: ConnectViewModel,
    busy: Boolean,
    onConnect: (String, Int) -> Unit,
    onSave: (FoundDevice) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DialogShape,
        containerColor = CardBg,
        titleContentColor = TextPrimary,
        textContentColor = TextPrimary,
        title = { Text("Поиск в сети", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    if (vm.subnets.isEmpty()) "Телефон не подключён к Wi‑Fi или Wi‑Fi Direct."
                    else "Сети: " + vm.subnets.joinToString { it.label },
                    color = Muted,
                    fontSize = 12.sp,
                    fontFamily = Mono,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    MostikTextField(
                        value = vm.scanPorts,
                        onValueChange = { vm.updateScanPorts(it.filter { c -> c.isDigit() || c == ',' || c == ' ' }) },
                        modifier = Modifier.weight(1f),
                        label = "Порты",
                        enabled = !vm.scanning,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    BigButton(
                        text = if (vm.scanning) "Стоп" else "Искать",
                        onClick = vm::toggleScan,
                        danger = vm.scanning,
                    )
                }
                vm.scanProgress?.let { (done, total) ->
                    LinearProgressIndicator(
                        progress = { if (total > 0) done.toFloat() / total else 0f },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = BtnBg,
                    )
                    Text("Проверено $done из $total", color = Muted, fontSize = 12.sp)
                }
                vm.found.forEach { d ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(ButtonShape)
                            .background(DeepBg)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            d.model.ifBlank { "Устройство ADB" } + if (d.self) " (этот телефон)" else "",
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                        )
                        Text(d.address, fontFamily = Mono, fontSize = 13.sp, color = Muted)
                        when (d.kind) {
                            FoundDevice.Kind.Ready -> Unit
                            FoundDevice.Kind.NeedsAuth -> Text("Нужно разрешить отладку на самом устройстве", color = Warn, fontSize = 12.sp)
                            FoundDevice.Kind.Tls -> Text("Беспроводная отладка с шифрованием — не поддерживается", color = Bad, fontSize = 12.sp)
                        }
                        if (d.kind != FoundDevice.Kind.Tls) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                BigButton("Подключить", { onConnect(d.host, d.port) }, Modifier.weight(1f), enabled = !busy, height = 42.dp)
                                BigButton("☆ В избр.", { onSave(d) }, Modifier.weight(1f), tonal = true, height = 42.dp)
                            }
                        }
                    }
                }
                if (vm.scanned && !vm.scanning && vm.found.isEmpty()) {
                    Text(
                        "Ничего не найдено. Проверь, что на устройстве включён ADB по сети и порт указан в списке.",
                        color = Muted,
                        fontSize = 13.sp,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Закрыть", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            }
        },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DeviceRow(
    device: SavedDevice,
    active: Boolean,
    enabled: Boolean,
    onConnect: () -> Unit,
    onEdit: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(ButtonShape)
            .background(DeepBg)
            .combinedClickable(enabled = enabled, onClick = onConnect, onLongClick = onEdit)
            .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                device.name.ifBlank { device.host },
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = if (active) MaterialTheme.colorScheme.primary else TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(device.address, fontFamily = Mono, fontSize = 13.sp, color = Muted, maxLines = 1)
        }
        BigButton(
            text = if (active) "Активно" else "Подключить",
            onClick = onConnect,
            enabled = enabled,
            tonal = !active,
            height = 42.dp,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun DeviceDialog(
    initial: SavedDevice,
    canDelete: Boolean,
    onSave: (SavedDevice) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(initial.name) }
    var host by remember { mutableStateOf(initial.host) }
    var port by remember { mutableStateOf(initial.port.toString()) }
    val valid = host.isNotBlank() && port.toIntOrNull() in 1..65535
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DialogShape,
        containerColor = CardBg,
        titleContentColor = TextPrimary,
        textContentColor = TextPrimary,
        title = { Text(if (canDelete) "Устройство" else "Сохранить устройство", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MostikTextField(name, { name = it }, Modifier.fillMaxWidth(), label = "Название")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MostikTextField(
                        host,
                        { host = it },
                        Modifier.weight(2f),
                        label = "IP",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                    MostikTextField(
                        port,
                        { port = it.filter(Char::isDigit) },
                        Modifier.weight(1f),
                        label = "Порт",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(SavedDevice(name.trim().ifBlank { host.trim() }, host.trim(), port.toInt())) },
                enabled = valid,
            ) { Text("Сохранить", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = {
            Row {
                if (canDelete) TextButton(onClick = onDelete) { Text("Удалить", color = Bad) }
                TextButton(onClick = onDismiss) { Text("Отмена", color = Muted) }
            }
        },
    )
}

@Composable
private fun UsageCard(title: String, usage: Usage?, loading: Boolean, onRefresh: () -> Unit, modifier: Modifier) {
    Surface(
        onClick = onRefresh,
        enabled = !loading,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = CardBg,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), fontSize = 15.sp, color = Muted)
                Text("↻", fontSize = 15.sp, color = Muted)
            }
            if (usage == null) {
                Text(if (loading) "…" else "—", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                Text(if (loading) "Загрузка…" else "Нет данных", fontSize = 13.sp, color = Muted)
            } else {
                val pct = (usage.fraction * 100).toInt()
                val barColor = if (pct >= 90) Bad else if (pct >= 75) Warn else Ok
                Text("$pct%", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                LinearProgressIndicator(
                    progress = { usage.fraction },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                    color = barColor,
                    trackColor = BtnBg,
                )
                Text("Свободно ${size(usage.freeKb)}", fontSize = 13.sp, color = Muted)
            }
        }
    }
}

@Composable
private fun DisplayCard(vm: ConnectViewModel) {
    val d = vm.display
    val idle = !vm.displayBusy && d != null
    SectionCard("Экран") {
        if (d == null) {
            Text(if (vm.displayBusy) "Загрузка…" else "Нет данных", color = Muted, fontSize = 14.sp)
        } else {
            val dpi = d.density ?: 160
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text("DPI $dpi", fontSize = 15.sp, color = TextPrimary)
                    d.physical?.takeIf { it != dpi }?.let {
                        Text("родной $it", fontSize = 12.sp, color = Muted)
                    }
                }
                BigButton("−", { vm.setDensity((dpi - 10).coerceAtLeast(72)) }, Modifier.width(48.dp), enabled = idle, tonal = true, contentPadding = PaddingValues(0.dp))
                BigButton("+", { vm.setDensity((dpi + 10).coerceAtMost(maxOf(640, dpi))) }, Modifier.width(48.dp), enabled = idle, tonal = true, contentPadding = PaddingValues(0.dp))
                BigButton("Сброс", { vm.setDensity(null) }, Modifier.width(86.dp), enabled = idle && d.physical != dpi, tonal = true, contentPadding = PaddingValues(horizontal = 8.dp))
            }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "Шрифт ×" + String.format(Locale.US, "%.2f", d.fontScale),
                    Modifier.weight(1f),
                    fontSize = 15.sp,
                    color = TextPrimary,
                )
                BigButton("−", { vm.setFontScale((d.fontScale - 0.05f).coerceAtLeast(0.5f)) }, Modifier.width(48.dp), enabled = idle, tonal = true, contentPadding = PaddingValues(0.dp))
                BigButton("+", { vm.setFontScale((d.fontScale + 0.05f).coerceAtMost(2f)) }, Modifier.width(48.dp), enabled = idle, tonal = true, contentPadding = PaddingValues(0.dp))
                BigButton("Сброс", { vm.setFontScale(1f) }, Modifier.width(86.dp), enabled = idle && d.fontScale != 1f, tonal = true, contentPadding = PaddingValues(horizontal = 8.dp))
            }
        }
    }
}

private fun size(kb: Long): String = when {
    kb >= 1024L * 1024 -> String.format(Locale.US, "%.1f ГБ", kb / 1024.0 / 1024.0)
    else -> "${kb / 1024} МБ"
}
