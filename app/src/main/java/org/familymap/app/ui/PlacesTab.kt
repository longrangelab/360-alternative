package org.familymap.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.familymap.app.data.Place
import org.familymap.app.data.Repo
import org.osmdroid.util.GeoPoint
import java.util.UUID

@Composable
fun PlacesTab(repo: Repo) {
    val places by repo.places.collectAsState()
    val locations by repo.locations.collectAsState()
    val profiles by repo.profiles.collectAsState()
    var editing by remember { mutableStateOf<Place?>(null) }
    var deleting by remember { mutableStateOf<Place?>(null) }

    editing?.let { p ->
        PlaceEditor(repo, p, onClose = { editing = null })
        return
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text("Places", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text("Everyone gets a notification when a family member arrives at or leaves these places.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (places.isEmpty()) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Text("No places yet. Add Home, Work or School to get arrival and departure alerts.",
                            Modifier.padding(16.dp))
                    }
                }
            }
            items(places, key = { it.id }) { p ->
                val here = locations.values.filter { it.placeId == p.id && !it.paused }
                Card(Modifier.fillMaxWidth().clickable { editing = p }) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Place, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.name, fontWeight = FontWeight.SemiBold)
                            Text(if (here.isEmpty()) "Nobody here right now · ${(p.radius * 3.28084).toInt()} ft radius"
                            else "Here now: " + here.joinToString { profiles[it.memberId]?.name ?: "?" },
                                style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = { deleting = p }) { Icon(Icons.Filled.Delete, "Delete") }
                    }
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = {
                val me = locations[repo.me]
                editing = Place(UUID.randomUUID().toString(), "", me?.lat ?: 0.0, me?.lon ?: 0.0, 150.0)
            },
            icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Add place") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }

    deleting?.let { p ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Delete ${p.name}?") },
            text = { Text("You'll stop getting alerts for this place on every phone.") },
            confirmButton = { Button(onClick = { repo.deletePlace(p.id); deleting = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } })
    }
}

@Composable
private fun PlaceEditor(repo: Repo, initial: Place, onClose: () -> Unit) {
    var name by remember { mutableStateOf(initial.name) }
    var radius by remember { mutableFloatStateOf(initial.radius.toFloat()) }
    var center by remember { mutableStateOf(GeoPoint(initial.lat, initial.lon)) }
    var focus by remember {
        mutableStateOf(if (initial.lat != 0.0 || initial.lon != 0.0) MapFocus(GeoPoint(initial.lat, initial.lon), 17.0) else null)
    }
    val places by repo.places.collectAsState()
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            FamilyMapView(emptyList(), places.filter { it.id != initial.id }, Modifier.fillMaxSize(),
                focus = focus, onCenterChanged = { center = it }, pickRadius = radius.toDouble())
            Icon(Icons.Filled.Place, null, tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.Center).size(40.dp).padding(bottom = 20.dp))
            Surface(shape = RoundedCornerShape(50), modifier = Modifier.align(Alignment.TopCenter).padding(12.dp)) {
                Text("Move the map to put the pin on the place", Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelLarge)
            }
        }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it.take(30) }, label = { Text("Name, e.g. Home") }, singleLine = true,
                modifier = Modifier.fillMaxWidth())
            Text("Alert radius: ${(radius * 3.28084).toInt()} ft")
            Slider(radius, { radius = it }, valueRange = 75f..800f)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    repo.locations.value[repo.me]?.let { l ->
                        if (l.lat != null && l.lon != null) focus = MapFocus(GeoPoint(l.lat, l.lon), 17.0)
                    }
                }) { Icon(Icons.Filled.MyLocation, null); Spacer(Modifier.width(6.dp)); Text("Where I am") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onClose) { Text("Cancel") }
                Button(onClick = {
                    repo.savePlace(initial.copy(name = name.trim(), lat = center.latitude, lon = center.longitude,
                        radius = radius.toDouble()))
                    onClose()
                }, enabled = name.isNotBlank()) { Text("Save") }
            }
        }
    }
}
