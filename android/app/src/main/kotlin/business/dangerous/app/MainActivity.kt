package business.dangerous.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.webkit.GeolocationPermissions
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebViewAssetLoader
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var rootContainer: FrameLayout
    private lateinit var webView: WebView
    private lateinit var assetLoader: WebViewAssetLoader
    private var webReady = false

    private var pendingDeepLinkUrl: String? = null
    private var pendingSharedText: Pair<String, String>? = null
    private var pendingQuickAction: String? = null
    private var pendingGpsReqId: String? = null
    private var pendingGeoOrigin: String? = null
    private var pendingGeoCallback: GeolocationPermissions.Callback? = null

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true

        pendingGeoCallback?.let { cb ->
            cb.invoke(pendingGeoOrigin, granted, false)
            pendingGeoOrigin = null
            pendingGeoCallback = null
        }

        val gpsId = pendingGpsReqId
        if (gpsId != null) {
            pendingGpsReqId = null
            if (granted) {
                fetchSingleGpsForJs(gpsId)
            } else {
                deliverNativeGps(gpsId, null, null, null, "Location permission denied")
            }
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            RoadtripNotificationManager.updateNotification(this)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.parseColor("#07080D")),
            navigationBarStyle = SystemBarStyle.dark(Color.parseColor("#07080D"))
        )
        super.onCreate(savedInstanceState)

        assetLoader = WebViewAssetLoader.Builder()
            .setDomain("dangerous.business")
            .addPathHandler("/vendor/") { path ->
                openAssetResponse("vendor/$path")
            }
            .addPathHandler("/") { path ->
                val clean = path.trimStart('/').ifBlank { "index.html" }
                openAssetResponse("www/$clean")
            }
            .build()

        rootContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#07080D"))
        }
        webView = WebView(this)
        rootContainer.addView(
            webView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(rootContainer)

        ViewCompat.setOnApplyWindowInsetsListener(rootContainer) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        configureWebView()
        parseIntentActions(intent, initial = true)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (::webView.isInitialized && webView.canGoBack()) {
                    webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        val initialUrl = pendingDeepLinkUrl ?: "https://dangerous.business/"
        pendingDeepLinkUrl = null
        webView.loadUrl(initialUrl)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        parseIntentActions(intent, initial = false)
        if (webReady) flushPendingEvents()
    }

    private fun parseIntentActions(intent: Intent?, initial: Boolean) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_VIEW -> {
                val uriStr = intent.data?.toString()
                if (!uriStr.isNullOrBlank()) {
                    val normalized = if (uriStr.startsWith("dangerous://")) {
                        val u = Uri.parse(uriStr)
                        val q = u.encodedQuery?.let { "?$it" } ?: ""
                        val f = u.encodedFragment?.let { "#$it" } ?: ""
                        "https://dangerous.business/$q$f"
                    } else {
                        uriStr
                    }
                    if (initial && !normalized.contains("#") && !normalized.contains("?")) {
                        pendingDeepLinkUrl = normalized
                    } else if (initial) {
                        pendingDeepLinkUrl = normalized
                    } else {
                        pendingDeepLinkUrl = normalized
                    }
                }
            }
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: ""
                val subj = intent.getStringExtra(Intent.EXTRA_SUBJECT) ?: ""
                if (text.isNotBlank() || subj.isNotBlank()) {
                    pendingSharedText = text to subj
                }
            }
            ACTION_QUICK_GPS -> pendingQuickAction = "QUICK_GPS"
            ACTION_QUICK_PIN -> pendingQuickAction = "QUICK_PIN"
            ACTION_QUICK_SHARE -> pendingQuickAction = "QUICK_SHARE"
        }
    }

    private fun flushPendingEvents() {
        pendingDeepLinkUrl?.let { url ->
            pendingDeepLinkUrl = null
            evalJs("window.__onAndroidDeepLink && window.__onAndroidDeepLink(${JSONObject.quote(url)})")
        }
        pendingSharedText?.let { (text, subj) ->
            pendingSharedText = null
            evalJs("window.__onAndroidSharedText && window.__onAndroidSharedText(${JSONObject.quote(text)}, ${JSONObject.quote(subj)})")
        }
        pendingQuickAction?.let { act ->
            pendingQuickAction = null
            evalJs("window.__onAndroidAction && window.__onAndroidAction(${JSONObject.quote(act)})")
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            setGeolocationEnabled(true)
            allowFileAccess = false
            allowContentAccess = false
            mediaPlaybackRequiresUserGesture = false
            cacheMode = WebSettings.LOAD_DEFAULT
        }
        webView.setBackgroundColor(Color.parseColor("#07080D"))
        webView.addJavascriptInterface(AndroidBridge(this), "DangerousAndroid")

        webView.webChromeClient = object : WebChromeClient() {
            override fun onGeolocationPermissionsShowPrompt(
                origin: String,
                callback: GeolocationPermissions.Callback
            ) {
                val hasFine = ContextCompat.checkSelfPermission(
                    this@MainActivity,
                    Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                if (hasFine) {
                    callback.invoke(origin, true, false)
                } else {
                    pendingGeoOrigin = origin
                    pendingGeoCallback = callback
                    locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                }
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? {
                val url = request.url
                val urlStr = url.toString()

                // Serve offline vendor scripts cleanly regardless of offline/live mode
                if (urlStr.contains("lz-string") && urlStr.endsWith("lz-string.min.js")) {
                    return openAssetResponse("vendor/lz-string.min.js")
                }
                if (urlStr.contains("leaflet") && urlStr.endsWith("leaflet.js")) {
                    return openAssetResponse("vendor/leaflet.js")
                }
                if (urlStr.contains("leaflet") && urlStr.endsWith("leaflet.css")) {
                    return openAssetResponse("vendor/leaflet.css")
                }

                if (url.host.equals("dangerous.business", ignoreCase = true)) {
                    val liveMode = getSharedPreferences(PREFS_SETTINGS, Context.MODE_PRIVATE)
                        .getBoolean(KEY_LIVE_WEB_MODE, false)
                    if (liveMode) {
                        return null
                    }
                    val mappedUri = if (url.path.isNullOrEmpty() || url.path == "/") {
                        url.buildUpon().path("/index.html").build()
                    } else {
                        url
                    }
                    return assetLoader.shouldInterceptRequest(mappedUri)
                }
                return null
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                if (uri.host.equals("dangerous.business", ignoreCase = true)) {
                    return false
                }
                if (uri.scheme.equals("dangerous", ignoreCase = true)) {
                    parseIntentActions(Intent(Intent.ACTION_VIEW, uri), initial = false)
                    flushPendingEvents()
                    return true
                }
                runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                }
                return true
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                if (request.isForMainFrame) {
                    val reqUrl = request.url
                    if (reqUrl.host.equals("dangerous.business", ignoreCase = true)) {
                        // Offline fallback if Live Web Sync fails with no signal
                        getSharedPreferences(PREFS_SETTINGS, Context.MODE_PRIVATE)
                            .edit()
                            .putBoolean(KEY_LIVE_WEB_MODE, false)
                            .apply()
                        view.post { view.loadUrl(reqUrl.toString()) }
                    }
                }
            }

            override fun onPageFinished(view: WebView, url: String) {
                webReady = true
                flushPendingEvents()
            }
        }
    }

    private fun openAssetResponse(assetPath: String): WebResourceResponse? {
        val cleanPath = assetPath.substringBefore('?').substringBefore('#')
        val mime = when {
            cleanPath.endsWith(".html") -> "text/html"
            cleanPath.endsWith(".js") -> "application/javascript"
            cleanPath.endsWith(".css") -> "text/css"
            cleanPath.endsWith(".png") -> "image/png"
            cleanPath.endsWith(".svg") -> "image/svg+xml"
            cleanPath.endsWith(".json") || cleanPath.endsWith(".webmanifest") -> "application/json"
            cleanPath.endsWith(".md") -> "text/markdown"
            cleanPath.endsWith(".txt") -> "text/plain"
            else -> "application/octet-stream"
        }
        return runCatching {
            val stream = assets.open(cleanPath)
            WebResourceResponse(mime, "UTF-8", stream)
        }.getOrNull()
    }

    fun applySystemBarTheme(themeName: String) {
        val (bgHex, lightBars) = when (themeName) {
            "light" -> "#F1F5F9" to true
            "unicorn" -> "#FDF2F8" to true
            "win98" -> "#008080" to false
            "brutalist" -> "#FFFDF5" to true
            else -> "#07080D" to false
        }
        val colorInt = Color.parseColor(bgHex)
        rootContainer.setBackgroundColor(colorInt)
        window.decorView.setBackgroundColor(colorInt)
        webView.setBackgroundColor(colorInt)
        @Suppress("DEPRECATION")
        window.statusBarColor = colorInt
        @Suppress("DEPRECATION")
        window.navigationBarColor = colorInt
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = lightBars
            isAppearanceLightNavigationBars = lightBars
        }
    }

    @SuppressLint("MissingPermission")
    fun fetchSingleGpsForJs(reqId: String) {
        val hasFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) {
            pendingGpsReqId = reqId
            locationPermissionLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            )
            return
        }

        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && providers.isNotEmpty()) {
            val chosen = if (providers.contains(LocationManager.GPS_PROVIDER)) LocationManager.GPS_PROVIDER else providers.first()
            lm.getCurrentLocation(chosen, null, ContextCompat.getMainExecutor(this)) { loc: Location? ->
                if (loc != null) {
                    deliverNativeGps(reqId, loc.latitude, loc.longitude, if (loc.hasSpeed()) loc.speed.toDouble() else 0.0, null)
                } else {
                    val last = providers.firstNotNullOfOrNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
                    if (last != null) {
                        deliverNativeGps(reqId, last.latitude, last.longitude, if (last.hasSpeed()) last.speed.toDouble() else 0.0, null)
                    } else {
                        deliverNativeGps(reqId, null, null, null, "Location unavailable")
                    }
                }
            }
            return
        }

        val last = providers.firstNotNullOfOrNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
        if (last != null && System.currentTimeMillis() - last.time < 120_000L) {
            deliverNativeGps(reqId, last.latitude, last.longitude, if (last.hasSpeed()) last.speed.toDouble() else 0.0, null)
            return
        }

        val chosen = providers.firstOrNull()
        if (chosen == null) {
            deliverNativeGps(reqId, null, null, null, "GPS provider disabled")
            return
        }
        @Suppress("DEPRECATION")
        lm.requestSingleUpdate(chosen, object : LocationListener {
            override fun onLocationChanged(location: Location) {
                deliverNativeGps(reqId, location.latitude, location.longitude, if (location.hasSpeed()) location.speed.toDouble() else 0.0, null)
            }
            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        }, Looper.getMainLooper())
    }

    private fun deliverNativeGps(reqId: String, lat: Double?, lon: Double?, speed: Double?, errMsg: String?) {
        val latJs = lat?.toString() ?: "null"
        val lonJs = lon?.toString() ?: "null"
        val spdJs = speed?.toString() ?: "null"
        val errJs = errMsg?.let { JSONObject.quote(it) } ?: "null"
        evalJs("window.__onNativeGpsResult && window.__onNativeGpsResult(${JSONObject.quote(reqId)}, $latJs, $lonJs, $spdJs, $errJs)")
    }

    fun ensureNotificationPermissionThenUpdate() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            RoadtripNotificationManager.updateNotification(this)
        }
    }

    fun promptBiometricPasscodes() {
        BiometricVault.authenticateAndGetPasscodes(
            this,
            onSuccess = { list ->
                val arr = JSONArray(list).toString()
                evalJs("window.__onBiometricPasscodes && window.__onBiometricPasscodes(${JSONObject.quote(arr)})")
            },
            onError = { _ -> }
        )
    }

    private fun evalJs(script: String) {
        if (!::webView.isInitialized) return
        webView.evaluateJavascript(script, null)
    }

    companion object {
        const val PREFS_SNAPSHOT = "db_widget_state"
        const val KEY_SNAPSHOT_JSON = "snapshot_json"
        const val PREFS_SETTINGS = "db_android_settings"
        const val KEY_NOTIF_ENABLED = "notif_enabled"
        const val KEY_LIVE_WEB_MODE = "live_web_mode"

        const val ACTION_QUICK_GPS = "business.dangerous.app.ACTION_QUICK_GPS"
        const val ACTION_QUICK_PIN = "business.dangerous.app.ACTION_QUICK_PIN"
        const val ACTION_QUICK_SHARE = "business.dangerous.app.ACTION_QUICK_SHARE"
    }
}
