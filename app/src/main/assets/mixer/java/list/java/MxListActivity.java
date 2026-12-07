package __PKG__;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.KeyEvent;
import android.graphics.Paint;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

/** List block (ISHA App Mixer): add items, tap = done ✅, long-press = delete. Saved on the phone. */
public class MxListActivity extends Activity {
    private static final String KEY = "mx_list_items";
    private static final String DONE = "✅ ";
    private final List<String> items = new ArrayList<String>();
    private SharedPreferences prefs;
    private ArrayAdapter<String> adapter;
    private EditText input;
    private TextView count;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.mx_list);
        UiKit.polish(this);
        findViewById(R.id.mx_back).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        input = (EditText) findViewById(R.id.mx_list_input);
        count = (TextView) findViewById(R.id.mx_list_count);
        ListView list = (ListView) findViewById(R.id.mx_list_list);
        list.setEmptyView(findViewById(R.id.mx_list_empty));
        load();
        adapter = new ArrayAdapter<String>(this, R.layout.mx_list_row, R.id.mx_list_row_text, items) {
            @Override public View getView(int pos, View convertView, ViewGroup parent) {
                boolean fresh = convertView == null;
                View row = super.getView(pos, convertView, parent);
                String s = items.get(pos);
                boolean done = s.startsWith(DONE);
                TextView t = (TextView) row.findViewById(R.id.mx_list_row_text);
                t.setText(done ? s.substring(DONE.length()) : s);
                t.setAlpha(done ? 0.55f : 1f);
                t.setPaintFlags(done ? (t.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG) : (t.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG));
                ((TextView) row.findViewById(R.id.mx_list_row_icon)).setText(done ? "✅" : "📌");
                row.findViewById(R.id.mx_list_row_tag).setVisibility(done ? View.VISIBLE : View.GONE);
                if (fresh) UiKit.enter(row, 30L * pos);
                return row;
            }
        };
        list.setAdapter(adapter);
        findViewById(R.id.mx_list_add).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { add(); }
        });
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, KeyEvent e) {
                if (actionId == EditorInfo.IME_ACTION_DONE) { add(); return true; }
                return false;
            }
        });
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> parent, View view, int pos, long id) {
                String s = items.get(pos);
                items.set(pos, s.startsWith(DONE) ? s.substring(DONE.length()) : DONE + s);
                changed();
            }
        });
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(AdapterView<?> parent, View view, final int pos, long id) {
                new AlertDialog.Builder(MxListActivity.this)
                        .setTitle("Delete karein?")
                        .setMessage(items.get(pos))
                        .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) { items.remove(pos); changed(); }
                        })
                        .setNegativeButton("Nahi", null)
                        .show();
                return true;
            }
        });
        updateCount();
    }

    private void add() {
        String t = input.getText().toString().trim();
        if (t.length() == 0) { UiKit.snack(this, "Pehle kuch likho"); return; }
        items.add(0, t);
        input.setText("");
        changed();
    }

    private void changed() {
        adapter.notifyDataSetChanged();
        save();
        updateCount();
    }

    private void updateCount() {
        int done = 0;
        for (String s : items) if (s.startsWith(DONE)) done++;
        count.setText(items.size() + " items · " + done + " done");
    }

    private void load() {
        items.clear();
        try {
            JSONArray a = new JSONArray(prefs.getString(KEY, "[]"));
            for (int i = 0; i < a.length(); i++) items.add(a.getString(i));
        } catch (Exception ignored) { }
    }

    private void save() {
        JSONArray a = new JSONArray();
        for (String s : items) a.put(s);
        prefs.edit().putString(KEY, a.toString()).apply();
    }
}
