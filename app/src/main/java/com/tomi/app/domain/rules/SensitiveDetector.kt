package com.tomi.app.domain.rules

import com.tomi.app.domain.model.PrivacyFilter
import com.tomi.app.domain.model.SensitiveKind
import java.util.Locale

/**
 * Locale-safe sensitive content detector.
 *
 * Always normalizes with [Locale.ROOT] (and explicit Turkish dotted/dotless I folding)
 * so keywords like "API_KEY" and "PIN KODU" are never missed on tr-TR devices.
 */
object SensitiveDetector {

    private val keywords: List<String> = listOf(
        "password", "passwd", "parola", "sifre", "şifre", "passcode",
        "secret", "api_key", "api key", "api-key", "apikey",
        "private key", "access token", "bearer", "token",
        "pin", "pin kodu", "cvv", "cvc", "iban", "kurtarma kodu", "recovery code"
    )

    private val cardRegex = Regex("\\b(?:\\d[ -]?){12,18}\\d\\b")
    private val otpStandaloneRegex = Regex("^\\s*\\d{4,8}\\s*$")
    private val otpContextTerms = listOf(
        "otp", "kod", "doğrulama", "dogrulama", "verification", "code", "giris kodu", "giriş kodu"
    )

    /** Normalizes text for locale-safe keyword checks (fixes Turkish I / İ -> i). */
    fun normalizeForMatch(text: String): String =
        text.replace('İ', 'i')
            .replace('ı', 'i')
            .lowercase(Locale.ROOT)
            .replace("\u0307", "") // strip combining dot above from Java İ.lowercase(ROOT)

    fun detect(
        text: String,
        filter: PrivacyFilter = PrivacyFilter.ALL,
        systemSensitiveFlag: Boolean = false
    ): SensitiveKind? {
        if (systemSensitiveFlag && filter.systemFlag) return SensitiveKind.SYSTEM_SENSITIVE
        if (text.isBlank()) return null

        val normalized = normalizeForMatch(text)
        if (filter.passwordKeywords && containsWholeKeyword(normalized)) {
            return SensitiveKind.PASSWORD_KEYWORD
        }
        if (filter.cardNumber && containsValidLuhnCard(text)) {
            return SensitiveKind.CARD_NUMBER
        }
        if (filter.otpCode && looksLikeOtp(text, normalized)) {
            return SensitiveKind.OTP_CODE
        }
        return null
    }

    private fun containsWholeKeyword(normalized: String): Boolean {
        for (keyword in keywords) {
            var from = 0
            while (true) {
                val at = normalized.indexOf(keyword, from)
                if (at < 0) break
                val before = if (at == 0) null else normalized[at - 1]
                val afterIdx = at + keyword.length
                val after = if (afterIdx >= normalized.length) null else normalized[afterIdx]
                val startOk = before == null || !before.isLetterOrDigit()
                val endOk = after == null || !after.isLetterOrDigit()
                if (startOk && endOk) return true
                from = at + 1
            }
        }
        return false
    }

    private fun containsValidLuhnCard(text: String): Boolean =
        cardRegex.findAll(text).any { match ->
            val digits = match.value.filter { it.isDigit() }
            digits.length in 13..19 && passesLuhn(digits)
        }

    fun passesLuhn(digits: String): Boolean {
        if (digits.isEmpty() || digits.any { !it.isDigit() }) return false
        var sum = 0
        var doubleNext = false
        for (i in digits.length - 1 downTo 0) {
            var d = digits[i] - '0'
            if (doubleNext) {
                d *= 2
                if (d > 9) d -= 9
            }
            sum += d
            doubleNext = !doubleNext
        }
        return sum % 10 == 0
    }

    private fun looksLikeOtp(raw: String, normalized: String): Boolean {
        if (otpStandaloneRegex.matches(raw)) return true
        val hasDigitRun = Regex("\\b\\d{4,8}\\b").containsMatchIn(raw)
        if (!hasDigitRun) return false
        return otpContextTerms.any { term ->
            containsToken(normalized, term)
        }
    }

    private fun containsToken(normalized: String, term: String): Boolean {
        var from = 0
        while (true) {
            val at = normalized.indexOf(term, from)
            if (at < 0) return false
            val before = if (at == 0) null else normalized[at - 1]
            val afterIdx = at + term.length
            val after = if (afterIdx >= normalized.length) null else normalized[afterIdx]
            if ((before == null || !before.isLetterOrDigit()) &&
                (after == null || !after.isLetterOrDigit())
            ) {
                return true
            }
            from = at + 1
        }
    }
}
