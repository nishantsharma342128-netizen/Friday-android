package __PKG__;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.graphics.Paint;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {
    static class Task {
        String text;
        boolean done;
        Task(String text, boolean done) { this.text = text; this.done = done; }
    }

    private final List<Task> tasks = new ArrayList<Task>();
    private SharedPreferences prefs;
    private TaskAdapter adapter;
    private EditText input;
    private TextView count;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        input = (EditText) findViewById(R.id.input);
        count = (TextView) findViewById(R.id.count);
        ListView list = (ListView) findViewById(R.id.list);
        list.setEmptyView(findViewById(R.id.empty));
        load();
        adapter = new TaskAdapter();
        list.setAdapter(adapter);
        findViewById(R.id.add).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { addTask(); }
        });
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, KeyEvent e) {
                if (actionId == EditorInfo.IME_ACTION_DONE) { addTask(); return true; }
                return false;
            }
        });
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(AdapterView<?> parent, View view, final int position, long id) {
                new AlertDialog.Builder(MainActivity.this)
                        .setMessage(getString(R.string.delete_q))
                        .setPositiveButton(R.string.delete, new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) { tasks.remove(position); changed(); }
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
                return true;
            }
        });
        findViewById(R.id.theme).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { UiKit.toggleDark(MainActivity.this); }
        });
        findViewById(R.id.clearDone).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                for (int i = tasks.size() - 1; i >= 0; i--) if (tasks.get(i).done) tasks.remove(i);
                changed();
            }
        });
        updateCount();
        UiKit.polish(this);
    }

    private void addTask() {
        String t = input.getText().toString().trim();
        if (t.length() == 0) { UiKit.snack(this, getString(R.string.empty_task)); return; }
        tasks.add(0, new Task(t, false));
        input.setText("");
        changed();
        UiKit.snack(this, getString(R.string.added));
    }

    private void changed() { save(); adapter.notifyDataSetChanged(); updateCount(); }

    private void updateCount() {
        int left = 0;
        for (Task t : tasks) if (!t.done) left++;
        count.setText(getString(R.string.left_fmt, left, tasks.size()));
        ProgressBar bar = (ProgressBar) findViewById(R.id.progress);
        bar.setProgress(tasks.isEmpty() ? 0 : (tasks.size() - left) * 100 / tasks.size());
    }

    private void load() {
        tasks.clear();
        try {
            JSONArray a = new JSONArray(prefs.getString("tasks", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                tasks.add(new Task(o.optString("t"), o.optBoolean("d")));
            }
        } catch (Exception ignored) { }
    }

    private void save() {
        JSONArray a = new JSONArray();
        try {
            for (Task t : tasks) a.put(new JSONObject().put("t", t.text).put("d", t.done));
        } catch (Exception ignored) { }
        prefs.edit().putString("tasks", a.toString()).apply();
    }

    class TaskAdapter extends BaseAdapter {
        @Override public int getCount() { return tasks.size(); }
        @Override public Object getItem(int i) { return tasks.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public View getView(final int i, View view, ViewGroup parent) {
            if (view == null) view = LayoutInflater.from(MainActivity.this).inflate(R.layout.item_task, parent, false);
            final Task t = tasks.get(i);
            CheckBox box = (CheckBox) view.findViewById(R.id.done);
            TextView text = (TextView) view.findViewById(R.id.text);
            box.setOnCheckedChangeListener(null);
            box.setChecked(t.done);
            text.setText(t.text);
            text.setPaintFlags(t.done ? text.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG : text.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG);
            text.setAlpha(t.done ? 0.45f : 1f);
            view.findViewById(R.id.tag).setVisibility(t.done ? View.VISIBLE : View.GONE);
            if (view.getTag() == null) { view.setTag("in"); UiKit.enter(view, 30L * i); }
            box.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(CompoundButton b, boolean checked) { t.done = checked; changed(); }
            });
            return view;
        }
    }
}
