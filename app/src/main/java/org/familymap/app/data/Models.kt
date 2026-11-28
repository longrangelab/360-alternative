package org.familymap.app.data

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Latest known state of one family member (including yourself). */
data class MemberLocation(
    val memberId: String,
    val ts: Long,
    val lat: Double?,
    val lon: Double?,
    val accuracy: Float,
    val speed: Float,          // m/s
    val battery: Int,          // percent, -1 unknown
    val charging: Boolean,
    val driving: Boolean,
    val paused: Boolean,       // sharing paused: no coordinates are sent
    val placeId: String?,      // place they are currently in, if any
    val placeSince: Long,
    val sos: Boolean,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("m", memberId); put("ts", ts)
        lat?.let { put("lat", it) }; lon?.let { put("lon", it) }
        put("acc", accuracy.toDouble()); put("spd", speed.toDouble())
        put("bat", battery); put("chg", charging); put("drv", driving)
        put("paused", paused); placeId?.let { put("place", it) }; put("since", placeSince)
        put("sos", sos)
    }

    companion object {
        fun fromJson(o: JSONObject) = MemberLocation(
            memberId = o.getString("m"),
            ts = o.getLong("ts"),
            lat = if (o.has("lat")) o.getDouble("lat") else null,
            lon = if (o.has("lon")) o.getDouble("lon") else null,
            accuracy = o.optDouble("acc", 0.0).toFloat(),
            speed = o.optDouble("spd", 0.0).toFloat(),
            battery = o.optInt("bat", -1),
            charging = o.optBoolean("chg"),
            driving = o.optBoolean("drv"),
            paused = o.optBoolean("paused"),
            placeId = if (o.has("place")) o.getString("place") else null,
            placeSince = o.optLong("since"),
            sos = o.optBoolean("sos"),
        )
    }
}

/** Name, colour and phone number a member chose for themselves. */
data class MemberProfile(
    val memberId: String,
    val name: String,
    val color: Int,
    val phone: String,
    val ts: Long,
) {
    fun toJson() = JSONObject().apply {
        put("m", memberId); put("name", name); put("color", color); put("phone", phone); put("ts", ts)
    }

    companion object {
        fun fromJson(o: JSONObject) = MemberProfile(
            o.getString("m"), o.optString("name", "?"), o.optInt("color", 0xFF3F7DF2.toInt()),
            o.optString("phone", ""), o.optLong("ts"),
        )
    }
}

data class Place(
    val id: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val radius: Double,   // metres
) {
    fun toJson() = JSONObject().apply {
        put("id", id); put("name", name); put("lat", lat); put("lon", lon); put("r", radius)
    }

    companion object {
        fun fromJson(o: JSONObject) = Place(
            o.getString("id"), o.getString("name"), o.getDouble("lat"), o.getDouble("lon"), o.optDouble("r", 150.0),
        )

        fun listToJson(list: List<Place>) = JSONArray().apply { list.forEach { put(it.toJson()) } }
        fun listFromJson(a: JSONArray) = (0 until a.length()).map { fromJson(a.getJSONObject(it)) }
    }
}

/**
 * Something that happened, shown in the activity feed and as a notification
 * on the other phones: arrivals, departures, check-ins, SOS, chat, drives...
 */
data class FamilyEvent(
    val id: String,
    val memberId: String,
    val ts: Long,
    val kind: String,
    val text: String = "",
    val placeId: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    val extra: JSONObject = JSONObject(),
) {
    fun toJson() = JSONObject().apply {
        put("id", id); put("m", memberId); put("ts", ts); put("kind", kind); put("text", text)
        placeId?.let { put("place", it) }; lat?.let { put("lat", it) }; lon?.let { put("lon", it) }
        put("x", extra)
    }

    companion object {
        const val ARRIVE = "arrive"
        const val LEAVE = "leave"
        const val CHECK_IN = "checkin"
        const val SOS = "sos"
        const val SOS_CANCEL = "sos_cancel"
        const val LOW_BATTERY = "lowbat"
        const val DRIVE_END = "drive"
        const val CRASH = "crash"
        const val CHAT = "chat"
        const val SHARING_PAUSED = "paused"
        const val SHARING_RESUMED = "resumed"
        const val JOINED = "joined"

        fun fromJson(o: JSONObject) = FamilyEvent(
            o.getString("id"), o.getString("m"), o.getLong("ts"), o.getString("kind"), o.optString("text"),
            if (o.has("place")) o.getString("place") else null,
            if (o.has("lat")) o.getDouble("lat") else null,
            if (o.has("lon")) o.getDouble("lon") else null,
            o.optJSONObject("x") ?: JSONObject(),
        )
    }
}

data class HistPoint(
    val memberId: String,
    val ts: Long,
    val lat: Double,
    val lon: Double,
    val accuracy: Float,
    val speed: Float,
)

data class Drive(
    val id: String,
    val memberId: String,
    val start: Long,
    val end: Long,
    val distanceM: Double,
    val topSpeed: Float,
    val hardBrakes: Int,
    val rapidAccels: Int,
    val speedingSecs: Int,
) {
    fun toJson() = JSONObject().apply {
        put("id", id); put("m", memberId); put("start", start); put("end", end); put("dist", distanceM)
        put("top", topSpeed.toDouble()); put("brakes", hardBrakes); put("accels", rapidAccels)
        put("speeding", speedingSecs)
    }

    companion object {
        fun fromJson(o: JSONObject) = Drive(
            o.getString("id"), o.getString("m"), o.getLong("start"), o.getLong("end"), o.optDouble("dist"),
            o.optDouble("top").toFloat(), o.optInt("brakes"), o.optInt("accels"), o.optInt("speeding"),
        )
    }
}

/** Great-circle distance in metres. */
fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val r = 6371000.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2) * sin(dLat / 2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
    return 2 * r * atan2(sqrt(a), sqrt(1 - a))
}

const val MPS_TO_MPH = 2.23694f
