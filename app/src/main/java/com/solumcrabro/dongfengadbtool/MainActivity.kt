package com.solumcrabro.dongfengadbtool

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.solumcrabro.dongfengadbtool.adb.ConnectionState
import com.solumcrabro.dongfengadbtool.ui.AdbToolTheme
import com.solumcrabro.dongfengadbtool.ui.Bad
import com.solumcrabro.dongfengadbtool.ui.Muted
import com.solumcrabro.dongfengadbtool.ui.Ok
import com.solumcrabro.dongfengadbtool.ui.RequireConnection
import com.solumcrabro.dongfengadbtool.ui.Warn
import com.solumcrabro.dongfengadbtool.ui.screens.AppsScreen
import com.solumcrabro.dongfengadbtool.ui.screens.AppsViewModel
import com.solumcrabro.dongfengadbtool.ui.screens.ConnectScreen
import com.solumcrabro.dongfengadbtool.ui.screens.ConnectViewModel
import com.solumcrabro.dongfengadbtool.ui.screens.LogcatScreen
import com.solumcrabro.dongfengadbtool.ui.screens.LogcatViewModel
import com.solumcrabro.dongfengadbtool.ui.screens.ScreenScreen
import com.solumcrabro.dongfengadbtool.ui.screens.ScreenViewModel
import com.solumcrabro.dongfengadbtool.ui.screens.TerminalScreen
import com.solumcrabro.dongfengadbtool.ui.screens.TerminalViewModel

private enum class Tab(val title: String, val glyph: String) {
    Connect("Связь", "⇄"),
    Terminal("Терминал", ">_"),
    Apps("Прилож.", "▦"),
    Logcat("Logcat", "≡"),
    Screen("Экран", "▣"),
}

class MainActivity : ComponentActivity() {
    private val connectVm: ConnectViewModel by viewModels()
    private val terminalVm: TerminalViewModel by viewModels()
    private val appsVm: AppsViewModel by viewModels()
    private val logcatVm: LogcatViewModel by viewModels()
    private val screenVm: ScreenViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        // Before Android 11 Compose can keep a stale keyboard inset after returning from another app;
        // there the window itself is resized by adjustResize instead.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { AdbToolTheme { App() } }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
                .launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onStart() {
        super.onStart()
        val app = application as AdbToolApp
        if (ConnectionService.shouldRun(app.adb.state.value, app.prefs.autoConnect)) ConnectionService.start(this)
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun App() {
        var tab by rememberSaveable { mutableIntStateOf(Tab.Connect.ordinal) }
        val state by connectVm.state.collectAsState()
        val connected = state is ConnectionState.Connected

        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        val (text, color) = when (val s = state) {
                            is ConnectionState.Connected -> "● ${s.info.model.ifBlank { s.address }}" to Ok
                            is ConnectionState.Connecting -> "● подключаюсь…" to Warn
                            is ConnectionState.Failed -> "● нет связи" to Bad
                            ConnectionState.Disconnected -> "● не подключено" to Muted
                        }
                        Text(
                            text, color = color, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { tab = Tab.Connect.ordinal },
                        )
                    },
                )
            },
            bottomBar = {
                NavigationBar {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(
                            selected = tab == t.ordinal,
                            onClick = { tab = t.ordinal },
                            icon = { Text(t.glyph, fontSize = 18.sp, fontWeight = FontWeight.Bold) },
                            label = { Text(t.title, fontSize = 11.sp, maxLines = 1) },
                        )
                    }
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
                val goConnect = { tab = Tab.Connect.ordinal }
                when (Tab.entries[tab]) {
                    Tab.Connect -> ConnectScreen(connectVm)
                    Tab.Terminal -> RequireConnection(connected, goConnect) { TerminalScreen(terminalVm) }
                    Tab.Apps -> RequireConnection(connected, goConnect) { AppsScreen(appsVm) }
                    Tab.Logcat -> RequireConnection(connected, goConnect) { LogcatScreen(logcatVm) }
                    Tab.Screen -> RequireConnection(connected, goConnect) { ScreenScreen(screenVm) }
                }
            }
        }
    }
}
