package __PKG__;

import android.os.Handler;
import android.os.Looper;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

/** GET request on a background Thread; callback on main thread (body or error). */
public final class SnHttpGet {
    public interface Callback { void onResult(String body, String error); }

    private SnHttpGet() {}

    public static void fetch(final String url, final Callback cb) {
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override public void run() {
                String body = null, err = null;
                HttpURLConnection con = null;
                try {
                    con = (HttpURLConnection) new URL(url).openConnection();
                    con.setConnectTimeout(15000);
                    con.setReadTimeout(20000);
                    int code = con.getResponseCode();
                    InputStream in = code < 400 ? con.getInputStream() : con.getErrorStream();
                    StringBuilder sb = new StringBuilder();
                    BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
                    String line;
                    while ((line = r.readLine()) != null) sb.append(line).append('\n');
                    r.close();
                    if (code < 400) body = sb.toString(); else err = "HTTP " + code + ": " + sb;
                } catch (Exception e) {
                    err = e.toString();
                } finally {
                    if (con != null) con.disconnect();
                }
                final String b = body, e2 = err;
                main.post(new Runnable() { @Override public void run() { cb.onResult(b, e2); } });
            }
        }).start();
    }
}
