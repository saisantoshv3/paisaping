package app.paisaping

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** Payments on this phone. Keeps amount, name and source only, never the notification text. */
class Store private constructor(context: Context) : SQLiteOpenHelper(context, "paisaping.db", null, 1) {
    var onChange: (() -> Unit)? = null

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE payments(id INTEGER PRIMARY KEY, paise INTEGER NOT NULL, debit INTEGER NOT NULL," +
                " party TEXT, ref TEXT, time INTEGER NOT NULL, sources TEXT NOT NULL)"
        )
        db.execSQL("CREATE INDEX payments_time ON payments(time)")
        db.execSQL("CREATE TABLE seen(fingerprint TEXT PRIMARY KEY, time INTEGER NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = Unit

    /** True the first time a notification is seen; Android re-delivers them on updates and restarts. */
    @Synchronized
    fun firstSight(fingerprint: String, now: Long): Boolean {
        val db = writableDatabase
        db.delete("seen", "time < ?", arrayOf((now - 30L * 86_400_000).toString()))
        val row = ContentValues().apply { put("fingerprint", fingerprint); put("time", now) }
        return db.insertWithOnConflict("seen", null, row, SQLiteDatabase.CONFLICT_IGNORE) != -1L
    }

    /** Saves a detected payment. False if another app already reported it. */
    @Synchronized
    fun record(p: Payment, source: String): Boolean {
        val dup = Dedup.match(p, source, since(p.time - 86_400_000))
        if (dup == null) {
            insert(p.copy(sources = setOf(source)))
            return true
        }
        val row = ContentValues().apply {
            put("sources", (dup.sources + source).joinToString(","))
            put("party", dup.party ?: p.party)
            put("ref", dup.ref ?: p.ref)
        }
        writableDatabase.update("payments", row, "id=?", arrayOf(dup.id.toString()))
        onChange?.invoke()
        return false
    }

    @Synchronized
    fun insert(p: Payment) {
        val row = ContentValues().apply {
            put("paise", p.paise)
            put("debit", if (p.isDebit) 1 else 0)
            put("party", p.party)
            put("ref", p.ref)
            put("time", p.time)
            put("sources", p.sources.joinToString(","))
        }
        writableDatabase.insertOrThrow("payments", null, row)
        onChange?.invoke()
    }

    @Synchronized
    fun delete(id: Long) {
        writableDatabase.delete("payments", "id=?", arrayOf(id.toString()))
        onChange?.invoke()
    }

    /** Newest first. */
    @Synchronized
    fun since(time: Long): List<Payment> =
        readableDatabase.rawQuery(
            "SELECT id, paise, debit, party, ref, time, sources FROM payments WHERE time >= ? ORDER BY time DESC, id DESC",
            arrayOf(time.toString())
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    Payment(
                        id = c.getLong(0), paise = c.getLong(1), isDebit = c.getInt(2) == 1,
                        party = c.getString(3), ref = c.getString(4), time = c.getLong(5),
                        sources = c.getString(6).split(",").toSet(),
                    )
                )
            }
        }

    companion object {
        @Volatile private var instance: Store? = null
        fun get(context: Context): Store =
            instance ?: synchronized(this) { instance ?: Store(context.applicationContext).also { instance = it } }
    }
}

class Prefs(context: Context) {
    private val p = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
    var speak: Boolean
        get() = p.getBoolean("speak", true)
        set(v) = p.edit().putBoolean("speak", v).apply()
    var extraApps: Set<String>
        get() = p.getStringSet("extraApps", emptySet())!!.toSet()
        set(v) = p.edit().putStringSet("extraApps", v).apply()
}
