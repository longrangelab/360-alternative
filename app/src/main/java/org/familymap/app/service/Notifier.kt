package org.familymap.app.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import org.familymap.app.MainActivity
import org.familymap.app.R
import org.familymap.app.data.FamilyEvent
import org.familymap.app.data.Repo
import org.familymap.app.ui.AlertActivity

object Notifier {
    const val CH_TRACKING = "tracking"
    const val CH_ALERTS = "alerts"
    const val CH_SOS = "sos"
    const val CH_CHAT = "chat"
    const val ID_TRACKING = 1
    const val ID_CRASH = 2

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_TRACKING, "Location sharing status", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Always shown while Family Map is sharing or listening, so you know it's on."
            setShowBadge(false)
        })
        nm.createNotificationChannel(NotificationChannel(CH_ALERTS, "Arrivals, check-ins and alerts", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_CHAT, "Family messages", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_SOS, "SOS and crash alerts", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Emergency alerts from your family. These play an alarm sound."
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
            )
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 800, 400, 800, 400, 800)
            setBypassDnd(true)
        })
    }

    private fun canPost(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun notifyEvent(ctx: Context, e: FamilyEvent, repo: Repo) {
        if (!canPost(ctx)) return
        val who = repo.nameOf(e.memberId)
        val place = repo.placeName(e.placeId) ?: e.extra.optString("placeName", "")
        val (channel, title, body) = when (e.kind) {
            FamilyEvent.ARRIVE -> Triple(CH_ALERTS, "$who arrived at $place", "")
            FamilyEvent.LEAVE -> Triple(CH_ALERTS, "$who left $place", "")
            FamilyEvent.CHECK_IN -> Triple(CH_ALERTS, "$who checked in" + if (place.isNotBlank()) " at $place" else "", e.text)
            FamilyEvent.LOW_BATTERY -> Triple(CH_ALERTS, "$who's phone battery is low", e.text)
            FamilyEvent.CHAT -> Triple(CH_CHAT, who, e.text)
            FamilyEvent.SOS, FamilyEvent.CRASH -> Triple(CH_SOS, if (e.kind == FamilyEvent.CRASH) "Possible crash: $who" else "SOS from $who", e.text)
            FamilyEvent.SOS_CANCEL -> Triple(CH_ALERTS, "$who is safe", "SOS was cancelled")
            FamilyEvent.DRIVE_END -> Triple(CH_ALERTS, "$who ${e.text}", "")
            FamilyEvent.SHARING_PAUSED, FamilyEvent.SHARING_RESUMED, FamilyEvent.JOINED -> Triple(CH_ALERTS, "$who ${e.text}", "")
            else -> return
        }
        val open = PendingIntent.getActivity(ctx, e.id.hashCode(),
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra("tab", if (e.kind == FamilyEvent.CHAT) "chat" else "map").putExtra("member", e.memberId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val b = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setWhen(e.ts)
            .setContentIntent(open)
            .setColor(repo.profiles.value[e.memberId]?.color ?: 0)
        if (e.kind == FamilyEvent.SOS || e.kind == FamilyEvent.CRASH) {
            val full = PendingIntent.getActivity(ctx, 77,
                Intent(ctx, AlertActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(AlertActivity.EXTRA_MODE, AlertActivity.MODE_INCOMING_SOS)
                    .putExtra(AlertActivity.EXTRA_MEMBER, e.memberId)
                    .putExtra(AlertActivity.EXTRA_TEXT, title)
                    .putExtra(AlertActivity.EXTRA_LAT, e.lat ?: Double.NaN)
                    .putExtra(AlertActivity.EXTRA_LON, e.lon ?: Double.NaN)
                    .putExtra(AlertActivity.EXTRA_PHONE, e.extra.optString("phone")),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            b.setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setFullScreenIntent(full, true)
                .setContentIntent(full)
                .setOngoing(true)
        }
        if (e.kind == FamilyEvent.SOS_CANCEL) NotificationManagerCompat.from(ctx).cancel(e.memberId.hashCode() + 1)
        val id = if (e.kind == FamilyEvent.SOS || e.kind == FamilyEvent.CRASH) e.memberId.hashCode() + 1 else e.id.hashCode()
        try {
            NotificationManagerCompat.from(ctx).notify(id, b.build())
        } catch (_: SecurityException) {}
    }
}
