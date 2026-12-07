package __PKG__;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

public class MainActivity extends Activity {
    private static final int REQ_PHOTO = 1, REQ_VIDEO = 2;
    private SharedPreferences prefs;
    private ImageView photo;
    private TextView info;
    private Uri lastUri;
    private int filter = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        photo = (ImageView) findViewById(R.id.photo);
        info = (TextView) findViewById(R.id.info);
        if (savedInstanceState != null && savedInstanceState.getString("uri") != null) {
            lastUri = Uri.parse(savedInstanceState.getString("uri"));
            photo.setImageURI(lastUri);
            showPhoto();
        }
        findViewById(R.id.shoot).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { capture(MediaStore.ACTION_IMAGE_CAPTURE, REQ_PHOTO); }
        });
        findViewById(R.id.video).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { capture(MediaStore.ACTION_VIDEO_CAPTURE, REQ_VIDEO); }
        });
        findViewById(R.id.filter).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { filter = (filter + 1) % 4; applyFilter(); UiKit.pop(v); }
        });
        findViewById(R.id.share).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (lastUri == null) { UiKit.snack(MainActivity.this, getString(R.string.nothing)); return; }
                Intent s = new Intent(Intent.ACTION_SEND);
                s.setType(getContentResolver().getType(lastUri));
                s.putExtra(Intent.EXTRA_STREAM, lastUri);
                s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(s, getString(R.string.share_title)));
            }
        });
        findViewById(R.id.theme).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { UiKit.toggleDark(MainActivity.this); }
        });
        applyFilter();
        UiKit.polish(this);
    }

    private void showPhoto() {
        findViewById(R.id.placeholder).setVisibility(View.GONE);
        UiKit.enter(photo, 0);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (lastUri != null) out.putString("uri", lastUri.toString());
    }

    private void capture(String action, int req) {
        Intent i = new Intent(action);
        Uri target = null;
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            String name = (req == REQ_PHOTO ? "IMG_" : "VID_") + System.currentTimeMillis();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            v.put(MediaStore.MediaColumns.MIME_TYPE, req == REQ_PHOTO ? "image/jpeg" : "video/mp4");
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, (req == REQ_PHOTO ? "Pictures/" : "Movies/") + getString(R.string.app_name));
            target = getContentResolver().insert(req == REQ_PHOTO ? MediaStore.Images.Media.EXTERNAL_CONTENT_URI : MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
            if (target != null) {
                i.putExtra(MediaStore.EXTRA_OUTPUT, target);
                i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            }
        }
        pending = target;
        try { startActivityForResult(i, req); }
        catch (Exception e) { UiKit.snack(this, getString(R.string.no_camera)); }
    }

    private Uri pending;

    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (result != RESULT_OK) {
            if (pending != null) { try { getContentResolver().delete(pending, null, null); } catch (Exception ignored) { } }
            pending = null;
            return;
        }
        if (req == REQ_PHOTO) {
            if (pending != null) { lastUri = pending; photo.setImageURI(null); photo.setImageURI(lastUri); }
            else if (data != null && data.getExtras() != null) { photo.setImageBitmap((Bitmap) data.getExtras().get("data")); }
            info.setText(R.string.saved_photo);
            showPhoto();
            UiKit.snack(this, getString(R.string.saved_photo));
        } else {
            lastUri = pending != null ? pending : (data != null ? data.getData() : null);
            info.setText(R.string.saved_video);
            UiKit.snack(this, getString(R.string.saved_video));
        }
        pending = null;
        applyFilter();
    }

    private void applyFilter() {
        ColorMatrix m = new ColorMatrix();
        String name;
        if (filter == 1) { m.setSaturation(0f); name = "B&W"; }
        else if (filter == 2) {
            m.setSaturation(0f);
            ColorMatrix sepia = new ColorMatrix();
            sepia.setScale(1f, 0.95f, 0.82f, 1f);
            m.postConcat(sepia);
            name = "Sepia";
        } else if (filter == 3) {
            m.set(new float[]{-1, 0, 0, 0, 255, 0, -1, 0, 0, 255, 0, 0, -1, 0, 255, 0, 0, 0, 1, 0});
            name = "Negative";
        } else name = "Normal";
        photo.setColorFilter(new ColorMatrixColorFilter(m));
        ((TextView) findViewById(R.id.filter)).setText(getString(R.string.filter_fmt, name));
    }
}
