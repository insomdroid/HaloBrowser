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
import android.view.GestureDetector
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
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max

class FloatingBrowserService : Service() {
    companion object {
        const val ACTION_CREATE_SESSION = "com.insomdroid.halobrowser.CREATE_SESSION"
        const val ACTION_SELECT_SESSION = "com.insomdroid.halobrowser.SELECT_SESSION"
        const val ACTION_CLOSE_SESSION = "com.insomdroid.halobrowser.CLOSE_SESSION"
        const val ACTION_STOP = "com.insomdroid.halobrowser.STOP"
        const val EXTRA_URL = "extra_url"
        const val EXTRA_SESSION_ID = "extra_session_id"
        private const val CHANNEL_ID = "halobrowser_floating"
        private const val NOTIFICATION_ID = 1001
        private const val PREFS = "halo_sessions"
        private const val BUBBLE_PREFS = "halo_bubble_positions"
    }

    private lateinit var windowManager: WindowManager
    private lateinit var overlays: OverlayController
    private val sessions = mutableListOf<BrowserSession>()
    private val webViews = mutableMapOf<String, WebView>()
    private val bubbleViews = linkedMapOf<String, FrameLayout>()
    private val bubbleIconViews = linkedMapOf<String, TextView>()
    private val bubbleParams = mutableMapOf<String, WindowManager.LayoutParams>()
    private var activeSessionId: String? = null
    private var browserPanel: LinearLayout? = null
    private var webContainer: FrameLayout? = null
    private var addressInput: EditText? = null
    private var progressBar: ProgressBar? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var panelExpanded = false

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        overlays = OverlayController(windowManager)
        createNotificationChannel()
        startAsForeground()
        restoreSessions()
        sessions.forEachIndexed { index, session -> createBubble(session, index) }
        createAddBubble()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CREATE_SESSION -> {
                if (!Settings.canDrawOverlays(this)) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                createSession(intent.getStringExtra(EXTRA_URL) ?: "https://www.google.com")
            }
            ACTION_SELECT_SESSION -> {
                intent.getStringExtra(EXTRA_SESSION_ID)?.let(::activateSession)
            }
            ACTION_CLOSE_SESSION -> {
                intent.getStringExtra(EXTRA_SESSION_ID)?.let(::closeSession)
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

    private fun overlayType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    private fun createSession(rawUrl: String) {
        val session = BrowserSession(
            id = UUID.randomUUID().toString(),
            url = normalizeUrl(rawUrl)
        )
        sessions.add(session)
        persistSessions()
        createBubble(session, sessions.lastIndex)
        activateSession(session.id)
    }

    private fun createBubble(session: BrowserSession, index: Int) {
        if (bubbleViews.containsKey(session.id)) return

        val bubble = FrameLayout(this).apply {
            contentDescription = "Browser session ${index + 1}"
            clipChildren = false
            clipToPadding = false
        }
        val icon = TextView(this).apply {
            text = if (session.id == activeSessionId) "●" else "○"
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(38, 38, 38))
            elevation = dp(8).toFloat()
            contentDescription = "Open browser session ${index + 1}"
            setOnTouchListener(createBubbleTouchListener(session.id, bubble))
            setOnClickListener { activateSession(session.id) }
        }
        bubble.addView(
            icon,
            FrameLayout.LayoutParams(dp(52), dp(52), Gravity.BOTTOM or Gravity.START)
        )

        val close = TextView(this).apply {
            text = "×"
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(170, 45, 45))
            elevation = dp(12).toFloat()
            contentDescription = "Close browser session ${index + 1}"
            setOnClickListener { closeSession(session.id) }
        }
        bubble.addView(
            close,
            FrameLayout.LayoutParams(dp(20), dp(20), Gravity.TOP or Gravity.END)
        )

        val saved = getSharedPreferences(BUBBLE_PREFS, MODE_PRIVATE)
        val screenWidth = resources.displayMetrics.widthPixels
        val defaultX = max(dp(8), screenWidth - dp(64) - (index % 4) * dp(58))
        val params = WindowManager.LayoutParams(
            dp(60), dp(60), overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = saved.getInt("${session.id}_x", defaultX)
            y = saved.getInt("${session.id}_y", dp(120) + (index / 4) * dp(60))
        }
        overlays.add(bubble, params)
        bubbleViews[session.id] = bubble
        bubbleIconViews[session.id] = icon
        bubbleParams[session.id] = params
    }

    private fun createBubbleTouchListener(sessionId: String, bubbleWindow: View): View.OnTouchListener {
        val gestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onLongPress(event: MotionEvent) {
                closeSession(sessionId)
            }
        })
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        return View.OnTouchListener { view, event ->
            gestureDetector.onTouchEvent(event)
            val params = bubbleParams[sessionId] ?: return@OnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (abs(dx) > dp(5) || abs(dy) > dp(5)) moved = true
                    if (moved) {
                        params.x = (startX + dx).toInt().coerceIn(
                            0, max(0, resources.displayMetrics.widthPixels - bubbleWindow.width)
                        )
                        params.y = (startY + dy).toInt().coerceIn(
                            0, max(0, resources.displayMetrics.heightPixels - bubbleWindow.height)
                        )
                        overlays.update(bubbleWindow, params)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) {
                        val screenWidth = resources.displayMetrics.widthPixels
                        params.x = if (params.x + bubbleWindow.width / 2 < screenWidth / 2) {
                            dp(8)
                        } else {
                            max(dp(8), screenWidth - bubbleWindow.width - dp(8))
                        }
                        params.y = params.y.coerceIn(
                            dp(8), max(dp(8), resources.displayMetrics.heightPixels - bubbleWindow.height - dp(8))
                        )
                        overlays.update(bubbleWindow, params)
                        getSharedPreferences(BUBBLE_PREFS, MODE_PRIVATE).edit()
                            .putInt("${sessionId}_x", params.x)
                            .putInt("${sessionId}_y", params.y)
                            .apply()
                    } else {
                        view.performClick()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> true
                else -> false
            }
        }
    }

    private fun createAddBubble() {
        val add = TextView(this).apply {
            text = "+"
            textSize = 26f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(70, 70, 70))
            contentDescription = "Create browser session"
            setOnClickListener { createSession("https://www.google.com") }
        }
        val params = WindowManager.LayoutParams(
            dp(52), dp(52), overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = max(dp(8), resources.displayMetrics.widthPixels - dp(64))
            y = dp(190)
        }
        overlays.add(add, params)
        add.tag = params
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        add.setOnTouchListener { view, event ->
            val lp = view.tag as? WindowManager.LayoutParams
                ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = lp.x
                    startY = lp.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (abs(dx) > dp(5) || abs(dy) > dp(5)) moved = true
                    if (moved) {
                        lp.x = (startX + dx).toInt().coerceIn(
                            0,
                            max(0, resources.displayMetrics.widthPixels - view.width)
                        )
                        lp.y = (startY + dy).toInt().coerceIn(
                            0,
                            max(0, resources.displayMetrics.heightPixels - view.height)
                        )
                        overlays.update(view, lp)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) view.performClick()
                    true
                }
                MotionEvent.ACTION_CANCEL -> true
                else -> true
            }
        }
    }

    private fun activateSession(id: String) {
        val session = sessions.firstOrNull { it.id == id } ?: return
        val previousId = activeSessionId
        if (previousId != null && previousId != id) {
            sessions.firstOrNull { it.id == previousId }?.let { previous ->
                previous.lifecycle = if (webViews.containsKey(previous.id)) {
                    BrowserSessionLifecycle.BACKGROUND_WARM
                } else {
                    BrowserSessionLifecycle.COLD
                }
            }
        }
        session.lifecycle = BrowserSessionLifecycle.ACTIVE
        activeSessionId = id
        bubbleIconViews.forEach { (bubbleId, icon) ->
            icon.text = if (bubbleId == id) "●" else "○"
        }
        val panel = browserPanel ?: createBrowserPanel()
        val container = webContainer ?: return
        container.removeAllViews()
        val webView = webViews.getOrPut(id) { createWebView(session) }
        (webView.parent as? android.view.ViewGroup)?.removeView(webView)
        container.addView(webView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        addressInput?.setText(session.url)
        panelExpanded = true
        panel.visibility = View.VISIBLE
        attachPanelWindow()
    }

    private fun createBrowserPanel(): LinearLayout {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(22, 22, 22))
            elevation = dp(12).toFloat()
        }
        val dragHeader = TextView(this).apply {
            text = "HALOBROWSER  •  DRAG TO MOVE"
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(Color.LTGRAY)
            setBackgroundColor(Color.rgb(32, 32, 32))
            setPadding(dp(8), 0, dp(8), 0)
            setOnTouchListener(createPanelDragListener())
        }
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(4), dp(6), dp(4))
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
            contentDescription = "Close browser panel"
            setOnClickListener { hidePanel() }
        }
        toolbar.addView(back, LinearLayout.LayoutParams(dp(36), dp(48)))
        toolbar.addView(forward, LinearLayout.LayoutParams(dp(36), dp(48)))
        toolbar.addView(reload, LinearLayout.LayoutParams(dp(36), dp(48)))
        toolbar.addView(address, LinearLayout.LayoutParams(0, dp(48), 1f))
        toolbar.addView(go, LinearLayout.LayoutParams(dp(64), dp(48)))
        toolbar.addView(close, LinearLayout.LayoutParams(dp(48), dp(48)))
        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        val container = FrameLayout(this)
        val resizeHandle = TextView(this).apply {
            text = "━━━━"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Color.LTGRAY)
            setBackgroundColor(Color.rgb(32, 32, 32))
            contentDescription = "Resize browser panel"
            setOnTouchListener(createPanelResizeListener())
        }
        panel.addView(dragHeader, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(28)
        ))
        panel.addView(toolbar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(56)
        ))
        panel.addView(progress, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(3)
        ))
        panel.addView(container, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        panel.addView(resizeHandle, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(24)
        ))
        browserPanel = panel
        webContainer = container
        addressInput = address
        progressBar = progress
        return panel
    }

    private fun attachPanelWindow() {
        val panel = browserPanel ?: return
        if (overlays.isAttached(panel)) return
        val screenWidth = resources.displayMetrics.widthPixels
        val screenHeight = resources.displayMetrics.heightPixels
        val initialWidth = minOf(dp(420), max(dp(280), screenWidth - dp(16)))
        val initialHeight = minOf(dp(520), max(dp(320), screenHeight - dp(120)))
        val params = WindowManager.LayoutParams(
            initialWidth,
            initialHeight,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = max(dp(8), (screenWidth - initialWidth) / 2)
            y = max(dp(32), screenHeight - initialHeight - dp(72))
        }
        panelParams = params
        overlays.add(panel, params)
    }

    private fun createPanelDragListener(): View.OnTouchListener {
        var startRawX = 0f
        var startRawY = 0f
        var startX = 0
        var startY = 0
        return View.OnTouchListener { _, event ->
            val params = panelParams ?: return@OnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startRawX = event.rawX
                    startRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val maxX = max(0, resources.displayMetrics.widthPixels - params.width)
                    val maxY = max(0, resources.displayMetrics.heightPixels - params.height)
                    params.x = (startX + event.rawX - startRawX).toInt().coerceIn(0, maxX)
                    params.y = (startY + event.rawY - startRawY).toInt().coerceIn(0, maxY)
                    browserPanel?.let { overlays.update(it, params) }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> true
                else -> false
            }
        }
    }

    private fun createPanelResizeListener(): View.OnTouchListener {
        var startRawX = 0f
        var startRawY = 0f
        var startWidth = 0
        var startHeight = 0
        return View.OnTouchListener { _, event ->
            val params = panelParams ?: return@OnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startRawX = event.rawX
                    startRawY = event.rawY
                    startWidth = params.width
                    startHeight = params.height
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val screenWidth = resources.displayMetrics.widthPixels
                    val screenHeight = resources.displayMetrics.heightPixels
                    val minWidth = minOf(dp(280), screenWidth)
                    val minHeight = minOf(dp(320), screenHeight)
                    params.width = (startWidth + event.rawX - startRawX).toInt()
                        .coerceIn(minWidth, max(minWidth, screenWidth - dp(8)))
                    params.height = (startHeight + startRawY - event.rawY).toInt()
                        .coerceIn(minHeight, max(minHeight, screenHeight - dp(32)))
                    browserPanel?.let { overlays.update(it, params) }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> true
                else -> false
            }
        }
    }

    private fun createWebView(session: BrowserSession): WebView =
        WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.domStorageEnabled = true
            settings.loadsImagesAutomatically = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.allowFileAccess = false
            settings.allowFileAccessFromFileURLs = false
            settings.allowUniversalAccessFromFileURLs = false
            settings.allowContentAccess = true
            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) settings.safeBrowsingEnabled = true
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val uri = request?.url ?: return true
                    return uri.scheme != "https" && uri.scheme != "http"
                }
                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    if (url != null) {
                        session.url = url
                        if (activeSessionId == session.id) addressInput?.setText(url)
                        persistSessions()
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (url != null) {
                        session.url = url
                        session.title = view?.title ?: session.title
                        if (activeSessionId == session.id) addressInput?.setText(url)
                        persistSessions()
                    }
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    if (activeSessionId == session.id) progressBar?.progress = newProgress
                }
            }
            loadUrl(session.url)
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
        return if (value.contains(".") && !value.contains(" ")) "https://$value"
        else "https://www.google.com/search?q=" + android.net.Uri.encode(value)
    }

    private fun hidePanel() {
        val panel = browserPanel ?: return
        panelExpanded = false
        overlays.remove(panel)
    }

    private fun closeSession(id: String) {
        val closingSession = sessions.firstOrNull { it.id == id }
        closingSession?.lifecycle = BrowserSessionLifecycle.CLOSED

        // Detach an active WebView before destroying it. A WebView must not be
        // destroyed while it is still attached to the overlay's view hierarchy.
        webViews[id]?.let { webView ->
            (webView.parent as? android.view.ViewGroup)?.removeView(webView)
            webView.stopLoading()
            webView.removeAllViews()
            webView.destroy()
        }
        webViews.remove(id)

        bubbleViews.remove(id)?.let { overlays.remove(it) }
        bubbleIconViews.remove(id)
        bubbleParams.remove(id)
        getSharedPreferences(BUBBLE_PREFS, MODE_PRIVATE).edit()
            .remove("${id}_x")
            .remove("${id}_y")
            .apply()
        sessions.removeAll { it.id == id }
        if (activeSessionId == id) {
            activeSessionId = null
            webContainer?.removeAllViews()
            if (sessions.isNotEmpty()) activateSession(sessions.first().id) else hidePanel()
        }
        persistSessions()
        if (sessions.isEmpty()) stopSelf()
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
        val restored = mutableListOf<BrowserSession>()
        try {
            val array = JSONArray(raw)
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optString("id").takeIf { it.isNotBlank() } ?: continue
                val storedUrl = item.optString("url").takeIf { it.isNotBlank() } ?: continue
                val safeUrl = normalizeUrl(storedUrl)
                val scheme = android.net.Uri.parse(safeUrl).scheme
                if (scheme != "https" && scheme != "http") continue
                restored.add(
                    BrowserSession(
                        id = id,
                        url = safeUrl,
                        title = item.optString("title", "New tab")
                    )
                )
            }
        } catch (_: Exception) {
            restored.clear()
        }
        sessions.clear()
        sessions.addAll(restored)
        if (restored.isEmpty()) {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove("sessions").apply()
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        webViews.values.forEach { webView ->
            (webView.parent as? android.view.ViewGroup)?.removeView(webView)
            webView.stopLoading()
            webView.removeAllViews()
            webView.destroy()
        }
        webViews.clear()
        sessions.forEach { session ->
            session.lifecycle = BrowserSessionLifecycle.COLD
        }
        bubbleViews.clear()
        bubbleIconViews.clear()
        bubbleParams.clear()
        overlays.removeAll()
        super.onDestroy()
    }
}
