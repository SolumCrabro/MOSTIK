package com.solumcrabro.dongfengadbtool

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.solumcrabro.dongfengadbtool.adb.ConnectionState
import com.solumcrabro.dongfengadbtool.ui.AdbToolTheme
import com.solumcrabro.dongfengadbtool.ui.Bad
import com.solumcrabro.dongfengadbtool.ui.Bg
import com.solumcrabro.dongfengadbtool.ui.BtnBg
import com.solumcrabro.dongfengadbtool.ui.MostikLogo
import com.solumcrabro.dongfengadbtool.ui.Muted
import com.solumcrabro.dongfengadbtool.ui.NavBg
import com.solumcrabro.dongfengadbtool.ui.Ok
import com.solumcrabro.dongfengadbtool.ui.RequireConnection
import com.solumcrabro.dongfengadbtool.ui.SettingsDialog
import com.solumcrabro.dongfengadbtool.ui.TextPrimary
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
        val app = application as AdbToolApp
        setContent {
            val accent by app.accent.collectAsState()
            AdbToolTheme(accent = accent) {
                App(app = app, accent = accent)
            }
        }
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

    @Composable
    private fun App(app: AdbToolApp, accent: com.solumcrabro.dongfengadbtool.ui.AccentPreset) {
        var tab by rememberSaveable { mutableIntStateOf(Tab.Connect.ordinal) }
        var settingsOpen by rememberSaveable { mutableStateOf(false) }
        val state by connectVm.state.collectAsState()
        val connected = state is ConnectionState.Connected

        Scaffold(
            containerColor = Bg,
            topBar = {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Bg)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                        .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    MostikLogo(
                        size = 44.dp,
                        modifier = Modifier.clickable { tab = Tab.Connect.ordinal },
                    )
                    Column(
                        Modifier
                            .weight(1f)
                            .clickable { tab = Tab.Connect.ordinal },
                    ) {
                        Text(
                            "Мостик",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
                        )
                        val (text, color) = when (val s = state) {
                            is ConnectionState.Connected -> "● ${s.info.model.ifBlank { s.address }} подключено" to Ok
                            is ConnectionState.Connecting -> "● подключаюсь…" to Warn
                            is ConnectionState.Failed -> "● нет связи" to Bad
                            ConnectionState.Disconnected -> "● не подключено" to Muted
                        }
                        Text(
                            text,
                            color = color,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = { settingsOpen = true },
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(BtnBg.copy(alpha = 0.7f)),
                    ) {
                        Icon(
                            Icons.Default.Settings,
                            contentDescription = "Настройки",
                            tint = TextPrimary,
                        )
                    }
                }
            },
            bottomBar = {
                NavigationBar(containerColor = NavBg, tonalElevation = 0.dp) {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(
                            selected = tab == t.ordinal,
                            onClick = { tab = t.ordinal },
                            icon = { Text(t.glyph, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
                            label = { Text(t.title, fontSize = 11.sp, maxLines = 1) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                unselectedIconColor = Muted,
                                unselectedTextColor = Muted,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            ),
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

        if (settingsOpen) {
            SettingsDialog(
                currentAccent = accent,
                onSelectAccent = app::setAccent,
                scanPorts = connectVm.scanPorts,
                onScanPortsChange = connectVm::updateScanPorts,
                onDismiss = { settingsOpen = false },
            )
        }
    }
}
