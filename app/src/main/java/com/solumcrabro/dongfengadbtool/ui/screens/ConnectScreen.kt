package com.solumcrabro.dongfengadbtool.ui.screens

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.solumcrabro.dongfengadbtool.AdbToolApp
import com.solumcrabro.dongfengadbtool.adb.ConnectionState
import com.solumcrabro.dongfengadbtool.data.Prefs
import com.solumcrabro.dongfengadbtool.ui.Bad
import com.solumcrabro.dongfengadbtool.ui.BigButton
import com.solumcrabro.dongfengadbtool.ui.Mono
import com.solumcrabro.dongfengadbtool.ui.Muted
import com.solumcrabro.dongfengadbtool.ui.Ok
import com.solumcrabro.dongfengadbtool.ui.SectionCard
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class ConnectViewModel(app: Application) : AndroidViewModel(app) {
    private val tool = app as AdbToolApp
    val state = tool.adb.state

    var host by mutableStateOf(tool.prefs.host)
    var port by mutableStateOf(tool.prefs.port.toString())
    var launcherPackage by mutableStateOf(tool.prefs.launcherPackage)
        private set
    var autoConnect by mutableStateOf(tool.prefs.autoConnect)
        private set
    private var userDisconnected = false

    init {
        viewModelScope.launch {
            while (true) {
                val s = state.value
                val retry = s is ConnectionState.Failed || (s is ConnectionState.Disconnected && !userDisconnected)
                if (autoConnect && retry) connectNow()
                delay(RETRY_MS)
            }
        }
    }

    fun connect() {
        userDisconnected = false
        viewModelScope.launch { connectNow() }
    }

    private suspend fun connectNow() {
        val p = port.trim().toIntOrNull() ?: return
        val h = host.trim()
        tool.prefs.host = h
        tool.prefs.port = p
        tool.adb.connect(h, p)
    }

    fun disconnect() {
        userDisconnected = true
        viewModelScope.launch { tool.adb.disconnect() }
    }

    fun updateAutoConnect(value: Boolean) {
        autoConnect = value
        tool.prefs.autoConnect = value
    }

    fun updateLauncherPackage(value: String) {
        launcherPackage = value
        tool.prefs.launcherPackage = value.trim()
    }

    fun resetAddress() {
        host = Prefs.DEFAULT_HOST
        port = Prefs.DEFAULT_PORT.toString()
    }

    private companion object {
        const val RETRY_MS = 5_000L
    }
}

@Composable
fun ConnectScreen(vm: ConnectViewModel) {
    val state by vm.state.collectAsState()
    val busy = state is ConnectionState.Connecting
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SectionCard("Статус") {
            when (val s = state) {
                ConnectionState.Disconnected -> Text("Не подключено", color = Muted)
                is ConnectionState.Connecting -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.padding(end = 12.dp))
                    Text("Подключаюсь к ${s.address}…")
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
                }
            }
        }

        SectionCard("Адрес ГУ") {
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
                    BigButton("По умолчанию", vm::resetAddress, Modifier.weight(1f), tonal = true)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Подключаться автоматически", Modifier.weight(1f))
                Switch(vm.autoConnect, vm::updateAutoConnect)
            }
        }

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
            Text("3. Нажми «Подключить». Подтверждение на ГУ не нужно (ro.adb.secure=0).")
            Text("Мобильный интернет на телефоне можно не выключать.", color = Muted)
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f), color = Muted)
        Text(value.ifBlank { "—" }, Modifier.weight(2f), fontFamily = Mono)
    }
}
