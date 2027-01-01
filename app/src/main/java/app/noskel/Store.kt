package app.noskel

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Chat(val id: Long, val title: String, val updated: Long)

data class Message(
    val id: Long, val user: Boolean, val text: String, val thinking: String = "", val picture: String? = null,
    val speed: Float = 0f, val model: String = "",
)

/** Conversations, kept only on this phone. */
class Store(context: Context) : SQLiteOpenHelper(context, "noskel.db", null, 1) {
    override fun onConfigure(db: SQLiteDatabase) = db.setForeignKeyConstraintsEnabled(true)
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE chats(id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, updated INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE messages(id INTEGER PRIMARY KEY AUTOINCREMENT, chat INTEGER NOT NULL REFERENCES chats(id) ON DELETE CASCADE, user INTEGER NOT NULL, text TEXT NOT NULL, thinking TEXT NOT NULL, picture TEXT, speed REAL NOT NULL, model TEXT NOT NULL)")
        db.execSQL("CREATE INDEX by_chat ON messages(chat)")
    }
    override fun onUpgrade(db: SQLiteDatabase, from: Int, to: Int) = Unit

    fun chats(): List<Chat> = readableDatabase.rawQuery("SELECT id, title, updated FROM chats ORDER BY updated DESC", null).use { c ->
        buildList { while (c.moveToNext()) add(Chat(c.getLong(0), c.getString(1), c.getLong(2))) }
    }

    fun messages(chat: Long): List<Message> =
        readableDatabase.rawQuery("SELECT id, user, text, thinking, picture, speed, model FROM messages WHERE chat = ? ORDER BY id", arrayOf("$chat")).use { c ->
            buildList { while (c.moveToNext()) add(Message(c.getLong(0), c.getInt(1) == 1, c.getString(2), c.getString(3), c.getString(4), c.getFloat(5), c.getString(6))) }
        }

    fun create(title: String): Long = writableDatabase.insertOrThrow("chats", null, ContentValues().apply { put("title", title); put("updated", System.currentTimeMillis()) })
    fun rename(chat: Long, title: String) { writableDatabase.update("chats", ContentValues().apply { put("title", title) }, "id = ?", arrayOf("$chat")) }

    fun delete(chat: Long) {
        messages(chat).forEach { m -> m.picture?.let { File(it).delete() } }
        writableDatabase.delete("chats", "id = ?", arrayOf("$chat"))
    }

    fun add(chat: Long, m: Message): Message {
        val id = writableDatabase.insertOrThrow("messages", null, ContentValues().apply {
            put("chat", chat); put("user", if (m.user) 1 else 0); put("text", m.text); put("thinking", m.thinking)
            put("picture", m.picture); put("speed", m.speed); put("model", m.model)
        })
        writableDatabase.update("chats", ContentValues().apply { put("updated", System.currentTimeMillis()) }, "id = ?", arrayOf("$chat"))
        return m.copy(id = id)
    }

    fun remove(message: Long) { writableDatabase.delete("messages", "id = ?", arrayOf("$message")) }
}

/** A model file on this phone. */
data class Installed(val id: String, val name: String, val file: String, val mmproj: String?, val free: Boolean, val bytes: Long, val memory: Long, val speed: Float = 0f)

class Prefs(context: Context) {
    private val p = context.getSharedPreferences("noskel", Context.MODE_PRIVATE)

    var think by flag("think", false)
    var instructions: String
        get() = p.getString("instructions", "")!!
        set(v) = p.edit { putString("instructions", v) }
    var temperature: Float
        get() = p.getFloat("temperature", .6f)
        set(v) = p.edit { putFloat("temperature", v) }
    var context: Int
        get() = p.getInt("context", 4096)
        set(v) = p.edit { putInt("context", v) }
    var current: String?
        get() = p.getString("current", null)
        set(v) = p.edit { putString("current", v) }
    /** The model being loaded right now. Still there on the next start if the app did not survive it. */
    var loading: String?
        get() = p.getString("loading", null)
        set(v) = p.edit(commit = true) { putString("loading", v) }
    /** GB/s measured during the set-up. */
    var bandwidth: Float
        get() = p.getFloat("bandwidth", 0f)
        set(v) = p.edit { putFloat("bandwidth", v) }

    var wishes: Wishes
        get() {
            val o = JSONObject(p.getString("wishes", "{}")!!)
            fun set(key: String) = o.optJSONArray(key)?.let { a -> List(a.length(), a::getString).toSet() }
            return Wishes(
                set("uses")?.map { Use.valueOf(it) }?.toSet() ?: setOf(Use.CHAT),
                set("languages") ?: setOf(java.util.Locale.getDefault().language),
                o.optBoolean("vision"), o.optBoolean("free"), Priority.valueOf(o.optString("priority", Priority.BALANCE.name)),
            )
        }
        set(w) = p.edit {
            putString("wishes", JSONObject().put("uses", JSONArray(w.uses.map { it.name })).put("languages", JSONArray(w.languages))
                .put("vision", w.vision).put("free", w.free).put("priority", w.priority.name).toString())
        }

    var installed: List<Installed>
        get() = JSONArray(p.getString("installed", "[]")).let { a ->
            List(a.length(), a::getJSONObject).map {
                Installed(it.getString("id"), it.getString("name"), it.getString("file"), it.optString("mmproj").ifEmpty { null },
                    it.getBoolean("free"), it.getLong("bytes"), it.getLong("memory"), it.optDouble("speed", .0).toFloat())
            }.filter { File(it.file).exists() }
        }
        set(list) = p.edit {
            putString("installed", JSONArray(list.map {
                JSONObject().put("id", it.id).put("name", it.name).put("file", it.file).put("mmproj", it.mmproj ?: "")
                    .put("free", it.free).put("bytes", it.bytes).put("memory", it.memory).put("speed", it.speed.toDouble())
            }).toString())
        }

    private fun flag(key: String, default: Boolean) = object : kotlin.properties.ReadWriteProperty<Any?, Boolean> {
        override fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>) = p.getBoolean(key, default)
        override fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: Boolean) = p.edit { putBoolean(key, value) }
    }
}
