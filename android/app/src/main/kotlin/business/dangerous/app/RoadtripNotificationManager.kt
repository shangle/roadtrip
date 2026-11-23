package business.dangerous.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject

object RoadtripNotificationManager {
    private const val CHANNEL_ID = "roadtrip_live_channel"
    private const val NOTIF_ID = 4109

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Active Roadtrip Controls",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows current ETA and quick GPS / Drop Pin / Share buttons"
            }
            nm.createNotificationChannel(ch)
        }
    }

    fun updateNotification(context: Context) {
        val settingsPrefs = context.getSharedPreferences(MainActivity.PREFS_SETTINGS, Context.MODE_PRIVATE)
        if (!settingsPrefs.getBoolean(MainActivity.KEY_NOTIF_ENABLED, false)) {
            cancelNotification(context)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        ensureChannel(context)

        val snapRaw = context.getSharedPreferences(MainActivity.PREFS_SNAPSHOT, Context.MODE_PRIVATE)
            .getString(MainActivity.KEY_SNAPSHOT_JSON, null)
        val snap = snapRaw?.let { runCatching { JSONObject(it) }.getOrNull() }

        val tripTitle = snap?.optString("title", "Dangerous.Business")?.ifBlank { "Dangerous.Business" } ?: "Dangerous.Business"
        val etaText = snap?.optString("etaText", "")?.takeIf { it.isNotBlank() && it != "—" }
        val where = snap?.optString("whereAreWe", "")?.takeIf { it.isNotBlank() && !it.startsWith("Tap ") }
            ?: "Ready to track stops, expenses & pins"
        val spent = snap?.optString("totalSpent", "")?.takeIf { it.isNotBlank() }

        val contentTitle = if (etaText != null) "$tripTitle • $etaText" else tripTitle
        val contentBody = if (spent != null) "$where • Spent $spent" else where

        val openIntent = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val gpsIntent = PendingIntent.getActivity(
            context, 1,
            Intent(context, MainActivity::class.java).apply {
                action = MainActivity.ACTION_QUICK_GPS
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pinIntent = PendingIntent.getActivity(
            context, 2,
            Intent(context, MainActivity::class.java).apply {
                action = MainActivity.ACTION_QUICK_PIN
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val shareIntent = PendingIntent.getBroadcast(
            context, 3,
            Intent(context, ShareActionReceiver::class.java).apply {
                action = MainActivity.ACTION_QUICK_SHARE
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_route)
            .setContentTitle(contentTitle)
            .setContentText(contentBody)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, "📍 GPS", gpsIntent)
            .addAction(0, "🅿️ Pin", pinIntent)
            .addAction(0, "📤 Share", shareIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIF_ID, notif)
        }
    }

    fun cancelNotification(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIF_ID)
    }
}
