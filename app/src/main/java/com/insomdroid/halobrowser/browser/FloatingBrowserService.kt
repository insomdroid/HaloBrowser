package com.insomdroid.halobrowser.browser

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class FloatingBrowserService : Service() {
    companion object {
        const val ACTION_CREATE_SESSION = "com.insomdroid.halobrowser.CREATE_SESSION"
        const val ACTION_STOP = "com.insomdroid.halobrowser.STOP"
        const val EXTRA_URL = "extra_url"
        private const val CHANNEL_ID = "halobrowser_floating"
        private const val NOTIFICATION_ID = 1001
        private const val PREFS = "halo_sessions"
    }

    private lateinit var windowManager: WindowManager
    private val sessions = mutableListOf<BrowserSession>()
    private val webViews = mutableMapOf<String, WebView>()
    private var activeSessionId: String? = null
    private var overlayRoot: LinearLayout? = null
    private var bubbleStrip: LinearLayout? = null
    private var browserPanel: LinearLayout? = null
    private var addressInput: EditText? = null
    private var progressBar: ProgressBar? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private var expanded = false
    private var dragDownX = 0f
    private var dragDownY = 0f
    private var dragStartX = 0
    private var dragStartY = 0

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        createNotificationChannel()
        startAsForeground()
        restoreSessions()
        showOverlay()
        refreshBubbles()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CREATE_SESSION -> {
                if (!Settings.canDrawOverlays(this)) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (overlayRoot == null) showOverlay()
                createSession(intent.getStringExtra(EXTRA_URL) ?: "https://www.google.com")
            }
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                if (sessions.isEmpty()) createSession("https://www.google.com")
                else if (activeSessionId == null) activateSession(sessions.first().id)
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startAsForeground() {
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("HaloBrowser is active")
            .setContentText("Floating browser bubbles are ready")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "Floating browser", NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun showOverlay() {
        if (!Settings.canDrawOverlays(this) || overlayRoot != null) return

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.TRANSPARENT)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        val stripScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(Color.rgb(25, 25, 25))
        }
        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(4), dp(6), dp(4))
        }
        stripScroll.addView(strip)
        root.addView(stripScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(56)
        ))

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(22, 22, 22))
            visibility = View.GONE
        }
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        val address = EditText(this).apply {
            hint = "Search or enter URL"
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
            setBackgroundColor(Color.rgb(48, 48, 48))
            setOnEditorActionListener { _, _, _ ->
                loadAddress()
                true
            }
        }
        val back = Button(this).apply {
            text = "‹"
            setOnClickListener { webViews[activeSessionId]?.let { if (it.canGoBack()) it.goBack() } }
        }
        val forward = Button(this).apply {
            text = "›"
            setOnClickListener { webViews[activeSessionId]?.let { if (it.canGoForward()) it.goForward() } }
        }
        val reload = Button(this).apply {
            text = "↻"
            setOnClickListener { webViews[activeSessionId]?.reload() }
        }
        val go = Button(this).apply {
            text = "GO"
            setOnClickListener { loadAddress() }
        }
        val close = Button(this).apply {
            text = "×"
            setOnClickListener { collapsePanel() }
        }
        toolbar.addView(back, LinearLayout.LayoutParams(dp(36), dp(48)))
        toolbar.addView(forward, LinearLayout.LayoutParams(dp(36), dp(48)))
        toolbar.addView(reload, LinearLayout.LayoutParams(dp(36), dp(48)))
        toolbar.addView(address, LinearLayout.LayoutParams(0, dp(48), 1f))
        toolbar.addView(go, LinearLayout.LayoutParams(dp(64), dp(48)))
        toolbar.addView(close, LinearLayout.LayoutParams(dp(48), dp(48)))

        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
        }
        val webContainer = FrameLayout(this)
        panel.addView(toolbar)
        panel.addView(progress, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(3)
        ))
        panel.addView(webContainer, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(420)
        ))
        root.addView(panel)

        val params = WindowManager.LayoutParams(
            dp(360),
            dp(72),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            x = dp(8)
            y = dp(72)
        }
        windowManager.addView(root, params)
        overlayRoot = root
        bubbleStrip = strip
        browserPanel = panel
        addressInput = address
        progressBar = progress
        overlayParams = params
        root.tag = webContainer
        refreshBubbles()
    }

    private fun createSession(rawUrl: String) {
        val session = BrowserSession(
            id = UUID.randomUUID().toString(),
            url = normalizeUrl(rawUrl)
        )
        sessions.add(session)
        persistSessions()
        refreshBubbles()
        activateSession(session.id)
    }

    private fun activateSession(id: String) {
        val session = sessions.firstOrNull { it.id == id } ?: return
        activeSessionId = id
        val container = overlayRoot?.tag as? FrameLayout ?: return
        container.removeAllViews()

        val webView = webViews.getOrPut(id) {
            WebView(this).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.databaseEnabled = true
                settings.loadsImagesAutomatically = true
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                settings.setSupportZoom(true)
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                settings.allowFileAccess = false
                settings.allowContentAccess = true
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    settings.safeBrowsingEnabled = true
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean {
                        val uri = request?.url ?: return true
                        return uri.scheme != "https" && uri.scheme != "http"
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        if (url != null) {
                            session.url = url
                            session.title = view?.title ?: session.title
                            if (activeSessionId == id) addressInput?.setText(url)
                            persistSessions()
                            refreshBubbles()
                        }
                    }
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                        if (activeSessionId == id) progressBar?.progress = newProgress
                    }
                }
                loadUrl(session.url)
            }
        }

        (webView.parent as? android.view.ViewGroup)?.removeView(webView)
        container.addView(webView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        addressInput?.setText(session.url)
        expanded = true
        browserPanel?.visibility = View.VISIBLE
        updateOverlaySize()
        refreshBubbles()
    }

    private fun loadAddress() {
        val value = addressInput?.text?.toString()?.trim().orEmpty()
        if (value.isBlank()) return
        val url = normalizeUrl(value)
        val id = activeSessionId ?: return
        sessions.firstOrNull { it.id == id }?.url = url
        webViews[id]?.loadUrl(url)
        persistSessions()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        addressInput?.let { imm.hideSoftInputFromWindow(it.windowToken, 0) }
    }

    private fun normalizeUrl(value: String): String {
        if (value.startsWith("https://") || value.startsWith("http://")) return value
        return if (value.contains(".") && !value.contains(" ")) {
            "https://$value"
        } else {
            "https://www.google.com/search?q=" + android.net.Uri.encode(value)
        }
    }

    private fun refreshBubbles() {
        val strip = bubbleStrip ?: return
        strip.removeAllViews()
        val dragHandle = TextView(this).apply {
            text = "⠿"
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(55, 55, 55))
            setOnTouchListener { _, event ->
                val params = overlayParams ?: return@setOnTouchListener false
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        dragDownX = event.rawX
                        dragDownY = event.rawY
                        dragStartX = params.x
                        dragStartY = params.y
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        params.x = (dragStartX - (event.rawX - dragDownX)).toInt()
                        params.y = (dragStartY - (event.rawY - dragDownY)).toInt()
                        overlayRoot?.let { windowManager.updateViewLayout(it, params) }
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> true
                    else -> false
                }
            }
        }
        strip.addView(dragHandle, LinearLayout.LayoutParams(dp(42), dp(48)).apply {
            marginEnd = dp(6)
        })
        sessions.forEachIndexed { index, session ->
            val bubble = TextView(this).apply {
                text = if (session.id == activeSessionId) "● ${index + 1}" else "○ ${index + 1}"
                textSize = 14f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(8), dp(12), dp(8))
                setBackgroundColor(if (session.id == activeSessionId) Color.DKGRAY else Color.GRAY)
                setOnClickListener { activateSession(session.id) }
                setOnLongClickListener {
                    closeSession(session.id)
                    true
                }
            }
            strip.addView(bubble, LinearLayout.LayoutParams(dp(54), dp(48)).apply {
                marginEnd = dp(6)
            })
        }
        val add = Button(this).apply {
            text = "+"
            contentDescription = "New browser session"
            setOnClickListener { createSession("https://www.google.com") }
        }
        strip.addView(add, LinearLayout.LayoutParams(dp(52), dp(48)))
    }

    private fun closeSession(id: String) {
        webViews.remove(id)?.let { webView ->
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.removeAllViews()
            webView.destroy()
        }
        sessions.removeAll { it.id == id }
        if (activeSessionId == id) {
            activeSessionId = null
            if (sessions.isNotEmpty()) activateSession(sessions.first().id) else collapsePanel()
        }
        persistSessions()
        refreshBubbles()
        if (sessions.isEmpty()) stopSelf()
    }

    private fun collapsePanel() {
        expanded = false
        browserPanel?.visibility = View.GONE
        updateOverlaySize()
    }

    private fun updateOverlaySize() {
        val params = overlayParams ?: return
        params.height = if (expanded) dp(580) else dp(72)
        overlayRoot?.let {
            try {
                windowManager.updateViewLayout(it, params)
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    private fun persistSessions() {
        val array = JSONArray()
        sessions.forEach { session ->
            array.put(JSONObject()
                .put("id", session.id)
                .put("url", session.url)
                .put("title", session.title))
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putString("sessions", array.toString())
            .apply()
    }

    private fun restoreSessions() {
        val raw = getSharedPreferences(PREFS, MODE_PRIVATE).getString("sessions", null) ?: return
        try {
            val array = JSONArray(raw)
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                sessions.add(BrowserSession(
                    id = item.getString("id"),
                    url = item.getString("url"),
                    title = item.optString("title", "New tab")
                ))
            }
        } catch (_: Exception) {
            sessions.clear()
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        webViews.values.forEach { webView ->
            webView.stopLoading()
            webView.removeAllViews()
            webView.destroy()
        }
        webViews.clear()
        overlayRoot?.let {
            try {
                windowManager.removeView(it)
            } catch (_: IllegalArgumentException) {
            }
        }
        overlayRoot = null
        super.onDestroy()
    }
}
