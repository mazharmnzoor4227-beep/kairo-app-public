package com.mazharansari.lumi

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import org.json.JSONArray
import org.json.JSONObject

@Entity(tableName = "chats") data class ChatRow(@PrimaryKey val id: String, val json: String, val updated: Long)
@Entity(tableName = "bots") data class BotRow(@PrimaryKey val id: String, val ord: Int, val json: String)
@Entity(tableName = "kv") data class KvRow(@PrimaryKey val k: String, val v: String)

@Dao interface StoreDao {
    @Query("SELECT * FROM chats ORDER BY updated DESC") fun chats(): List<ChatRow>
    @Query("SELECT id FROM chats") fun chatIds(): List<String>
    @Query("DELETE FROM chats WHERE id = :id") fun delChat(id: String)
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun putChats(r: List<ChatRow>)
    @Query("SELECT * FROM bots ORDER BY ord") fun bots(): List<BotRow>
    @Query("DELETE FROM bots") fun clearBots()
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun putBots(r: List<BotRow>)
    @Query("SELECT v FROM kv WHERE k = :k") fun kv(k: String): String?
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun putKv(r: KvRow)
}

@Database(entities = [ChatRow::class, BotRow::class, KvRow::class], version = 1, exportSchema = false)
abstract class AxionDb : RoomDatabase() { abstract fun dao(): StoreDao }

/**
 * Room storage (2.3). Chats are one row each (only changed chats are rewritten), bots one row each, and settings,
 * projects, artifacts and memory live in a key-value table. On first start the old state.json and memory.json are
 * imported in one transaction and kept on disk as *.pre-room backups, so nothing is lost if anything goes wrong.
 */
object Store {
    private val db by lazy { Room.databaseBuilder(S.app, AxionDb::class.java, "kairo.db").allowMainThreadQueries().build() }
    private val dao get() = db.dao()
    private val hashes = HashMap<String, Int>()

    fun migrated(): Boolean = runCatching { dao.kv("migrated") == "1" }.getOrDefault(false)
    fun kv(k: String): String? = runCatching { dao.kv(k) }.getOrNull()
    fun putKv(k: String, v: String): Boolean = runCatching { dao.putKv(KvRow(k, v)) }.isSuccess

    /** The same state object the app used to read from state.json, rebuilt from the database (null before migration). */
    fun loadState(): JSONObject? {
        if (!migrated()) return null
        // Per-row guards: one corrupt row is skipped, it must not fail the whole load
        // (a failed load used to fall back to the stale state.json and overwrite the DB).
        val o = runCatching { JSONObject(dao.kv("settings") ?: "{}") }.getOrDefault(JSONObject())
        val ca = JSONArray(); dao.chats().forEach { row -> runCatching { val j = JSONObject(row.json); hashes[row.id] = row.json.hashCode(); ca.put(j) }
            .onFailure { runCatching { Diag.log("skipped corrupt chat row " + row.id) } } }
        o.put("chats", ca)
        o.put("bots", JSONArray().also { a -> dao.bots().forEach { row -> runCatching { a.put(JSONObject(row.json)) } } })
        o.put("projects", runCatching { JSONArray(dao.kv("projects") ?: "[]") }.getOrDefault(JSONArray()))
        o.put("arts", runCatching { JSONArray(dao.kv("arts") ?: "[]") }.getOrDefault(JSONArray()))
        return o
    }

    @Synchronized fun saveState(o: JSONObject) {
        db.runInTransaction {
            val ca = o.optJSONArray("chats") ?: JSONArray(); val keep = HashSet<String>(); val changed = ArrayList<ChatRow>()
            for (i in 0 until ca.length()) { val j = ca.getJSONObject(i); val id = j.getString("id"); keep.add(id); val s = j.toString(); val h = s.hashCode()
                if (hashes[id] != h) { changed.add(ChatRow(id, s, j.optLong("up"))); hashes[id] = h } }
            if (changed.isNotEmpty()) dao.putChats(changed)
            dao.chatIds().filter { it !in keep }.forEach { dao.delChat(it); hashes.remove(it) }
            val ba = o.optJSONArray("bots") ?: JSONArray()
            dao.clearBots(); dao.putBots(List(ba.length()) { val j = ba.getJSONObject(it); BotRow(j.getString("id"), it, j.toString()) })
            dao.putKv(KvRow("projects", (o.optJSONArray("projects") ?: JSONArray()).toString()))
            dao.putKv(KvRow("arts", (o.optJSONArray("arts") ?: JSONArray()).toString()))
            val settings = JSONObject(o.toString()); listOf("chats", "bots", "projects", "arts").forEach { settings.remove(it) }
            dao.putKv(KvRow("settings", settings.toString()))
        }
    }

    /** One-time import of the JSON files; true when every row was written. */
    fun migrate(state: JSONObject, memory: String?): Boolean = runCatching {
        db.runInTransaction { saveState(state); if (memory != null && dao.kv("memory") == null) dao.putKv(KvRow("memory", memory)); dao.putKv(KvRow("migrated", "1")) }
        val f = java.io.File(S.app.filesDir, "state.json"); if (f.exists()) f.copyTo(java.io.File(S.app.filesDir, "state.json.pre-room"), true)
        val m = java.io.File(S.app.filesDir, "memory.json"); if (m.exists()) m.copyTo(java.io.File(S.app.filesDir, "memory.json.pre-room"), true)
        true
    }.getOrDefault(false)
}
