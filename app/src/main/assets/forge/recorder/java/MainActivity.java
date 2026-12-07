package __PKG__;

import android.Manifest;
import android.app.Activity;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.view.View;
import android.widget.AdapterView;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int REQ_MIC = 7;
    private SharedPreferences prefs;
    private MediaRecorder recorder;
    private MediaPlayer player;
    private File current;
    private long startedAt;
    private Button record;
    private TextView timer, state;
    private final List<File> files = new ArrayList<File>();
    private RecAdapter adapter;
    private File playing;
    private final Handler handler = new Handler();
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (recorder == null) return;
            long s = (SystemClock.elapsedRealtime() - startedAt) / 1000;
            timer.setText(String.format(Locale.US, "%02d:%02d", s / 60, s % 60));
            handler.postDelayed(this, 500);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        record = (Button) findViewById(R.id.record);
        timer = (TextView) findViewById(R.id.timer);
        state = (TextView) findViewById(R.id.state);
        ListView list = (ListView) findViewById(R.id.list);
        list.setEmptyView(findViewById(R.id.empty));
        adapter = new RecAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) { play(files.get(pos)); }
        });
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) { askDelete(files.get(pos)); return true; }
        });
        record.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (recorder != null) stopRecording();
                else if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
                    requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
                else startRecording();
            }
        });
        findViewById(R.id.theme).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { UiKit.toggleDark(MainActivity.this); }
        });
        refresh();
        UiKit.polish(this);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_MIC && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) startRecording();
        else UiKit.snack(this, getString(R.string.need_mic));
    }

    private File dir() {
        File d = new File(getExternalFilesDir(null), "recordings");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private void startRecording() {
        stopPlayer();
        current = new File(dir(), "rec_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".m4a");
        try {
            recorder = new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioEncodingBitRate(128000);
            recorder.setAudioSamplingRate(44100);
            recorder.setOutputFile(current.getAbsolutePath());
            recorder.prepare();
            recorder.start();
            startedAt = SystemClock.elapsedRealtime();
            record.setText(R.string.stop);
            record.setBackgroundResource(R.drawable.rec_stop);
            state.setText(R.string.recording);
            UiKit.pop(record);
            handler.post(tick);
        } catch (Exception e) {
            recorder = null;
            UiKit.snack(this, getString(R.string.failed) + " " + e.getMessage());
        }
    }

    private void stopRecording() {
        try { recorder.stop(); } catch (Exception e) { if (current != null) current.delete(); }
        recorder.release();
        recorder = null;
        record.setText(R.string.record);
        record.setBackgroundResource(R.drawable.kit_fab);
        state.setText(R.string.ready);
        timer.setText("00:00");
        refresh();
        UiKit.snack(this, getString(R.string.saved));
    }

    private void play(File f) {
        stopPlayer();
        try {
            player = new MediaPlayer();
            player.setDataSource(f.getAbsolutePath());
            player.prepare();
            player.start();
            playing = f;
            player.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override public void onCompletion(MediaPlayer mp) { playing = null; adapter.notifyDataSetChanged(); }
            });
            adapter.notifyDataSetChanged();
            UiKit.snack(this, getString(R.string.playing) + " " + f.getName());
        } catch (Exception e) {
            UiKit.snack(this, getString(R.string.failed));
        }
    }

    private void askDelete(final File f) {
        new android.app.AlertDialog.Builder(this)
                .setMessage(getString(R.string.delete_q) + "\n" + f.getName())
                .setPositiveButton(R.string.delete, new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) { stopPlayer(); f.delete(); refresh(); UiKit.snack(MainActivity.this, getString(R.string.deleted)); }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void stopPlayer() {
        if (player != null) { try { player.stop(); } catch (Exception ignored) { } player.release(); player = null; }
        playing = null;
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private void refresh() {
        files.clear();
        File[] all = dir().listFiles();
        if (all != null) {
            Arrays.sort(all, new Comparator<File>() {
                @Override public int compare(File a, File b) { return Long.compare(b.lastModified(), a.lastModified()); }
            });
            for (File f : all) {
                files.add(f);
            }
        }
        adapter.notifyDataSetChanged();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (recorder != null) stopRecording();
        stopPlayer();
    }

    class RecAdapter extends BaseAdapter {
        private final SimpleDateFormat when = new SimpleDateFormat("d MMM, h:mm a", Locale.US);
        @Override public int getCount() { return files.size(); }
        @Override public Object getItem(int i) { return files.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public View getView(int i, View view, ViewGroup parent) {
            if (view == null) view = LayoutInflater.from(MainActivity.this).inflate(R.layout.item_rec, parent, false);
            File f = files.get(i);
            boolean isPlaying = f.equals(playing);
            String name = f.getName().replace(".m4a", "").replace("rec_", "Recording ");
            ((TextView) view.findViewById(R.id.title)).setText(name);
            ((TextView) view.findViewById(R.id.subtitle)).setText(when.format(new Date(f.lastModified())) + "  ·  " + (f.length() / 1024) + " KB");
            ((TextView) view.findViewById(R.id.avatar)).setText(isPlaying ? "🔊" : "🎵");
            ((TextView) view.findViewById(R.id.play)).setText(isPlaying ? "♪ Chal raha" : "▶ Suno");
            if (view.getTag() == null) { view.setTag("in"); UiKit.enter(view, 30L * i); }
            return view;
        }
    }
}
