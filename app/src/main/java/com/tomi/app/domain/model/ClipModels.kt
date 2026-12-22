package com.tomi.app.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class CaptureSource {
    ACCESSIBILITY,
    APP_OPEN,
    MANUAL,
    NOTIFICATION_CONFIRM,
    SYNC
}

@Serializable
enum class ClipKind {
    LINK,
    EMAIL,
    PHONE,
    CODE,
    PLAIN
}

enum class SensitiveKind {
    PASSWORD_KEYWORD,
    CARD_NUMBER,
    OTP_CODE,
    SYSTEM_SENSITIVE
}

data class PrivacyFilter(
    val passwordKeywords: Boolean = true,
    val cardNumber: Boolean = true,
    val otpCode: Boolean = false,
    val systemFlag: Boolean = true
) {
    companion object {
        val ALL = PrivacyFilter(
            passwordKeywords = true,
            cardNumber = true,
            otpCode = true,
            systemFlag = true
        )
        val NONE = PrivacyFilter(
            passwordKeywords = false,
            cardNumber = false,
            otpCode = false,
            systemFlag = false
        )
    }
}

@Serializable
data class ClipItem(
    val id: String,
    val text: String,
    val kind: ClipKind,
    val source: CaptureSource,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val useCount: Int = 1,
    val pinned: Boolean = false,
    val deleted: Boolean = false,
    val sensitive: Boolean = false
)
