package __PKG__;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import org.json.JSONObject;

public class NoteActivity extends Activity {
    private long id;
    private EditText title, body;
    private TextView words, barTitle;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_note);
        title = (EditText) findViewById(R.id.title);
        body = (EditText) findViewById(R.id.body);
        words = (TextView) findViewById(R.id.words);
        barTitle = (TextView) findViewById(R.id.bar_title);
        TextView meta = (TextView) findViewById(R.id.meta);
        id = getIntent().getLongExtra("id", 0L);
        boolean isNew = true;
        if (id != 0L) {
            JSONObject n = NoteStore.find(this, id);
            if (n != null) {
                isNew = false;
                title.setText(n.optString("title"));
                body.setText(n.optString("body"));
                long at = MainActivity.timeOf(n);
                meta.setText(getString(R.string.edited_fmt,
                        android.text.format.DateFormat.format("d MMM, h:mm a", at).toString()));
            }
        } else {
            id = System.currentTimeMillis();
        }
        if (isNew) {
            barTitle.setText(R.string.new_title);
            meta.setText(android.text.format.DateFormat.format("EEEE, d MMM", System.currentTimeMillis()));
        }
        updateWords();
        body.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { updateWords(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        findViewById(R.id.back).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        View.OnClickListener save = new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (title.getText().toString().trim().length() > 0 || body.getText().toString().trim().length() > 0)
                    UiKit.snack(NoteActivity.this, getString(R.string.saved));
                finish();
            }
        };
        findViewById(R.id.save).setOnClickListener(save);
        findViewById(R.id.done).setOnClickListener(save);
        findViewById(R.id.share).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent s = new Intent(Intent.ACTION_SEND);
                s.setType("text/plain");
                s.putExtra(Intent.EXTRA_TEXT, title.getText() + "\n\n" + body.getText());
                startActivity(Intent.createChooser(s, getString(R.string.share)));
            }
        });
        findViewById(R.id.delete).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                new AlertDialog.Builder(NoteActivity.this)
                        .setMessage(R.string.delete_q)
                        .setPositiveButton(R.string.delete, new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) {
                                NoteStore.delete(NoteActivity.this, id);
                                id = -1L;
                                finish();
                            }
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
            }
        });
        UiKit.polish(this);
    }

    private void updateWords() {
        String s = body.getText().toString().trim();
        int n = s.length() == 0 ? 0 : s.split("\\s+").length;
        words.setText(getString(R.string.words_fmt, n));
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (id == -1L) return;
        String t = title.getText().toString().trim();
        String b = body.getText().toString();
        if (t.length() > 0 || b.trim().length() > 0) NoteStore.save(this, id, t, b);
    }
}
