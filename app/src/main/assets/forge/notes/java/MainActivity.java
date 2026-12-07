package __PKG__;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MainActivity extends Activity {
    private final List<JSONObject> all = new ArrayList<JSONObject>();
    private final List<JSONObject> shown = new ArrayList<JSONObject>();
    private final Set<Long> animated = new HashSet<Long>();
    private NoteAdapter adapter;
    private SharedPreferences prefs;
    private EditText search;
    private TextView count;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        ListView list = (ListView) findViewById(R.id.list);
        list.setEmptyView(findViewById(R.id.empty));
        search = (EditText) findViewById(R.id.search);
        count = (TextView) findViewById(R.id.count);
        adapter = new NoteAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                Intent i = new Intent(MainActivity.this, NoteActivity.class);
                i.putExtra("id", shown.get(pos).optLong("id"));
                startActivity(i);
            }
        });
        findViewById(R.id.add).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startActivity(new Intent(MainActivity.this, NoteActivity.class)); }
        });
        findViewById(R.id.theme).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { UiKit.toggleDark(MainActivity.this); }
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { filter(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        UiKit.polish(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        all.clear();
        all.addAll(NoteStore.load(this));
        filter();
    }

    private void filter() {
        String q = search.getText().toString().trim().toLowerCase();
        shown.clear();
        for (JSONObject n : all) {
            String t = n.optString("title");
            String b = n.optString("body");
            if (q.length() == 0 || t.toLowerCase().contains(q) || b.toLowerCase().contains(q)) shown.add(n);
        }
        int n = all.size();
        count.setText(n == 0 ? getString(R.string.count_zero) : n == 1 ? getString(R.string.count_one) : getString(R.string.count_fmt, n));
        adapter.notifyDataSetChanged();
    }

    static long timeOf(JSONObject n) {
        long t = n.optLong("at", 0L);
        if (t == 0L) t = n.optLong("time", 0L);
        if (t == 0L) t = n.optLong("id", 0L);
        return t;
    }

    String ago(long t) {
        if (t <= 0L) return "";
        long d = Math.max(0L, System.currentTimeMillis() - t) / 60000L;
        if (d < 1) return getString(R.string.just_now);
        if (d < 60) return getString(R.string.min_ago, (int) d);
        if (d < 60 * 24) return getString(R.string.hr_ago, (int) (d / 60));
        long days = d / (60 * 24);
        if (days == 1) return getString(R.string.yesterday);
        return getString(R.string.days_ago, (int) days);
    }

    static String initial(String title) {
        String t = title.trim();
        if (t.length() == 0) return "📝";
        int cp = t.codePointAt(0);
        return new String(Character.toChars(Character.toUpperCase(cp)));
    }

    class NoteAdapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int p) { return shown.get(p); }
        @Override public long getItemId(int p) { return shown.get(p).optLong("id"); }

        @Override public View getView(int pos, View v, ViewGroup parent) {
            if (v == null) v = LayoutInflater.from(MainActivity.this).inflate(R.layout.item_note, parent, false);
            JSONObject n = shown.get(pos);
            String t = n.optString("title");
            String b = n.optString("body").trim().replace('\n', ' ');
            ((TextView) v.findViewById(R.id.avatar)).setText(initial(t));
            ((TextView) v.findViewById(R.id.itemTitle)).setText(t.length() == 0 ? getString(R.string.untitled) : t);
            ((TextView) v.findViewById(R.id.preview)).setText(b.length() == 0 ? getString(R.string.no_body) : b);
            ((TextView) v.findViewById(R.id.time)).setText(ago(timeOf(n)));
            Long key = Long.valueOf(n.optLong("id"));
            if (!animated.contains(key)) { animated.add(key); UiKit.enter(v, 40L * pos); }
            return v;
        }
    }
}
