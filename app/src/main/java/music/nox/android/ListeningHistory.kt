package music.nox.android

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.LocalDate
import java.time.ZoneId
import java.time.Instant
import java.io.Writer

internal class ListeningHistory(context: Context) : SQLiteOpenHelper(context, "listening.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE listening(day TEXT, recording TEXT, title TEXT, ms INTEGER NOT NULL, PRIMARY KEY(day,recording))")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun add(recording: String, title: String, duration: Long) {
        val zone = ZoneId.systemDefault()
        val end = System.currentTimeMillis()
        var start = end - duration
        val db = writableDatabase
        db.beginTransaction()
        try {
            while (start < end) {
                val day = Instant.ofEpochMilli(start).atZone(zone).toLocalDate()
                val until = minOf(end, day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
                val key = arrayOf(day.toString(), recording)
                db.execSQL("INSERT OR IGNORE INTO listening VALUES(?,?,?,0)", arrayOf(key[0], key[1], title))
                db.execSQL("UPDATE listening SET ms=ms+? WHERE day=? AND recording=?", arrayOf(until-start, key[0], key[1]))
                start = until
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun summary(days: Int?): String {
        val first = days?.let { LocalDate.now().minusDays(it.toLong() - 1).toString() } ?: ""
        val db = readableDatabase
        val total = db.rawQuery("SELECT SUM(ms),COUNT(DISTINCT recording) FROM listening WHERE day>=?", arrayOf(first)).use {
            it.moveToFirst()
            "${it.getLong(0)/60000} min listened · ${it.getInt(1)} tracks"
        }
        val ranked = mutableListOf<String>()
        db.rawQuery("SELECT title,SUM(ms) FROM listening WHERE day>=? GROUP BY recording ORDER BY SUM(ms) DESC,title LIMIT 20", arrayOf(first)).use {
            while (it.moveToNext()) ranked.add("${it.getString(0)}  ·  ${it.getLong(1)/1000}s")
        }
        return (listOf(total) + ranked).joinToString("\n\n")
    }

    fun recordingTotals(): Map<String, ListeningTotal> = buildMap {
        readableDatabase.rawQuery("SELECT recording, SUM(ms), MAX(day) FROM listening GROUP BY recording", null).use {
            while (it.moveToNext()) put(it.getString(0), ListeningTotal(it.getLong(1), LocalDate.parse(it.getString(2))))
        }
    }

    fun export(writer: Writer) {
        writer.write("Day,Title,Milliseconds\r\n")
        readableDatabase.rawQuery("SELECT day,title,ms FROM listening ORDER BY day,title", null).use {
            while (it.moveToNext()) {
                val title = it.getString(1).replace("\"", "\"\"")
                writer.write("${it.getString(0)},\"$title\",${it.getLong(2)}\r\n")
            }
        }
    }

    fun clear() { writableDatabase.delete("listening", null, null) }
}
