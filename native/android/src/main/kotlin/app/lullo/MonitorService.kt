package app.lullo

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Keeps monitoring going while the screen is off or another app is open. Android shows its notification all the time and may
 * still stop it (low memory, a maker's battery rules, Force stop); if that happens Lullo says so instead of looking alive.
 */
class MonitorService : Service() {
    private var cpu: PowerManager.WakeLock? = null; private var wifi: WifiManager.WifiLock? = null
    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val app = LulloApp.now
        if (i?.action == STOP) { app?.stopNursery(); app?.unwatch(); stopSelf(); return START_NOT_STICKY }
        val nursery = app?.nursery != null || i == null && app?.prefs?.role == "nursery"
        val types = if (nursery) { (if (Permissions.has(this, android.Manifest.permission.CAMERA)) ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0) or (if (Permissions.has(this, android.Manifest.permission.RECORD_AUDIO)) (if (android.os.Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0) else 0) or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK } else ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        try { ServiceCompat.startForeground(this, 1, shown(nursery), types) } catch (_: Exception) {
            // Android doesn't let a camera or microphone start again from the background: ask the person instead
            Alerts.post(this, 2, Alerts.note(this, Alerts.LOST, "Monitoring stopped", "Android stopped Lullo. Tap to start monitoring again.", 0).setAutoCancel(true).build()); stopSelf(); return START_NOT_STICKY
        }
        if (app == null) { // Lullo couldn't open its storage: nothing is being watched, so don't look as if it were
            Alerts.post(this, 2, Alerts.note(this, Alerts.LOST, "Monitoring stopped", "Lullo couldn’t start. Tap to open it.", 0).setAutoCancel(true).build()); stopSelf(); return START_NOT_STICKY
        }
        if (i == null) { if (nursery) { Alerts.post(this, 2, Alerts.note(this, Alerts.LOST, "Monitoring stopped", "Android stopped Lullo on this nursery device. Tap to start monitoring again.", 0).setAutoCancel(true).build()); stopSelf(); return START_NOT_STICKY } else app.watch() }
        if (cpu == null) cpu = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lullo:monitor").apply { setReferenceCounted(false); @Suppress("WakelockTimeout") acquire() }
        if (wifi == null) wifi = applicationContext.getSystemService(WifiManager::class.java)?.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "lullo:monitor")?.apply { setReferenceCounted(false); acquire() }
        return START_STICKY
    }
    private fun shown(nursery: Boolean) = Alerts.note(this, Alerts.LIVE, if (nursery) "This device is the nursery" else "Lullo is watching the nursery", if (nursery) "The camera and microphone are on for paired phones." else "Sound and alerts carry on while the screen is off.", 0)
        .setOngoing(true).setSilent(true).setCategory("service").setForegroundServiceBehavior(androidx.core.app.NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .addAction(0, if (nursery) "Turn off nursery" else "Stop watching", android.app.PendingIntent.getService(this, 9, Intent(this, MonitorService::class.java).setAction(STOP), android.app.PendingIntent.FLAG_IMMUTABLE)).build()
    /** Swiping Lullo away from recent apps doesn't stop monitoring; the notification's button does. */
    override fun onDestroy() { cpu?.takeIf { it.isHeld }?.release(); wifi?.takeIf { it.isHeld }?.release(); super.onDestroy() }
    companion object {
        private const val STOP = "app.lullo.STOP"
        fun sync(app: Lullo, on: Boolean) { val i = Intent(app.ctx, MonitorService::class.java); if (on) try { ContextCompat.startForegroundService(app.ctx, i) } catch (_: Exception) {} else app.ctx.stopService(i) }
    }
}
