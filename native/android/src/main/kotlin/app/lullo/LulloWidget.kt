package app.lullo

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import app.lullo.core.*
import kotlinx.serialization.json.JsonObject

/** Home-screen (and, where the phone has them, lock-screen) widget: the last thing Lullo knew, always with its time. */
class LulloWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) { ids.forEach { m.updateAppWidget(it, view(ctx)) } }
    companion object {
        fun refresh(ctx: Context) { try { val m = AppWidgetManager.getInstance(ctx) ?: return; val ids = m.getAppWidgetIds(ComponentName(ctx, LulloWidget::class.java)); if (ids.isNotEmpty()) m.updateAppWidget(ids, view(ctx)) } catch (_: RuntimeException) {} }
        /** The three lines; older than 2 minutes, it stops naming a state that may no longer be true. */
        fun lines(j: JsonObject?, words: Words, now: Long): Triple<String, String, String> {
            if (j == null) return Triple("Lullo", "Open Lullo to pair with a nursery", "")
            val at = j.l("at"); val feed = if (j.l("feed") > 0) "Last feed ${words.time(j.l("feed"))}" else ""
            return if (!j.b("on")) Triple("Not watching", "Open Lullo to watch", feed) else if (now - at > 120000) Triple("Open Lullo to check", "Last known: ${j.s("word")} at ${words.time(at)}", feed) else Triple(j.s("word"), "${j.s("name")}, as of ${words.time(at)}. Not live.", feed)
        }
        fun view(ctx: Context): RemoteViews { val app = LulloApp.now; val j = app?.files?.load("widget")?.let { try { Wire.json.parseToJsonElement(it) as? JsonObject } catch (_: Exception) { null } }; val (a, b, c) = lines(j, app?.words ?: Words(Days { 0 }), Clock.now())
            return RemoteViews(ctx.packageName, R.layout.widget).apply { setTextViewText(R.id.w_state, a); setTextViewText(R.id.w_when, b); setTextViewText(R.id.w_care, c); setViewVisibility(R.id.w_care, if (c.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE); setOnClickPendingIntent(R.id.w_root, Alerts.open(ctx, 0)) } }
    }
}
