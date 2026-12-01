package com.insomdroid.halobrowser

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text("HALO", style = MaterialTheme.typography.displayMedium)
            Text("Floating Browser", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(12.dp))
            Text("Open lightweight browser sessions in floating bubbles above other apps.")
            Spacer(Modifier.height(28.dp))
            if (!overlayGranted) {
                Text("Allow Display over other apps to use floating bubbles.")
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = onGrantOverlay,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Grant overlay permission")
                }
            } else {
                Button(
                    onClick = onStartBrowser,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Start floating browser")
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onOpenManager,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Browser Manager")
                }
            }
        }
    }
}
