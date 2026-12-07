package __PKG__;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import java.io.InputStream;
import java.util.Locale;

/** 🖼️ Gallery: phone se photo chuno, bina crash ke dikhao (bade photo chhote karke). */
public class MxPickerActivity extends Activity {
    private static final int REQ_PICK = 5201;
    private static final int MAX_SIDE = 1600;
    private SharedPreferences prefs;
    private ImageView img;
    private TextView info;
    private final Handler main = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.mx_picker);
        UiKit.polish(this);
        findViewById(R.id.mx_back).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        img = (ImageView) findViewById(R.id.mx_picker_img);
        info = (TextView) findViewById(R.id.mx_picker_info);
        findViewById(R.id.mx_picker_pick).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pick(); }
        });
        String last = prefs.getString("mx_picker_last", "");
        if (last.length() > 0) info.setText("Pichhli baar chuni: " + last);
    }

    private void pick() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(i, REQ_PICK);
        } catch (ActivityNotFoundException e) {
            UiKit.snack(this, "Gallery app nahi mila");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        info.setText("Photo khul rahi hai…");
        new Thread(new Runnable() {
            @Override public void run() {
                final String meta = describe(uri);
                final Bitmap bmp = decode(uri);
                main.post(new Runnable() {
                    @Override public void run() {
                        if (isFinishing()) return;
                        if (bmp == null) {
                            info.setText("Ye photo khul nahi payi 😕");
                            return;
                        }
                        img.setImageBitmap(bmp);
                        findViewById(R.id.mx_picker_empty).setVisibility(View.GONE);
                        UiKit.pop(img);
                        info.setText(meta + " · dikha rahe " + bmp.getWidth() + "×" + bmp.getHeight());
                        prefs.edit().putString("mx_picker_last", meta).apply();
                    }
                });
            }
        }).start();
    }

    private String describe(Uri uri) {
        String name = uri.getLastPathSegment();
        long size = -1;
        Cursor c = null;
        try {
            c = getContentResolver().query(uri, null, null, null, null);
            if (c != null && c.moveToFirst()) {
                int ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int si = c.getColumnIndex(OpenableColumns.SIZE);
                if (ni >= 0 && !c.isNull(ni)) name = c.getString(ni);
                if (si >= 0 && !c.isNull(si)) size = c.getLong(si);
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        if (name == null) name = "photo";
        return size >= 0 ? name + " (" + human(size) + ")" : name;
    }

    private static String human(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return String.format(Locale.US, "%.1f KB", b / 1024.0);
        return String.format(Locale.US, "%.1f MB", b / (1024.0 * 1024.0));
    }

    private Bitmap decode(Uri uri) {
        InputStream in = null;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            in = getContentResolver().openInputStream(uri);
            BitmapFactory.decodeStream(in, null, o);
            if (in != null) in.close();
            int sample = 1;
            while (o.outWidth / (sample * 2) >= MAX_SIDE || o.outHeight / (sample * 2) >= MAX_SIDE) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            in = getContentResolver().openInputStream(uri);
            return BitmapFactory.decodeStream(in, null, o2);
        } catch (Exception e) {
            return null;
        } catch (OutOfMemoryError e) {
            return null;
        } finally {
            try { if (in != null) in.close(); } catch (Exception ignored) { }
        }
    }
}
