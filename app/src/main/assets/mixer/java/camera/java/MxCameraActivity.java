package __PKG__;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

/** 📸 Camera: phone ke camera app se photo lo aur yahin dekho. */
public class MxCameraActivity extends Activity {
    private static final int REQ_PHOTO = 5101;
    private SharedPreferences prefs;
    private ImageView img;
    private TextView info;
    private Button take;
    private Button again;
    private Bitmap photo;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.mx_camera);
        UiKit.polish(this);
        findViewById(R.id.mx_back).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        img = (ImageView) findViewById(R.id.mx_camera_img);
        info = (TextView) findViewById(R.id.mx_camera_info);
        take = (Button) findViewById(R.id.mx_camera_take);
        again = (Button) findViewById(R.id.mx_camera_again);
        View.OnClickListener shoot = new View.OnClickListener() {
            @Override public void onClick(View v) { openCamera(); }
        };
        take.setOnClickListener(shoot);
        again.setOnClickListener(shoot);
        if (savedInstanceState != null) photo = (Bitmap) savedInstanceState.getParcelable("mx_camera_photo");
        show();
    }

    private void openCamera() {
        Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
        try {
            startActivityForResult(i, REQ_PHOTO);
        } catch (ActivityNotFoundException e) {
            UiKit.snack(this, "Is phone mein camera app nahi mila");
        } catch (SecurityException e) {
            UiKit.snack(this, "Camera khul nahi paya");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PHOTO) return;
        if (resultCode == RESULT_OK && data != null && data.getExtras() != null) {
            Object o = data.getExtras().get("data");
            if (o instanceof Bitmap) {
                photo = (Bitmap) o;
                prefs.edit().putInt("mx_camera_count", prefs.getInt("mx_camera_count", 0) + 1).apply();
                UiKit.snack(this, "Photo aa gayi ✅");
            }
        } else if (resultCode == RESULT_CANCELED) {
            UiKit.snack(this, "Photo nahi li");
        }
        show();
    }

    private void show() {
        int count = prefs.getInt("mx_camera_count", 0);
        if (photo != null) {
            img.setImageBitmap(photo);
            findViewById(R.id.mx_camera_empty).setVisibility(View.GONE);
            info.setText("Photo " + photo.getWidth() + "×" + photo.getHeight() + " · ab tak " + count + " photo li");
            take.setVisibility(View.GONE);
            again.setVisibility(View.VISIBLE);
        } else {
            img.setImageDrawable(null);
            findViewById(R.id.mx_camera_empty).setVisibility(View.VISIBLE);
            info.setText(count == 0 ? "Abhi koi photo nahi — neeche button dabao" : "Ab tak " + count + " photo li · nayi lo");
            take.setVisibility(View.VISIBLE);
            again.setVisibility(View.GONE);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (photo != null) outState.putParcelable("mx_camera_photo", photo);
    }
}
