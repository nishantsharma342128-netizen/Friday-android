package __PKG__;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.widget.EditText;

/** Dialog with one EditText; returns trimmed text if not empty. */
public final class SnInputDialog {
    public interface OnText { void onText(String text); }

    private SnInputDialog() {}

    public static void ask(Context c, String title, String prefill, final OnText cb) {
        final EditText input = new EditText(c);
        input.setText(prefill);
        input.setSelection(input.getText().length());
        int pad = (int) (20 * c.getResources().getDisplayMetrics().density);
        input.setPadding(pad, pad / 2, pad, pad / 2);
        new AlertDialog.Builder(c)
                .setTitle(title)
                .setView(input)
                .setPositiveButton("OK", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String t = input.getText().toString().trim();
                        if (!t.isEmpty()) cb.onText(t);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}
