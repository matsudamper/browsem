package net.matsudamper.browser

import android.content.Intent
import android.os.Bundle
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PageShareChooserIntentTest {
    private val chooserIntent = buildPageShareChooserIntent(
        title = "Example",
        url = "https://example.com",
    )

    @Test
    fun sharesTitleAndUrlByDefault() {
        val shareIntent = chooserIntent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)

        assertEquals("Example\nhttps://example.com", shareIntent?.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test
    fun sharesOnlyUrlToGoogleAndGalaxyQuickShare() {
        val replacementExtras = chooserIntent.getBundleExtra(Intent.EXTRA_REPLACEMENT_EXTRAS)
        val packageNames = listOf(
            "com.google.android.gms",
            "com.samsung.android.app.sharelive",
            "com.samsung.android.aware.service",
        )

        assertEquals(
            packageNames.associateWith { "https://example.com" },
            packageNames.associateWith { packageName ->
                val extras: Bundle? = replacementExtras?.getBundle(packageName)
                extras?.getString(Intent.EXTRA_TEXT)
            },
        )
    }
}
