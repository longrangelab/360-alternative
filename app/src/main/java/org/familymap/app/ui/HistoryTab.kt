package org.familymap.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.familymap.app.data.Drive
import org.familymap.app.data.FamilyEvent
import org.familymap.app.data.HistPoint
import org.familymap.app.data.MPS_TO_MPH
import org.familymap.app.data.Repo
import org.familymap.app.data.distanceM
import org.osmdroid.util.GeoPoint
import java.util.Calendar

@Composable
fun HistoryTab(repo: Repo) {
    val profiles by repo.profiles.collectAsState()
    val places by repo.places.collectAsState()
    val feed by repo.feed.collectAsState()
    var member by remember { mutableStateOf(repo.me) }
    var dayOffset by remember { mutableIntStateOf(0) }
    var points by remember { mutableStateOf<List<HistPoint>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }

    val (from, to) = remember(dayOffset) { dayRange(dayOffset) }
    LaunchedEffect(member, from) {
        loading = true
        points = repo.history(member, from, to)
        loading = false
    }
    val drives = remember(feed, member, from) {
        repo.db.drives(200).filter { it.memberId == member && it.start in from until to }
    }
    val events = feed.filter { it.memberId == member && it.ts in from until to &&
        it.kind in setOf(FamilyEvent.ARRIVE, FamilyEvent.LEAVE, FamilyEvent.CHECK_IN, FamilyEvent.SOS, FamilyEvent.CRASH) }
    val path = points.filter { it.accuracy < 100 }.map { GeoPoint(it.lat, it.lon) }
    val dist = points.zipWithNext { a, b -> distanceM(a.lat, a.lon, b.lat, b.lon) }.filter { it < 5000 }.sum()

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            profiles.values.sortedBy { it.memberId != repo.me }.forEach { p ->
                FilterChip(selected = member == p.memberId, onClick = { member = p.memberId },
                    label = { Text(if (p.memberId == repo.me) "Me" else p.name) },
                    leadingIcon = { Avatar(p.name, p.color, 22.dp) })
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (dayOffset > -repo.prefs.historyDays + 1) dayOffset-- }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous day")
            }
            Text(when (dayOffset) { 0 -> "Today"; -1 -> "Yesterday"; else -> dayLabel(from) },
                fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            IconButton(onClick = { if (dayOffset < 0) dayOffset++ }, enabled = dayOffset < 0) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next day")
            }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth()) else Spacer(Modifier.height(4.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            FamilyMapView(emptyList(), places, Modifier.fillMaxSize(), path = path,
                pathColor = profiles[member]?.color ?: 0xFF3F7DF2.toInt(), fitAllKey = path.size to from)
            if (!loading && path.isEmpty()) {
                Card(Modifier.align(Alignment.Center).padding(24.dp)) {
                    Text("No location history for this day.", Modifier.padding(16.dp))
                }
            }
        }
        LazyColumn(Modifier.height(230.dp).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text("%.1f mi travelled · %d drives".format(dist / 1609.34, drives.size),
                    style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
            }
            items(drives, key = { it.id }) { DriveCard(it) }
            items(events, key = { it.id }) { e ->
                Row {
                    Text(clock(e.ts), style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(72.dp))
                    Text(eventText(e, repo), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
fun DriveCard(d: Drive) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.DirectionsCar, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("${clock(d.start)} – ${clock(d.end)} · %.1f mi".format(d.distanceM / 1609.34), fontWeight = FontWeight.SemiBold)
                val parts = buildList {
                    add("Top speed ${(d.topSpeed * MPS_TO_MPH).toInt()} mph")
                    if (d.hardBrakes > 0) add("${d.hardBrakes} hard brake${if (d.hardBrakes > 1) "s" else ""}")
                    if (d.rapidAccels > 0) add("${d.rapidAccels} rapid accel.")
                    if (d.speedingSecs > 0) add("${durationText(d.speedingSecs * 1000L)} over speed alert")
                }
                Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

fun eventText(e: FamilyEvent, repo: Repo): String {
    val place = repo.placeName(e.placeId) ?: e.extra.optString("placeName", "")
    return when (e.kind) {
        FamilyEvent.ARRIVE -> "Arrived at $place"
        FamilyEvent.LEAVE -> "Left $place"
        FamilyEvent.CHECK_IN -> "Checked in" + (if (place.isNotBlank()) " at $place" else "") + ": ${e.text}"
        FamilyEvent.SOS -> "Sent an SOS"
        FamilyEvent.CRASH -> "Possible crash detected"
        else -> e.text
    }
}

private fun dayRange(offset: Int): Pair<Long, Long> {
    val c = Calendar.getInstance()
    c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
    c.add(Calendar.DAY_OF_YEAR, offset)
    val start = c.timeInMillis
    c.add(Calendar.DAY_OF_YEAR, 1)
    return start to c.timeInMillis
}
