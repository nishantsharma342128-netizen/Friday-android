package __PKG__;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import java.security.MessageDigest;

/** Login block (ISHA App Mixer): local app lock. First time = set a PIN/password, later = enter it. Only a SHA-256 hash is saved. */
public class MxLoginActivity extends Activity {
    static boolean unlocked = false;
    private static final String KEY = "mx_login_pin";
    private SharedPreferences prefs;
    private EditText pin, pin2;
    private TextView msg;
    private int wrong = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.mx_login);
        UiKit.polish(this);
        pin = (EditText) findViewById(R.id.mx_login_pin);
        pin2 = (EditText) findViewById(R.id.mx_login_pin2);
        msg = (TextView) findViewById(R.id.mx_login_msg);
        final boolean first = prefs.getString(KEY, "").length() == 0;
        msg.setText(first ? "Pehli baar: apna PIN ya password banao (4+ akshar)" : "PIN / password daalo");
        pin2.setVisibility(first ? View.VISIBLE : View.GONE);
        findViewById(R.id.mx_login_go).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { go(first); }
        });
    }

    private void go(boolean first) {
        String p = pin.getText().toString();
        if (first) {
            if (p.length() < 4) { pin.setError("Kam se kam 4 akshar"); return; }
            if (!p.equals(pin2.getText().toString())) { pin2.setError("Dono same nahi hain"); return; }
            prefs.edit().putString(KEY, hash(p)).apply();
            open();
        } else if (hash(p).equals(prefs.getString(KEY, ""))) {
            open();
        } else {
            wrong++;
            pin.setText("");
            msg.setText("❌ Galat PIN (" + wrong + " baar). Dobara try karo");
        }
    }

    private void open() {
        unlocked = true;
        startActivity(new Intent(this, MainActivity.class));
        finish();
    }

    static String hash(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(("mx-" + s).getBytes("UTF-8"));
            StringBuilder b = new StringBuilder();
            for (byte x : d) b.append(String.format("%02x", x));
            return b.toString();
        } catch (Exception e) {
            return s;
        }
    }
}
