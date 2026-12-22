package com.tomi.app.domain.rules

import com.tomi.app.domain.model.ClipKind
import java.util.Locale

/** Classifies copied text into a card kind using locale-independent rules. */
object ClipClassifier {

    private val urlRegex = Regex(
        pattern = "^(?:https?://|www\\.)\\S+$",
        options = setOf(RegexOption.IGNORE_CASE)
    )
    private val emailRegex = Regex(
        pattern = "^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$"
    )
    private val phoneRegex = Regex("^\\+?[0-9][0-9\\s\\-()]{6,18}[0-9]$")
    private val codeMarkers = listOf("{", "}", "=>", "fun ", "class ", "def ", "const ", "SELECT ", "</", "import ")

    fun classify(raw: String): ClipKind {
        val text = raw.trim()
        if (text.isEmpty()) return ClipKind.PLAIN
        val lower = text.lowercase(Locale.ROOT)
        return when {
            urlRegex.matches(text) -> ClipKind.LINK
            emailRegex.matches(text) -> ClipKind.EMAIL
            isPhone(text) -> ClipKind.PHONE
            looksLikeCode(text, lower) -> ClipKind.CODE
            else -> ClipKind.PLAIN
        }
    }

    private fun isPhone(text: String): Boolean {
        if (!phoneRegex.matches(text)) return false
        val digits = text.count { it.isDigit() }
        return digits in 7..15
    }

    private fun looksLikeCode(text: String, lowerRoot: String): Boolean {
        if (text.contains('\n') && (text.contains("  ") || text.contains('\t'))) return true
        return codeMarkers.any { marker ->
            lowerRoot.contains(marker.lowercase(Locale.ROOT))
        }
    }
}
