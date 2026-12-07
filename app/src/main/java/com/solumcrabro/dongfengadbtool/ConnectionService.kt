package com.solumcrabro.dongfengadbtool

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.solumcrabro.dongfengadbtool.adb.ConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps the process in the foreground while an ADB connection is active, so the system doesn't
 * freeze it (and the watchdog with it) or cut its network when the user switches to another app.
 */
class ConnectionService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var wifiLock: WifiManager.WifiLock? = null
    private val tool get() = application as AdbToolApp

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Подключение ADB", NotificationManager.IMPORTANCE_LOW))
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification(tool.adb.state.value),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0,
        )
        @Suppress("DEPRECATION")
        wifiLock = runCatching {
            getSystemService(WifiManager::class.java)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "DongFengAdbTool:adb")
                .apply { setReferenceCounted(false); acquire() }
        }.getOrNull()
        scope.launch {
            tool.adb.state.collect { s ->
                if (!shouldRun(s, tool.prefs.autoConnect)) stopSelf()
                else nm.notify(NOTIFICATION_ID, notification(s))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISCONNECT) scope.launch { tool.adb.disconnect(byUser = true) }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        runCatching { wifiLock?.release() }
        super.onDestroy()
    }

    private fun notification(s: ConnectionState) = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_launcher_foreground)
        .setContentTitle(
            when (s) {
                is ConnectionState.Connected -> "Подключено: ${s.info.model.ifBlank { s.address }}"
                is ConnectionState.Connecting -> "Подключаюсь к ${s.address}…"
                is ConnectionState.Failed -> "Нет связи с ${s.address}, переподключаюсь"
                ConnectionState.Disconnected -> "Не подключено"
            },
        )
        .setContentText((s as? ConnectionState.Connected)?.address ?: "")
        .setOngoing(true)
        .setSilent(true)
        .setContentIntent(
            PendingIntent.getActivity(
                this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        .addAction(
            0, "Отключить",
            PendingIntent.getService(
                this, 1, Intent(this, ConnectionService::class.java).setAction(ACTION_DISCONNECT),
                PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        .build()

    companion object {
        private const val CHANNEL = "connection"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_DISCONNECT = "disconnect"

        fun shouldRun(s: ConnectionState, autoConnect: Boolean) = when (s) {
            is ConnectionState.Connected, is ConnectionState.Connecting -> true
            is ConnectionState.Failed -> autoConnect
            ConnectionState.Disconnected -> false
        }

        /** Must be called while the app is visible: Android 12+ refuses to start it from the background. */
        fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, ConnectionService::class.java)) }
        }
    }
}
