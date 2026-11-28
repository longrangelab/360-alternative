package org.familymap.app.ui

import android.app.KeyguardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.delay
import org.familymap.app.data.Repo
import org.familymap.app.service.Notifier
import org.familymap.app.service.TrackerService

/** Full-screen alert shown over the lock screen: an incoming SOS, or "were you in a crash?". */
class AlertActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        getSystemService(KeyguardManager::class.java).requestDismissKeyguard(this, null)
        val mode = intent.getStringExtra(EXTRA_MODE)
        val repo = Repo.get(this)
        setContent {
            FamilyTheme {
                Column(Modifier.fillMaxSize().background(SosRed).safeDrawingPadding().padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    if (mode == MODE_CRASH_CHECK) CrashCheck() else IncomingSos(repo)
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun CrashCheck() {
        val deadline = intent.getLongExtra(EXTRA_DEADLINE, System.currentTimeMillis() + 60_000)
        var left by remember { mutableLongStateOf((deadline - System.currentTimeMillis()) / 1000) }
        LaunchedEffect(Unit) {
            while (left > 0) { delay(1000); left = (deadline - System.currentTimeMillis()) / 1000 }
            finish()
        }
        Text("Were you in a crash?", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center)
        Text("We noticed a hard impact. Your family will get an SOS in", color = Color.White, textAlign = TextAlign.Center)
        Text("${left.coerceAtLeast(0)}", color = Color.White, fontSize = 72.sp, fontWeight = FontWeight.Bold)
        Button(onClick = { TrackerService.send(this, TrackerService.ACTION_CRASH_OK); finish() },
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = SosRed),
            modifier = Modifier.fillMaxWidth().height(64.dp)) { Text("I'm OK", fontSize = 22.sp, fontWeight = FontWeight.Bold) }
        OutlinedButton(onClick = { TrackerService.send(this, TrackerService.ACTION_CRASH_HELP); finish() },
            modifier = Modifier.fillMaxWidth()) { Text("Send SOS now", color = Color.White) }
    }

    @androidx.compose.runtime.Composable
    private fun IncomingSos(repo: Repo) {
        val member = intent.getStringExtra(EXTRA_MEMBER) ?: ""
        val title = intent.getStringExtra(EXTRA_TEXT) ?: "SOS"
        val phone = intent.getStringExtra(EXTRA_PHONE).orEmpty().ifBlank { repo.profiles.value[member]?.phone.orEmpty() }
        val loc = repo.locations.value[member]
        val lat = intent.getDoubleExtra(EXTRA_LAT, Double.NaN).takeIf { !it.isNaN() } ?: loc?.lat
        val lon = intent.getDoubleExtra(EXTRA_LON, Double.NaN).takeIf { !it.isNaN() } ?: loc?.lon
        Text("🚨", fontSize = 64.sp)
        Text(title, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text("Their location is being shared on the map.", color = Color.White, textAlign = TextAlign.Center)
        if (phone.isNotBlank()) {
            Button(onClick = { startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone"))) },
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = SosRed),
                modifier = Modifier.fillMaxWidth().height(60.dp)) { Text("Call", fontSize = 20.sp, fontWeight = FontWeight.Bold) }
        }
        if (lat != null && lon != null) {
            Button(onClick = {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$lat,$lon?q=$lat,$lon")))
            }, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = SosRed),
                modifier = Modifier.fillMaxWidth().height(60.dp)) { Text("Get directions", fontSize = 20.sp) }
        }
        OutlinedButton(onClick = {
            NotificationManagerCompat.from(this).cancel(member.hashCode() + 1)
            startActivity(Intent(this, org.familymap.app.MainActivity::class.java).putExtra("tab", "map"))
            finish()
        }, modifier = Modifier.fillMaxWidth()) { Text("Open map", color = Color.White) }
        @Suppress("UNUSED_VARIABLE") val unused = Notifier.CH_SOS
    }

    companion object {
        const val EXTRA_MODE = "mode"
        const val EXTRA_MEMBER = "member"
        const val EXTRA_TEXT = "text"
        const val EXTRA_LAT = "lat"
        const val EXTRA_LON = "lon"
        const val EXTRA_PHONE = "phone"
        const val EXTRA_DEADLINE = "deadline"
        const val MODE_INCOMING_SOS = "sos"
        const val MODE_CRASH_CHECK = "crash"
    }
}
