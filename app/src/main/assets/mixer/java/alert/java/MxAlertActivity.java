package __PKG__;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

/** 🔔 Alert: phone vibrate karo aur apni notification bhejo. */
public class MxAlertActivity extends Activity {
    private static final String CHANNEL = "mx_alert";
    private static final String PERM = "android.permission.POST_NOTIFICATIONS";
    private static final int REQ_NOTIF = 5801;
    private SharedPreferences prefs;
    private EditText title, text;
    private TextView info;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.mx_alert);
        UiKit.polish(this);
        findViewById(R.id.mx_back).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        title = (EditText) findViewById(R.id.mx_alert_title);
        text = (EditText) findViewById(R.id.mx_alert_text);
        info = (TextView) findViewById(R.id.mx_alert_info);
        title.setText(prefs.getString("mx_alert_title", ""));
        text.setText(prefs.getString("mx_alert_text", ""));
        findViewById(R.id.mx_alert_vibrate).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { vibrate(); }
        });
        findViewById(R.id.mx_alert_notify).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { askAndNotify(); }
        });
        info.setText("Ab tak " + prefs.getInt("mx_alert_count", 0) + " notification bheji");
        TextWatcher w = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { preview(); }
        };
        title.addTextChangedListener(w);
        text.addTextChangedListener(w);
        preview();
    }

    private void preview() {
        String t = title.getText().toString().trim();
        String m = text.getText().toString().trim();
        ((TextView) findViewById(R.id.mx_alert_preview_title)).setText(t.length() == 0 ? getString(R.string.app_name) : t);
        ((TextView) findViewById(R.id.mx_alert_preview_text)).setText(m.length() == 0 ? "Ye notification ISHA App Mixer app se aayi 🔔" : m);
    }

    private void vibrate() {
        Vibrator vib = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
        if (vib == null || !vib.hasVibrator()) {
            UiKit.snack(this, "Is phone mein vibration nahi hai");
            return;
        }
        long[] pattern = {0, 300, 150, 300};
        if (Build.VERSION.SDK_INT >= 26) vib.vibrate(VibrationEffect.createWaveform(pattern, -1));
        else vib.vibrate(pattern, -1);
    }

    private void askAndNotify() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(PERM) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{PERM}, REQ_NOTIF);
            return;
        }
        notifyNow();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_NOTIF) return;
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) notifyNow();
        else UiKit.snack(this, "Notification ki permission nahi mili — Settings se allow karo");
    }

    private void notifyNow() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        String t = title.getText().toString().trim();
        String m = text.getText().toString().trim();
        if (t.length() == 0) t = getString(R.string.app_name);
        if (m.length() == 0) m = "Ye notification ISHA App Mixer app se aayi 🔔";
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Alerts", NotificationManager.IMPORTANCE_DEFAULT);
            ch.setDescription("App ki notifications");
            nm.createNotificationChannel(ch);
            b = new Notification.Builder(this, CHANNEL);
        } else {
            b = new Notification.Builder(this);
        }
        Intent open = new Intent(this, MxAlertActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        b.setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(t)
                .setContentText(m)
                .setStyle(new Notification.BigTextStyle().bigText(m))
                .setContentIntent(pi)
                .setAutoCancel(true);
        int count = prefs.getInt("mx_alert_count", 0) + 1;
        nm.notify(5800 + (count % 50), b.build());
        prefs.edit().putInt("mx_alert_count", count).apply();
        info.setText("Notification bhej di ✅ (ab tak " + count + ")");
        UiKit.pop(info);
    }

    @Override
    protected void onPause() {
        super.onPause();
        prefs.edit().putString("mx_alert_title", title.getText().toString())
                .putString("mx_alert_text", text.getText().toString()).apply();
    }
}
