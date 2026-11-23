package business.dangerous.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.json.JSONObject

class ShareActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prefs = context.getSharedPreferences(MainActivity.PREFS_SNAPSHOT, Context.MODE_PRIVATE)
        val raw = prefs.getString(MainActivity.KEY_SNAPSHOT_JSON, null)
        val snap = raw?.let { runCatching { JSONObject(it) }.getOrNull() }
        val url = snap?.optString("currentUrl", "")?.takeIf { it.startsWith("http") }

        if (url != null) {
            val title = snap.optString("title", "Dangerous.Business").ifBlank { "Dangerous.Business" }
            val where = snap.optString("whereAreWe", "")
            val msg = buildString {
                append("🔥 ").append(title).append(" — Trip Update\n")
                if (where.isNotBlank() && !where.startsWith("Tap ")) {
                    append("📍 ").append(where).append('\n')
                }
                append(url)
            }
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "$title Update")
                putExtra(Intent.EXTRA_TEXT, msg)
            }
            val chooser = Intent.createChooser(sendIntent, "Share Trip Update").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        } else {
            val launchIntent = Intent(context, MainActivity::class.java).apply {
                action = MainActivity.ACTION_QUICK_SHARE
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            context.startActivity(launchIntent)
        }
    }
}
