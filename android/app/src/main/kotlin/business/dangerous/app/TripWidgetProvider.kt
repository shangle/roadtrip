package business.dangerous.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import org.json.JSONObject

class TripWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (appWidgetId in appWidgetIds) {
            appWidgetManager.updateAppWidget(appWidgetId, buildRemoteViews(context))
        }
    }

    companion object {
        fun updateAll(context: Context) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, TripWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val views = buildRemoteViews(context)
            for (id in ids) {
                mgr.updateAppWidget(id, views)
            }
        }

        private fun buildRemoteViews(context: Context): RemoteViews {
            val prefs = context.getSharedPreferences(MainActivity.PREFS_SNAPSHOT, Context.MODE_PRIVATE)
            val raw = prefs.getString(MainActivity.KEY_SNAPSHOT_JSON, null)
            val snap = raw?.let { runCatching { JSONObject(it) }.getOrNull() }

            val title = snap?.optString("title", "Dangerous.Business")?.ifBlank { "Dangerous.Business" } ?: "Dangerous.Business"
            val eta = snap?.optString("etaText", "")?.takeIf { it.isNotBlank() && it != "—" } ?: "Open Trip"
            val etaBadge = snap?.optString("etaBadge", "")?.takeIf { it.isNotBlank() && it != "ETA —" } ?: ""
            val where = snap?.optString("whereAreWe", "")?.takeIf { it.isNotBlank() } ?: "Zero-cloud URL trip hub"
            val spent = snap?.optString("totalSpent", "")?.ifBlank { "$0.00" } ?: "$0.00"

            val views = RemoteViews(context.packageName, R.layout.widget_trip)
            views.setTextViewText(R.id.widget_title, title)
            views.setTextViewText(R.id.widget_eta, eta)
            views.setTextViewText(R.id.widget_eta_badge, etaBadge)
            views.setTextViewText(R.id.widget_where, where)
            views.setTextViewText(R.id.widget_spent, spent)

            val openPi = PendingIntent.getActivity(
                context, 10,
                Intent(context, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val gpsPi = PendingIntent.getActivity(
                context, 11,
                Intent(context, MainActivity::class.java).apply {
                    action = MainActivity.ACTION_QUICK_GPS
                    addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val pinPi = PendingIntent.getActivity(
                context, 12,
                Intent(context, MainActivity::class.java).apply {
                    action = MainActivity.ACTION_QUICK_PIN
                    addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val sharePi = PendingIntent.getBroadcast(
                context, 13,
                Intent(context, ShareActionReceiver::class.java).apply {
                    action = MainActivity.ACTION_QUICK_SHARE
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            views.setOnClickPendingIntent(R.id.widget_root, openPi)
            views.setOnClickPendingIntent(R.id.widget_btn_gps, gpsPi)
            views.setOnClickPendingIntent(R.id.widget_btn_pin, pinPi)
            views.setOnClickPendingIntent(R.id.widget_btn_share, sharePi)
            return views
        }
    }
}
