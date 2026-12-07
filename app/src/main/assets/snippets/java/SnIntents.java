package __PKG__;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

/** Common external-app intents (no permission needed: dial opens dialer, does not call). */
public final class SnIntents {
    private SnIntents() {}

    private static void go(Context c, Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { c.startActivity(i); }
        catch (ActivityNotFoundException e) { Toast.makeText(c, "Koi app nahi mila", Toast.LENGTH_SHORT).show(); }
    }

    public static void openUrl(Context c, String url) { go(c, new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }

    public static void dial(Context c, String number) { go(c, new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + number))); }

    public static void maps(Context c, String place) {
        go(c, new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(place))));
    }

    public static void email(Context c, String to, String subject, String body) {
        Intent i = new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + to));
        i.putExtra(Intent.EXTRA_SUBJECT, subject);
        i.putExtra(Intent.EXTRA_TEXT, body);
        go(c, i);
    }

    public static void sms(Context c, String number, String body) {
        Intent i = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + number));
        i.putExtra("sms_body", body);
        go(c, i);
    }

    public static void appSettings(Context c) {
        go(c, new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + c.getPackageName())));
    }
}
