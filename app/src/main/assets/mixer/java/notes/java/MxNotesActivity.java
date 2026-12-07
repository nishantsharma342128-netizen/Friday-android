package __PKG__;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Notes block (ISHA App Mixer): list of notes, tap to edit, "Naya note" to add. Saved on the phone. */
public class MxNotesActivity extends Activity {
    static final String KEY = "mx_notes_all";
    private final List<String> rows = new ArrayList<String>();
    private final List<Long> ids = new ArrayList<Long>();
    private SharedPreferences prefs;
    private ArrayAdapter<String> adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.mx_notes);
        UiKit.polish(this);
        findViewById(R.id.mx_back).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        ListView list = (ListView) findViewById(R.id.mx_notes_list);
        list.setEmptyView(findViewById(R.id.mx_notes_empty));
        adapter = new ArrayAdapter<String>(this, R.layout.mx_notes_row, R.id.mx_notes_row_title, rows) {
            @Override public View getView(int pos, View convertView, ViewGroup parent) {
                boolean fresh = convertView == null;
                View row = super.getView(pos, convertView, parent);
                String[] p = rows.get(pos).split("\n", -1);
                ((TextView) row.findViewById(R.id.mx_notes_row_title)).setText(p[0]);
                TextView b = (TextView) row.findViewById(R.id.mx_notes_row_body);
                b.setText(p.length > 1 ? p[1] : "");
                b.setVisibility(p.length > 1 && p[1].length() > 0 ? View.VISIBLE : View.GONE);
                ((TextView) row.findViewById(R.id.mx_notes_row_time)).setText(p.length > 2 ? "🕒 " + p[2] : "");
                if (fresh) UiKit.enter(row, 30L * pos);
                return row;
            }
        };
        list.setAdapter(adapter);
        findViewById(R.id.mx_notes_new).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startActivity(new Intent(MxNotesActivity.this, MxNoteEditActivity.class)); }
        });
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> parent, View view, int pos, long id) {
                startActivity(new Intent(MxNotesActivity.this, MxNoteEditActivity.class).putExtra("id", ids.get(pos)));
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        rows.clear();
        ids.clear();
        SimpleDateFormat f = new SimpleDateFormat("d MMM, h:mm a", Locale.getDefault());
        try {
            JSONArray a = new JSONArray(prefs.getString(KEY, "[]"));
            for (int i = a.length() - 1; i >= 0; i--) {
                JSONObject o = a.getJSONObject(i);
                String title = o.optString("title");
                String body = o.optString("body");
                if (title.length() == 0) title = body.length() > 0 ? body.split("\n")[0] : "(khali note)";
                String first = body.replace('\n', ' ');
                if (first.length() > 60) first = first.substring(0, 60) + "…";
                rows.add(title + "\n" + first + "\n" + f.format(new Date(o.optLong("time"))));
                ids.add(o.optLong("id"));
            }
        } catch (Exception ignored) { }
        adapter.notifyDataSetChanged();
        ((TextView) findViewById(R.id.mx_notes_count)).setText(rows.size() == 0 ? "Saare notes" : rows.size() + " notes");
    }
}
