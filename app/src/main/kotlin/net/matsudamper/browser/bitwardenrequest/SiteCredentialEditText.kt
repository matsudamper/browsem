package net.matsudamper.browser.bitwardenrequest

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.view.ViewStructure
import android.view.inputmethod.EditorInfo
import android.widget.EditText

/**
 * 自動入力サービスに [siteOrigin] のログイン欄として扱わせる入力欄。
 * Compose の入力欄はサイトを自動入力サービスへ伝えられないため View で用意する。
 */
@SuppressLint("AppCompatCustomView", "ViewConstructor")
internal class SiteCredentialEditText(
    context: Context,
    private val siteOrigin: String,
    autofillHint: String,
    inputType: Int,
) : EditText(context) {
    init {
        this.inputType = inputType
        imeOptions = imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES
        setAutofillHints(autofillHint)
        // 有効のままだと入力値が Activity の保存状態としてシステムへ渡る
        isSaveEnabled = false
    }

    override fun onProvideAutofillStructure(structure: ViewStructure, flags: Int) {
        super.onProvideAutofillStructure(structure, flags)
        structure.setWebDomain(siteOrigin)
    }
}
