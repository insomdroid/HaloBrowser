package com.insomdroid.halobrowser

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.insomdroid.halobrowser.browser.BrowserManagerScreen
import com.insomdroid.halobrowser.browser.FloatingBrowserService
import org.json.JSONArray

data class BrowserTabItem(
    val id: String,
    val title: String,
    val url: String
)

class MainActivity : ComponentActivity() {
    private var showManager by mutableStateOf(false)
    private var managerTabs by mutableStateOf<List<BrowserTabItem>>(emptyList())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        refreshManagerTabs()
        render()
    }

    override fun onResume() {
        super.onResume()
        refreshManagerTabs()
    }

    private fun refreshManagerTabs() {
        val raw = getSharedPreferences("halo_sessions", MODE_PRIVATE)
            .getString("sessions", null)
        val restored = mutableListOf<BrowserTabItem>()
        if (!raw.isNullOrBlank()) {
            try {
                val array = JSONArray(raw)
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val id = item.optString("id")
                    val url = item.optString("url")
                    if (id.isBlank() || url.isBlank()) continue
                    restored.add(
                        BrowserTabItem(
                            id = id,
                            title = item.optString("title").ifBlank { "New tab" },
                            url = url
                        )
                    )
                }
            } catch (_: Exception) {
                restored.clear()
            }
        }
        managerTabs = restored
    }

    private fun render() {
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                if (showManager) {
                    BrowserManagerScreen(
                        tabs = managerTabs,
                        onBack = { showManager = false },
                        onRefresh = { refreshManagerTabs() },
                        onNewTab = { startBrowser("https://www.google.com") },
                        onSelectTab = { id ->
                            sendServiceAction(FloatingBrowserService.ACTION_SELECT_SESSION, id)
                            showManager = false
                        },
                        onCloseTab = { id ->
                            sendServiceAction(FloatingBrowserService.ACTION_CLOSE_SESSION, id)
                            managerTabs = managerTabs.filterNot { it.id == id }
                        }
                    )
                } else {
                    HomeScreen(
                        overlayGranted = Settings.canDrawOverlays(this),
                        onGrantOverlay = {
                            startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:$packageName")
                                )
                            )
                        },
                        onStartBrowser = { startBrowser("https://www.google.com") },
                        onOpenManager = {
                            refreshManagerTabs()
                            showManager = true
                        }
                    )
                }
            }
        }
    }

    private fun sendServiceAction(action: String, sessionId: String) {
        val intent = Intent(this, FloatingBrowserService::class.java).apply {
            this.action = action
            putExtra(FloatingBrowserService.EXTRA_SESSION_ID, sessionId)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.startForegroundService(this, intent)
        } else {
            startService(intent)
        }
    }

    private fun startBrowser(url: String) {
        val intent = Intent(this, FloatingBrowserService::class.java).apply {
            action = FloatingBrowserService.ACTION_CREATE_SESSION
            putExtra(FloatingBrowserService.EXTRA_URL, url)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.startForegroundService(this, intent)
        } else {
            startService(intent)
        }
        finish()
    }
}

@androidx.compose.runtime.Composable
private fun HomeScreen(
    overlayGranted: Boolean,
    onGrantOverlay: () -> Unit,
    onStartBrowser: () -> Unit,
    onOpenManager: () -> Unit
) {
    val navy = Color(0xFF080D2A)
    val card = Color(0xFF1E293B)
    val stroke = Color(0xFF334155)
    val muted = Color(0xFF64748B)

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = navy
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(navy)
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.Top
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 44.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    modifier = Modifier.size(64.dp),
                    color = Color.Black,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("ϟ", color = Color(0xFF9CCBFF), fontSize = 42.sp)
                    }
                }
                Column(modifier = Modifier.weight(1f).padding(start = 16.dp)) {
                    Text(
                        "Bubble Browser",
                        color = Color.White,
                        fontSize = 27.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Text(
                        "FLOATING BROWSER",
                        color = Color(0xFF64748B),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                OutlinedButton(onClick = onOpenManager) {
                    Text("⚙", color = Color.White, fontSize = 20.sp)
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = card),
                border = androidx.compose.foundation.BorderStroke(1.dp, stroke),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(24.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            modifier = Modifier.size(14.dp),
                            color = if (overlayGranted) Color(0xFF10B981) else Color(0xFFF59E0B),
                            shape = androidx.compose.foundation.shape.CircleShape
                        ) {}
                        Text(
                            if (overlayGranted) "Service Active" else "Service Permission Required",
                            modifier = Modifier.padding(start = 12.dp),
                            color = if (overlayGranted) Color(0xFF10B981) else Color(0xFFF59E0B),
                            fontSize = 18.sp
                        )
                    }
                    Spacer(Modifier.height(28.dp))
                    Text(
                        "CONTROL CENTER",
                        color = muted,
                        fontSize = 14.sp,
                        letterSpacing = 2.sp
                    )
                    Spacer(Modifier.height(18.dp))
                    Button(
                        onClick = if (overlayGranted) onStartBrowser else onGrantOverlay,
                        modifier = Modifier.fillMaxWidth().height(58.dp),
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp)
                    ) {
                        Text(
                            if (overlayGranted) "▦  Launch Floating Mode" else "Grant Overlay Permission",
                            fontSize = 18.sp
                        )
                    }
                }
            }

            Spacer(Modifier.height(28.dp))
            Text(
                "Quick Actions",
                color = Color.White,
                fontSize = 23.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    Triple("+", "New Tab", onStartBrowser),
                    Triple("★", "Bookmarks", onOpenManager),
                    Triple("◴", "History", onOpenManager)
                ).forEach { item ->
                    Card(
                        modifier = Modifier.weight(1f).height(104.dp),
                        onClick = item.third,
                        colors = CardDefaults.cardColors(containerColor = card),
                        border = androidx.compose.foundation.BorderStroke(1.dp, stroke),
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(item.first, color = Color.White, fontSize = 30.sp)
                            Spacer(Modifier.height(6.dp))
                            Text(item.second, color = Color.White, fontSize = 14.sp, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
