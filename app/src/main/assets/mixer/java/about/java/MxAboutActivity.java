package __PKG__;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

/** ℹ️ About: app ka naam, version aur share button. */
public class MxAboutActivity extends Activity {
    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.mx_about);
        UiKit.polish(this);
        findViewById(R.id.mx_back).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        String version = "1.0";
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            if (pi.versionName != null) version = pi.versionName;
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        final String v = version;
        ((TextView) findViewById(R.id.mx_about_version)).setText("Version " + v);
        int opens = prefs.getInt("mx_about_opens", 0) + 1;
        prefs.edit().putInt("mx_about_opens", opens).apply();
        ((TextView) findViewById(R.id.mx_about_device)).setText(Build.MANUFACTURER + " " + Build.MODEL + " · Android " + Build.VERSION.RELEASE
                + "\nYe screen " + opens + " baar khuli");
        findViewById(R.id.mx_about_share).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("text/plain");
                i.putExtra(Intent.EXTRA_SUBJECT, getString(R.string.app_name));
                i.putExtra(Intent.EXTRA_TEXT, "Mera app \"" + getString(R.string.app_name) + "\" (v" + v + ") dekho! ISHA App Mixer (JARVIS) se bana 🧩");
                try {
                    startActivity(Intent.createChooser(i, "App share karo"));
                } catch (ActivityNotFoundException e) {
                    UiKit.snack(MxAboutActivity.this, "Share karne wala app nahi mila");
                }
            }
        });
    }
}
