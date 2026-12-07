package __PKG__

object SnValidateKt {
    private val EMAIL = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    private val MOBILE = Regex("^(\\+91)?[6-9][0-9]{9}$")

    fun isEmail(s: String) = EMAIL.matches(s.trim())
    fun isIndianMobile(s: String) = MOBILE.matches(s.replace(" ", ""))
    fun isPinCode(s: String) = Regex("^[1-9][0-9]{5}$").matches(s.trim())
    fun isStrongPassword(s: String) = s.length >= 8 && s.any { it.isLetter() } && s.any { it.isDigit() }

    /** Returns an error message in Hinglish, or null if all good. */
    fun signupError(name: String, email: String, pass: String): String? = when {
        name.isBlank() -> "Naam likho"
        !isEmail(email) -> "Email sahi nahi hai"
        !isStrongPassword(pass) -> "Password 8+ akshar, ek number ke saath"
        else -> null
    }
}
