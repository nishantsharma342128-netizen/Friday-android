package __PKG__;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Vibrator;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;

public class MainActivity extends Activity {
    private SharedPreferences prefs;
    private TextView value, target;
    private ProgressBar progress;
    private View doneTag;
    private int count;
    private int goal;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        value = (TextView) findViewById(R.id.value);
        target = (TextView) findViewById(R.id.target);
        progress = (ProgressBar) findViewById(R.id.progress);
        doneTag = findViewById(R.id.doneTag);
        count = prefs.getInt("count", 0);
        goal = prefs.getInt("goal", 108);
        findViewById(R.id.value).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { change(1); }
        });
        findViewById(R.id.plus).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { change(1); }
        });
        findViewById(R.id.minus).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { change(-1); }
        });
        findViewById(R.id.reset).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { count = 0; save(); }
        });
        findViewById(R.id.goal).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                int[] goals = {11, 21, 51, 108, 1000};
                int next = goals[0];
                for (int i = 0; i < goals.length; i++) if (goals[i] == goal) next = goals[(i + 1) % goals.length];
                goal = next;
                save();
            }
        });
        findViewById(R.id.theme).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                UiKit.toggleDark(MainActivity.this);
            }
        });
        show();
        UiKit.polish(this);
    }

    private void change(int d) {
        count = Math.max(0, count + d);
        if (d > 0 && count == goal) {
            try { ((Vibrator) getSystemService(VIBRATOR_SERVICE)).vibrate(400); } catch (Exception ignored) { }
            UiKit.snack(this, getString(R.string.goal_done));
        }
        save();
        UiKit.pop(value);
    }

    private void save() {
        prefs.edit().putInt("count", count).putInt("goal", goal).apply();
        show();
    }

    private void show() {
        value.setText(String.valueOf(count));
        target.setText(getString(R.string.goal_fmt, goal, Math.max(0, goal - count)));
        progress.setProgress(goal > 0 ? Math.min(100, count * 100 / goal) : 0);
        doneTag.setVisibility(goal > 0 && count >= goal ? View.VISIBLE : View.GONE);
    }
}
