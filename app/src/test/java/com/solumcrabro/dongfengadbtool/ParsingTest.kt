package com.solumcrabro.dongfengadbtool

import com.solumcrabro.dongfengadbtool.adb.AdbManager
import com.solumcrabro.dongfengadbtool.adb.Utf8Decoder
import com.solumcrabro.dongfengadbtool.ui.screens.AppsViewModel
import com.solumcrabro.dongfengadbtool.ui.screens.LogcatViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ParsingTest {
    private val dump = """
        Packages:
          Package [com.dongfeng.shine.launcher] (a1b2c3):
            userId=10085
            codePath=/data/app/com.dongfeng.shine.launcher-1
            versionCode=12 minSdk=26 targetSdk=37
            versionName=1.4.0
            lastUpdateTime=2026-11-20 10:00:00
            requested permissions:
              android.permission.INTERNET
              android.permission.READ_LOGS
              android.permission.ACCESS_FINE_LOCATION
            install permissions:
              android.permission.INTERNET: granted=true
            User 0: ceDataInode=1 installed=true
              runtime permissions:
                android.permission.ACCESS_FINE_LOCATION: granted=false
    """.trimIndent()

    @Test
    fun parsesDumpsysPackage() {
        val d = AppsViewModel.parseDetail("com.dongfeng.shine.launcher", dump, "SYSTEM_ALERT_WINDOW: allow")
        assertEquals("1.4.0", d.versionName)
        assertEquals("12", d.versionCode)
        assertEquals("/data/app/com.dongfeng.shine.launcher-1", d.codePath)
        assertEquals(
            listOf("android.permission.INTERNET", "android.permission.READ_LOGS", "android.permission.ACCESS_FINE_LOCATION"),
            d.requested,
        )
        assertEquals(true, d.granted["android.permission.INTERNET"])
        assertEquals(false, d.granted["android.permission.ACCESS_FINE_LOCATION"])
    }

    @Test
    fun grantScriptIncludesReadLogsAndOverlay() {
        val d = AppsViewModel.parseDetail("x.y", dump, "")
        val s = AppsViewModel.grantAllScript(d)
        assertTrue(s.contains("android.permission.READ_LOGS"))
        assertTrue(s.contains("appops set 'x.y' SYSTEM_ALERT_WINDOW allow"))
    }

    @Test
    fun quotesShellArguments() {
        assertEquals("'a'\\''b'", AppsViewModel.q("a'b"))
    }

    @Test
    fun utf8DecoderKeepsSplitCharacters() {
        val bytes = "Привет".toByteArray()
        val dec = Utf8Decoder()
        val out = dec.decode(bytes.copyOfRange(0, 3)) + dec.decode(bytes.copyOfRange(3, bytes.size))
        assertEquals("Привет", out)
    }

    @Test
    fun logcatLevel() {
        assertEquals("E", LogcatViewModel.levelOf("11-25 18:30:00.123 E/Launcher( 1234): boom"))
        assertEquals("I", LogcatViewModel.levelOf("11-25 18:30:00.123 I/ActivityManager(  700): start"))
    }

    @Test
    fun appMetaParsesLabelsIconsAndMissingPackages() {
        val png = java.util.Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3))
        val meta = AdbManager.parseAppMeta("com.a\tНавигатор\t$png\r\nno.such\t\t\ngarbage line\n")
        assertEquals(setOf("com.a", "no.such"), meta.keys)
        assertEquals("Навигатор", meta["com.a"]!!.label)
        assertEquals(listOf<Byte>(1, 2, 3), meta["com.a"]!!.icon!!.toList())
        assertEquals(null, meta["no.such"]!!.icon)
    }
}
