package com.solumcrabro.dongfengadbtool

import android.app.Application
import com.solumcrabro.dongfengadbtool.adb.AdbManager
import com.solumcrabro.dongfengadbtool.data.Prefs
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File

class AdbToolApp : Application() {
    val prefs by lazy { Prefs(this) }
    val adb by lazy { AdbManager(filesDir, cacheDir) }

    override fun onCreate() {
        super.onCreate()
        MainScope().launch {
            adb.state.map { ConnectionService.shouldRun(it, prefs.autoConnect) }.distinctUntilChanged().collect { run ->
                if (run) ConnectionService.start(this@AdbToolApp)
            }
        }
    }

    /** Dex jar run on the head unit to render app icons; see app/helper. */
    val iconHelper: File by lazy {
        File(cacheDir, "icon-helper.jar").also { f -> assets.open("icon-helper.jar").use { i -> f.outputStream().use { i.copyTo(it) } } }
    }
}
