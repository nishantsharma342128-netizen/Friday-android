package __PKG__;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Map;

/** Settings block (ISHA App Mixer): dark mode for the whole app, font size, vibration, clear data. */
public class MxSettingsActivity extends Activity {
    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.mx_settings);
        UiKit.polish(this);
        findViewById(R.id.mx_back).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        Switch dark = (Switch) findViewById(R.id.mx_settings_dark);
        Switch big = (Switch) findViewById(R.id.mx_settings_big);
        Switch vibe = (Switch) findViewById(R.id.mx_settings_vibe);
        dark.setChecked(UiKit.isDark(this));
        big.setChecked(prefs.getBoolean("mx_settings_big", false));
        vibe.setChecked(prefs.getBoolean("mx_settings_vibe", true));
        applyFont();
        dark.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean on) {
                prefs.edit().putBoolean("dark", on).apply();
                recreate();
            }
        });
        big.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean on) { prefs.edit().putBoolean("mx_settings_big", on).apply(); applyFont(); }
        });
        vibe.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean on) { prefs.edit().putBoolean("mx_settings_vibe", on).apply(); }
        });
        findViewById(R.id.mx_settings_clear).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                new AlertDialog.Builder(MxSettingsActivity.this).setTitle("Sab data clear karein?")
                        .setMessage("List, notes, form entries, scores… sab hat jayega. (Dark mode aur PIN rahenge)")
                        .setPositiveButton("Clear", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) { clearAll(); }
                        }).setNegativeButton("Nahi", null).show();
            }
        });
        String version = "1.0";
        try { version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) { }
        if (version == null) version = "1.0";
        ((TextView) findViewById(R.id.mx_settings_info)).setText("Version " + version + " · Android " + Build.VERSION.RELEASE + "\nISHA App Mixer (JARVIS) se bana");
    }

    private void applyFont() {
        float s = prefs.getBoolean("mx_settings_big", false) ? 21f : 17f;
        ((Switch) findViewById(R.id.mx_settings_dark)).setTextSize(s);
        ((Switch) findViewById(R.id.mx_settings_big)).setTextSize(s);
        ((Switch) findViewById(R.id.mx_settings_vibe)).setTextSize(s);
    }

    private void clearAll() {
        SharedPreferences.Editor e = prefs.edit();
        for (Map.Entry<String, ?> en : prefs.getAll().entrySet()) {
            String k = en.getKey();
            if (!k.equals("dark") && !k.equals("mx_login_pin")) e.remove(k);
        }
        e.apply();
        UiKit.snack(this, "Data clear ho gaya ✅");
    }
}
