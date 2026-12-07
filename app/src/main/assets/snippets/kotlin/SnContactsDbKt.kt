package __PKG__

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** contacts(id, name, phone) table. */
class SnContactsDbKt(c: Context) : SQLiteOpenHelper(c, "sn_contacts.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE contacts(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, phone TEXT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldV: Int, newV: Int) {
        db.execSQL("DROP TABLE IF EXISTS contacts")
        onCreate(db)
    }

    fun add(name: String, phone: String): Long {
        val v = ContentValues()
        v.put("name", name)
        v.put("phone", phone)
        return writableDatabase.insert("contacts", null, v)
    }

    fun search(q: String = ""): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        readableDatabase.rawQuery(
            "SELECT name, phone FROM contacts WHERE name LIKE ? ORDER BY name", arrayOf("%$q%")
        ).use { cur -> while (cur.moveToNext()) out.add(cur.getString(0) to cur.getString(1)) }
        return out
    }

    fun delete(name: String) = writableDatabase.delete("contacts", "name = ?", arrayOf(name))
}
