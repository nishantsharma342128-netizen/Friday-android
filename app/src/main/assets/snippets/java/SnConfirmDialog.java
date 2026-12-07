package __PKG__;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;

/** Yes/No confirmation dialog with a callback on "Haan". */
public final class SnConfirmDialog {
    private SnConfirmDialog() {}

    public static void ask(Context c, String title, String message, final Runnable onYes) {
        new AlertDialog.Builder(c)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("Haan", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) { onYes.run(); }
                })
                .setNegativeButton("Nahi", null)
                .show();
    }
}
