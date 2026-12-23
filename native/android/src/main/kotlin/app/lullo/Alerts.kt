package app.lullo

import android.app.*
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.lullo.core.Alarm
import app.lullo.core.Synth

/** Chimes and notifications. A chime plays whether or not Lullo is on screen, as an alarm sound, for as long as Android lets it run. */
class Alerts(private val app: Lullo) {
    companion object {
        const val LIVE = "live"; const val CRY = "cry"; const val LOST = "lost"; const val INFO = "info"; const val SERVER = "server"
        val TITLE = mapOf("cry" to "Crying in the nursery", "fuss" to "Fussing in the nursery", "lost" to "Lullo can’t reach the nursery", "rem" to "Care reminder", "rtn" to "Routine reminder", "test" to "Test alert from your nursery")
        fun channels(ctx: Context) { val m = ctx.getSystemService(NotificationManager::class.java)
            fun c(id: String, name: String, level: Int, about: String, sound: Boolean) = NotificationChannel(id, name, level).apply { description = about; if (!sound) setSound(null, null) else setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()); enableVibration(level >= NotificationManager.IMPORTANCE_HIGH); lockscreenVisibility = Notification.VISIBILITY_PUBLIC }
            m.createNotificationChannels(listOf(c(LIVE, "Monitoring is on", NotificationManager.IMPORTANCE_LOW, "Shown while Lullo watches or is the nursery", false), c(CRY, "Crying", NotificationManager.IMPORTANCE_HIGH, "When the nursery hears crying. Lullo plays its own chime.", false),
                c(LOST, "Lost connection and warnings", NotificationManager.IMPORTANCE_HIGH, "When this phone can’t reach the nursery, or its microphone or camera stopped", false), c(INFO, "Movement and requests", NotificationManager.IMPORTANCE_DEFAULT, "Movement, and phones asking to join", false), c(SERVER, "Alerts while Lullo is closed", NotificationManager.IMPORTANCE_HIGH, "Sent through Google when Lullo isn’t running here", true))) }
        fun open(ctx: Context, slot: Int): PendingIntent = PendingIntent.getActivity(ctx, slot, Intent(ctx, MainActivity::class.java).putExtra("slot", slot).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fun note(ctx: Context, channel: String, title: String, text: String, slot: Int): NotificationCompat.Builder = NotificationCompat.Builder(ctx, channel).setSmallIcon(R.drawable.ic_note).setColor(0xff7cc4ff.toInt()).setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(open(ctx, slot)).setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        fun post(ctx: Context, id: Int, n: Notification) { try { NotificationManagerCompat.from(ctx).notify(id, n) } catch (_: SecurityException) {} }
    }
    var onScreen = false
    /** The last alarm, for tests and the screen reader. */
    var last: Pair<Int, Alarm>? = null; private set
    private val chimes = Synth(); private val speaker = Speaker(AudioAttributes.USAGE_ALARM); private val soft = Speaker(AudioAttributes.USAGE_NOTIFICATION)
    init { channels(app.ctx) }
    private fun id(slot: Int, k: Alarm) = 100 * slot + (if (k == Alarm.LOST) 2 else if (k == Alarm.CRY) 1 else if (k == Alarm.JOIN) 3 else 4)
    fun raise(w: Watcher, k: Alarm) {
        last = w.slot to k; val loud = k == Alarm.CRY || k == Alarm.LOST; chimes.chime(k); (if (loud) speaker else soft).start(chimes, 2.5)
        if (loud) app.ctx.getSystemService(Vibrator::class.java)?.takeIf { it.hasVibrator() }?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 300, 150, 300), -1), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        if (onScreen) return
        val where = if (app.watchers.size > 1) app.prefs.camera(w.slot) + ": " else ""; val s = w.client.state
        val (title, text) = when (k) { Alarm.CRY -> "Crying in the nursery" to "Lullo is hearing crying now."; Alarm.LOST -> if (s.lost) "Lost connection to the nursery" to "Trying again. Check on your baby." else "Check the nursery" to (s.warnings.firstOrNull() ?: "Lullo can’t monitor properly right now."); Alarm.MOVE -> "Movement in the nursery" to "The camera sees movement. This is not a breathing monitor."; Alarm.JOIN -> "A phone is asking to join" to "Open Lullo to accept or reject it." }
        post(app.ctx, id(w.slot, k), note(app.ctx, if (k == Alarm.CRY) CRY else if (k == Alarm.LOST) LOST else INFO, where + title, text, w.slot).setCategory(if (loud) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_STATUS).setPriority(if (loud) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_DEFAULT).setAutoCancel(true).setOnlyAlertOnce(false).build())
    }
    fun clear(w: Watcher, k: Alarm) = NotificationManagerCompat.from(app.ctx).cancel(id(w.slot, k))
    fun clear(w: Watcher) = Alarm.entries.forEach { clear(w, it) }
    fun tryIt() { chimes.chime(Alarm.CRY); speaker.start(chimes, 2.5) }
}
