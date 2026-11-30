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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.insomdroid.halobrowser.browser.FloatingBrowserService

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        render()
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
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
                    onStartBrowser = { startBrowser() }
                )
            }
        }
    }

    private fun startBrowser() {
        val intent = Intent(this, FloatingBrowserService::class.java).apply {
            action = FloatingBrowserService.ACTION_CREATE_SESSION
            putExtra(FloatingBrowserService.EXTRA_URL, "https://www.google.com")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.startForegroundService(this, intent)
        } else {
            startService(intent)
        }
        finish()
    }
}

@Composable
private fun HomeScreen(
    overlayGranted: Boolean,
    onGrantOverlay: () -> Unit,
    onStartBrowser: () -> Unit
) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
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
                Button(onClick = onGrantOverlay, modifier = Modifier.fillMaxWidth()) {
                    Text("Grant overlay permission")
                }
            } else {
                Button(onClick = onStartBrowser, modifier = Modifier.fillMaxWidth()) {
                    Text("Start floating browser")
                }
            }
        }
    }
}
