package org.familymap.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.familymap.app.data.FamilyEvent
import org.familymap.app.data.Repo

/** Family messages plus the activity feed (arrivals, check-ins, alerts), newest at the bottom. */
@Composable
fun ChatTab(repo: Repo) {
    val feed by repo.feed.collectAsState()
    val profiles by repo.profiles.collectAsState()
    var onlyChat by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    val items = feed.filter { !onlyChat || it.kind == FamilyEvent.CHAT }.reversed()
    val listState = rememberLazyListState()
    LaunchedEffect(items.size) { if (items.isNotEmpty()) listState.scrollToItem(items.size - 1) }

    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!onlyChat, { onlyChat = false }, label = { Text("Everything") })
            FilterChip(onlyChat, { onlyChat = true }, label = { Text("Messages only") })
        }
        LazyColumn(Modifier.weight(1f), state = listState, contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (items.isEmpty()) item {
                Text("Messages and alerts from your family will show up here.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(items, key = { it.id }) { e ->
                val mine = e.memberId == repo.me
                val p = profiles[e.memberId]
                if (e.kind == FamilyEvent.CHAT) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
                        verticalAlignment = Alignment.Bottom) {
                        if (!mine) { Avatar(p?.name ?: "?", p?.color ?: 0, 28.dp); Spacer(Modifier.width(6.dp)) }
                        Surface(shape = RoundedCornerShape(16.dp),
                            color = if (mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.widthIn(max = 280.dp)) {
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                Text(e.text, color = if (mine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(clock(e.ts), style = MaterialTheme.typography.labelSmall,
                                    color = (if (mine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant).copy(alpha = 0.7f))
                            }
                        }
                    }
                } else {
                    val alert = e.kind == FamilyEvent.SOS || e.kind == FamilyEvent.CRASH
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        Surface(shape = RoundedCornerShape(50),
                            color = if (alert) SosRed else MaterialTheme.colorScheme.secondaryContainer) {
                            Text("${p?.name ?: "Someone"}: ${eventText(e, repo)} · ${ago(e.ts)}",
                                Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (alert) FontWeight.Bold else FontWeight.Normal,
                                color = if (alert) Color.White else MaterialTheme.colorScheme.onSecondaryContainer)
                        }
                    }
                }
            }
        }
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(text, { text = it.take(500) }, placeholder = { Text("Message your family") },
                modifier = Modifier.weight(1f), maxLines = 4, shape = RoundedCornerShape(24.dp))
            IconButton(onClick = { repo.sendChat(text); text = "" }, enabled = text.isNotBlank()) {
                Icon(Icons.AutoMirrored.Filled.Send, "Send")
            }
        }
    }
}
