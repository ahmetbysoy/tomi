package com.tomi.app

import com.tomi.app.domain.model.PrivacyFilter
import com.tomi.app.domain.model.SensitiveKind
import com.tomi.app.domain.rules.SensitiveDetector
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class SensitiveDetectorTest {

    private val originalLocale: Locale = Locale.getDefault()

    @After
    fun restoreLocale() {
        Locale.setDefault(originalLocale)
    }

    @Test
    fun `turkish locale detects uppercase API and PIN keywords`() {
        Locale.setDefault(Locale.forLanguageTag("tr-TR"))
        assertEquals(SensitiveKind.PASSWORD_KEYWORD, SensitiveDetector.detect("API_KEY=demo_placeholder_123"))
        assertEquals(SensitiveKind.PASSWORD_KEYWORD, SensitiveDetector.detect("API KEY: xyz"))
        assertEquals(SensitiveKind.PASSWORD_KEYWORD, SensitiveDetector.detect("API-KEY: xyz"))
        assertEquals(SensitiveKind.PASSWORD_KEYWORD, SensitiveDetector.detect("APIKEY=xyz"))
        assertEquals(SensitiveKind.PASSWORD_KEYWORD, SensitiveDetector.detect("PIN KODU: 4821"))
        assertEquals(SensitiveKind.PASSWORD_KEYWORD, SensitiveDetector.detect("ŞİFRE: deneme"))
    }

    @Test
    fun `turkish locale detects OTP context with uppercase dotted I`() {
        Locale.setDefault(Locale.forLanguageTag("tr-TR"))
        val filter = PrivacyFilter(passwordKeywords = false, cardNumber = false, otpCode = true, systemFlag = false)
        assertEquals(SensitiveKind.OTP_CODE, SensitiveDetector.detect("GİRİŞ KODU: 482913", filter))
        assertEquals(SensitiveKind.OTP_CODE, SensitiveDetector.detect("482913", filter))
    }

    @Test
    fun `whole keyword match avoids turkish jeton false positive`() {
        assertNull(SensitiveDetector.detect("Jeton sayısı 12"))
        assertNull(SensitiveDetector.detect("jetonlar cüzdanda"))
        assertEquals(SensitiveKind.PASSWORD_KEYWORD, SensitiveDetector.detect("token: abc123"))
    }

    @Test
    fun `luhn card validation detects valid card and ignores random 16 digits`() {
        assertEquals(SensitiveKind.CARD_NUMBER, SensitiveDetector.detect("4111 1111 1111 1111"))
        assertEquals(SensitiveKind.CARD_NUMBER, SensitiveDetector.detect("kart 4111-1111-1111-1111"))
        assertNull(SensitiveDetector.detect("1234567890123456"))
    }

    @Test
    fun `system sensitive flag takes precedence when enabled`() {
        assertEquals(
            SensitiveKind.SYSTEM_SENSITIVE,
            SensitiveDetector.detect("normal text", PrivacyFilter.ALL, systemSensitiveFlag = true)
        )
        assertNull(
            SensitiveDetector.detect("normal text", PrivacyFilter.NONE, systemSensitiveFlag = true)
        )
    }

    @Test
    fun `filters disable individual categories cleanly`() {
        val cardOnly = PrivacyFilter(passwordKeywords = false, cardNumber = true, otpCode = false, systemFlag = false)
        assertNull(SensitiveDetector.detect("API_KEY: abc", cardOnly))
        assertNull(SensitiveDetector.detect("482913", cardOnly))
        assertEquals(SensitiveKind.CARD_NUMBER, SensitiveDetector.detect("4111 1111 1111 1111", cardOnly))
    }
}
