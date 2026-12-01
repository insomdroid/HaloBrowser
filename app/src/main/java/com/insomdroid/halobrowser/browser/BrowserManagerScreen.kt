package com.insomdroid.halobrowser.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.insomdroid.halobrowser.BrowserTabItem

private val ManagerHeader = Color(0xFF1C2333)
private val ManagerBackground = Color(0xFF121212)
private val ManagerCard = Color(0xFF1E1E1E)
private val ManagerBorder = Color(0xFF303030)
private val ManagerMuted = Color(0xFFB0B0B0)

@Composable
fun BrowserManagerScreen(
    tabs: List<BrowserTabItem>,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onNewTab: () -> Unit,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit
) {
    var selectedSection by remember { mutableIntStateOf(0) }
    val sections = listOf("Recent", "Bookmarks", "History", "Downloads")

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = ManagerBackground
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .background(ManagerHeader)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Browser Manager",
                    modifier = Modifier.weight(1f),
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                IconButton(onClick = onNewTab, modifier = Modifier.size(48.dp)) {
                    Text("+", color = Color.White, fontSize = 32.sp)
                }
                IconButton(onClick = onRefresh, modifier = Modifier.size(48.dp)) {
                    Text("◉", color = Color.White, fontSize = 25.sp)
                }
                IconButton(
                    onClick = {
                        tabs.toList().forEach { onCloseTab(it.id) }
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Text("▢", color = Color.White, fontSize = 26.sp)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(76.dp)
                    .background(ManagerHeader),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                sections.forEachIndexed { index, section ->
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .height(76.dp)
                            .clickable { selectedSection = index }
                            .padding(top = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            when (index) {
                                0 -> "+"
                                1 -> "★"
                                2 -> "◴"
                                else -> "⬇"
                            },
                            color = if (selectedSection == index) Color.White else ManagerMuted,
                            fontSize = 26.sp
                        )
                        Text(
                            section,
                            color = if (selectedSection == index) Color.White else ManagerMuted,
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(
                            Modifier
                                .fillMaxWidth(0.62f)
                                .height(3.dp)
                                .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                                .background(
                                    if (selectedSection == index) Color.White
                                    else Color.Transparent
                                )
                        )
                    }
                }
            }

            if (selectedSection == 0) {
                if (tabs.isEmpty()) {
                    Text(
                        "No recent tabs",
                        modifier = Modifier.padding(24.dp),
                        color = ManagerMuted
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(tabs, key = { it.id }) { tab ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(ManagerCard)
                                    .border(1.dp, ManagerBorder, RoundedCornerShape(18.dp))
                                    .clickable { onSelectTab(tab.id) }
                                    .padding(horizontal = 16.dp, vertical = 18.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    tab.title.take(1).uppercase().ifBlank { "◉" },
                                    modifier = Modifier.size(52.dp),
                                    color = Color.White,
                                    fontSize = 28.sp
                                )
                                Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                                    Text(
                                        tab.title,
                                        color = Color.White,
                                        fontSize = 19.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        tab.url,
                                        color = ManagerMuted,
                                        fontSize = 15.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = { onCloseTab(tab.id) }) {
                                    Text("×", color = ManagerMuted, fontSize = 30.sp)
                                }
                            }
                        }
                    }
                }
            } else {
                val emptyMessage = when (selectedSection) {
                    1 -> "No bookmarks"
                    2 -> "No history"
                    else -> "No downloads"
                }
                Text(
                    emptyMessage,
                    modifier = Modifier.padding(24.dp),
                    color = ManagerMuted,
                    fontSize = 16.sp
                )
            }
        }
    }
}
