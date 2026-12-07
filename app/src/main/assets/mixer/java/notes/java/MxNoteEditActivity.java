package __PKG__;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

/** Notes block: the editor (title + body, Save, Delete). */
public class MxNoteEditActivity extends Activity {
    private SharedPreferences prefs;
    private long id;
    private EditText title;
    private EditText body;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.mx_notes_edit);
        UiKit.polish(this);
        findViewById(R.id.mx_back).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        title = (EditText) findViewById(R.id.mx_notes_title);
        body = (EditText) findViewById(R.id.mx_notes_body);
        id = getIntent().getLongExtra("id", 0L);
        JSONObject o = find(load(), id);
        if (o != null) {
            title.setText(o.optString("title"));
            body.setText(o.optString("body"));
        }
        findViewById(R.id.mx_notes_delete).setVisibility(o == null ? View.GONE : View.VISIBLE);
        findViewById(R.id.mx_notes_save).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { save(); }
        });
        findViewById(R.id.mx_notes_delete).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                new AlertDialog.Builder(MxNoteEditActivity.this)
                        .setTitle("Note delete karein?")
                        .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) { delete(); }
                        })
                        .setNegativeButton("Nahi", null)
                        .show();
            }
        });
    }

    private JSONArray load() {
        try { return new JSONArray(prefs.getString(MxNotesActivity.KEY, "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    private JSONObject find(JSONArray a, long id) {
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && o.optLong("id") == id) return o;
        }
        return null;
    }

    private void save() {
        String t = title.getText().toString().trim();
        String b = body.getText().toString();
        if (t.length() == 0 && b.trim().length() == 0) { UiKit.snack(this, "Note khali hai"); return; }
        try {
            JSONArray a = load();
            JSONObject o = find(a, id);
            if (o == null) {
                id = System.currentTimeMillis();
                o = new JSONObject();
                o.put("id", id);
                a.put(o);
            }
            o.put("title", t);
            o.put("body", b);
            o.put("time", System.currentTimeMillis());
            prefs.edit().putString(MxNotesActivity.KEY, a.toString()).apply();
            UiKit.snack(this, "Save ho gaya ✅");
            finish();
        } catch (Exception e) {
            UiKit.snack(this, "Save nahi hua: " + e.getMessage());
        }
    }

    private void delete() {
        JSONArray a = load();
        JSONArray out = new JSONArray();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && o.optLong("id") != id) out.put(o);
        }
        prefs.edit().putString(MxNotesActivity.KEY, out.toString()).apply();
        UiKit.snack(this, "Delete ho gaya");
        finish();
    }
}
