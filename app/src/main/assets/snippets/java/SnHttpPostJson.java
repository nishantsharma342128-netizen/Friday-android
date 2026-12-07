package __PKG__;

import android.os.Handler;
import android.os.Looper;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONObject;

/** POST a JSONObject, get response text. */
public final class SnHttpPostJson {
    public interface Callback { void onResult(String body, String error); }

    private SnHttpPostJson() {}

    public static void post(final String url, final JSONObject json, final Callback cb) {
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override public void run() {
                String body = null, err = null;
                try {
                    HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
                    con.setRequestMethod("POST");
                    con.setDoOutput(true);
                    con.setConnectTimeout(15000);
                    con.setReadTimeout(30000);
                    con.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                    OutputStream os = con.getOutputStream();
                    os.write(json.toString().getBytes("UTF-8"));
                    os.close();
                    int code = con.getResponseCode();
                    InputStream in = code < 400 ? con.getInputStream() : con.getErrorStream();
                    BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = r.readLine()) != null) sb.append(line);
                    r.close();
                    con.disconnect();
                    if (code < 400) body = sb.toString(); else err = "HTTP " + code + ": " + sb;
                } catch (Exception e) {
                    err = e.toString();
                }
                final String b = body, e2 = err;
                main.post(new Runnable() { @Override public void run() { cb.onResult(b, e2); } });
            }
        }).start();
    }
}
