package __PKG__;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

/** 📤 Share: koi bhi text WhatsApp ya kisi bhi app pe bhejo. */
public class MxShareActivity extends Activity {
    private SharedPreferences prefs;
    private EditText text;
    private TextView info;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.mx_share);
        UiKit.polish(this);
        findViewById(R.id.mx_back).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        text = (EditText) findViewById(R.id.mx_share_text);
        info = (TextView) findViewById(R.id.mx_share_info);
        text.setText(prefs.getString("mx_share_draft", ""));
        findViewById(R.id.mx_share_send).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { share(false); }
        });
        findViewById(R.id.mx_share_wa).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { share(true); }
        });
        int[] chips = {R.id.mx_share_chip1, R.id.mx_share_chip2, R.id.mx_share_chip3, R.id.mx_share_chip4};
        for (int id : chips) {
            findViewById(id).setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    text.setText(((TextView) v).getText());
                    text.setSelection(text.getText().length());
                    UiKit.pop(v);
                }
            });
        }
        showCount();
    }

    private void share(boolean whatsapp) {
        String s = text.getText().toString().trim();
        if (s.length() == 0) {
            UiKit.snack(this, "Pehle kuch likho ✍️");
            return;
        }
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT, s);
        prefs.edit().putInt("mx_share_count", prefs.getInt("mx_share_count", 0) + 1).apply();
        showCount();
        if (whatsapp) {
            Intent wa = new Intent(send);
            wa.setPackage("com.whatsapp");
            try {
                startActivity(wa);
                return;
            } catch (ActivityNotFoundException e) {
                UiKit.snack(this, "WhatsApp nahi mila — dusra app chuno");
            }
        }
        try {
            startActivity(Intent.createChooser(send, "Kahan share karna hai?"));
        } catch (ActivityNotFoundException e) {
            UiKit.snack(this, "Share karne wala koi app nahi mila");
        }
    }

    private void showCount() {
        int n = prefs.getInt("mx_share_count", 0);
        info.setText(n == 0 ? "Likho aur share karo — WhatsApp, Telegram, Gmail kuch bhi" : "Ab tak " + n + " baar share kiya");
    }

    @Override
    protected void onPause() {
        super.onPause();
        prefs.edit().putString("mx_share_draft", text.getText().toString()).apply();
    }
}
