package __PKG__;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.provider.MediaStore;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.VideoView;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Trims a video WITHOUT re-encoding (fast, no quality loss): MediaExtractor → MediaMuxer, cut starts at the nearest key frame. */
public class MainActivity extends Activity {
    private static final int REQ_PICK = 3;
    private SharedPreferences prefs;
    private VideoView video;
    private SeekBar start, end;
    private TextView range, status;
    private ProgressBar busy;
    private Button trim;
    private Uri source;
    private long durationMs = 0;
    private final Handler handler = new Handler();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        video = (VideoView) findViewById(R.id.video);
        start = (SeekBar) findViewById(R.id.start);
        end = (SeekBar) findViewById(R.id.end);
        range = (TextView) findViewById(R.id.range);
        status = (TextView) findViewById(R.id.status);
        busy = (ProgressBar) findViewById(R.id.busy);
        trim = (Button) findViewById(R.id.trim);
        findViewById(R.id.pick).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.setType("video/*");
                startActivityForResult(Intent.createChooser(i, getString(R.string.pick)), REQ_PICK);
            }
        });
        SeekBar.OnSeekBarChangeListener l = new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (s == start && p >= end.getProgress()) start.setProgress(Math.max(0, end.getProgress() - 1));
                if (s == end && p <= start.getProgress()) end.setProgress(Math.min(end.getMax(), start.getProgress() + 1));
                if (user) video.seekTo(s.getProgress() * 100);
                showRange();
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        };
        start.setOnSeekBarChangeListener(l);
        end.setOnSeekBarChangeListener(l);
        findViewById(R.id.preview).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (source == null) return;
                video.seekTo(start.getProgress() * 100);
                video.start();
                handler.removeCallbacksAndMessages(null);
                handler.postDelayed(new Runnable() {
                    @Override public void run() { video.pause(); }
                }, (end.getProgress() - start.getProgress()) * 100L);
            }
        });
        trim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { doTrim(); }
        });
        findViewById(R.id.theme).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { UiKit.toggleDark(MainActivity.this); }
        });
        trim.setEnabled(false);
        trim.setAlpha(0.5f);
        showRange();
        UiKit.polish(this);
    }

    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req != REQ_PICK || result != RESULT_OK || data == null || data.getData() == null) return;
        source = data.getData();
        try {
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            r.setDataSource(this, source);
            durationMs = Long.parseLong(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            r.release();
        } catch (Exception e) { durationMs = 0; }
        int steps = (int) Math.max(1, durationMs / 100);
        start.setMax(steps); end.setMax(steps);
        start.setProgress(0); end.setProgress(steps);
        video.setVideoURI(source);
        video.seekTo(1);
        trim.setEnabled(durationMs > 0);
        trim.setAlpha(durationMs > 0 ? 1f : 0.5f);
        findViewById(R.id.placeholder).setVisibility(View.GONE);
        status.setText(getString(R.string.loaded_fmt, fmt(durationMs)));
        showRange();
    }

    private void showRange() {
        long a = start.getProgress() * 100L, b = end.getProgress() * 100L;
        range.setText(getString(R.string.range_fmt, fmt(a), fmt(b), fmt(b - a)));
        UiKit.pop(range);
    }

    static String fmt(long ms) {
        long s = ms / 1000;
        return String.format(Locale.US, "%d:%02d.%d", s / 60, s % 60, (ms % 1000) / 100);
    }

    private void doTrim() {
        if (source == null) return;
        final long a = start.getProgress() * 100_000L, b = end.getProgress() * 100_000L;   // microseconds
        busy.setVisibility(View.VISIBLE);
        trim.setEnabled(false);
        status.setText(R.string.working);
        new Thread(new Runnable() {
            @Override public void run() {
                String msg;
                try {
                    File out = new File(getExternalFilesDir(null), "trim_" + System.currentTimeMillis() + ".mp4");
                    cut(source, out, a, b);
                    msg = publish(out);
                } catch (Exception e) {
                    msg = getString(R.string.failed) + " " + e.getMessage();
                }
                final String done = msg;
                runOnUiThread(new Runnable() {
                    @Override public void run() { busy.setVisibility(View.GONE); trim.setEnabled(true); status.setText(done); UiKit.snack(MainActivity.this, done); }
                });
            }
        }).start();
    }

    private void cut(Uri in, File out, long startUs, long endUs) throws Exception {
        MediaExtractor ex = new MediaExtractor();
        ex.setDataSource(this, in, null);
        MediaMuxer mux = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        Map<Integer, Integer> map = new HashMap<Integer, Integer>();
        int maxSize = 1024 * 1024;
        for (int i = 0; i < ex.getTrackCount(); i++) {
            MediaFormat f = ex.getTrackFormat(i);
            String mime = f.getString(MediaFormat.KEY_MIME);
            if (mime == null || !(mime.startsWith("video/") || mime.startsWith("audio/"))) continue;
            ex.selectTrack(i);
            map.put(i, mux.addTrack(f));
            if (f.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) maxSize = Math.max(maxSize, f.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE));
        }
        try {
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            r.setDataSource(this, in);
            String rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            r.release();
            if (rot != null) mux.setOrientationHint(Integer.parseInt(rot));
        } catch (Exception ignored) { }
        mux.start();
        ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
        ByteBuffer buf = ByteBuffer.allocate(maxSize);
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        long first = -1;
        while (true) {
            int track = ex.getSampleTrackIndex();
            if (track < 0) break;
            long t = ex.getSampleTime();
            if (t > endUs) break;
            info.offset = 0;
            info.size = ex.readSampleData(buf, 0);
            if (info.size < 0) break;
            if (first < 0) first = t;
            info.presentationTimeUs = Math.max(0, t - first);
            info.flags = (ex.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0 ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
            Integer outTrack = map.get(track);
            if (outTrack != null) mux.writeSampleData(outTrack, buf, info);
            ex.advance();
        }
        mux.stop();
        mux.release();
        ex.release();
    }

    /** Copy into the Gallery (Movies/<app name>) on Android 10+, else keep it in the app folder. */
    private String publish(File f) throws Exception {
        if (Build.VERSION.SDK_INT < 29) return getString(R.string.saved_fmt, f.getAbsolutePath());
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, f.getName());
        v.put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4");
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/" + getString(R.string.app_name));
        Uri uri = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
        if (uri == null) return getString(R.string.saved_fmt, f.getAbsolutePath());
        InputStream in = new FileInputStream(f);
        OutputStream os = getContentResolver().openOutputStream(uri);
        byte[] b = new byte[64 * 1024];
        int n;
        while ((n = in.read(b)) > 0) os.write(b, 0, n);
        in.close();
        os.close();
        f.delete();
        return getString(R.string.saved_fmt, "Gallery → Movies/" + getString(R.string.app_name));
    }
}
