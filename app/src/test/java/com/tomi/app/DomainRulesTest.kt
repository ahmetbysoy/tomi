package com.tomi.app

import com.tomi.app.core.util.Hashing
import com.tomi.app.domain.model.CaptureSource
import com.tomi.app.domain.model.ClipItem
import com.tomi.app.domain.model.ClipKind
import com.tomi.app.domain.rules.ClipClassifier
import com.tomi.app.domain.rules.ExportRules
import com.tomi.app.domain.rules.MutationRules
import com.tomi.app.domain.rules.PageRules
import com.tomi.app.domain.rules.SearchMatcher
import com.tomi.app.domain.rules.SignalGate
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class DomainRulesTest {

    private fun sample(
        id: String = "id1",
        text: String = "merhaba",
        kind: ClipKind = ClipKind.PLAIN,
        updated: Long = 1_000L,
        useCount: Int = 1,
        pinned: Boolean = false,
        deleted: Boolean = false,
        sensitive: Boolean = false
    ) = ClipItem(
        id = id,
        text = text,
        kind = kind,
        source = CaptureSource.MANUAL,
        createdAtMillis = 1_000L,
        updatedAtMillis = updated,
        useCount = useCount,
        pinned = pinned,
        deleted = deleted,
        sensitive = sensitive
    )

    @Test
    fun `json round trip uses real kotlinx serialization`() {
        val json = Json
        val original = sample(
            id = Hashing.newClipId(1_000L, "satır\t1\n\"alıntı\""),
            text = "satır\t1\n\"alıntı\"",
            kind = ClipKind.CODE,
            sensitive = true
        )
        val encoded = json.encodeToString(original)
        val decoded = json.decodeFromString<ClipItem>(encoded)
        assertEquals(original, decoded)
    }

    @Test
    fun `clip classifier handles links emails phones code and plain`() {
        assertEquals(ClipKind.LINK, ClipClassifier.classify("https://example.com/a?b=1"))
        assertEquals(ClipKind.EMAIL, ClipClassifier.classify("dev@example.com"))
        assertEquals(ClipKind.PHONE, ClipClassifier.classify("+90 532 123 45 67"))
        assertEquals(ClipKind.CODE, ClipClassifier.classify("fun main() { println(1) }"))
        assertEquals(ClipKind.PLAIN, ClipClassifier.classify("yarın saat 10 toplantı"))
    }

    @Test
    fun `pickNewer prefers tombstone on timestamp and useCount tie`() {
        val live = sample(id = "x", text = "gizli", updated = 2_000L, useCount = 3, pinned = true, deleted = false)
        val tombstone = sample(id = "x", text = "", updated = 2_000L, useCount = 3, pinned = false, deleted = true)
        assertTrue(MutationRules.pickNewer(live, tombstone).deleted)
        assertTrue(MutationRules.pickNewer(tombstone, live).deleted)
    }

    @Test
    fun `asTombstone clears text and bumps monotonic timestamp`() {
        val item = sample(text = "eski", updated = 5_000L, pinned = true)
        val tomb = MutationRules.asTombstone(item, nowMillis = 1_000L)
        assertTrue(tomb.deleted)
        assertEquals("", tomb.text)
        assertFalse(tomb.pinned)
        assertEquals(5_001L, tomb.updatedAtMillis)
    }

    @Test
    fun `search matcher works with turkish dotted and dotless I`() {
        val prev = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            val item = sample(text = "API_KEY ve İstanbul", kind = ClipKind.PLAIN)
            assertTrue(SearchMatcher.matches(item, "api_key"))
            assertTrue(SearchMatcher.matches(item, "istanbul"))
            assertFalse(SearchMatcher.matches(item.copy(deleted = true), "api"))
        } finally {
            Locale.setDefault(prev)
        }
    }

    @Test
    fun `export rules exclude tombstones and neutralize spreadsheet formulas`() {
        val items = listOf(
            sample(id = "1", text = "canlı"),
            sample(id = "2", text = "sızmasın", deleted = true),
            sample(id = "3", text = "")
        )
        assertEquals(listOf("1"), ExportRules.exportable(items).map { it.id })
        assertEquals("'=HYPERLINK(\"https://x\")", ExportRules.sanitizeFormulaCell("=HYPERLINK(\"https://x\")"))
        assertEquals("'+1+1", ExportRules.sanitizeFormulaCell("+1+1"))
        assertEquals("normal", ExportRules.sanitizeFormulaCell("normal"))
    }

    @Test
    fun `page rules clamp and slice cleanly`() {
        val data = (1..25).toList()
        assertEquals(2, PageRules.pageCount(data.size, 20))
        assertEquals((1..20).toList(), PageRules.slice(data, 1, 20))
        assertEquals((21..25).toList(), PageRules.slice(data, 99, 20))
        assertEquals(1, PageRules.clampPage(-3, 0, 20))
    }

    @Test
    fun `signal gate blocks exhausted stamps and detects same stamp repeat`() {
        assertEquals(
            SignalGate.Decision.Exhausted,
            SignalGate.decide(SignalGate.Signal.COPY_BUTTON, stampChanged = false, exhausted = true)
        )
        assertEquals(
            SignalGate.Decision.Idle,
            SignalGate.decide(signal = null, stampChanged = false, exhausted = false)
        )
        assertTrue(SignalGate.isSameStampRepeat(1000L, 1000L, "abc", "abc"))
        assertFalse(SignalGate.isSameStampRepeat(1001L, 1000L, "abc", "abc"))
    }

    @Test
    fun `hashing clip id uses sha256 prefix without collisions`() {
        val a = Hashing.newClipId(1_000L, "merhaba")
        val b = Hashing.newClipId(1_000L, "merhaba")
        val c = Hashing.newClipId(1_000L, "merhaba!")
        assertEquals(24, a.length)
        assertEquals(a, b)
        assertNotEquals(a, c)
    }
}
