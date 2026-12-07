package __PKG__;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.ArrayList;
import java.util.List;

/** Tiny SQLite table: notes(id, text, time). */
public final class SnNotesDb extends SQLiteOpenHelper {
    public SnNotesDb(Context c) { super(c, "sn_notes.db", null, 1); }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE notes(id INTEGER PRIMARY KEY AUTOINCREMENT, text TEXT, time INTEGER)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int o, int n) {
        db.execSQL("DROP TABLE IF EXISTS notes");
        onCreate(db);
    }

    public long add(String text) {
        ContentValues v = new ContentValues();
        v.put("text", text);
        v.put("time", System.currentTimeMillis());
        return getWritableDatabase().insert("notes", null, v);
    }

    public List<String> all() {
        List<String> out = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery("SELECT text FROM notes ORDER BY time DESC", null);
        while (c.moveToNext()) out.add(c.getString(0));
        c.close();
        return out;
    }

    public int deleteByText(String text) {
        return getWritableDatabase().delete("notes", "text = ?", new String[]{text});
    }

    public int count() {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM notes", null);
        int n = c.moveToFirst() ? c.getInt(0) : 0;
        c.close();
        return n;
    }
}
