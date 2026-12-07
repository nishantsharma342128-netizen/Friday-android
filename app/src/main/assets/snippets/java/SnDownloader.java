package __PKG__;

import android.os.Handler;
import android.os.Looper;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Downloads a URL into a File with progress callbacks on main thread. */
public final class SnDownloader {
    public interface Callback {
        void onProgress(int percent);
        void onDone(File file, String error);
    }

    private SnDownloader() {}

    public static void download(final String url, final File out, final Callback cb) {
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override public void run() {
                String err = null;
                try {
                    HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
                    con.setConnectTimeout(15000);
                    final int total = con.getContentLength();
                    InputStream in = con.getInputStream();
                    FileOutputStream fos = new FileOutputStream(out);
                    byte[] buf = new byte[8192];
                    int n, done = 0, last = -1;
                    while ((n = in.read(buf)) > 0) {
                        fos.write(buf, 0, n);
                        done += n;
                        if (total > 0) {
                            final int pct = (int) (done * 100L / total);
                            if (pct != last) {
                                last = pct;
                                main.post(new Runnable() { @Override public void run() { cb.onProgress(pct); } });
                            }
                        }
                    }
                    fos.close();
                    in.close();
                    con.disconnect();
                } catch (Exception e) {
                    err = e.toString();
                }
                final String e2 = err;
                main.post(new Runnable() { @Override public void run() { cb.onDone(out, e2); } });
            }
        }).start();
    }
}
