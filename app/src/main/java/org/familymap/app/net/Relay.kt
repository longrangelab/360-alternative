package org.familymap.app.net

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.tasks.await
import org.familymap.app.BuildConfig
import org.familymap.app.crypto.FamilyKey
import org.json.JSONArray
import org.json.JSONObject

/**
 * Talks to the Firebase Realtime Database. It is only a mailbox: every value
 * written is sealed with the family key first, and every value read is opened
 * (and authenticated) with it. Anything that fails to decrypt is ignored.
 *
 * Layout under families/<familyId>/ :
 *   loc/<member>          latest location (sealed)
 *   profile/<member>      name, colour, phone (sealed)
 *   places                the shared list of places (sealed)
 *   events/<push id>      {d: sealed event, ts}
 *   hist/<member>/<id>    {d: sealed batch of history points, ts}
 */
class Relay(private val context: Context, private val key: FamilyKey, private val listener: Listener) {

    interface Listener {
        fun onLocation(o: JSONObject)
        fun onProfile(o: JSONObject)
        fun onPlaces(a: JSONArray, ts: Long)
        fun onEvent(o: JSONObject)
        fun onConnection(connected: Boolean)
        fun onServerError(message: String?)
        /** A listener was cancelled by the server's rules; the caller should retry later. */
        fun onAccessDenied()
    }

    private val db: FirebaseDatabase = database(context)
    private val root: DatabaseReference = db.reference.child("families").child(key.familyId)
    private val attached = ArrayList<Pair<com.google.firebase.database.Query, Any>>()
    @Volatile private var started = false

    suspend fun start(eventsSince: Long) {
        if (started) return
        started = true
        // Keep trying to sign in (e.g. no internet yet, or the server isn't set up correctly).
        var wait = 5_000L
        while (!signIn()) {
            kotlinx.coroutines.delay(wait)
            wait = (wait * 2).coerceAtMost(120_000L)
            if (!started) return
        }
        listener.onServerError(null)
        Log.i(TAG, "listening on family ${key.familyId.take(4)}…")

        listenChildren(root.child("loc")) { snap ->
            snap.getValue(String::class.java)?.let { s ->
                key.openString(s, "loc/${snap.key}")?.let { listener.onLocation(JSONObject(it)) }
            }
        }
        listenChildren(root.child("profile")) { snap ->
            snap.getValue(String::class.java)?.let { s ->
                key.openString(s, "profile/${snap.key}")?.let { listener.onProfile(JSONObject(it)) }
            }
        }
        val placesL = object : ValueEventListener {
            override fun onDataChange(snap: DataSnapshot) {
                val s = snap.getValue(String::class.java) ?: return
                key.openString(s, "places")?.let {
                    val o = JSONObject(it)
                    listener.onPlaces(o.getJSONArray("list"), o.optLong("ts"))
                }
            }
            override fun onCancelled(error: DatabaseError) = logCancel(error)
        }
        root.child("places").addValueEventListener(placesL)
        attached += root.child("places") to placesL

        val evQuery = root.child("events").orderByChild("ts").startAt((eventsSince - 60_000).toDouble())
        listenChildren(evQuery) { snap ->
            snap.child("d").getValue(String::class.java)?.let { s ->
                key.openString(s, "events")?.let { listener.onEvent(JSONObject(it)) }
            }
        }

        val connL = object : ValueEventListener {
            override fun onDataChange(snap: DataSnapshot) = listener.onConnection(snap.getValue(Boolean::class.java) == true)
            override fun onCancelled(error: DatabaseError) {}
        }
        db.getReference(".info/connected").addValueEventListener(connL)
        attached += db.getReference(".info/connected") to connL
    }

    fun stop() {
        for ((q, l) in attached) {
            when (l) {
                is ChildEventListener -> q.removeEventListener(l)
                is ValueEventListener -> q.removeEventListener(l)
            }
        }
        attached.clear()
        started = false
    }

    private suspend fun signIn(): Boolean {
        val auth = FirebaseAuth.getInstance(FirebaseApp.getInstance())
        if (auth.currentUser != null) return true
        return try {
            auth.signInAnonymously().await()
            Log.i(TAG, "signed in")
            true
        } catch (e: Exception) {
            Log.w(TAG, "anonymous sign-in failed", e)
            val msg = e.message.orEmpty()
            listener.onServerError(
                if (msg.contains("CONFIGURATION_NOT_FOUND") || msg.contains("ADMIN_ONLY") || msg.contains("OPERATION_NOT_ALLOWED"))
                    "Server setup: turn on Anonymous sign-in in Firebase Authentication."
                else "Can't reach the server yet. Retrying…",
            )
            false
        }
    }

    private fun listenChildren(q: com.google.firebase.database.Query, onValue: (DataSnapshot) -> Unit) {
        val l = object : ChildEventListener {
            override fun onChildAdded(snap: DataSnapshot, prev: String?) = safe { onValue(snap) }
            override fun onChildChanged(snap: DataSnapshot, prev: String?) = safe { onValue(snap) }
            override fun onChildRemoved(snap: DataSnapshot) {}
            override fun onChildMoved(snap: DataSnapshot, prev: String?) {}
            override fun onCancelled(error: DatabaseError) = logCancel(error)
        }
        q.addChildEventListener(l)
        attached += q to l
    }

    private inline fun safe(block: () -> Unit) {
        try { block() } catch (e: Exception) { Log.w(TAG, "bad message", e) }
    }
    private fun logCancel(e: DatabaseError) {
        Log.w(TAG, "listener cancelled: ${e.message}")
        if (e.code == DatabaseError.PERMISSION_DENIED) {
            listener.onServerError("Server refused access. Check the Realtime Database rules (see README).")
            listener.onAccessDenied()
        }
    }

    // ---- writes (Firebase queues these while offline and sends them when back) ----

    fun putLocation(memberId: String, o: JSONObject) {
        root.child("loc").child(memberId).setValue(key.sealString(o.toString(), "loc/$memberId"))
    }

    fun putProfile(memberId: String, o: JSONObject) {
        root.child("profile").child(memberId).setValue(key.sealString(o.toString(), "profile/$memberId"))
    }

    fun putPlaces(list: JSONArray, ts: Long) {
        val o = JSONObject().put("list", list).put("ts", ts)
        root.child("places").setValue(key.sealString(o.toString(), "places"))
    }

    fun putEvent(o: JSONObject) {
        root.child("events").push().setValue(
            mapOf("d" to key.sealString(o.toString(), "events"), "ts" to o.getLong("ts")),
        )
    }

    /** Uploads a batch of history points: [[ts, lat, lon, acc, spd], ...]. */
    fun putHistory(memberId: String, firstTs: Long, points: JSONArray) {
        root.child("hist").child(memberId).push().setValue(
            mapOf("d" to key.sealString(points.toString(), "hist/$memberId"), "ts" to firstTs),
        )
    }

    suspend fun fetchHistory(memberId: String, from: Long, to: Long): List<JSONArray> {
        signIn()
        val snap = root.child("hist").child(memberId).orderByChild("ts")
            .startAt((from - 3_600_000).toDouble()).endAt(to.toDouble()).get().await()
        return snap.children.mapNotNull { c ->
            c.child("d").getValue(String::class.java)?.let { key.openString(it, "hist/$memberId") }?.let { JSONArray(it) }
        }
    }

    /** Deletes this member's old uploads so the server only holds recent (encrypted) data. */
    suspend fun prune(memberId: String, historyCutoff: Long, eventCutoff: Long) {
        try {
            val h = root.child("hist").child(memberId).orderByChild("ts").endAt(historyCutoff.toDouble()).get().await()
            h.children.forEach { it.ref.removeValue() }
            val e = root.child("events").orderByChild("ts").endAt(eventCutoff.toDouble()).limitToFirst(500).get().await()
            e.children.forEach { it.ref.removeValue() }
        } catch (e: Exception) {
            Log.w(TAG, "prune failed", e)
        }
    }

    /** Removes everything this member has uploaded (used when leaving the family). */
    fun removeMember(memberId: String) {
        root.child("loc").child(memberId).removeValue()
        root.child("profile").child(memberId).removeValue()
        root.child("hist").child(memberId).removeValue()
    }

    @Suppress("unused")
    private val serverTs = ServerValue.TIMESTAMP

    companion object {
        private const val TAG = "Relay"

        val isConfigured: Boolean get() = BuildConfig.FB_APP_ID.isNotEmpty()

        @Synchronized
        fun database(context: Context): FirebaseDatabase {
            val app = FirebaseApp.getApps(context).firstOrNull() ?: FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder()
                    .setApiKey(BuildConfig.FB_API_KEY)
                    .setApplicationId(BuildConfig.FB_APP_ID)
                    .setProjectId(BuildConfig.FB_PROJECT_ID)
                    .setDatabaseUrl(BuildConfig.FB_DB_URL)
                    .build(),
            )
            return FirebaseDatabase.getInstance(app).also {
                if (!persistenceSet) {
                    persistenceSet = true
                    try { it.setPersistenceEnabled(true) } catch (_: Exception) {}
                }
            }
        }

        private var persistenceSet = false
    }
}
