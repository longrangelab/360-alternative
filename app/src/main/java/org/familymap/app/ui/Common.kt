package org.familymap.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Battery1Bar
import androidx.compose.material.icons.filled.Battery3Bar
import androidx.compose.material.icons.filled.Battery5Bar
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.BatteryUnknown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import org.familymap.app.data.MPS_TO_MPH
import org.familymap.app.data.MemberLocation
import org.familymap.app.data.Repo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Perms {
    private fun granted(ctx: Context, p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
    fun hasLocation(ctx: Context) = granted(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
    fun hasBackground(ctx: Context) = granted(ctx, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
    fun hasNotifications(ctx: Context) =
        android.os.Build.VERSION.SDK_INT < 33 || granted(ctx, Manifest.permission.POST_NOTIFICATIONS)
    fun batteryUnrestricted(ctx: Context) =
        ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
    fun allGood(ctx: Context) = hasLocation(ctx) && hasBackground(ctx) && hasNotifications(ctx) && batteryUnrestricted(ctx)
}

/** Re-reads a value each time the screen comes back (e.g. after returning from system settings). */
@Composable
fun rememberOnResumeTick(): Int {
    var tick by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    return tick
}

/** The checklist of permissions the app needs, each with a button to grant it. */
@SuppressLint("BatteryLife")
@Composable
fun PermissionsPanel(onChanged: () -> Unit = {}) {
    val ctx = LocalContext.current
    val tick = rememberOnResumeTick()
    var localTick by remember { mutableIntStateOf(0) }
    val refresh = { localTick++; onChanged() }
    if (tick + localTick < 0) return // reading both makes this panel refresh after changes

    // If Android won't show the permission prompt any more (it was dismissed or denied before),
    // fall back to the app's settings page so the person can switch it on there.
    val openAppSettings = {
        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    val fgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.values.none { it }) openAppSettings()
        refresh()
    }
    val bgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) openAppSettings()
        refresh()
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) openAppSettings()
        refresh()
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PermRow("Location", "So your family can see where you are.", Perms.hasLocation(ctx)) {
            fgLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
        PermRow("Location all the time", "Pick \"Allow all the time\" so sharing works when the app is closed.",
            Perms.hasBackground(ctx), enabled = Perms.hasLocation(ctx)) {
            bgLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
        PermRow("Notifications", "For arrivals, check-ins and SOS alerts.", Perms.hasNotifications(ctx)) {
            if (android.os.Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        PermRow("Unrestricted battery", "Stops Android from pausing the app in the background.", Perms.batteryUnrestricted(ctx)) {
            ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")))
        }
    }
}

@Composable
private fun PermRow(title: String, why: String, granted: Boolean, enabled: Boolean = true, onGrant: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Icon(if (granted) Icons.Filled.CheckCircle else Icons.Outlined.Circle, null,
            tint = if (granted) OkGreen else MaterialTheme.colorScheme.outline)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(why, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!granted) {
            Spacer(Modifier.width(8.dp))
            if (enabled) Button(onClick = onGrant) { Text("Allow") } else OutlinedButton(onClick = {}, enabled = false) { Text("Allow") }
        }
    }
}

fun qrBitmap(text: String, size: Int = 768): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
    val px = IntArray(size * size) { i -> if (m[i % size, i / size]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
}

@Composable
fun QrImage(text: String, modifier: Modifier = Modifier) {
    val bmp = remember(text) { qrBitmap(text) }
    Image(bmp.asImageBitmap(), contentDescription = "Family invite QR code", modifier = modifier)
}

@Composable
fun Avatar(name: String, color: Int, size: Dp = 44.dp, faded: Boolean = false) {
    Box(
        Modifier.size(size).clip(CircleShape).background(if (faded) Color(0xFF9AA0A6) else Color(color)),
        contentAlignment = Alignment.Center,
    ) {
        Text(name.trim().firstOrNull()?.uppercase() ?: "?", color = Color.White,
            fontWeight = FontWeight.Bold, fontSize = (size.value * 0.42f).sp)
    }
}

@Composable
fun BatteryBadge(level: Int, charging: Boolean) {
    val icon = when {
        charging -> Icons.Filled.BatteryChargingFull
        level < 0 -> Icons.Filled.BatteryUnknown
        level <= 15 -> Icons.Filled.Battery1Bar
        level <= 45 -> Icons.Filled.Battery3Bar
        level <= 85 -> Icons.Filled.Battery5Bar
        else -> Icons.Filled.BatteryFull
    }
    val tint = if (level in 0..15 && !charging) SosRed else MaterialTheme.colorScheme.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
        if (level >= 0) Text("$level%", style = MaterialTheme.typography.labelMedium, color = tint)
    }
}

private val timeFmt = SimpleDateFormat("h:mm a", Locale.getDefault())
private val dayFmt = SimpleDateFormat("EEE, MMM d", Locale.getDefault())

fun clock(ts: Long): String = timeFmt.format(Date(ts))
fun dayLabel(ts: Long): String = dayFmt.format(Date(ts))

fun ago(ts: Long, now: Long = System.currentTimeMillis()): String {
    val s = (now - ts) / 1000
    return when {
        s < 60 -> "just now"
        s < 3600 -> "${s / 60} min ago"
        s < 86400 -> "${s / 3600} hr ago"
        else -> dayLabel(ts)
    }
}

fun durationText(ms: Long): String {
    val m = ms / 60000
    return if (m < 60) "$m min" else "${m / 60} hr ${m % 60} min"
}

/** One-line status such as "At Home since 3:12 PM" or "Driving · 42 mph". */
fun statusLine(loc: MemberLocation?, repo: Repo, now: Long = System.currentTimeMillis()): String {
    if (loc == null) return "Waiting for first location…"
    if (loc.paused) return "Location sharing paused"
    if (loc.sos) return "SOS active!"
    val stale = now - loc.ts > 30 * 60_000
    val base = when {
        loc.driving && !stale -> "Driving · ${(loc.speed * MPS_TO_MPH).toInt()} mph"
        loc.placeId != null -> "At ${repo.placeName(loc.placeId) ?: "a place"}" +
            if (loc.placeSince > 0) " since ${clock(loc.placeSince)}" else ""
        loc.speed > 1.2f && !stale -> "On the move"
        else -> "Not at a saved place"
    }
    return base
}
