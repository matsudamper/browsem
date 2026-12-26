package net.matsudamper.browser

import android.content.Intent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchIntentDeepLinkPolicyTest {

    @Test
    fun `新しく起動された Activity の Intent は処理する`() {
        assertTrue(
            LaunchIntentDeepLinkPolicy.shouldDispatch(
                isActivityRecreated = false,
                intentFlags = Intent.FLAG_ACTIVITY_NEW_TASK,
            ),
        )
    }

    @Test
    fun `作り直された Activity に渡し直された Intent は処理しない`() {
        assertFalse(
            LaunchIntentDeepLinkPolicy.shouldDispatch(
                isActivityRecreated = true,
                intentFlags = Intent.FLAG_ACTIVITY_NEW_TASK,
            ),
        )
    }

    @Test
    fun `Recents からの起動で渡し直された Intent は処理しない`() {
        assertFalse(
            LaunchIntentDeepLinkPolicy.shouldDispatch(
                isActivityRecreated = false,
                intentFlags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY,
            ),
        )
    }
}
