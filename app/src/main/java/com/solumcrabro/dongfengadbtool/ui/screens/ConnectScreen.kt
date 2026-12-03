package com.solumcrabro.dongfengadbtool.ui.screens

import android.app.Application
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import com.solumcrabro.dongfengadbtool.data.Prefs
import com.solumcrabro.dongfengadbtool.data.SavedDevice
import com.solumcrabro.dongfengadbtool.ui.Bad
import com.solumcrabro.dongfengadbtool.ui.BigButton
import com.solumcrabro.dongfengadbtool.ui.ConfirmDialog
import com.solumcrabro.dongfengadbtool.ui.Mono
import com.solumcrabro.dongfengadbtool.ui.Muted
import com.solumcrabro.dongfengadbtool.ui.Ok
import com.solumcrabro.dongfengadbtool.ui.SectionCard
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
    var launcherPackage by mutableStateOf(tool.prefs.launcherPackage)
        private set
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

    fun updateLauncherPackage(value: String) {
        launcherPackage = value
        tool.prefs.launcherPackage = value.trim()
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

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SectionCard("Статус") {
            when (val s = state) {
                ConnectionState.Disconnected -> Text("Не подключено", color = Muted)
                is ConnectionState.Connecting -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.padding(end = 12.dp))
                    Text(if (vm.rootBusy) "Перезапускаю adbd на ${s.address}…" else "Подключаюсь к ${s.address}…")
                }
                is ConnectionState.Failed -> {
                    Text("Ошибка подключения к ${s.address}", color = Bad)
                    Text(s.message, fontFamily = Mono, style = MaterialTheme.typography.bodySmall)
                    if (vm.autoConnect) Text("Повторю через 5 секунд", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
                is ConnectionState.Connected -> {
                    Text("Подключено: ${s.address}", color = Ok, style = MaterialTheme.typography.titleMedium)
                    InfoLine("Модель", s.info.model)
                    InfoLine("Продукт", s.info.product)
                    InfoLine("Android", "${s.info.android} (API ${s.info.sdk})")
                    InfoLine("Права adbd", if (s.info.root) "root" else "shell")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { vm.setRoot(!s.info.root) }, enabled = !vm.rootBusy) {
                            Text(if (s.info.root) "# Выйти из root" else "# Подключиться как root")
                        }
                        if (vm.rootBusy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                    Row {
                        TextButton(onClick = { rebootTarget = "" }, enabled = !vm.rootBusy) { Text("⟳ Перезагрузить") }
                        TextButton(onClick = { rebootTarget = "recovery" }, enabled = !vm.rootBusy) { Text("⟳ В recovery") }
                    }
                    if (s.address != Prefs.HEAD_UNIT.address) {
                        val saved = vm.devices.any { it.address == s.address }
                        val host = s.address.substringBeforeLast(':')
                        val port = s.address.substringAfterLast(':').toIntOrNull()
                        if (port != null) TextButton(onClick = { editing = vm.editFor(host, port, s.info.model) }) {
                            Text(if (saved) "★ В избранном · изменить" else "☆ Добавить в избранное")
                        }
                    }
                }
            }
            vm.rootMessage?.let { Text(it, fontFamily = Mono, color = Muted, style = MaterialTheme.typography.bodySmall) }
        }

        if (state is ConnectionState.Connected) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                UsageCard("ОЗУ", vm.stats?.ram, vm.statsLoading, vm::refreshStats, Modifier.weight(1f))
                UsageCard("Память", vm.stats?.storage, vm.statsLoading, vm::refreshStats, Modifier.weight(1f))
            }
            DisplayCard(vm)
        }

        SectionCard("Избранные устройства") {
            DeviceRow(Prefs.HEAD_UNIT, "по умолчанию", Prefs.HEAD_UNIT.address == current, enabled = !busy, onClick = {
                vm.connectTo(Prefs.HEAD_UNIT.host, Prefs.HEAD_UNIT.port)
            })
            vm.devices.forEachIndexed { i, d ->
                DeviceRow(
                    d, null, d.address == current, enabled = !busy,
                    onClick = { vm.connectTo(d.host, d.port) },
                    onEdit = { editing = i to d },
                )
            }
            Text(
                "Нажми, чтобы подключиться. ✎ или долгое нажатие — изменить название, IP, порт или удалить.",
                color = Muted, style = MaterialTheme.typography.bodySmall,
            )
        }

        SectionCard("Адрес вручную") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    vm.host, { vm.host = it }, Modifier.weight(2f),
                    label = { Text("IP") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                OutlinedTextField(
                    vm.port, { vm.port = it.filter(Char::isDigit) }, Modifier.weight(1f),
                    label = { Text("Порт") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state is ConnectionState.Connected) {
                    BigButton("Переподключить", vm::connect, Modifier.weight(1f))
                    BigButton("Отключить", vm::disconnect, Modifier.weight(1f), tonal = true)
                } else {
                    BigButton("Подключить", vm::connect, Modifier.weight(1f), enabled = !busy)
                }
                BigButton("☆ В избранное", {
                    vm.port.trim().toIntOrNull()?.let { p -> editing = vm.editFor(vm.host.trim(), p, "") }
                }, tonal = true)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Подключаться автоматически", Modifier.weight(1f))
                Switch(vm.autoConnect, vm::updateAutoConnect)
            }
        }

        ScanCard(vm, busy, onSave = { d -> editing = vm.editFor(d.host, d.port, d.model) })

        SectionCard("Наш лаунчер") {
            OutlinedTextField(
                vm.launcherPackage, vm::updateLauncherPackage, Modifier.fillMaxWidth(),
                label = { Text("Пакет") }, singleLine = true, keyboardOptions = CommandKeyboard,
            )
            Text(
                "Этот пакет будет первым в списке приложений и подставляется в шаблоны команд.",
                color = Muted, style = MaterialTheme.typography.bodySmall,
            )
        }

        SectionCard("Как подключиться") {
            Text("1. Соедини телефон с ГУ по Wi‑Fi Direct.")
            Text("2. Адрес ГУ в Wi‑Fi Direct — ${Prefs.DEFAULT_HOST}, порт adbd — ${Prefs.DEFAULT_PORT}.")
            Text("3. Нажми «${Prefs.HEAD_UNIT.name}» в списке устройств. Подтверждение на ГУ не нужно (ro.adb.secure=0).")
            Text(
                "Другие устройства: в одной сети с телефоном и с ADB по сети (`adb tcpip 5555`). Беспроводная отладка Android 11+ с кодом сопряжения не поддерживается.",
                color = Muted,
            )
        }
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
            device, canDelete = index != null,
            onSave = { vm.saveDevice(index, it); editing = null },
            onDelete = { vm.saveDevice(index, null); editing = null },
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun ScanCard(vm: ConnectViewModel, busy: Boolean, onSave: (FoundDevice) -> Unit) {
    SectionCard("Поиск в сети") {
        Text(
            if (vm.subnets.isEmpty()) "Телефон не подключён к Wi‑Fi или Wi‑Fi Direct."
            else "Сети: " + vm.subnets.joinToString { it.label },
            color = Muted, style = MaterialTheme.typography.bodySmall, fontFamily = Mono,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                vm.scanPorts, { vm.scanPorts = it.filter { c -> c.isDigit() || c == ',' || c == ' ' } }, Modifier.weight(1f),
                label = { Text("Порты") }, singleLine = true, enabled = !vm.scanning,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            BigButton(if (vm.scanning) "Стоп" else "Сканировать", vm::toggleScan, tonal = vm.scanning)
        }
        vm.scanProgress?.let { (done, total) ->
            LinearProgressIndicator(
                progress = { if (total > 0) done.toFloat() / total else 0f },
                Modifier.fillMaxWidth(),
            )
            Text("Проверено $done из $total", color = Muted, style = MaterialTheme.typography.bodySmall)
        }
        vm.found.forEach { d ->
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    d.model.ifBlank { "Устройство ADB" } + if (d.self) " (этот телефон)" else "",
                    fontWeight = FontWeight.SemiBold,
                )
                Text(d.address, fontFamily = Mono, fontSize = 13.sp, color = Muted)
                when (d.kind) {
                    FoundDevice.Kind.Ready -> Unit
                    FoundDevice.Kind.NeedsAuth -> Text("Нужно разрешить отладку на самом устройстве", color = Warn, fontSize = 13.sp)
                    FoundDevice.Kind.Tls -> Text("Беспроводная отладка с шифрованием — не поддерживается", color = Bad, fontSize = 13.sp)
                }
                if (d.kind != FoundDevice.Kind.Tls) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BigButton("Подключить", { vm.connectTo(d.host, d.port) }, Modifier.weight(1f), enabled = !busy)
                        BigButton("☆ В избранное", { onSave(d) }, Modifier.weight(1f), tonal = true)
                    }
                }
            }
        }
        if (vm.scanned && !vm.scanning && vm.found.isEmpty()) {
            Text("Ничего не найдено. Проверь, что на устройстве включён ADB по сети и порт есть в списке.", color = Muted)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DeviceRow(
    device: SavedDevice,
    note: String?,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    onEdit: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(
                if (active) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.surfaceContainerHighest,
            )
            .combinedClickable(enabled = enabled, onClick = onClick, onLongClick = onEdit)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (active) Ok else Muted.copy(alpha = 0.4f)))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(device.name.ifBlank { device.host }, fontWeight = FontWeight.SemiBold)
            Text(
                device.address + (note?.let { " · $it" } ?: ""),
                fontFamily = Mono, fontSize = 13.sp, color = Muted,
            )
        }
        if (onEdit != null) {
            TextButton(onClick = onEdit) { Text("✎", fontSize = 18.sp) }
        }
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
        title = { Text(if (canDelete) "Устройство" else "Сохранить устройство") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Название") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        host, { host = it }, Modifier.weight(2f), label = { Text("IP") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                    OutlinedTextField(
                        port, { port = it.filter(Char::isDigit) }, Modifier.weight(1f), label = { Text("Порт") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(SavedDevice(name.trim().ifBlank { host.trim() }, host.trim(), port.toInt())) },
                enabled = valid,
            ) { Text("Сохранить") }
        },
        dismissButton = {
            Row {
                if (canDelete) TextButton(onClick = onDelete) { Text("Удалить", color = Bad) }
                TextButton(onClick = onDismiss) { Text("Отмена") }
            }
        },
    )
}

@Composable
private fun UsageCard(title: String, usage: Usage?, loading: Boolean, onRefresh: () -> Unit, modifier: Modifier) {
    SectionCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = onRefresh, enabled = !loading) { Text("↻", fontSize = 18.sp) }
        }
        if (usage == null) {
            Text(if (loading) "Загрузка…" else "Нет данных", color = Muted)
        } else {
            val pct = (usage.fraction * 100).toInt()
            Text("$pct%", style = MaterialTheme.typography.headlineSmall, color = if (pct >= 90) Bad else if (pct >= 75) Warn else Ok)
            LinearProgressIndicator(
                progress = { usage.fraction },
                Modifier.fillMaxWidth(),
                color = if (pct >= 90) Bad else if (pct >= 75) Warn else Ok,
            )
            Text("Свободно ${size(usage.freeKb)}", style = MaterialTheme.typography.bodySmall)
            Text("Занято ${size(usage.usedKb)} из ${size(usage.totalKb)}", color = Muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun DisplayCard(vm: ConnectViewModel) {
    val d = vm.display
    val idle = !vm.displayBusy && d != null
    SectionCard("Экран") {
        if (d == null) {
            Text(if (vm.displayBusy) "Загрузка…" else "Нет данных", color = Muted)
        } else {
            val dpi = d.density ?: 160
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("DPI $dpi" + (d.physical?.takeIf { it != dpi }?.let { " (родной $it)" } ?: ""), Modifier.weight(1f))
                TextButton({ vm.setDensity((dpi - 10).coerceAtLeast(72)) }, enabled = idle) { Text("−", fontSize = 18.sp) }
                TextButton({ vm.setDensity((dpi + 10).coerceAtMost(maxOf(640, dpi))) }, enabled = idle) { Text("+", fontSize = 18.sp) }
                TextButton({ vm.setDensity(null) }, enabled = idle && d.physical != dpi) { Text("Сбросить") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Шрифт ×" + String.format(Locale.US, "%.2f", d.fontScale), Modifier.weight(1f))
                TextButton({ vm.setFontScale((d.fontScale - 0.05f).coerceAtLeast(0.5f)) }, enabled = idle) { Text("−", fontSize = 18.sp) }
                TextButton({ vm.setFontScale((d.fontScale + 0.05f).coerceAtMost(2f)) }, enabled = idle) { Text("+", fontSize = 18.sp) }
                TextButton({ vm.setFontScale(1f) }, enabled = idle && d.fontScale != 1f) { Text("Сбросить") }
            }
        }
        Text(
            "Масштаб всей системы: меньше DPI — больше влезает на экран. Сохраняется после перезагрузки, вернуть — «Сбросить».",
            color = Muted, style = MaterialTheme.typography.bodySmall,
        )
    }
}

private fun size(kb: Long): String = when {
    kb >= 1024L * 1024 -> String.format(Locale.US, "%.1f ГБ", kb / 1024.0 / 1024.0)
    else -> "${kb / 1024} МБ"
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f), color = Muted)
        Text(value.ifBlank { "—" }, Modifier.weight(2f), fontFamily = Mono)
    }
}
