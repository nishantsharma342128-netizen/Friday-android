package __PKG__;

import android.content.Context;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;

/** Internal-storage text files (no permission needed). */
public final class SnFileStore {
    private SnFileStore() {}

    public static boolean write(Context c, String name, String text) {
        try {
            FileOutputStream fos = new FileOutputStream(new File(c.getFilesDir(), name));
            fos.write(text.getBytes("UTF-8"));
            fos.close();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static String read(Context c, String name) {
        File f = new File(c.getFilesDir(), name);
        if (!f.exists()) return "";
        StringBuilder sb = new StringBuilder();
        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
            r.close();
        } catch (Exception ignored) { }
        return sb.toString();
    }

    public static boolean delete(Context c, String name) { return new File(c.getFilesDir(), name).delete(); }

    public static String[] list(Context c) {
        String[] l = c.getFilesDir().list();
        return l == null ? new String[0] : l;
    }
}
