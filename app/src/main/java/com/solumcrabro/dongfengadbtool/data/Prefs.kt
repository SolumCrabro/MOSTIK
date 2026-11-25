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

    var launcherPackage: String
        get() = sp.getString(KEY_LAUNCHER, DEFAULT_LAUNCHER) ?: DEFAULT_LAUNCHER
        set(value) = sp.edit().putString(KEY_LAUNCHER, value).apply()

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

    /** User-saved devices; the head unit ([HEAD_UNIT]) is always listed first and is not stored here. */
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
        const val DEFAULT_HOST = "192.168.49.1"
        const val DEFAULT_PORT = 5578
        const val DEFAULT_LAUNCHER = "com.dongfeng.shine.launcher"
        private const val MAX_HISTORY = 200
        private const val KEY_HOST = "host"
        private const val KEY_PORT = "port"
        private const val KEY_AUTO = "auto_connect"
        private const val KEY_LAUNCHER = "launcher_package"
        private const val KEY_HISTORY = "history"
        private const val KEY_QUICK = "quick_commands"
        private const val KEY_DEVICES = "devices"
        private const val KEY_SCAN_PORTS = "scan_ports"
        const val DEFAULT_SCAN_PORTS = "5555, 5578"
        val HEAD_UNIT = SavedDevice("ГУ DongFeng", DEFAULT_HOST, DEFAULT_PORT)

        val DEFAULT_QUICK = listOf(
            QuickCommand("Прошивка", "getprop ro.build.display.id; getprop ro.build.version.release"),
            QuickCommand("Верхнее окно", "dumpsys activity activities | grep -E 'mResumedActivity|mFocusedActivity'"),
            QuickCommand("Домой", "input keyevent KEYCODE_HOME"),
            QuickCommand("Назад", "input keyevent KEYCODE_BACK"),
            QuickCommand("Лаунчер по умолч.", "cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME"),
            QuickCommand("Процессы лаунчера", "ps -A | grep -i launcher"),
            QuickCommand("Память", "free -m 2>/dev/null || cat /proc/meminfo | head -5"),
            QuickCommand("Диск", "df -h /data /sdcard"),
            QuickCommand("Сеть", "ifconfig p2p0; ifconfig wlan0"),
            QuickCommand("Перезагрузка ГУ", "reboot"),
        )
    }
}
