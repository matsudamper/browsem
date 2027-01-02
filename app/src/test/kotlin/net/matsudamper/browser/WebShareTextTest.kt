package net.matsudamper.browser

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WebShareTextTest {
    @Test
    fun buildWebShareBody_joinsTextAndUriWithNewline() {
        assertEquals(
            "Example text\nhttps://example.com",
            buildWebShareBody("Example text", "https://example.com"),
        )
    }

    @Test
    fun buildWebShareBody_returnsTextOnlyWhenUriMissing() {
        assertEquals("Example text", buildWebShareBody("Example text", null))
    }

    @Test
    fun buildWebShareBody_returnsUriOnlyWhenTextMissing() {
        assertEquals("https://example.com", buildWebShareBody(null, "https://example.com"))
    }

    @Test
    fun buildWebShareBody_returnsEmptyWhenBothMissing() {
        assertEquals("", buildWebShareBody(null, null))
    }

    @Test
    fun buildWebShareBody_preservesLeadingAndTrailingWhitespace() {
        assertEquals("  indented text\n", buildWebShareBody("  indented text\n", null))
    }

    @Test
    fun hasWebShareContent_returnsTrueWhenWhitespaceOnlyFieldsAreExcluded() {
        assertTrue(hasWebShareContent("  title  ", null, null))
        assertFalse(hasWebShareContent("   ", null, null))
    }

    @Test
    fun buildPlainTextShareIntent_putsSubjectWithoutTrimming() {
        val intent = buildPlainTextShareIntent(body = "", subject = "  title  ")
        assertEquals(null, intent.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals("  title  ", intent.getStringExtra(Intent.EXTRA_SUBJECT))
    }

    @Test
    fun buildPlainTextShareIntent_putsSubjectWhenBodyEmpty() {
        val intent = buildPlainTextShareIntent(body = "", subject = "Share title")
        assertEquals(null, intent.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals("Share title", intent.getStringExtra(Intent.EXTRA_SUBJECT))
    }
}
