package __PKG__;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.SeekBar;
import android.widget.TextView;

public class MainActivity extends Activity {
    private static final int[] PCTS = {5, 10, 15, 20, 25};
    private SharedPreferences prefs;
    private EditText bill, people;
    private SeekBar tip;
    private TextView tipLabel, tipAmount, total, each, eachLabel;
    private TextView[] chips;
    private ColorStateList chipText, onPrimary;
    private String lastEach = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        bill = (EditText) findViewById(R.id.bill);
        people = (EditText) findViewById(R.id.people);
        tip = (SeekBar) findViewById(R.id.tip);
        tipLabel = (TextView) findViewById(R.id.tipLabel);
        tipAmount = (TextView) findViewById(R.id.tipAmount);
        total = (TextView) findViewById(R.id.total);
        each = (TextView) findViewById(R.id.each);
        eachLabel = (TextView) findViewById(R.id.eachLabel);
        chips = new TextView[]{(TextView) findViewById(R.id.chip5), (TextView) findViewById(R.id.chip10),
                (TextView) findViewById(R.id.chip15), (TextView) findViewById(R.id.chip20), (TextView) findViewById(R.id.chip25)};
        chipText = chips[0].getTextColors();
        onPrimary = ColorStateList.valueOf(getResources().getColor(R.color.kit_on_primary));
        TextWatcher w = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { calc(); }
            @Override public void afterTextChanged(Editable s) { }
        };
        bill.addTextChangedListener(w);
        people.addTextChangedListener(w);
        tip.setProgress(prefs.getInt("tip", 10));
        tip.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) { prefs.edit().putInt("tip", p).apply(); calc(); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        for (int i = 0; i < chips.length; i++) {
            final int pct = PCTS[i];
            chips[i].setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { tip.setProgress(pct); UiKit.pop(v); }
            });
        }
        findViewById(R.id.minus).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { stepPeople(-1); }
        });
        findViewById(R.id.plus).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { stepPeople(1); }
        });
        findViewById(R.id.reset).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { bill.setText(""); people.setText(""); }
        });
        findViewById(R.id.theme).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { UiKit.toggleDark(MainActivity.this); }
        });
        calc();
        UiKit.polish(this);
    }

    private void stepPeople(int d) {
        int n = (int) Math.max(1, parse(people.getText().toString(), 1)) + d;
        if (n < 1) n = 1;
        people.setText(String.valueOf(n));
        people.setSelection(people.getText().length());
    }

    static double parse(String s, double def) {
        try { return Double.parseDouble(s.trim()); } catch (Exception e) { return def; }
    }

    private void calc() {
        double b = parse(bill.getText().toString(), 0);
        int n = (int) Math.max(1, parse(people.getText().toString(), 1));
        int p = tip.getProgress();
        double t = b * p / 100.0;
        tipLabel.setText(getString(R.string.tip_fmt, p));
        tipAmount.setText(getString(R.string.money_fmt, t));
        total.setText(getString(R.string.money_fmt, b + t));
        String e = getString(R.string.money_fmt, (b + t) / n);
        each.setText(e);
        each.setContentDescription(getString(R.string.each_fmt, (b + t) / n, n));
        eachLabel.setText(b > 0 ? getString(R.string.each_sub_fmt, n, p) : getString(R.string.each_empty));
        if (!e.equals(lastEach) && lastEach.length() > 0) UiKit.pop(each);
        lastEach = e;
        for (int i = 0; i < chips.length; i++) {
            boolean on = PCTS[i] == p;
            if (on) chips[i].setBackgroundResource(R.drawable.tip_chip_on);
            else chips[i].setBackgroundResource(R.drawable.kit_chip);
            chips[i].setTextColor(on ? onPrimary : chipText);
        }
    }
}
