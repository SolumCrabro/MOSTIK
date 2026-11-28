package com.solumcrabro.dongfengadbtool

import android.app.Application
import com.solumcrabro.dongfengadbtool.adb.AdbManager
import com.solumcrabro.dongfengadbtool.adb.ConnectionState
import com.solumcrabro.dongfengadbtool.data.Prefs
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File

class AdbToolApp : Application() {
    val prefs by lazy { Prefs(this) }
    val adb by lazy { AdbManager(filesDir, cacheDir) }

    override fun onCreate() {
        super.onCreate()
        val scope = MainScope()
        // Lives with the process, not a screen, so it keeps going after the task is swiped away
        // while ConnectionService holds the process. Uses the last connected address, not the input fields.
        scope.launch {
            while (true) {
                val s = adb.state.value
                val retry = s is ConnectionState.Failed || (s is ConnectionState.Disconnected && !adb.userDisconnected)
                if (prefs.autoConnect && retry) adb.connect(prefs.host, prefs.port)
                delay(RETRY_MS)
            }
        }
        scope.launch {
            adb.state.map { ConnectionService.shouldRun(it, prefs.autoConnect) }.distinctUntilChanged().collect { run ->
                if (run) ConnectionService.start(this@AdbToolApp)
            }
        }
    }

    private companion object {
        const val RETRY_MS = 5_000L
    }

    /** Dex jar run on the head unit to render app icons; see app/helper. */
    val iconHelper: File by lazy {
        File(cacheDir, "icon-helper.jar").also { f -> assets.open("icon-helper.jar").use { i -> f.outputStream().use { i.copyTo(it) } } }
    }
}
