package __PKG__;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;

/** Single-choice list dialog. */
public final class SnChoiceDialog {
    public interface OnPick { void onPick(int index); }

    private SnChoiceDialog() {}

    public static void pick(Context c, String title, String[] items, final OnPick cb) {
        new AlertDialog.Builder(c)
                .setTitle(title)
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) { cb.onPick(which); }
                })
                .show();
    }
}
