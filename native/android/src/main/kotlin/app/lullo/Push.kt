package app.lullo

import app.lullo.core.Link
import app.lullo.core.obj
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Alerts while Lullo is closed, through Google's messaging and Lullo's own alert service. They need the owner's Firebase project
 * and a deployed service; without both, this stays off and says so. Google sees the kind of alert and random ids, nothing else.
 */
object Push {
    private val set get() = listOf(BuildConfig.FCM_PROJECT, BuildConfig.FCM_APP, BuildConfig.FCM_KEY, BuildConfig.FCM_SENDER).all { it.isNotEmpty() }
    private var token = ""
    fun why(app: Lullo) = when { !set -> "This copy of Lullo was built without Google alerts."; app.infra?.push != true -> "Lullo’s own alert service isn’t running yet."; else -> "" }
    fun start(app: Lullo) {
        if (why(app).isNotEmpty()) { app.push = ""; return }
        try {
            if (FirebaseApp.getApps(app.ctx).isEmpty()) FirebaseApp.initializeApp(app.ctx, FirebaseOptions.Builder().setProjectId(BuildConfig.FCM_PROJECT).setApplicationId(BuildConfig.FCM_APP).setApiKey(BuildConfig.FCM_KEY).setGcmSenderId(BuildConfig.FCM_SENDER).build())
            FirebaseMessaging.getInstance().token.addOnCompleteListener { t -> if (t.isSuccessful) fresh(app, t.result) else app.push = "Google didn’t give this phone an address for alerts." }
        } catch (_: Exception) { app.push = "Google Play services aren’t available on this phone." }
    }
    fun fresh(app: Lullo, t: String) { val new = token != t; token = t; if (new) app.watchers.filter { it.state.link == Link.CONNECTED }.forEach { register(app, it) } }
    fun register(app: Lullo, w: Watcher) { if (token.isEmpty() || why(app).isNotEmpty() || !w.client.can("push")) return; w.client.registerPush("fcm", token, app.prefs.fuss) { ok -> app.push = if (ok) "on" else "The alert service didn’t accept this phone." } }
}

class PushService : FirebaseMessagingService() {
    override fun onNewToken(token: String) { android.os.Handler(mainLooper).post { LulloApp.now?.let { Push.fresh(it, token) } } }
    /** Shows the alert, then tells the service it was shown: only that receipt counts as "shown on this phone". */
    override fun onMessageReceived(m: RemoteMessage) {
        val k = m.data["k"] ?: return; val title = Alerts.TITLE[k] ?: return
        val main = android.os.Handler(mainLooper); main.post {
            val app = LulloApp.now
            // Lullo is running and connected to every nursery: it raises crying and lost-connection alarms itself, sooner (it has none for fussing)
            val live = app != null && app.watchers.isNotEmpty() && app.watchers.all { it.state.link == Link.CONNECTED }
            if (live && (k == "cry" || k == "lost")) return@post
            if (!Permissions.notifications(this)) return@post
            Alerts.channels(this); Alerts.post(this, 50 + k.hashCode() % 40, Alerts.note(this, Alerts.SERVER, title, when (k) { "test" -> "Alerts reach this phone while Lullo is closed."; "lost" -> "The nursery has been silent for 3 minutes. Check on your baby."; "rem", "rtn" -> "Open Lullo to see it."; else -> "Open Lullo to watch and listen." }, 0).setCategory(androidx.core.app.NotificationCompat.CATEGORY_ALARM).setPriority(androidx.core.app.NotificationCompat.PRIORITY_MAX).setAutoCancel(true).build())
            val r = m.data["r"] ?: return@post; val x = m.data["x"] ?: return@post; val i = app?.infra ?: return@post
            app.parts.host(1).http("POST", i.api + "/v1/push/rcpt", mapOf("content-type" to "application/json"), obj("r" to r, "x" to x).toString()) { _, _ -> }
        }
    }
}
