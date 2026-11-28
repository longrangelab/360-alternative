package org.familymap.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.familymap.app.data.Repo
import org.osmdroid.util.GeoPoint

enum class Tab(val label: String) { MAP("Map"), PLACES("Places"), HISTORY("History"), CHAT("Messages"), SETTINGS("Settings") }

@Composable
fun MainScreen(repo: Repo, openTab: String?, onTabConsumed: () -> Unit, onLeft: () -> Unit) {
    var tab by remember { mutableStateOf(Tab.MAP) }
    LaunchedEffect(openTab) {
        when (openTab) {
            "chat" -> tab = Tab.CHAT
            "map" -> tab = Tab.MAP
        }
        if (openTab != null) onTabConsumed()
    }
    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t, onClick = { tab = t },
                        icon = {
                            Icon(when (t) {
                                Tab.MAP -> Icons.Filled.Map
                                Tab.PLACES -> Icons.Filled.Place
                                Tab.HISTORY -> Icons.Filled.History
                                Tab.CHAT -> Icons.Filled.Chat
                                Tab.SETTINGS -> Icons.Filled.Settings
                            }, null)
                        },
                        label = { Text(t.label) },
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                Tab.MAP -> MapTab(repo, onOpenSettings = { tab = Tab.SETTINGS })
                Tab.PLACES -> PlacesTab(repo)
                Tab.HISTORY -> HistoryTab(repo)
                Tab.CHAT -> ChatTab(repo)
                Tab.SETTINGS -> SettingsTab(repo, onLeft)
            }
        }
    }
}

@Composable
private fun MapTab(repo: Repo, onOpenSettings: () -> Unit) {
    val ctx = LocalContext.current
    val profiles by repo.profiles.collectAsState()
    val locations by repo.locations.collectAsState()
    val places by repo.places.collectAsState()
    val sharing by repo.sharing.collectAsState()
    val connected by repo.connected.collectAsState()
    val sosActive by repo.sosActive.collectAsState()
    val serverError by repo.serverError.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = System.currentTimeMillis() } }

    var focus by remember { mutableStateOf<MapFocus?>(null) }
    var fitKey by remember { mutableStateOf<Any?>(null) }
    var showCheckIn by remember { mutableStateOf(false) }
    var confirmPause by remember { mutableStateOf(false) }

    val memberIds = (profiles.keys + locations.keys).distinct()
        .sortedWith(compareBy({ it != repo.me }, { profiles[it]?.name ?: "" }))
    val mapMembers = memberIds.mapNotNull { id ->
        val l = locations[id] ?: return@mapNotNull null
        if (l.lat == null || l.lon == null || l.paused) return@mapNotNull null
        val p = profiles[id]
        MapMember(id, p?.name ?: "?", p?.color ?: 0xFF3F7DF2.toInt(), l.lat, l.lon, l.accuracy,
            faded = now - l.ts > 60 * 60_000, sos = l.sos)
    }
    // Zoom to show everyone the first time locations arrive.
    LaunchedEffect(mapMembers.isNotEmpty()) { if (mapMembers.isNotEmpty() && fitKey == null) fitKey = now }

    val permsOk = remember(rememberOnResumeTick()) { Perms.allGood(ctx) }

    Box(Modifier.fillMaxSize()) {
        FamilyMapView(mapMembers, places, Modifier.fillMaxSize(), focus = focus, fitAllKey = fitKey,
            onMemberClick = { id -> locations[id]?.let { l -> if (l.lat != null) focus = MapFocus(GeoPoint(l.lat, l.lon!!)) } })

        // top status chips
        Column(Modifier.statusBarsPadding().padding(12.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(50), shadowElevation = 4.dp,
                    color = if (sharing) Color(0xFFE6F4EA) else Color(0xFFFCE8E6),
                    modifier = Modifier.clickable { if (sharing) confirmPause = true else repo.setSharing(true) }) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(if (sharing) OkGreen else SosRed))
                        Spacer(Modifier.width(8.dp))
                        Text(if (sharing) "Sharing my location" else "Sharing paused · tap to resume",
                            color = Color(0xFF202124), style = MaterialTheme.typography.labelLarge)
                    }
                }
                Spacer(Modifier.weight(1f))
                if (!connected) {
                    Surface(shape = RoundedCornerShape(50), shadowElevation = 4.dp) {
                        Text("Offline", Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            serverError?.let { err ->
                Surface(shape = RoundedCornerShape(12.dp), color = Color(0xFFFCE8E6), shadowElevation = 4.dp) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Warning, null, tint = SosRed)
                        Spacer(Modifier.width(8.dp))
                        Text(err, color = Color(0xFF202124), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (!permsOk) {
                Surface(shape = RoundedCornerShape(12.dp), color = Color(0xFFFEF7E0), shadowElevation = 4.dp,
                    modifier = Modifier.clickable { onOpenSettings() }) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Warning, null, tint = Color(0xFFB06000))
                        Spacer(Modifier.width(8.dp))
                        Text("Some permissions are missing, so sharing may stop in the background. Tap to fix.",
                            color = Color(0xFF202124), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (sosActive) {
                Surface(shape = RoundedCornerShape(12.dp), color = SosRed, shadowElevation = 6.dp) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("SOS sent to your family", color = Color.White, fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f))
                        Button(onClick = { repo.cancelSos() },
                            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = SosRed)) {
                            Text("I'm safe")
                        }
                    }
                }
            }
        }

        // bottom panel
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            SmallFloatingActionButton(onClick = { fitKey = System.nanoTime() },
                modifier = Modifier.align(Alignment.End).padding(12.dp)) {
                Icon(Icons.Filled.CenterFocusStrong, "Show everyone")
            }
            Surface(shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), shadowElevation = 12.dp) {
                Column(Modifier.padding(top = 12.dp)) {
                    LazyColumn(Modifier.heightIn(max = 260.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                        items(memberIds, key = { it }) { id ->
                            MemberRow(repo, id, now) {
                                locations[id]?.let { l -> if (l.lat != null && l.lon != null) focus = MapFocus(GeoPoint(l.lat, l.lon)) }
                            }
                        }
                        if (memberIds.size <= 1) {
                            item {
                                Text("Nobody else has joined yet. Go to Settings → Invite to add your partner.",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 8.dp))
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(onClick = { showCheckIn = true }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.CheckCircle, null); Spacer(Modifier.width(6.dp)); Text("Check in")
                        }
                        SosButton(Modifier.weight(1f)) { repo.triggerSos() }
                    }
                }
            }
        }
    }

    if (showCheckIn) {
        var msg by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { showCheckIn = false },
            title = { Text("Check in") },
            text = {
                Column {
                    Text("Let your family know you're OK, along with where you are.")
                    Spacer(Modifier.size(8.dp))
                    OutlinedTextField(msg, { msg = it.take(140) }, placeholder = { Text("I'm here and OK") })
                }
            },
            confirmButton = { Button(onClick = { repo.checkIn(msg); showCheckIn = false }) { Text("Send") } },
            dismissButton = { TextButton(onClick = { showCheckIn = false }) { Text("Cancel") } })
    }
    if (confirmPause) {
        AlertDialog(onDismissRequest = { confirmPause = false },
            title = { Text("Pause location sharing?") },
            text = { Text("Your family will see that sharing is paused, but not where you are. You'll still get their alerts.") },
            confirmButton = { Button(onClick = { repo.setSharing(false); confirmPause = false }) { Text("Pause") } },
            dismissButton = { TextButton(onClick = { confirmPause = false }) { Text("Keep sharing") } })
    }
}

@Composable
private fun MemberRow(repo: Repo, id: String, now: Long, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val profiles by repo.profiles.collectAsState()
    val locations by repo.locations.collectAsState()
    val p = profiles[id]
    val l = locations[id]
    val isMe = id == repo.me
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Avatar(p?.name ?: "?", p?.color ?: 0, faded = l?.paused == true)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text((p?.name ?: "Family member") + if (isMe) " (you)" else "", fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(statusLine(l, repo, now), style = MaterialTheme.typography.bodyMedium,
                color = if (l?.sos == true) SosRed else MaterialTheme.colorScheme.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (l != null) {
                val stale = now - l.ts > 30 * 60_000
                Text("Updated ${ago(l.ts, now)}" + if (stale && !isMe) " · phone may be off or offline" else "",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (l != null) BatteryBadge(l.battery, l.charging)
        if (!isMe && !p?.phone.isNullOrBlank()) {
            IconButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${p!!.phone}"))) }) {
                Icon(Icons.Filled.Call, "Call")
            }
        }
    }
}

/** Press and hold for 2 seconds to send an SOS, so it can't go off by accident. */
@Composable
fun SosButton(modifier: Modifier = Modifier, onTrigger: () -> Unit) {
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    Box(modifier.clip(RoundedCornerShape(50)).background(SosRed)
        .pointerInput(Unit) {
            detectTapGestures(onPress = {
                val job = scope.launch {
                    progress.snapTo(0f)
                    progress.animateTo(1f, tween(2000, easing = LinearEasing))
                    onTrigger()
                    progress.snapTo(0f)
                }
                tryAwaitRelease()
                if (job.isActive) {
                    job.cancel()
                    scope.launch { progress.snapTo(0f) }
                }
            })
        }
        .padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (progress.value > 0f) {
                CircularProgressIndicator(progress = { progress.value }, color = Color.White,
                    modifier = Modifier.size(20.dp), strokeWidth = 3.dp)
                Spacer(Modifier.width(8.dp))
                Text("Keep holding…", color = Color.White, fontWeight = FontWeight.Bold)
            } else {
                Text("Hold for SOS", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
    }
}
