package org.familymap.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import org.familymap.app.crypto.FamilyKey
import org.familymap.app.data.Prefs
import org.familymap.app.data.Repo
import org.familymap.app.net.Relay
import androidx.activity.compose.rememberLauncherForActivityResult
import android.content.Intent

private enum class Step { WELCOME, PROFILE, PERMISSIONS, FAMILY, INVITE }

@Composable
fun Onboarding(repo: Repo, pendingJoin: String?, onDone: () -> Unit) {
    var step by remember { mutableStateOf(if (repo.prefs.name.isBlank()) Step.WELCOME else Step.PERMISSIONS) }
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (step) {
                Step.WELCOME -> Welcome { step = Step.PROFILE }
                Step.PROFILE -> ProfileForm(repo, "Continue") { step = Step.PERMISSIONS }
                Step.PERMISSIONS -> {
                    Text("Permissions", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text("Family Map needs these to share your location and alert you. You can pause sharing at any time.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    PermissionsPanel()
                    val ctx = LocalContext.current
                    val tick = rememberOnResumeTick()
                    var refresh by remember { mutableIntStateOf(0) }
                    val ok = remember(tick, refresh) { Perms.hasLocation(ctx) }
                    LaunchedEffect(Unit) { refresh++ }
                    Button(onClick = { step = if (repo.paired.value) Step.INVITE else Step.FAMILY },
                        modifier = Modifier.fillMaxWidth()) { Text("Continue") }
                    if (!ok) Text("Without location your family won't see you on the map. You can allow it later in Settings.",
                        style = MaterialTheme.typography.bodySmall)
                }
                Step.FAMILY -> FamilyChoice(repo, pendingJoin, onCreated = { step = Step.INVITE }, onJoined = onDone)
                Step.INVITE -> {
                    InviteCard(repo)
                    Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text("Done, show the map") }
                }
            }
        }
    }
}

@Composable
private fun Welcome(onNext: () -> Unit) {
    Spacer(Modifier.height(32.dp))
    Box(Modifier.size(96.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer).align(),
        contentAlignment = Alignment.Center) {
        Text("📍", style = MaterialTheme.typography.displayMedium)
    }
    Text("Family Map", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
    Text("See where your family is on a live map, get a heads-up when they arrive or leave places, " +
        "check in, and send an SOS when it matters.", style = MaterialTheme.typography.bodyLarge)
    Card {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Lock, null, tint = OkGreen)
            Spacer(Modifier.size(12.dp))
            Text("Private by design: everything is end-to-end encrypted between your family's phones. " +
                "The server only relays scrambled data, and there are no ads or tracking.",
                style = MaterialTheme.typography.bodyMedium)
        }
    }
    Spacer(Modifier.height(8.dp))
    Button(onClick = onNext, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Get started") }
}

@Suppress("UnusedReceiverParameter")
private fun Modifier.align() = this

@Composable
fun ProfileForm(repo: Repo, buttonText: String, onSaved: () -> Unit) {
    var name by remember { mutableStateOf(repo.prefs.name) }
    var phone by remember { mutableStateOf(repo.prefs.phone) }
    var color by remember { mutableIntStateOf(repo.prefs.color) }
    Text("About you", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Avatar(name.ifBlank { "?" }, color, 64.dp)
        Spacer(Modifier.size(16.dp))
        OutlinedTextField(name, { name = it.take(24) }, label = { Text("Your name") }, singleLine = true,
            modifier = Modifier.weight(1f))
    }
    Text("Your colour on the map")
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Prefs.COLORS.forEach { c ->
            Box(Modifier.size(34.dp).clip(CircleShape).background(Color(c))
                .then(if (c == color) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                .clickable { color = c })
        }
    }
    OutlinedTextField(phone, { phone = it.take(20) }, label = { Text("Phone number (optional)") },
        supportingText = { Text("Lets your family call you with one tap from an SOS alert.") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true,
        modifier = Modifier.fillMaxWidth())
    Button(onClick = { repo.updateProfile(name, color, phone); onSaved() }, enabled = name.isNotBlank(),
        modifier = Modifier.fillMaxWidth()) { Text(buttonText) }
}

@Composable
private fun FamilyChoice(repo: Repo, pendingJoin: String?, onCreated: () -> Unit, onJoined: () -> Unit) {
    if (!Relay.isConfigured) {
        Text("This build has no server settings. See the README to add google-services.json.", color = SosRed)
    }
    Text("Your family", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
    Text("One person starts a family, and everyone else joins by scanning the QR code on that person's phone.",
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    JoinFamilyCard(pendingJoin, "Joining someone?") { key -> repo.joinFamily(key); onJoined() }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("First one here?", fontWeight = FontWeight.SemiBold)
            Button(onClick = { repo.createFamily(); onCreated() }, modifier = Modifier.fillMaxWidth()) {
                Text("Start a new family")
            }
        }
    }
}

/** Shows the QR code that lets another phone join this family. */
@Composable
fun InviteCard(repo: Repo) {
    val key = repo.prefs.familyKey ?: return
    val link = FamilyKey.LINK_PREFIX + key.toCode()
    val ctx = LocalContext.current
    Text("Invite your family", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    Text("On the other phone, open Family Map and tap \"Scan their QR code\".",
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Card { QrImage(link, Modifier.padding(12.dp).size(260.dp)) }
    }
    Text("The QR code holds your family's secret key. Only show it to people you want to share your location with.",
        style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    TextButton(onClick = {
        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, link), "Share invite code"))
    }, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Filled.Share, null); Spacer(Modifier.size(8.dp)); Text("Share code instead (less private)")
    }
}

/** Scan a QR code or paste an invite code; calls [onKey] with a valid family key. */
@Composable
fun JoinFamilyCard(initialCode: String?, title: String, onKey: (FamilyKey) -> Unit) {
    var code by remember { mutableStateOf(initialCode ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    val scan = rememberLauncherForActivityResult(ScanContract()) { r ->
        r.contents?.let { text ->
            val key = FamilyKey.fromCode(text)
            if (key != null) onKey(key) else error = "That QR code isn't a Family Map invite."
        }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Button(onClick = {
                scan.launch(ScanOptions().setPrompt("Scan the QR code on your family member's phone")
                    .setBeepEnabled(false).setOrientationLocked(false).setDesiredBarcodeFormats(ScanOptions.QR_CODE))
            }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.QrCodeScanner, null); Spacer(Modifier.size(8.dp)); Text("Scan their QR code")
            }
            OutlinedTextField(code, { code = it; error = null }, label = { Text("…or paste an invite code") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            if (code.isNotBlank()) {
                OutlinedButton(onClick = {
                    val key = FamilyKey.fromCode(code)
                    if (key != null) onKey(key) else error = "That code doesn't look right."
                }, modifier = Modifier.fillMaxWidth()) { Text("Join with code") }
            }
            error?.let { Text(it, color = SosRed) }
        }
    }
}
