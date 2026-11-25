package com.solumcrabro.dongfengadbtool

import android.app.Application
import com.solumcrabro.dongfengadbtool.adb.AdbManager
import com.solumcrabro.dongfengadbtool.data.Prefs

class AdbToolApp : Application() {
    val prefs by lazy { Prefs(this) }
    val adb by lazy { AdbManager(filesDir, cacheDir) }
}
