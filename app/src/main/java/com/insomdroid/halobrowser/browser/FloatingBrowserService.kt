package com.insomdroid.halobrowser.browser

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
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
import android.widget.ImageView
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
    private val sessionIcons = mutableMapOf<String, Bitmap>()
    private var bubbleGroupView: FrameLayout? = null
    private var bubbleRow: FrameLayout? = null
    private var bubbleGroupParams: WindowManager.LayoutParams? = null
    private var bubbleGroupExpanded = false
    private var bubbleCloseTarget: TextView? = null
    private var bubbleDragStartX = 0
    private var bubbleDragStartY = 0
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
        createBubbleGroup()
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
        refreshBubbleGroup()
        activateSession(session.id)
    }

    /**
     * One overlay window contains a movable group of individual session bubbles.
     * The group moves as one unit; each child bubble selects or closes only its
     * own browser session.
     */
    private fun createBubbleGroup() {
        if (bubbleGroupView != null) return

        val screenWidth = resources.displayMetrics.widthPixels
        val screenHeight = resources.displayMetrics.heightPixels
        val panelHeight = (screenHeight * 0.38f).toInt().coerceAtLeast(dp(260))
        val root = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.rgb(30, 43, 62))
                cornerRadius = dp(28).toFloat()
                setStroke(dp(1), Color.rgb(58, 74, 94))
            }
        }
        val row = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
        }
        val stored = getSharedPreferences(BUBBLE_PREFS, MODE_PRIVATE)
        val rowParams = FrameLayout.LayoutParams(dp(78), dp(78), Gravity.TOP or Gravity.START).apply {
            leftMargin = stored.getInt("panel_bubble_x", dp(8)).coerceIn(0, max(0, screenWidth - dp(78)))
            topMargin = stored.getInt("panel_bubble_y", dp(64)).coerceIn(0, max(0, panelHeight - dp(100)))
        }
        root.addView(row, rowParams)

        val closeTarget = TextView(this).apply {
            text = "×"
            textSize = 34f
            gravity = Gravity.CENTER
            setTextColor(Color.LTGRAY)
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(Color.rgb(22, 30, 43))
                setStroke(dp(2), Color.rgb(150, 160, 174))
            }
            visibility = View.GONE
            contentDescription = "Drop here to close browser bubble"
        }
        root.addView(closeTarget, FrameLayout.LayoutParams(dp(88), dp(88), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = dp(20)
        })

        val params = WindowManager.LayoutParams(
            screenWidth, panelHeight, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.START
            x = 0
            y = dp(24)
        }
        overlays.add(root, params)
        bubbleGroupView = root
        bubbleRow = row
        bubbleGroupParams = params
        bubbleCloseTarget = closeTarget
        refreshBubbleGroup()
    }

    private fun refreshBubbleGroup() {
        val row = bubbleRow ?: return
        row.removeAllViews()
        val bubbleSize = dp(72)
        val overlap = dp(26)
        val count = sessions.size
        val bubbleRowHeight = if (bubbleGroupExpanded && count > 0) {
            bubbleSize
        } else bubbleSize + (count - 1) * dp(14)
        row.layoutParams = (row.layoutParams as? FrameLayout.LayoutParams)?.apply {
            this.width = bubbleSize
            this.height = bubbleRowHeight
        }
        sessions.forEachIndexed { index, session ->
            val bubble = FrameLayout(this).apply {
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(if (session.id == activeSessionId) Color.rgb(33, 150, 243) else Color.rgb(3, 169, 244))
                    setStroke(dp(2), Color.WHITE)
                }
                elevation = dp(6).toFloat()
                contentDescription = "Browser bubble ${index + 1}"
                val siteIcon = sessionIcons[session.id]
                if (siteIcon != null) {
                    addView(
                        ImageView(this@FloatingBrowserService).apply {
                            setImageBitmap(siteIcon)
                            scaleType = ImageView.ScaleType.FIT_CENTER
                            setPadding(dp(13), dp(13), dp(13), dp(13))
                        },
                        FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT
                        )
                    )
                } else {
                    addView(
                        TextView(this@FloatingBrowserService).apply {
                            text = session.title.takeIf { it.isNotBlank() && it != "New tab" }
                                ?.firstOrNull()?.uppercaseChar()?.toString() ?: "▦"
                            textSize = 25f
                            gravity = Gravity.CENTER
                            setTextColor(Color.WHITE)
                        },
                        FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT
                        )
                    )
                }
                setOnTouchListener(createBubbleGroupDragListener(session.id))
            }
            val top = if (bubbleGroupExpanded) 0 else (count - index - 1) * dp(14)
            row.addView(bubble, FrameLayout.LayoutParams(bubbleSize, bubbleSize, Gravity.TOP or Gravity.START).apply {
                leftMargin = 0
                topMargin = top
            })
            bubble.bringToFront()
        }
        bubbleCloseTarget?.visibility = View.GONE
    }

    private fun createBubbleGroupDragListener(sessionId: String): View.OnTouchListener {
        var downRawX = 0f
        var downRawY = 0f
        var startLeft = 0
        var startTop = 0
        var moved = false
        return View.OnTouchListener { _, event ->
            val row = bubbleRow ?: return@OnTouchListener false
            val root = bubbleGroupView ?: return@OnTouchListener false
            val rowParams = row.layoutParams as? FrameLayout.LayoutParams ?: return@OnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startLeft = rowParams.leftMargin
                    startTop = rowParams.topMargin
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (abs(dx) > dp(5) || abs(dy) > dp(5)) moved = true
                    if (moved) {
                        rowParams.leftMargin = (startLeft + dx).toInt().coerceIn(0, max(0, root.width - row.width))
                        rowParams.topMargin = (startTop + dy).toInt().coerceIn(0, max(0, root.height - row.height - dp(110)))
                        row.layoutParams = rowParams
                        bubbleCloseTarget?.visibility = View.VISIBLE
                        val target = bubbleCloseTarget
                        if (target != null) {
                            val targetLocation = IntArray(2)
                            val rowLocation = IntArray(2)
                            target.getLocationOnScreen(targetLocation)
                            row.getLocationOnScreen(rowLocation)
                            val centerX = rowLocation[0] + row.width / 2
                            val centerY = rowLocation[1] + row.height / 2
                            val targetCenterX = targetLocation[0] + target.width / 2
                            val targetCenterY = targetLocation[1] + target.height / 2
                            val overTarget = abs(centerX - targetCenterX) < target.width / 2 &&
                                abs(centerY - targetCenterY) < target.height / 2
                            target.alpha = if (overTarget) 1f else 0.65f
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) {
                        val target = bubbleCloseTarget
                        val targetLocation = IntArray(2)
                        val rowLocation = IntArray(2)
                        target?.getLocationOnScreen(targetLocation)
                        row.getLocationOnScreen(rowLocation)
                        val centerX = rowLocation[0] + row.width / 2
                        val centerY = rowLocation[1] + row.height / 2
                        val overTarget = target != null &&
                            abs(centerX - (targetLocation[0] + target.width / 2)) < target.width / 2 &&
                            abs(centerY - (targetLocation[1] + target.height / 2)) < target.height / 2
                        if (overTarget) {
                            closeSession(sessionId)
                        } else {
                            getSharedPreferences(BUBBLE_PREFS, MODE_PRIVATE).edit()
                                .putInt("panel_bubble_x", rowParams.leftMargin)
                                .putInt("panel_bubble_y", rowParams.topMargin)
                                .apply()
                        }
                        bubbleCloseTarget?.visibility = View.GONE
                    } else {
                        // Tapping any visible bubble selects its browser immediately.
                        bubbleGroupExpanded = false
                        activateSession(sessionId)
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    bubbleCloseTarget?.visibility = View.GONE
                    true
                }
                else -> false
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
        refreshBubbleGroup()

        val panel = browserPanel ?: createBrowserPanel()
        val container = webContainer ?: return
        container.removeAllViews()
        val webView = webViews.getOrPut(id) { createWebView(session) }
        (webView.parent as? android.view.ViewGroup)?.removeView(webView)
        container.addView(
            webView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        addressInput?.setText(session.url)
        panelExpanded = true
        panel.visibility = View.VISIBLE
        attachPanelWindow()
    }

    private fun createBrowserPanel(): LinearLayout {
        // Port of the reference APK's browser_fragment.xml:
        // one horizontal toolbar, 2dp progress indicator, then a full-size WebView.
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(250, 250, 250)) // #FAFAFA
            clipToPadding = true
        }

        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.rgb(28, 35, 51)) // #1C2333
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }

        fun toolbarButton(
            icon: Int,
            description: String,
            action: () -> Unit
        ): ImageButton = ImageButton(this).apply {
            setImageResource(icon)
            imageTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            background = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            contentDescription = description
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener { action() }
        }

        toolbar.addView(
            toolbarButton(android.R.drawable.ic_media_previous, "Back") {
                webViews[activeSessionId]?.let { if (it.canGoBack()) it.goBack() }
            },
            LinearLayout.LayoutParams(dp(48), dp(48))
        )
        toolbar.addView(
            toolbarButton(android.R.drawable.ic_media_next, "Forward") {
                webViews[activeSessionId]?.let { if (it.canGoForward()) it.goForward() }
            },
            LinearLayout.LayoutParams(dp(48), dp(48))
        )

        val address = EditText(this).apply {
            hint = "Search or enter URL"
            setSingleLine(true)
            maxLines = 1
            textSize = 14f
            setTextColor(Color.rgb(32, 33, 36))
            setHintTextColor(Color.rgb(154, 160, 166))
            setPadding(dp(12), 0, dp(12), 0)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(4).toFloat()
            }
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_GO
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_URI
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_GO ||
                    actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                ) {
                    loadAddress()
                    true
                } else false
            }
        }
        toolbar.addView(
            address,
            LinearLayout.LayoutParams(0, dp(40), 1f).apply {
                leftMargin = dp(12)
                rightMargin = dp(12)
            }
        )
        toolbar.addView(
            toolbarButton(android.R.drawable.ic_popup_sync, "Refresh") {
                webViews[activeSessionId]?.reload()
            },
            LinearLayout.LayoutParams(dp(48), dp(48))
        )
        toolbar.addView(
            toolbarButton(android.R.drawable.ic_menu_more, "More Options") {
                val anchor = it
                android.widget.PopupMenu(this, anchor).apply {
                    menu.add("New Tab").setOnMenuItemClickListener {
                        createSession("https://www.google.com")
                        true
                    }
                    menu.add("Browser Manager").setOnMenuItemClickListener {
                        val intent = Intent(this@FloatingBrowserService, BrowserManagerActivity::class.java)
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        startActivity(intent)
                        true
                    }
                    menu.add("Close Browser").setOnMenuItemClickListener {
                        hidePanel()
                        true
                    }
                    show()
                }
            },
            LinearLayout.LayoutParams(dp(48), dp(48)).apply {
                leftMargin = dp(4)
            }
        )

        val progress = ProgressBar(
            this,
            null,
            android.R.attr.progressBarStyleHorizontal
        ).apply {
            max = 100
            visibility = View.GONE
        }
        val webViewContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(250, 250, 250))
        }

        root.addView(
            toolbar,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        root.addView(
            progress,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(2)
            )
        )
        root.addView(
            webViewContainer,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        browserPanel = root
        webContainer = webViewContainer
        addressInput = address
        progressBar = progress
        return root
    }

    private fun attachPanelWindow() {
        val panel = browserPanel ?: return
        if (overlays.isAttached(panel)) return

        val metrics = resources.displayMetrics
        val screenWidth = metrics.widthPixels
        val screenHeight = metrics.heightPixels
        val horizontalMargin = dp(8)
        val verticalMargin = dp(32)
        val availableWidth = (screenWidth - horizontalMargin * 2).coerceAtLeast(dp(1))
        val availableHeight = (screenHeight - verticalMargin * 2).coerceAtLeast(dp(1))
        val initialWidth = minOf(dp(420), availableWidth)
        val initialHeight = minOf(dp(600), availableHeight)
        val params = WindowManager.LayoutParams(
            initialWidth,
            initialHeight,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (screenWidth - initialWidth) / 2
            y = (screenHeight - initialHeight) / 2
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
                override fun onReceivedIcon(view: WebView?, icon: Bitmap?) {
                    super.onReceivedIcon(view, icon)
                    if (icon != null) {
                        sessionIcons[session.id] = icon
                        refreshBubbleGroup()
                    }
                }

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
        sessionIcons.remove(id)

        getSharedPreferences(BUBBLE_PREFS, MODE_PRIVATE).edit()
            .remove("${id}_x")
            .remove("${id}_y")
            .apply()
        sessions.removeAll { it.id == id }
        refreshBubbleGroup()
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
        sessionIcons.clear()
        sessions.forEach { session ->
            session.lifecycle = BrowserSessionLifecycle.COLD
        }
        bubbleGroupView?.let { overlays.remove(it) }
        bubbleGroupView = null
        bubbleRow = null
        bubbleGroupParams = null
        bubbleGroupExpanded = false
        bubbleCloseTarget = null
        overlays.removeAll()
        super.onDestroy()
    }
}
