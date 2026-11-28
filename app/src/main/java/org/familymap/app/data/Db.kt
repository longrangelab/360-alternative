package org.familymap.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject

/** On-phone storage for location history, the activity feed and drives. Nothing here is uploaded in the clear. */
class Db(context: Context) : SQLiteOpenHelper(context, "familymap.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE points(member TEXT, ts INTEGER, lat REAL, lon REAL, acc REAL, spd REAL, PRIMARY KEY(member, ts))")
        db.execSQL("CREATE TABLE events(id TEXT PRIMARY KEY, member TEXT, ts INTEGER, kind TEXT, json TEXT)")
        db.execSQL("CREATE INDEX events_ts ON events(ts)")
        db.execSQL("CREATE TABLE drives(id TEXT PRIMARY KEY, member TEXT, start INTEGER, json TEXT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun addPoints(points: List<HistPoint>) {
        if (points.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (p in points) {
                db.insertWithOnConflict("points", null, ContentValues().apply {
                    put("member", p.memberId); put("ts", p.ts); put("lat", p.lat); put("lon", p.lon)
                    put("acc", p.accuracy); put("spd", p.speed)
                }, SQLiteDatabase.CONFLICT_IGNORE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun points(member: String, from: Long, to: Long): List<HistPoint> {
        val out = ArrayList<HistPoint>()
        readableDatabase.rawQuery(
            "SELECT ts, lat, lon, acc, spd FROM points WHERE member=? AND ts>=? AND ts<? ORDER BY ts",
            arrayOf(member, from.toString(), to.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                out += HistPoint(member, c.getLong(0), c.getDouble(1), c.getDouble(2), c.getFloat(3), c.getFloat(4))
            }
        }
        return out
    }

    fun addEvent(e: FamilyEvent): Boolean {
        val id = writableDatabase.insertWithOnConflict("events", null, ContentValues().apply {
            put("id", e.id); put("member", e.memberId); put("ts", e.ts); put("kind", e.kind)
            put("json", e.toJson().toString())
        }, SQLiteDatabase.CONFLICT_IGNORE)
        return id != -1L
    }

    fun events(limit: Int = 200, kind: String? = null): List<FamilyEvent> {
        val out = ArrayList<FamilyEvent>()
        val (where, args) = if (kind != null) "WHERE kind=?" to arrayOf(kind) else "" to emptyArray()
        readableDatabase.rawQuery("SELECT json FROM events $where ORDER BY ts DESC LIMIT $limit", args).use { c ->
            while (c.moveToNext()) out += FamilyEvent.fromJson(JSONObject(c.getString(0)))
        }
        return out
    }

    fun addDrive(d: Drive) {
        writableDatabase.insertWithOnConflict("drives", null, ContentValues().apply {
            put("id", d.id); put("member", d.memberId); put("start", d.start); put("json", d.toJson().toString())
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun drives(limit: Int = 100): List<Drive> {
        val out = ArrayList<Drive>()
        readableDatabase.rawQuery("SELECT json FROM drives ORDER BY start DESC LIMIT $limit", null).use { c ->
            while (c.moveToNext()) out += Drive.fromJson(JSONObject(c.getString(0)))
        }
        return out
    }

    fun prune(olderThan: Long) {
        writableDatabase.delete("points", "ts<?", arrayOf(olderThan.toString()))
        writableDatabase.delete("events", "ts<?", arrayOf(olderThan.toString()))
        writableDatabase.delete("drives", "start<?", arrayOf(olderThan.toString()))
    }

    fun clearAll() {
        writableDatabase.delete("points", null, null)
        writableDatabase.delete("events", null, null)
        writableDatabase.delete("drives", null, null)
    }
}
