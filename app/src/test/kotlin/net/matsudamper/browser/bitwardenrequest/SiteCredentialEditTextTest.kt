package net.matsudamper.browser.bitwardenrequest

import android.app.Activity
import android.app.Application
import android.app.assist.AssistStructure
import android.os.Looper
import android.text.InputType
import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SiteCredentialEditTextTest {
    @Test
    fun `自動入力サービスへサイトのログイン欄として渡す`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        activity.setContentView(
            SiteCredentialEditText(
                context = activity,
                siteOrigin = "https://account.example.com",
                autofillHint = View.AUTOFILL_HINT_USERNAME,
                inputType = InputType.TYPE_CLASS_TEXT,
            ),
        )

        val field = activity.autofillNodes().single { it.className == "android.widget.EditText" }

        assertEquals("https", field.webScheme)
        assertEquals("account.example.com", field.webDomain)
        assertTrue(View.AUTOFILL_HINT_USERNAME in field.autofillHints.orEmpty())
    }

    /** 自動入力サービスが受け取るものと同じ構造を、フレームワークの実装で組み立てる */
    private fun Activity.autofillNodes(): List<AssistStructure.ViewNode> {
        val structure = AssistStructure::class.java
            .getDeclaredConstructor(Activity::class.java, Boolean::class.java, Int::class.java)
            .apply { isAccessible = true }
            .newInstance(this, true, 0)
        shadowOf(Looper.getMainLooper()).idle()
        return (0 until structure.windowNodeCount).flatMap { structure.getWindowNodeAt(it).rootViewNode.flatten() }
    }

    private fun AssistStructure.ViewNode.flatten(): List<AssistStructure.ViewNode> {
        return listOf(this) + (0 until childCount).flatMap { getChildAt(it).flatten() }
    }
}
