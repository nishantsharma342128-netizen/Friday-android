package __PKG__;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

public class MainActivity extends Activity {
    private TextView display, history;
    private String expr = "";
    private boolean justEvaluated = false;
    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        display = (TextView) findViewById(R.id.display);
        history = (TextView) findViewById(R.id.history);
        int[] ids = {R.id.b0, R.id.b1, R.id.b2, R.id.b3, R.id.b4, R.id.b5, R.id.b6, R.id.b7, R.id.b8, R.id.b9,
                R.id.bDot, R.id.bPlus, R.id.bMinus, R.id.bMul, R.id.bDiv, R.id.bPercent};
        View.OnClickListener append = new View.OnClickListener() {
            @Override
            public void onClick(View v) { press(((Button) v).getText().toString()); }
        };
        for (int id : ids) findViewById(id).setOnClickListener(append);
        findViewById(R.id.bClear).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { expr = ""; history.setText(""); show(); }
        });
        findViewById(R.id.bBack).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (expr.length() > 0) expr = expr.substring(0, expr.length() - 1); show(); }
        });
        findViewById(R.id.bEquals).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { evaluate(); }
        });
        findViewById(R.id.bTheme).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                UiKit.toggleDark(MainActivity.this);
            }
        });
        if (savedInstanceState != null) expr = savedInstanceState.getString("expr", "");
        show();
        UiKit.polish(this);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("expr", expr);
    }

    private void press(String key) {
        String k = key.replace("×", "*").replace("÷", "/").replace("−", "-");
        boolean op = "+-*/%".contains(k);
        if (justEvaluated && !op) expr = "";
        justEvaluated = false;
        if (op && expr.length() > 0 && "+-*/%".indexOf(expr.charAt(expr.length() - 1)) >= 0) {
            expr = expr.substring(0, expr.length() - 1);
        }
        if (op && expr.length() == 0 && !k.equals("-")) return;
        expr += k;
        show();
    }

    private void evaluate() {
        if (expr.length() == 0) return;
        try {
            double r = new Parser(expr).parse();
            history.setText(pretty(expr) + " =");
            expr = format(r);
            justEvaluated = true;
            show();
            UiKit.pop(display);
            return;
        } catch (Exception e) {
            history.setText(getString(R.string.error));
            UiKit.snack(this, getString(R.string.error));
        }
        show();
    }

    private void show() { display.setText(expr.length() == 0 ? "0" : pretty(expr)); }

    private static String pretty(String s) { return s.replace("*", "×").replace("/", "÷"); }

    static String format(double d) {
        if (Double.isNaN(d) || Double.isInfinite(d)) return "0";
        if (d == Math.rint(d) && Math.abs(d) < 1e15) return String.valueOf((long) d);
        String s = String.format(java.util.Locale.US, "%.8f", d);
        s = s.replaceAll("0+$", "");
        if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        return s;
    }

    /** Tiny recursive-descent parser: + - * / % and unary minus. */
    static class Parser {
        private final String s;
        private int pos = 0;
        Parser(String s) { this.s = s; }
        double parse() {
            double v = expr();
            if (pos != s.length()) throw new IllegalArgumentException("bad input");
            return v;
        }
        private double expr() {
            double v = term();
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (c == '+') { pos++; v += term(); }
                else if (c == '-') { pos++; v -= term(); }
                else break;
            }
            return v;
        }
        private double term() {
            double v = factor();
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (c == '*') { pos++; v *= factor(); }
                else if (c == '/') { pos++; double d = factor(); if (d == 0) throw new ArithmeticException("div0"); v /= d; }
                else if (c == '%') { pos++; v = v / 100.0; }
                else break;
            }
            return v;
        }
        private double factor() {
            if (pos < s.length() && s.charAt(pos) == '-') { pos++; return -factor(); }
            int start = pos;
            while (pos < s.length() && (Character.isDigit(s.charAt(pos)) || s.charAt(pos) == '.')) pos++;
            if (start == pos) throw new IllegalArgumentException("number expected");
            return Double.parseDouble(s.substring(start, pos));
        }
    }
}
