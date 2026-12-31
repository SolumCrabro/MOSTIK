package com.solumcrabro.dongfengadbtool.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class QuickCommand(val label: String, val command: String, val description: String = "")

data class SavedDevice(val name: String, val host: String, val port: Int) {
    val address get() = "$host:$port"
}

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var host: String
        get() = sp.getString(KEY_HOST, DEFAULT_HOST) ?: DEFAULT_HOST
        set(value) = sp.edit().putString(KEY_HOST, value).apply()

    var port: Int
        get() = sp.getInt(KEY_PORT, DEFAULT_PORT)
        set(value) = sp.edit().putInt(KEY_PORT, value).apply()

    var autoConnect: Boolean
        get() = sp.getBoolean(KEY_AUTO, true)
        set(value) = sp.edit().putBoolean(KEY_AUTO, value).apply()

    var accentId: String
        get() = sp.getString(KEY_ACCENT, DEFAULT_ACCENT) ?: DEFAULT_ACCENT
        set(value) = sp.edit().putString(KEY_ACCENT, value).apply()

    var lastPackage: String
        get() = sp.getString(KEY_LAST_PACKAGE, "") ?: ""
        set(value) = sp.edit().putString(KEY_LAST_PACKAGE, value).apply()

    var history: List<String>
        get() = sp.getString(KEY_HISTORY, null)?.let { json ->
            JSONArray(json).let { a -> List(a.length()) { a.getString(it) } }
        } ?: emptyList()
        set(value) = sp.edit().putString(KEY_HISTORY, JSONArray(value.takeLast(MAX_HISTORY)).toString()).apply()

    var quickCommands: List<QuickCommand>
        get() = sp.getString(KEY_QUICK, null)?.let { json ->
            JSONArray(json).let { a ->
                List(a.length()) { a.getJSONObject(it).run { QuickCommand(getString("l"), getString("c"), optString("d")) } }
            }
        } ?: DEFAULT_QUICK
        set(value) = sp.edit().putString(
            KEY_QUICK,
            JSONArray(value.map { JSONObject().put("l", it.label).put("c", it.command).put("d", it.description) }).toString(),
        ).apply()

    var devices: List<SavedDevice>
        get() = sp.getString(KEY_DEVICES, null)?.let { json ->
            JSONArray(json).let { a ->
                List(a.length()) { a.getJSONObject(it).run { SavedDevice(getString("n"), getString("h"), getInt("p")) } }
            }
        } ?: emptyList()
        set(value) = sp.edit().putString(
            KEY_DEVICES,
            JSONArray(value.map { JSONObject().put("n", it.name).put("h", it.host).put("p", it.port) }).toString(),
        ).apply()

    var scanPorts: String
        get() = sp.getString(KEY_SCAN_PORTS, DEFAULT_SCAN_PORTS) ?: DEFAULT_SCAN_PORTS
        set(value) = sp.edit().putString(KEY_SCAN_PORTS, value).apply()

    companion object {
        const val DEFAULT_HOST = ""
        const val DEFAULT_PORT = 5555
        const val DEFAULT_ACCENT = "amber"
        const val DEFAULT_SCAN_PORTS = "5555"
        private const val MAX_HISTORY = 200
        private const val KEY_HOST = "host"
        private const val KEY_PORT = "port"
        private const val KEY_AUTO = "auto_connect"
        private const val KEY_ACCENT = "accent"
        private const val KEY_LAST_PACKAGE = "last_package"
        private const val KEY_HISTORY = "history"
        private const val KEY_QUICK = "quick_commands"
        private const val KEY_DEVICES = "devices"
        private const val KEY_SCAN_PORTS = "scan_ports"

        val DEFAULT_QUICK = listOf(
            QuickCommand("Прошивка", "getprop ro.build.display.id; getprop ro.build.version.release", "Сборка прошивки и версия Android"),
            QuickCommand("Модель", "getprop ro.product.model; getprop ro.product.device", "Модель и кодовое имя устройства"),
            QuickCommand("Верхнее окно", "dumpsys activity activities | grep -E 'mResumedActivity|mFocusedActivity'", "Текущее приложение на экране"),
            QuickCommand("Домой", "input keyevent KEYCODE_HOME", "Нажать кнопку «Домой»"),
            QuickCommand("Назад", "input keyevent KEYCODE_BACK", "Нажать кнопку «Назад»"),
            QuickCommand("Экран", "wm size; wm density", "Разрешение и DPI экрана"),
            QuickCommand("Память", "free -m 2>/dev/null || cat /proc/meminfo | head -5", "Использование ОЗУ"),
            QuickCommand("Диск", "df -h /data /sdcard", "Свободное место в памяти"),
            QuickCommand("Сеть", "ip -4 addr show | grep -E 'inet |^[0-9]+:'", "IP-адреса сетевых интерфейсов"),
            QuickCommand("Ребут", "reboot", "Перезагрузить устройство"),
        )
    }
}
