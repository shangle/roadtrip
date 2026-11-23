package business.dangerous.app

import android.content.Context
import android.content.Intent
import android.view.HapticFeedbackConstants
import android.webkit.JavascriptInterface

class AndroidBridge(private val activity: MainActivity) {

    @JavascriptInterface
    fun shareText(title: String, text: String, url: String) {
        val body = if (url.isNotBlank()) "$text\n$url" else text
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title.ifBlank { "Dangerous.Business Update" })
            putExtra(Intent.EXTRA_TEXT, body)
        }
        val chooser = Intent.createChooser(sendIntent, title.ifBlank { "Share Trip Update" })
        activity.runOnUiThread {
            activity.startActivity(chooser)
        }
    }

    @JavascriptInterface
    fun requestNativeGps(reqId: String) {
        activity.runOnUiThread {
            activity.fetchSingleGpsForJs(reqId)
        }
    }

    @JavascriptInterface
    fun onThemeChanged(themeName: String) {
        activity.runOnUiThread {
            activity.applySystemBarTheme(themeName)
        }
    }

    @JavascriptInterface
    fun updateTripSnapshot(snapshotJson: String) {
        activity.getSharedPreferences(MainActivity.PREFS_SNAPSHOT, Context.MODE_PRIVATE)
            .edit()
            .putString(MainActivity.KEY_SNAPSHOT_JSON, snapshotJson)
            .apply()
        activity.runOnUiThread {
            TripWidgetProvider.updateAll(activity)
            RoadtripNotificationManager.updateNotification(activity)
        }
    }

    @JavascriptInterface
    fun setRoadtripNotificationEnabled(enabled: Boolean) {
        activity.getSharedPreferences(MainActivity.PREFS_SETTINGS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(MainActivity.KEY_NOTIF_ENABLED, enabled)
            .apply()
        activity.runOnUiThread {
            if (enabled) {
                activity.ensureNotificationPermissionThenUpdate()
            } else {
                RoadtripNotificationManager.cancelNotification(activity)
            }
        }
    }

    @JavascriptInterface
    fun isRoadtripNotificationEnabled(): Boolean {
        return activity.getSharedPreferences(MainActivity.PREFS_SETTINGS, Context.MODE_PRIVATE)
            .getBoolean(MainActivity.KEY_NOTIF_ENABLED, false)
    }

    @JavascriptInterface
    fun setLiveWebMode(enabled: Boolean) {
        activity.getSharedPreferences(MainActivity.PREFS_SETTINGS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(MainActivity.KEY_LIVE_WEB_MODE, enabled)
            .apply()
    }

    @JavascriptInterface
    fun isLiveWebMode(): Boolean {
        return activity.getSharedPreferences(MainActivity.PREFS_SETTINGS, Context.MODE_PRIVATE)
            .getBoolean(MainActivity.KEY_LIVE_WEB_MODE, false)
    }

    @JavascriptInterface
    fun canUseBiometrics(): Boolean {
        return BiometricVault.canUseBiometrics(activity)
    }

    @JavascriptInterface
    fun hasBiometricPasscodes(): Boolean {
        return BiometricVault.hasPasscodes(activity)
    }

    @JavascriptInterface
    fun saveTripPasscode(tripId: String, passcode: String) {
        BiometricVault.savePasscode(activity, tripId, passcode)
    }

    @JavascriptInterface
    fun requestBiometricPasscodes() {
        activity.runOnUiThread {
            activity.promptBiometricPasscodes()
        }
    }

    @JavascriptInterface
    fun hapticClick() {
        activity.runOnUiThread {
            activity.window.decorView.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }
    }
}
