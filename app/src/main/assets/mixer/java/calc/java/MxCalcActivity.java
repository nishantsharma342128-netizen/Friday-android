package __PKG__;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import java.math.BigDecimal;
import java.math.MathContext;

/** 🧮 Calculator: + − × ÷ %, chaining (2 + 3 × 4 = step by step), 0 se divide pe message. */
public class MxCalcActivity extends Activity {
    private static final int[] BUTTONS = {
            R.id.mx_calc_clear,
            R.id.mx_calc_del,
            R.id.mx_calc_pct,
            R.id.mx_calc_div,
            R.id.mx_calc_b7,
            R.id.mx_calc_b8,
            R.id.mx_calc_b9,
            R.id.mx_calc_mul,
            R.id.mx_calc_b4,
            R.id.mx_calc_b5,
            R.id.mx_calc_b6,
            R.id.mx_calc_sub,
            R.id.mx_calc_b1,
            R.id.mx_calc_b2,
            R.id.mx_calc_b3,
            R.id.mx_calc_add,
            R.id.mx_calc_b0,
            R.id.mx_calc_dot,
            R.id.mx_calc_eq,
    };
    private SharedPreferences prefs;
    private TextView display, expr;
    private String cur = "0";
    private double acc = 0;
    private String op = null;
    private boolean fresh = true;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.mx_calc);
        UiKit.polish(this);
        findViewById(R.id.mx_back).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        display = (TextView) findViewById(R.id.mx_calc_display);
        expr = (TextView) findViewById(R.id.mx_calc_expr);
        View.OnClickListener l = new View.OnClickListener() {
            @Override public void onClick(View v) { press(((Button) v).getText().toString()); }
        };
        for (int id : BUTTONS) findViewById(id).setOnClickListener(l);
        String last = prefs.getString("mx_calc_last", "");
        if (last.length() > 0) expr.setText("Pichhla: " + last);
        display.setText(cur);
    }

    private void press(String k) {
        if (k.length() == 1 && Character.isDigit(k.charAt(0))) {
            if (fresh || cur.equals("0")) cur = k;
            else if (cur.length() < 15) cur += k;
            fresh = false;
        } else if (k.equals(".")) {
            if (fresh) { cur = "0."; fresh = false; }
            else if (!cur.contains(".")) cur += ".";
        } else if (k.equals("C")) {
            cur = "0"; acc = 0; op = null; fresh = true;
            expr.setText("");
        } else if (k.equals("⌫")) {
            if (!fresh) {
                cur = cur.length() > 1 ? cur.substring(0, cur.length() - 1) : "0";
                if (cur.equals("-") || cur.length() == 0) cur = "0";
            }
        } else if (k.equals("%")) {
            double v = parse(cur);
            if (op != null && (op.equals("+") || op.equals("−"))) v = acc * v / 100.0;
            else v = v / 100.0;
            cur = fmt(v);
            fresh = false;
        } else if (k.equals("=")) {
            if (op != null) {
                String left = fmt(acc);
                Double r = apply(acc, op, parse(cur));
                if (r == null) return;
                String line = left + " " + op + " " + cur + " = " + fmt(r);
                expr.setText(line);
                prefs.edit().putString("mx_calc_last", line).apply();
                cur = fmt(r); acc = r; op = null; fresh = true;
            }
        } else { // + − × ÷
            if (op != null && !fresh) {
                Double r = apply(acc, op, parse(cur));
                if (r == null) return;
                acc = r;
                cur = fmt(r);
            } else if (op == null) {
                acc = parse(cur);
            }
            op = k;
            fresh = true;
            expr.setText(fmt(acc) + " " + op);
        }
        display.setText(cur);
        if (k.equals("=")) UiKit.pop(display);
    }

    private Double apply(double a, String o, double b) {
        double r;
        if (o.equals("+")) r = a + b;
        else if (o.equals("−")) r = a - b;
        else if (o.equals("×")) r = a * b;
        else {
            if (b == 0) {
                expr.setText("0 se divide nahi hota 🙅");
                cur = "0"; acc = 0; op = null; fresh = true;
                display.setText("Error");
                return null;
            }
            r = a / b;
        }
        if (Double.isNaN(r) || Double.isInfinite(r)) {
            expr.setText("Number bahut bada ho gaya");
            cur = "0"; acc = 0; op = null; fresh = true;
            display.setText("Error");
            return null;
        }
        return r;
    }

    private static double parse(String s) {
        try { return Double.parseDouble(s); } catch (NumberFormatException e) { return 0; }
    }

    private static String fmt(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e15) return String.valueOf((long) v);
        String s = new BigDecimal(v).round(new MathContext(12)).stripTrailingZeros().toPlainString();
        return s.length() > 18 ? String.valueOf(v) : s;
    }
}
