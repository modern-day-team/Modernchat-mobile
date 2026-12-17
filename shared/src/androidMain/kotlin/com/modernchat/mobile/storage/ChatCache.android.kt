package com.modernchat.mobile.storage

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * SQLite 实现的本地聊天缓存。
 * 表结构：
 * - conversations(id INTEGER PRIMARY KEY CHECK(id=1), payload TEXT)
 * - messages(conv_id INTEGER, seq INTEGER, payload TEXT, PRIMARY KEY(conv_id, seq))
 */
actual object ChatCache {

    private const val DB_NAME = "modernchat_cache.db"
    private const val DB_VERSION = 1

    private var helper: DbHelper? = null

    /** 由宿主 Application 注入 */
    fun init(context: Context) {
        if (helper == null) helper = DbHelper(context.applicationContext)
    }

    private fun db(): SQLiteDatabase? = helper?.writableDatabase

    actual fun saveConversations(json: String) {
        val database = db() ?: return
        val values = ContentValues().apply {
            put("id", 1)
            put("payload", json)
        }
        database.insertWithOnConflict("conversations", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    actual fun loadConversations(): String {
        val database = db() ?: return ""
        database.rawQuery("SELECT payload FROM conversations WHERE id = 1", null).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getString(0) ?: "" else ""
        }
    }

    actual fun saveMessages(convId: Long, payloads: List<String>) {
        val database = db() ?: return
        database.beginTransaction()
        try {
            database.delete("messages", "conv_id = ?", arrayOf(convId.toString()))
            val statement = database.compileStatement(
                "INSERT OR REPLACE INTO messages(conv_id, seq, payload) VALUES(?, ?, ?)",
            )
            payloads.forEachIndexed { index, payload ->
                statement.clearBindings()
                statement.bindLong(1, convId)
                statement.bindLong(2, index.toLong())
                statement.bindString(3, payload)
                statement.executeInsert()
            }
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
    }

    actual fun loadMessages(convId: Long, limit: Int): String {
        val database = db() ?: return "[]"
        val rows = ArrayList<String>()
        database.rawQuery(
            "SELECT payload FROM messages WHERE conv_id = ? ORDER BY seq DESC LIMIT ?",
            arrayOf(convId.toString(), limit.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) rows.add(cursor.getString(0) ?: "")
        }
        rows.reverse()
        return rows.joinToString(prefix = "[", postfix = "]", separator = ",")
    }

    actual fun clear() {
        val database = db() ?: return
        database.delete("messages", null, null)
        database.delete("conversations", null, null)
    }

    private class DbHelper(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS conversations (id INTEGER PRIMARY KEY, payload TEXT NOT NULL)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS messages (" +
                    "conv_id INTEGER NOT NULL, seq INTEGER NOT NULL, payload TEXT NOT NULL, " +
                    "PRIMARY KEY(conv_id, seq))",
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            db.execSQL("DROP TABLE IF EXISTS messages")
            db.execSQL("DROP TABLE IF EXISTS conversations")
            onCreate(db)
        }
    }
}
