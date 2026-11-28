package org.familymap.app.data

import android.content.Context
import org.familymap.app.crypto.FamilyKey
import org.familymap.app.crypto.toHex
import org.json.JSONObject
import java.security.SecureRandom

/** Small settings store. Backups are disabled in the manifest so the family key never leaves the phone. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("familymap", Context.MODE_PRIVATE)

    val memberId: String
        get() = sp.getString("member_id", null) ?: ByteArray(8).also { SecureRandom().nextBytes(it) }.toHex()
            .also { sp.edit().putString("member_id", it).apply() }

    var name: String
        get() = sp.getString("name", "") ?: ""
        set(v) = sp.edit().putString("name", v).apply()

    var color: Int
        get() = sp.getInt("color", COLORS[0])
        set(v) = sp.edit().putInt("color", v).apply()

    var phone: String
        get() = sp.getString("phone", "") ?: ""
        set(v) = sp.edit().putString("phone", v).apply()

    var familyKey: FamilyKey?
        get() = sp.getString("family_key", null)?.let { FamilyKey.fromCode(it) }
        set(v) = sp.edit().putString("family_key", v?.toCode()).apply()

    var sharing: Boolean
        get() = sp.getBoolean("sharing", true)
        set(v) = sp.edit().putBoolean("sharing", v).apply()

    var onboarded: Boolean
        get() = sp.getBoolean("onboarded", false)
        set(v) = sp.edit().putBoolean("onboarded", v).apply()

    var historyDays: Int
        get() = sp.getInt("history_days", 30)
        set(v) = sp.edit().putInt("history_days", v).apply()

    var crashDetection: Boolean
        get() = sp.getBoolean("crash_detection", true)
        set(v) = sp.edit().putBoolean("crash_detection", v).apply()

    var speedAlertMph: Int
        get() = sp.getInt("speed_alert_mph", 80)
        set(v) = sp.edit().putInt("speed_alert_mph", v).apply()

    /** placeId -> time we arrived, for the places this phone is currently inside. */
    var insidePlaces: Map<String, Long>
        get() {
            val o = JSONObject(sp.getString("inside", "{}") ?: "{}")
            return o.keys().asSequence().associateWith { o.getLong(it) }
        }
        set(v) = sp.edit().putString("inside", JSONObject(v as Map<*, *>).toString()).apply()

    var lastEventTs: Long
        get() = sp.getLong("last_event_ts", 0)
        set(v) = sp.edit().putLong("last_event_ts", v).apply()

    var sosActive: Boolean
        get() = sp.getBoolean("sos_active", false)
        set(v) = sp.edit().putBoolean("sos_active", v).apply()

    var lowBatterySent: Boolean
        get() = sp.getBoolean("low_bat_sent", false)
        set(v) = sp.edit().putBoolean("low_bat_sent", v).apply()

    companion object {
        val COLORS = listOf(
            0xFF3F7DF2.toInt(), 0xFFE5487B.toInt(), 0xFF2BAE66.toInt(), 0xFFF29D38.toInt(),
            0xFF8E5BE8.toInt(), 0xFF1BA7B5.toInt(), 0xFFD94B3D.toInt(), 0xFF6B7A8F.toInt(),
        )
    }
}
