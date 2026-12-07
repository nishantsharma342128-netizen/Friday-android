package __PKG__;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Random utilities. */
public final class SnRandom {
    private static final Random R = new Random();

    private SnRandom() {}

    /** Inclusive range. */
    public static int between(int min, int max) { return min + R.nextInt(max - min + 1); }

    public static <T> T pick(List<T> items) { return items.isEmpty() ? null : items.get(R.nextInt(items.size())); }

    public static <T> List<T> shuffled(List<T> items) {
        List<T> copy = new ArrayList<>(items);
        Collections.shuffle(copy, R);
        return copy;
    }

    public static String otp(int digits) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < digits; i++) sb.append(R.nextInt(10));
        return sb.toString();
    }
}
