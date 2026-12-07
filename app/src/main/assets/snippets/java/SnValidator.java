package __PKG__;

import java.util.regex.Pattern;

/** Common regex validations. */
public final class SnValidator {
    private static final Pattern EMAIL = Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
    private static final Pattern IN_MOBILE = Pattern.compile("^(\\+91)?[6-9][0-9]{9}$");
    private static final Pattern PIN_CODE = Pattern.compile("^[1-9][0-9]{5}$");

    private SnValidator() {}

    public static boolean isEmail(String s) { return s != null && EMAIL.matcher(s.trim()).matches(); }

    public static boolean isIndianMobile(String s) { return s != null && IN_MOBILE.matcher(s.replace(" ", "")).matches(); }

    public static boolean isPinCode(String s) { return s != null && PIN_CODE.matcher(s.trim()).matches(); }

    /** 8+ chars with a letter and a digit. */
    public static boolean isStrongPassword(String s) {
        return s != null && s.length() >= 8 && s.matches(".*[A-Za-z].*") && s.matches(".*[0-9].*");
    }

    public static boolean notEmpty(String s) { return s != null && !s.trim().isEmpty(); }
}
