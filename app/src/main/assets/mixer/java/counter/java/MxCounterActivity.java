package __PKG__;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

/** Counter / tasbih block (ISHA App Mixer): +1 / −1, goal with progress + vibration, saved. */
public class MxCounterActivity extends Activity {
    private static final int[] GOALS = {33, 99, 100, 108, 1000};
    private SharedPreferences prefs;
    private int count, goal;
    private TextView num, goalTxt;
    private ProgressBar progress;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.mx_counter);
        UiKit.polish(this);
        findViewById(R.id.mx_back).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        num = (TextView) findViewById(R.id.mx_counter_num);
        goalTxt = (TextView) findViewById(R.id.mx_counter_goal_txt);
        progress = (ProgressBar) findViewById(R.id.mx_counter_progress);
        count = prefs.getInt("mx_counter_count", 0);
        goal = prefs.getInt("mx_counter_goal", 33);
        findViewById(R.id.mx_counter_plus).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                count++;
                if (count == goal) { buzz(500); UiKit.snack(MxCounterActivity.this, "🎉 Goal " + goal + " poora!"); }
                else buzz(15);
                update();
            }
        });
        findViewById(R.id.mx_counter_minus).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (count > 0) count--; update(); }
        });
        findViewById(R.id.mx_counter_reset).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                new AlertDialog.Builder(MxCounterActivity.this).setTitle("Counter 0 karein?")
                        .setPositiveButton("Haan", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) { count = 0; update(); }
                        }).setNegativeButton("Nahi", null).show();
            }
        });
        findViewById(R.id.mx_counter_goal).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final String[] names = new String[GOALS.length];
                for (int i = 0; i < GOALS.length; i++) names[i] = String.valueOf(GOALS[i]);
                new AlertDialog.Builder(MxCounterActivity.this).setTitle("Goal chuno")
                        .setItems(names, new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int which) { goal = GOALS[which]; update(); }
                        }).show();
            }
        });
        update();
    }

    private void update() {
        num.setText(String.valueOf(count));
        UiKit.pop(num);
        goalTxt.setText("Goal: " + goal + " · baaki " + Math.max(0, goal - count));
        progress.setProgress(Math.min(100, count * 100 / Math.max(1, goal)));
        prefs.edit().putInt("mx_counter_count", count).putInt("mx_counter_goal", goal).apply();
    }

    @SuppressWarnings("deprecation")
    private void buzz(long ms) {
        Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
        if (v == null || !v.hasVibrator()) return;
        if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
        else v.vibrate(ms);
    }
}
