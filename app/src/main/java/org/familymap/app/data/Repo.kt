package org.familymap.app.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.familymap.app.crypto.FamilyKey
import org.familymap.app.net.Relay
import org.familymap.app.service.Notifier
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * The app's single source of truth. The UI observes the StateFlows here and the
 * background service feeds location into it.
 */
class Repo private constructor(private val ctx: Context) {
    val prefs = Prefs(ctx)
    val db = Db(ctx)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _profiles = MutableStateFlow<Map<String, MemberProfile>>(emptyMap())
    val profiles: StateFlow<Map<String, MemberProfile>> = _profiles.asStateFlow()

    private val _locations = MutableStateFlow<Map<String, MemberLocation>>(emptyMap())
    val locations: StateFlow<Map<String, MemberLocation>> = _locations.asStateFlow()

    private val _places = MutableStateFlow<List<Place>>(emptyList())
    val places: StateFlow<List<Place>> = _places.asStateFlow()
    private var placesTs = 0L

    private val _feed = MutableStateFlow<List<FamilyEvent>>(emptyList())
    val feed: StateFlow<List<FamilyEvent>> = _feed.asStateFlow()

    private val _serverError = MutableStateFlow<String?>(null)
    /** Human-readable problem talking to the server, or null when all is well. */
    val serverError: StateFlow<String?> = _serverError.asStateFlow()

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _paired = MutableStateFlow(prefs.familyKey != null)
    val paired: StateFlow<Boolean> = _paired.asStateFlow()

    private val _sharing = MutableStateFlow(prefs.sharing)
    val sharing: StateFlow<Boolean> = _sharing.asStateFlow()

    private val _sosActive = MutableStateFlow(prefs.sosActive)
    val sosActive: StateFlow<Boolean> = _sosActive.asStateFlow()

    private var relay: Relay? = null
    @Volatile private var relayReady = false
    @Volatile private var retryScheduled = false
    private val pendingWrites = ArrayList<(Relay) -> Unit>()

    /** Runs a write now if signed in, otherwise as soon as the connection is ready. */
    private fun send(write: (Relay) -> Unit) {
        if (prefs.familyKey == null) return
        val r = relay
        synchronized(pendingWrites) {
            if (r == null || !relayReady) { pendingWrites += write; return }
        }
        write(r!!)
    }
    private val pendingHistory = ArrayList<HistPoint>()

    val me: String get() = prefs.memberId

    init {
        _feed.value = db.events()
        _profiles.value = mapOf(me to myProfile())
    }

    fun myProfile() = MemberProfile(me, prefs.name.ifBlank { "Me" }, prefs.color, prefs.phone, System.currentTimeMillis())

    @Synchronized
    fun start() {
        val key = prefs.familyKey ?: return
        if (relay != null || !Relay.isConfigured) return
        val r = Relay(ctx, key, relayListener)
        relay = r
        scope.launch {
            try {
                r.start(prefs.lastEventTs.coerceAtLeast(System.currentTimeMillis() - 7 * DAY))
                r.putProfile(me, myProfile().toJson())
                val queued = synchronized(pendingWrites) {
                    relayReady = true
                    pendingWrites.toList().also { pendingWrites.clear() }
                }
                queued.forEach { it(r) }
                prune()
            } catch (e: Exception) {
                Log.w(TAG, "relay start failed", e)
            }
        }
    }

    @Synchronized
    private fun stopRelay() {
        relay?.stop()
        relay = null
        relayReady = false
        synchronized(pendingWrites) { pendingWrites.clear() }
    }

    private val relayListener = object : Relay.Listener {
        override fun onLocation(o: JSONObject) {
            val loc = MemberLocation.fromJson(o)
            val prev = _locations.value[loc.memberId]
            if (prev != null && prev.ts > loc.ts) return
            _locations.update { it + (loc.memberId to loc) }
            if (loc.memberId != me && loc.lat != null && loc.lon != null) {
                db.addPoints(listOf(HistPoint(loc.memberId, loc.ts, loc.lat, loc.lon, loc.accuracy, loc.speed)))
            }
        }

        override fun onProfile(o: JSONObject) {
            val p = MemberProfile.fromJson(o)
            if (p.memberId == me) return
            _profiles.update { it + (p.memberId to p) }
        }

        override fun onPlaces(a: JSONArray, ts: Long) {
            if (ts < placesTs) return
            placesTs = ts
            _places.value = Place.listFromJson(a)
        }

        override fun onEvent(o: JSONObject) {
            val e = FamilyEvent.fromJson(o)
            if (!db.addEvent(e)) return // already seen
            if (e.ts > prefs.lastEventTs) prefs.lastEventTs = e.ts
            _feed.value = db.events()
            if (e.kind == FamilyEvent.DRIVE_END) {
                runCatching { db.addDrive(Drive.fromJson(e.extra)) }
            }
            val fresh = System.currentTimeMillis() - e.ts < 6 * HOUR
            if (e.memberId != me && fresh) Notifier.notifyEvent(ctx, e, this@Repo)
        }

        override fun onConnection(connected: Boolean) {
            _connected.value = connected
        }

        override fun onServerError(message: String?) {
            _serverError.value = message
        }

        override fun onAccessDenied() {
            if (retryScheduled) return
            retryScheduled = true
            scope.launch {
                kotlinx.coroutines.delay(60_000)
                retryScheduled = false
                stopRelay()
                start()
            }
        }
    }

    fun nameOf(memberId: String): String = _profiles.value[memberId]?.name ?: if (memberId == me) prefs.name else "Family member"
    fun placeName(id: String?): String? = id?.let { pid -> _places.value.firstOrNull { it.id == pid }?.name }

    // ---------------- actions ----------------

    fun createFamily() {
        prefs.familyKey = FamilyKey.generate()
        afterPairing()
    }

    fun joinFamily(key: FamilyKey) {
        prefs.familyKey = key
        afterPairing()
        sendEvent(FamilyEvent.JOINED, "joined the family")
    }

    /**
     * Moves this phone into another family (e.g. after starting its own by mistake).
     * Our data in the old family is deleted from the server and local history is cleared.
     */
    fun switchFamily(key: FamilyKey) {
        if (prefs.familyKey?.familyId == key.familyId) return
        relay?.removeMember(me)
        stopRelay()
        prefs.insidePlaces = emptyMap()
        db.clearAll()
        _locations.value = emptyMap()
        _profiles.value = mapOf(me to myProfile())
        _places.value = emptyList()
        placesTs = 0
        _feed.value = emptyList()
        joinFamily(key)
    }

    fun isCurrentFamily(key: FamilyKey) = prefs.familyKey?.familyId == key.familyId

    private fun afterPairing() {
        stopRelay()
        prefs.lastEventTs = System.currentTimeMillis() - 7 * DAY
        _paired.value = true
        start()
    }

    /** Leaves the family: deletes this phone's uploads, forgets the key and wipes local history. */
    fun leaveFamily() {
        relay?.removeMember(me)
        stopRelay()
        prefs.familyKey = null
        prefs.insidePlaces = emptyMap()
        db.clearAll()
        _paired.value = false
        _locations.value = emptyMap()
        _profiles.value = mapOf(me to myProfile())
        _places.value = emptyList()
        _feed.value = emptyList()
    }

    fun updateProfile(name: String, color: Int, phone: String) {
        prefs.name = name.trim(); prefs.color = color; prefs.phone = phone.trim()
        val p = myProfile()
        _profiles.update { it + (me to p) }
        send { it.putProfile(me, p.toJson()) }
    }

    fun setSharing(on: Boolean) {
        if (prefs.sharing == on) return
        prefs.sharing = on
        _sharing.value = on
        sendEvent(if (on) FamilyEvent.SHARING_RESUMED else FamilyEvent.SHARING_PAUSED,
            if (on) "turned location sharing back on" else "paused location sharing")
        if (!on) {
            // Replace the last shared position with a "paused" marker that has no coordinates.
            val prev = _locations.value[me]
            publishLocation(
                MemberLocation(me, System.currentTimeMillis(), null, null, 0f, 0f, prev?.battery ?: -1,
                    prev?.charging ?: false, false, true, null, 0, false),
            )
        }
    }

    /** Called by the tracker service with this phone's newest position. */
    fun publishLocation(loc: MemberLocation) {
        _locations.update { it + (me to loc) }
        send { it.putLocation(me, loc.toJson()) }
        if (loc.lat != null && loc.lon != null && !loc.paused) {
            val p = HistPoint(me, loc.ts, loc.lat, loc.lon, loc.accuracy, loc.speed)
            db.addPoints(listOf(p))
            synchronized(pendingHistory) {
                pendingHistory += p
                val age = loc.ts - pendingHistory.first().ts
                if (pendingHistory.size >= 30 || age > 15 * 60_000) flushHistory()
            }
        }
    }

    fun flushHistory() = synchronized(pendingHistory) {
        val r = relay ?: return
        if (pendingHistory.isEmpty()) return
        val arr = JSONArray()
        pendingHistory.forEach { p ->
            arr.put(JSONArray().put(p.ts).put(p.lat).put(p.lon).put(p.accuracy.toDouble()).put(p.speed.toDouble()))
        }
        r.putHistory(me, pendingHistory.first().ts, arr)
        pendingHistory.clear()
    }

    fun sendEvent(kind: String, text: String = "", placeId: String? = null, lat: Double? = null,
                  lon: Double? = null, extra: JSONObject = JSONObject()): FamilyEvent {
        val e = FamilyEvent(UUID.randomUUID().toString(), me, System.currentTimeMillis(), kind, text, placeId, lat, lon, extra)
        db.addEvent(e)
        _feed.value = db.events()
        send { it.putEvent(e.toJson()) }
        return e
    }

    fun checkIn(message: String) {
        val l = _locations.value[me]
        val place = l?.placeId
        sendEvent(FamilyEvent.CHECK_IN, message.ifBlank { "I'm here and OK" }, place, l?.lat, l?.lon)
    }

    fun sendChat(text: String) {
        if (text.isBlank()) return
        sendEvent(FamilyEvent.CHAT, text.trim())
    }

    fun triggerSos(reason: String = "needs help", kind: String = FamilyEvent.SOS) {
        prefs.sosActive = true
        _sosActive.value = true
        val l = _locations.value[me]
        sendEvent(kind, reason, null, l?.lat, l?.lon,
            JSONObject().put("phone", prefs.phone))
        l?.let { publishLocation(it.copy(ts = System.currentTimeMillis(), sos = true)) }
    }

    fun cancelSos() {
        prefs.sosActive = false
        _sosActive.value = false
        sendEvent(FamilyEvent.SOS_CANCEL, "is safe now (SOS cancelled)")
        _locations.value[me]?.let { publishLocation(it.copy(ts = System.currentTimeMillis(), sos = false)) }
    }

    fun savePlace(place: Place) {
        val list = _places.value.filter { it.id != place.id } + place
        setPlaces(list)
    }

    fun deletePlace(id: String) = setPlaces(_places.value.filter { it.id != id })

    private fun setPlaces(list: List<Place>) {
        placesTs = System.currentTimeMillis()
        _places.value = list
        send { it.putPlaces(Place.listToJson(list), placesTs) }
    }

    fun recordDrive(d: Drive) {
        db.addDrive(d)
        val miles = d.distanceM / 1609.34
        sendEvent(FamilyEvent.DRIVE_END, "finished a %.1f mi drive".format(miles), extra = d.toJson())
    }

    /** Location history for one member and time range: this phone's copy plus the encrypted copy on the server. */
    suspend fun history(memberId: String, from: Long, to: Long): List<HistPoint> {
        if (memberId != me) {
            val r = relay
            if (r != null) {
                try {
                    val batches = r.fetchHistory(memberId, from, to)
                    val pts = batches.flatMap { a ->
                        (0 until a.length()).map { i ->
                            val p = a.getJSONArray(i)
                            HistPoint(memberId, p.getLong(0), p.getDouble(1), p.getDouble(2),
                                p.getDouble(3).toFloat(), p.getDouble(4).toFloat())
                        }
                    }
                    db.addPoints(pts)
                } catch (e: Exception) {
                    Log.w(TAG, "history fetch failed", e)
                }
            }
        }
        return db.points(memberId, from, to)
    }

    fun prune() {
        val now = System.currentTimeMillis()
        db.prune(now - prefs.historyDays * DAY)
        _feed.value = db.events()
        scope.launch { relay?.prune(me, now - prefs.historyDays * DAY, now - 7 * DAY) }
    }

    companion object {
        private const val TAG = "Repo"
        const val HOUR = 3_600_000L
        const val DAY = 24 * HOUR

        @Volatile private var instance: Repo? = null
        fun get(context: Context): Repo = instance ?: synchronized(this) {
            instance ?: Repo(context.applicationContext).also { instance = it }
        }
    }
}
