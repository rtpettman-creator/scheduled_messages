package org.fossify.messages.helpers

/** Finds one-time passcodes in incoming texts so the notification can offer a Copy button. */
object VerificationCodes {

    // Only texts that talk about a code; plain numbers (prices, times, order numbers) are ignored.
    private val keyword = Regex(
        """\b(code|codes|otp|passcode|pin|verification|verify|one[- ]time|2fa|login|log in|sign[- ]in|security|authenticat\w*|confirm\w*)\b""",
        RegexOption.IGNORE_CASE,
    )

    // 4–8 digits, optionally split as "123 456" or "123-456", not part of a longer number,
    // phone number, amount or time. A letter prefix like Google's "G-123456" is allowed.
    private val candidate = Regex("""(?<![\d$€£.,:/+])(?<!\d-)(\d{3}[ -]\d{3}|\d{4,8})(?![\d.,:/%-]?\d)""")

    /** The code with separators removed, or null when the text doesn't look like a code message. */
    fun find(body: String): String? {
        if (!keyword.containsMatchIn(body)) return null
        return candidate.findAll(body)
            .map { it.value.filter(Char::isDigit) }
            .firstOrNull { !looksLikeYear(it) }
    }

    private fun looksLikeYear(digits: String) = digits.length == 4 && digits.toInt() in 1900..2099
}
