package com.solumcrabro.dongfengadbtool

import com.solumcrabro.dongfengadbtool.adb.AdbManager
import com.solumcrabro.dongfengadbtool.adb.AdbScanner
import com.solumcrabro.dongfengadbtool.adb.Subnet
import com.solumcrabro.dongfengadbtool.adb.Utf8Decoder
import com.solumcrabro.dongfengadbtool.ui.AccentPreset
import com.solumcrabro.dongfengadbtool.ui.screens.AppsViewModel
import com.solumcrabro.dongfengadbtool.ui.screens.ConnectViewModel
import com.solumcrabro.dongfengadbtool.ui.screens.LogcatViewModel
import com.solumcrabro.dongfengadbtool.ui.screens.TerminalViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ParsingTest {
    private val dump = """
        Packages:
          Package [com.example.app] (a1b2c3):
            userId=10085
            codePath=/data/app/com.example.app-1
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
        val d = AppsViewModel.parseDetail("com.example.app", dump, "SYSTEM_ALERT_WINDOW: allow")
        assertEquals("1.4.0", d.versionName)
        assertEquals("12", d.versionCode)
        assertEquals("/data/app/com.example.app-1", d.codePath)
        assertEquals(
            listOf("android.permission.INTERNET", "android.permission.READ_LOGS", "android.permission.ACCESS_FINE_LOCATION"),
            d.requested,
        )
        assertEquals(true, d.granted["android.permission.INTERNET"])
        assertEquals(false, d.granted["android.permission.ACCESS_FINE_LOCATION"])
        assertEquals(setOf("android.permission.ACCESS_FINE_LOCATION"), d.runtime)
    }

    @Test
    fun permissionScriptUsesAppOpsForSpecialPermissions() {
        assertEquals(
            "appops set 'x.y' REQUEST_INSTALL_PACKAGES allow && appops get 'x.y' REQUEST_INSTALL_PACKAGES",
            AppsViewModel.permissionScript("x.y", "android.permission.REQUEST_INSTALL_PACKAGES", true),
        )
        assertTrue(AppsViewModel.permissionScript("x.y", "android.permission.CAMERA", false).startsWith("pm revoke 'x.y' 'android.permission.CAMERA'"))
    }

    @Test
    fun grantScriptIncludesReadLogsAndOverlay() {
        val d = AppsViewModel.parseDetail("x.y", dump, "")
        val s = AppsViewModel.grantAllScript(d)
        assertTrue(s.contains("android.permission.READ_LOGS"))
        assertTrue(s.contains("appops set 'x.y' SYSTEM_ALERT_WINDOW allow"))
    }

    @Test
    fun parsesWmDensity() {
        assertEquals(160 to null, ConnectViewModel.parseDensity("Physical density: 160"))
        assertEquals(160 to 200, ConnectViewModel.parseDensity("Physical density: 160\nOverride density: 200\n"))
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

    @Test
    fun statsParseMeminfoAndStatfs() {
        val ram = AdbManager.parseMemInfo("MemTotal:        2046764 kB\nMemFree:          411124 kB\nMemAvailable:    1360996 kB\n")!!
        assertEquals(2046764L, ram.totalKb)
        assertEquals(1360996L, ram.freeKb)
        assertEquals(2046764L - 1360996L, ram.usedKb)
        val old = AdbManager.parseMemInfo("MemTotal: 1000 kB\nMemFree: 100 kB\nBuffers: 50 kB\nCached: 250 kB\n")!!
        assertEquals(400L, old.freeKb)
        val disk = AdbManager.parseStatFs("4096 1523600 1474768 1470672\n")!!
        assertEquals(1523600L * 4, disk.totalKb)
        assertEquals((1523600L - 1474768L) * 4, disk.usedKb)
        assertEquals(1470672L * 4, disk.freeKb)
        assertEquals(null, AdbManager.parseStatFs("stat: not found"))
    }

    @Test
    fun scannerParsesBannerPortsAndSubnet() {
        assertEquals(
            "msm8953_32",
            AdbScanner.modelFromBanner("device::ro.product.name=msm8953_32;ro.product.model=msm8953_32;ro.product.device=x;features=shell_v2"),
        )
        assertEquals("", AdbScanner.modelFromBanner("device::"))
        assertEquals(listOf(5555, 5578), AdbScanner.parsePorts("5555, 5578 5555;99999"))
        val hosts = Subnet("p2p0", "192.168.49.23", 24).hosts
        assertEquals(254, hosts.size)
        assertEquals("192.168.49.1", hosts.first())
        assertEquals("192.168.49.254", hosts.last())
        assertEquals(254, Subnet("wlan0", "192.168.232.2", 21).hosts.size)
    }

    @Test
    fun accentPresetFallsBackToAmber() {
        assertEquals(AccentPreset.Sky, AccentPreset.fromId("sky"))
        assertEquals(AccentPreset.Amber, AccentPreset.fromId("unknown"))
        assertEquals(AccentPreset.Amber, AccentPreset.fromId(null))
    }

    @Test
    fun safePackageRejectsShellInjection() {
        assertEquals("com.example.app_1", TerminalViewModel.safePackage("com.example.app_1"))
        assertEquals("<пакет>", TerminalViewModel.safePackage("com.a; rm -rf /"))
        assertEquals("<пакет>", TerminalViewModel.safePackage("com.a\$(id)"))
        assertEquals("<пакет>", TerminalViewModel.safePackage(""))
    }
}
