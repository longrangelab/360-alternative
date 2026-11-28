package org.familymap.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.familymap.app.BuildConfig
import org.familymap.app.data.Repo

@Composable
fun SettingsTab(repo: Repo, onLeft: () -> Unit) {
    val ctx = LocalContext.current
    val sharing by repo.sharing.collectAsState()
    var page by remember { mutableStateOf<String?>(null) }
    var confirmLeave by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (page) {
            "profile" -> {
                ProfileForm(repo, "Save") { page = null }
                TextButton(onClick = { page = null }) { Text("Back") }
                return@Column
            }
            "join" -> {
                Text("Join a different family", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("Use this if someone else already started your family. This phone will leave its current family " +
                    "and its history will be cleared.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                JoinFamilyCard(null, "Scan the QR code on their phone") { key ->
                    if (!repo.isCurrentFamily(key)) repo.switchFamily(key)
                    page = null
                }
                TextButton(onClick = { page = null }) { Text("Cancel") }
                return@Column
            }
            "invite" -> {
                InviteCard(repo)
                Button(onClick = { page = null }, modifier = Modifier.fillMaxWidth()) { Text("Done") }
                return@Column
            }
        }
        Text("Settings", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ToggleRow("Share my location", if (sharing) "Your family can see where you are." else
                    "Paused. Your family sees \"sharing paused\" and no location.", sharing) { repo.setSharing(it) }
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(repo.prefs.name, repo.prefs.color)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(repo.prefs.name, fontWeight = FontWeight.SemiBold)
                        Text(repo.prefs.phone.ifBlank { "No phone number" }, style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedButton(onClick = { page = "profile" }) { Text("Edit") }
                }
                Button(onClick = { page = "invite" }, modifier = Modifier.fillMaxWidth()) { Text("Invite a family member") }
                OutlinedButton(onClick = { page = "join" }, modifier = Modifier.fillMaxWidth()) { Text("Join a different family") }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Driving safety", fontWeight = FontWeight.SemiBold)
                var crash by remember { mutableStateOf(repo.prefs.crashDetection) }
                ToggleRow("Crash detection", "While driving, a hard impact followed by a stop asks if you're OK. " +
                    "If you don't answer within 60 seconds, your family gets an SOS.", crash) {
                    crash = it; repo.prefs.crashDetection = it
                }
                var speed by remember { mutableFloatStateOf(repo.prefs.speedAlertMph.toFloat()) }
                Text("Count speeding above ${speed.toInt()} mph in drive reports")
                Slider(speed, { speed = it }, valueRange = 45f..100f, steps = 10,
                    onValueChangeFinished = { repo.prefs.speedAlertMph = speed.toInt() })
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("History", fontWeight = FontWeight.SemiBold)
                var days by remember { mutableFloatStateOf(repo.prefs.historyDays.toFloat()) }
                Text("Keep location history for ${days.toInt()} days")
                Slider(days, { days = it }, valueRange = 2f..90f,
                    onValueChangeFinished = { repo.prefs.historyDays = days.toInt(); repo.prune() })
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Permissions", fontWeight = FontWeight.SemiBold)
                PermissionsPanel()
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Privacy", fontWeight = FontWeight.SemiBold)
                Text("• Locations, places, messages and history are encrypted on this phone with your family's key " +
                    "(AES-256-GCM) before they're uploaded. The server only stores scrambled data it can't read.", style = MaterialTheme.typography.bodySmall)
                Text("• The key is only shared by scanning the QR code, and it's never backed up to the cloud.", style = MaterialTheme.typography.bodySmall)
                Text("• No ads, no analytics, no tracking. Map tiles come from OpenStreetMap.", style = MaterialTheme.typography.bodySmall)
                Text("• Old data is deleted automatically after the history period you choose.", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/longrangelab/360-alternative")))
                }) { Text("Source code on GitHub") }
            }
        }

        OutlinedButton(onClick = { confirmLeave = true }, modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = SosRed)) { Text("Leave family") }
        Text("Family Map ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    if (confirmLeave) {
        AlertDialog(onDismissRequest = { confirmLeave = false }, title = { Text("Leave this family?") },
            text = { Text("This stops sharing, deletes your uploaded data, and erases the history on this phone.") },
            confirmButton = {
                Button(onClick = { confirmLeave = false; repo.leaveFamily(); onLeft() },
                    colors = ButtonDefaults.buttonColors(containerColor = SosRed)) { Text("Leave") }
            },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Cancel") } })
    }
}

@Composable
private fun ToggleRow(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onChange)
    }
}

/** Shown when an invite link is opened on a phone that already belongs to a family. */
@Composable
fun JoinLinkDialog(repo: Repo, link: String, onDone: () -> Unit) {
    val key = org.familymap.app.crypto.FamilyKey.fromCode(link)
    when {
        key == null -> AlertDialog(onDismissRequest = onDone, title = { Text("Invite not recognised") },
            text = { Text("That invite link is incomplete. Ask for the QR code instead.") },
            confirmButton = { TextButton(onClick = onDone) { Text("OK") } })
        repo.isCurrentFamily(key) -> AlertDialog(onDismissRequest = onDone, title = { Text("Already joined") },
            text = { Text("You're already in this family.") },
            confirmButton = { TextButton(onClick = onDone) { Text("OK") } })
        else -> AlertDialog(onDismissRequest = onDone, title = { Text("Join this family?") },
            text = { Text("This phone will leave its current family and join the new one. Your history on this phone will be cleared.") },
            confirmButton = { Button(onClick = { repo.switchFamily(key); onDone() }) { Text("Join") } },
            dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } })
    }
}
