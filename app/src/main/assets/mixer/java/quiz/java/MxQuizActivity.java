package __PKG__;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.TypedValue;
import android.widget.ProgressBar;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** ❓ Quiz: GK sawaal, 4 options, score aur best score save. */
public class MxQuizActivity extends Activity {
    // {sawaal, option1, option2, option3, option4}
    private static final String[][] QUESTIONS = {
        {"India ki rajdhani kya hai?", "Mumbai", "New Delhi", "Kolkata", "Chennai"},
        {"Normal saal mein kitne din hote hain?", "360", "365", "366", "364"},
        {"Sabse bada planet kaunsa hai?", "Earth", "Mars", "Jupiter", "Saturn"},
        {"Android kis company ka hai?", "Apple", "Microsoft", "Google", "Nokia"},
        {"Taj Mahal kis shehar mein hai?", "Delhi", "Agra", "Jaipur", "Lucknow"},
        {"Paani ka formula kya hai?", "CO2", "H2O", "O2", "NaCl"},
        {"Cricket team mein kitne khiladi khelte hain?", "9", "10", "11", "12"},
        {"Bharat ka rashtriya pakshi kaunsa hai?", "Tota", "Mor", "Kabootar", "Chidiya"},
        {"12 × 12 kitna hota hai?", "124", "144", "132", "154"},
        {"Computer ka 'dimaag' kise kehte hain?", "RAM", "CPU", "Mouse", "Monitor"}
    };
    private static final int[] ANSWERS = {1, 1, 2, 2, 1, 1, 2, 1, 1, 1};

    private SharedPreferences prefs;
    private final List<Integer> order = new ArrayList<Integer>();
    private int pos;
    private int score;
    private boolean answered;
    private Button[] opts;
    private TextView progress, question, feedback, best;
    private Button next;
    private ProgressBar bar;
    private View play, result;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.mx_quiz);
        UiKit.polish(this);
        findViewById(R.id.mx_back).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        progress = (TextView) findViewById(R.id.mx_quiz_progress);
        question = (TextView) findViewById(R.id.mx_quiz_question);
        feedback = (TextView) findViewById(R.id.mx_quiz_feedback);
        best = (TextView) findViewById(R.id.mx_quiz_best);
        next = (Button) findViewById(R.id.mx_quiz_next);
        bar = (ProgressBar) findViewById(R.id.mx_quiz_bar);
        play = findViewById(R.id.mx_quiz_play);
        result = findViewById(R.id.mx_quiz_result);
        opts = new Button[]{(Button) findViewById(R.id.mx_quiz_opt1), (Button) findViewById(R.id.mx_quiz_opt2),
                (Button) findViewById(R.id.mx_quiz_opt3), (Button) findViewById(R.id.mx_quiz_opt4)};
        for (int i = 0; i < opts.length; i++) {
            final int choice = i;
            opts[i].setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { answer(choice); }
            });
        }
        next.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                pos++;
                if (pos >= order.size()) finishQuiz(); else showQuestion();
            }
        });
        findViewById(R.id.mx_quiz_restart).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { start(); }
        });
        start();
    }

    private void start() {
        order.clear();
        for (int i = 0; i < QUESTIONS.length; i++) order.add(i);
        Collections.shuffle(order);
        pos = 0;
        score = 0;
        play.setVisibility(View.VISIBLE);
        result.setVisibility(View.GONE);
        showQuestion();
    }

    private void showQuestion() {
        int q = order.get(pos);
        answered = false;
        progress.setText("Sawaal " + (pos + 1) + " / " + order.size() + "   ·   Score: " + score);
        question.setText(QUESTIONS[q][0]);
        for (int i = 0; i < 4; i++) {
            opts[i].setText((char) ('A' + i) + ")  " + QUESTIONS[q][i + 1]);
            opts[i].setEnabled(true);
            opts[i].setBackgroundResource(R.drawable.kit_btn_outline);
            opts[i].setTextColor(attrColor(R.attr.kitPrimary));
            UiKit.enter(opts[i], 40L * i);
        }
        bar.setProgress(pos * 100 / order.size());
        feedback.setText("");
        next.setVisibility(View.INVISIBLE);
        best.setText("🏆 Best score: " + prefs.getInt("mx_quiz_best", 0) + " / " + QUESTIONS.length);
    }

    private void answer(int choice) {
        if (answered) return;
        answered = true;
        int q = order.get(pos);
        int right = ANSWERS[q];
        for (Button b : opts) b.setEnabled(false);
        opts[right].setText("✅  " + QUESTIONS[q][right + 1]);
        opts[right].setBackgroundResource(R.drawable.kit_btn);
        opts[right].setTextColor(attrColor(R.attr.kitOnPrimary));
        UiKit.pop(opts[right]);
        if (choice == right) {
            score++;
            feedback.setText("✅ Sahi jawab! Shabaash");
        } else {
            opts[choice].setText("❌  " + QUESTIONS[q][choice + 1]);
            opts[choice].setBackgroundResource(R.drawable.kit_btn_danger);
            opts[choice].setTextColor(0xFFFFFFFF);
            feedback.setText("❌ Galat — sahi jawab: " + QUESTIONS[q][right + 1]);
        }
        progress.setText("Sawaal " + (pos + 1) + " / " + order.size() + "   ·   Score: " + score);
        next.setText(pos + 1 >= order.size() ? "Result dekho 🏁" : "Agla ➡");
        next.setVisibility(View.VISIBLE);
        bar.setProgress((pos + 1) * 100 / order.size());
    }

    private void finishQuiz() {
        int total = order.size();
        int oldBest = prefs.getInt("mx_quiz_best", 0);
        boolean record = score > oldBest;
        if (record) prefs.edit().putInt("mx_quiz_best", score).apply();
        play.setVisibility(View.GONE);
        result.setVisibility(View.VISIBLE);
        UiKit.enter(result, 0);
        UiKit.pop(findViewById(R.id.mx_quiz_result_emoji));
        ((TextView) findViewById(R.id.mx_quiz_result_emoji)).setText(score == total ? "🏆" : score * 2 >= total ? "🎉" : "💪");
        ((TextView) findViewById(R.id.mx_quiz_result_score)).setText(score + " / " + total);
        String msg = score == total ? "Full marks! Tum genius ho" : score * 2 >= total ? "Badhiya khela!" : "Koi baat nahi, phir try karo";
        if (record) msg += "\nNaya best score! 🎊";
        ((TextView) findViewById(R.id.mx_quiz_result_msg)).setText(msg);
        best.setText("🏆 Best score: " + Math.max(oldBest, score) + " / " + total);
    }
    private int attrColor(int attr) {
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(attr, tv, true);
        return tv.data;
    }
}
