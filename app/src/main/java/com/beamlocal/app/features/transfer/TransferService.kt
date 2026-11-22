package com.beamlocal.app.features.transfer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.beamlocal.app.MainActivity
import com.beamlocal.app.R
import com.beamlocal.app.core.AppRegistry
import com.beamlocal.app.features.quicktile.ReceiveTileService

class TransferService : Service() {

    companion object {
        const val ACTION_START = "com.beamlocal.app.action.START_PC_LINK"
        const val ACTION_STOP = "com.beamlocal.app.action.STOP_PC_LINK"
        private const val CHANNEL_ID = "graviton_drop_channel"
        private const val NOTIFICATION_ID = 4041
    }

    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            shutdown()
            return START_NOT_STICKY
        }

        AppRegistry.init(applicationContext)
        ensureChannel()
        promoteForeground("Starting Graviton Drop...")

        val started = AppRegistry.startServerInternal(applicationContext)
        if (!started) {
            val reason = AppRegistry.serverState.value.statusNote
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(applicationContext, reason, Toast.LENGTH_LONG).show()
            }
            shutdown()
            return START_NOT_STICKY
        }

        acquireWifiLock()
        val state = AppRegistry.serverState.value
        promoteForeground("${state.url} · PIN ${state.pin}")
        refreshQuickTile()
        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        shutdown()
    }

    override fun onDestroy() {
        releaseWifiLock()
        AppRegistry.stopServerInternal()
        refreshQuickTile()
        super.onDestroy()
    }

    private fun shutdown() {
        releaseWifiLock()
        AppRegistry.stopServerInternal()
        refreshQuickTile()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun refreshQuickTile() {
        runCatching {
            TileService.requestListeningState(
                applicationContext,
                ComponentName(applicationContext, ReceiveTileService::class.java)
            )
        }
    }

    private fun promoteForeground(contentText: String) {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, TransferService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Graviton Drop Active")
            .setContentText(contentText)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, "Stop", stopIntent)
            .build()

        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Graviton Drop Background Link",
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(ch)
        }
    }

    private fun acquireWifiLock() {
        if (wifiLock?.isHeld == true) return
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        } else {
            @Suppress("DEPRECATION")
            WifiManager.WIFI_MODE_FULL_HIGH_PERF
        }
        wifiLock = wm.createWifiLock(mode, "GravitonDrop:Link").apply {
            setReferenceCounted(false)
            runCatching { acquire() }
        }
    }

    private fun releaseWifiLock() {
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
        wifiLock = null
    }
}