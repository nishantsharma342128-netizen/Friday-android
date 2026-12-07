package __PKG__;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class MainActivity extends Activity {
    static class Q {
        final String text; final String[] options; final int answer;
        Q(String text, int answer, String... options) { this.text = text; this.answer = answer; this.options = options; }
    }

    // Questions: edit / add your own here
    private static final Q[] BANK = {
        new Q("Bharat ki rajdhani kya hai?", 1, "Mumbai", "New Delhi", "Kolkata", "Chennai"),
        new Q("Android kis company ka hai?", 2, "Apple", "Microsoft", "Google", "Samsung"),
        new Q("1 KB mein kitne bytes hote hain?", 0, "1024", "1000", "512", "2048"),
        new Q("Java mein program kahan se shuru hota hai?", 3, "start()", "run()", "init()", "main()"),
        new Q("Sabse bada grah (planet) kaunsa hai?", 1, "Mars", "Jupiter", "Earth", "Venus"),
        new Q("HTML ka full form?", 0, "HyperText Markup Language", "High Text Machine Language", "Home Tool Markup Language", "Hyper Transfer Mark Language"),
        new Q("Chandrayaan-3 kis saal chand pe utra?", 2, "2019", "2021", "2023", "2024"),
        new Q("Ek din mein kitne second hote hain?", 3, "36000", "64000", "72000", "86400"),
        new Q("CPU ka full form?", 1, "Central Program Unit", "Central Processing Unit", "Computer Personal Unit", "Core Processing Utility"),
        new Q("Kotlin kis company ne banayi?", 0, "JetBrains", "Google", "Oracle", "Meta")
    };
    private static final String[] LETTERS = {"A", "B", "C", "D"};

    private SharedPreferences prefs;
    private final List<Q> order = new ArrayList<Q>();
    private int index = 0, score = 0;
    private boolean locked = false;
    private TextView question, progressText, result, resultHint, qbadge, scoreChip, bestChip, trophy, pickLabel;
    private ProgressBar progress;
    private View[] buttons;
    private TextView[] letters, texts;
    private ColorStateList letterColor;
    private final Handler handler = new Handler();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        question = (TextView) findViewById(R.id.question);
        progressText = (TextView) findViewById(R.id.progressText);
        result = (TextView) findViewById(R.id.result);
        resultHint = (TextView) findViewById(R.id.resultHint);
        qbadge = (TextView) findViewById(R.id.qbadge);
        scoreChip = (TextView) findViewById(R.id.scoreChip);
        bestChip = (TextView) findViewById(R.id.bestChip);
        trophy = (TextView) findViewById(R.id.trophy);
        pickLabel = (TextView) findViewById(R.id.pickLabel);
        progress = (ProgressBar) findViewById(R.id.progress);
        buttons = new View[]{findViewById(R.id.o1), findViewById(R.id.o2), findViewById(R.id.o3), findViewById(R.id.o4)};
        letters = new TextView[]{(TextView) findViewById(R.id.o1l), (TextView) findViewById(R.id.o2l), (TextView) findViewById(R.id.o3l), (TextView) findViewById(R.id.o4l)};
        texts = new TextView[]{(TextView) findViewById(R.id.o1t), (TextView) findViewById(R.id.o2t), (TextView) findViewById(R.id.o3t), (TextView) findViewById(R.id.o4t)};
        letterColor = letters[0].getTextColors();
        for (int i = 0; i < buttons.length; i++) {
            final int pick = i;
            buttons[i].setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { answer(pick); }
            });
        }
        findViewById(R.id.restart).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { start(); }
        });
        findViewById(R.id.theme).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { UiKit.toggleDark(MainActivity.this); }
        });
        start();
        UiKit.polish(this);
    }

    private void start() {
        order.clear();
        Collections.addAll(order, BANK);
        Collections.shuffle(order);
        index = 0; score = 0;
        result.setVisibility(View.GONE);
        resultHint.setVisibility(View.GONE);
        trophy.setVisibility(View.GONE);
        pickLabel.setVisibility(View.VISIBLE);
        findViewById(R.id.restart).setVisibility(View.GONE);
        show();
    }

    private void updateHeader() {
        progress.setMax(order.size());
        progressText.setText(getString(R.string.progress_fmt, Math.min(index + 1, order.size()), order.size(), score));
        scoreChip.setText(getString(R.string.score_fmt, score));
        bestChip.setText(getString(R.string.best_fmt, prefs.getInt("best", 0)));
    }

    private void show() {
        locked = false;
        Q q = order.get(index);
        question.setText(q.text);
        qbadge.setText(getString(R.string.qbadge_fmt, index + 1));
        progress.setProgress(index);
        updateHeader();
        for (int i = 0; i < buttons.length; i++) {
            texts[i].setText(q.options[i]);
            letters[i].setText(LETTERS[i]);
            letters[i].setTextColor(letterColor);
            letters[i].setBackgroundResource(R.drawable.kit_circle);
            buttons[i].setBackgroundResource(R.drawable.kit_card_ripple);
            buttons[i].setVisibility(View.VISIBLE);
            buttons[i].setEnabled(true);
            buttons[i].setAlpha(1f);
            UiKit.enter(buttons[i], 50L * i);
        }
        UiKit.enter(findViewById(R.id.qcard), 0L);
    }

    private void mark(int i, boolean right) {
        buttons[i].setBackgroundResource(right ? R.drawable.quiz_opt_right : R.drawable.quiz_opt_wrong);
        letters[i].setBackgroundResource(right ? R.drawable.quiz_opt_right_dot : R.drawable.quiz_opt_wrong_dot);
        letters[i].setTextColor(Color.WHITE);
        letters[i].setText(right ? "✓" : "✕");
        UiKit.pop(buttons[i]);
    }

    private void answer(int pick) {
        if (locked) return;
        locked = true;
        Q q = order.get(index);
        if (pick == q.answer) score++;
        mark(q.answer, true);
        if (pick != q.answer) mark(pick, false);
        for (int i = 0; i < buttons.length; i++) if (i != q.answer && i != pick) buttons[i].setAlpha(0.5f);
        UiKit.snack(this, pick == q.answer ? getString(R.string.right) : getString(R.string.wrong, q.options[q.answer]));
        updateHeader();
        UiKit.pop(scoreChip);
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                index++;
                if (index < order.size()) show(); else finishQuiz();
            }
        }, 900);
    }

    private void finishQuiz() {
        int best = Math.max(prefs.getInt("best", 0), score);
        prefs.edit().putInt("best", best).apply();
        question.setText(R.string.done);
        qbadge.setText(R.string.done_badge);
        progress.setProgress(order.size());
        index = order.size() - 1;
        updateHeader();
        for (View b : buttons) b.setVisibility(View.GONE);
        pickLabel.setVisibility(View.GONE);
        trophy.setVisibility(View.VISIBLE);
        result.setVisibility(View.VISIBLE);
        result.setText(getString(R.string.result_big, score, order.size()));
        result.setContentDescription(getString(R.string.result_fmt, score, order.size(), best));
        resultHint.setVisibility(View.VISIBLE);
        resultHint.setText(getString(R.string.result_hint_fmt, best));
        UiKit.pop(result);
        findViewById(R.id.restart).setVisibility(View.VISIBLE);
    }
}
