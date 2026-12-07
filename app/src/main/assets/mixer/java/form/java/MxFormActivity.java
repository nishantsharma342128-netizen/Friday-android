package __PKG__;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.Patterns;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Form block (ISHA App Mixer): fields with validation, saved entries (long-press = delete). */
public class MxFormActivity extends Activity {
    private static final String KEY = "mx_form_entries";
    private final List<String> rows = new ArrayList<String>();
    private JSONArray entries = new JSONArray();
    private SharedPreferences prefs;
    private ArrayAdapter<String> adapter;
    private EditText name, phone, email, age;
    private TextView count;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.mx_form);
        UiKit.polish(this);
        findViewById(R.id.mx_back).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        name = (EditText) findViewById(R.id.mx_form_name);
        phone = (EditText) findViewById(R.id.mx_form_phone);
        email = (EditText) findViewById(R.id.mx_form_email);
        age = (EditText) findViewById(R.id.mx_form_age);
        count = (TextView) findViewById(R.id.mx_form_count);
        ListView list = (ListView) findViewById(R.id.mx_form_list);
        list.setEmptyView(findViewById(R.id.mx_form_empty));
        adapter = new ArrayAdapter<String>(this, R.layout.mx_form_row, R.id.mx_form_row_title, rows) {
            @Override public View getView(int pos, View convertView, ViewGroup parent) {
                boolean fresh = convertView == null;
                View row = super.getView(pos, convertView, parent);
                JSONObject o = entries.optJSONObject(entries.length() - 1 - pos);
                if (o != null) {
                    String n = o.optString("name");
                    ((TextView) row.findViewById(R.id.mx_form_row_avatar)).setText(n.length() > 0 ? n.substring(0, 1).toUpperCase() : "👤");
                    ((TextView) row.findViewById(R.id.mx_form_row_title)).setText(n);
                    ((TextView) row.findViewById(R.id.mx_form_row_sub)).setText("📞 " + o.optString("phone") + "\n✉️ " + o.optString("email"));
                    ((TextView) row.findViewById(R.id.mx_form_row_age)).setText(o.optInt("age") + " saal");
                }
                if (fresh) UiKit.enter(row, 30L * pos);
                return row;
            }
        };
        list.setAdapter(adapter);
        try { entries = new JSONArray(prefs.getString(KEY, "[]")); } catch (Exception ignored) { }
        refresh();
        findViewById(R.id.mx_form_submit).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { submit(); }
        });
        findViewById(R.id.mx_form_clear).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                new AlertDialog.Builder(MxFormActivity.this).setTitle("Saari entries delete karein?")
                        .setPositiveButton("Haan", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) { entries = new JSONArray(); save(); }
                        }).setNegativeButton("Nahi", null).show();
            }
        });
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(AdapterView<?> parent, View view, int pos, long id) {
                JSONArray out = new JSONArray();
                int real = entries.length() - 1 - pos;
                for (int i = 0; i < entries.length(); i++) if (i != real) out.put(entries.opt(i));
                entries = out;
                save();
                UiKit.snack(MxFormActivity.this, "Entry delete ho gayi");
                return true;
            }
        });
    }

    private void submit() {
        String n = name.getText().toString().trim();
        String p = phone.getText().toString().trim();
        String e = email.getText().toString().trim();
        String a = age.getText().toString().trim();
        boolean ok = true;
        if (n.length() < 2) { name.setError("Naam kam se kam 2 akshar"); ok = false; }
        if (!p.matches("[6-9][0-9]{9}")) { phone.setError("Sahi 10 digit mobile number daalo"); ok = false; }
        if (!Patterns.EMAIL_ADDRESS.matcher(e).matches()) { email.setError("Email sahi nahi hai"); ok = false; }
        int ageN = -1;
        try { ageN = Integer.parseInt(a); } catch (NumberFormatException ignored) { }
        if (ageN < 1 || ageN > 120) { age.setError("Umar 1 se 120 ke beech"); ok = false; }
        if (!ok) return;
        try {
            JSONObject o = new JSONObject();
            o.put("name", n); o.put("phone", p); o.put("email", e); o.put("age", ageN); o.put("time", System.currentTimeMillis());
            entries.put(o);
        } catch (Exception ignored) { }
        save();
        name.setText(""); phone.setText(""); email.setText(""); age.setText("");
        name.requestFocus();
        UiKit.snack(this, "Entry save ho gayi ✅");
    }

    private void save() {
        prefs.edit().putString(KEY, entries.toString()).apply();
        refresh();
    }

    private void refresh() {
        rows.clear();
        for (int i = entries.length() - 1; i >= 0; i--) {
            JSONObject o = entries.optJSONObject(i);
            if (o == null) continue;
            rows.add("👤 " + o.optString("name") + " (" + o.optInt("age") + ")\n📞 " + o.optString("phone") + "  ✉️ " + o.optString("email"));
        }
        adapter.notifyDataSetChanged();
        count.setText(entries.length() + " entries · long-press = delete");
    }
}
