package com.example.expensesplitter

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/**
 * A user-facing message that is turned into text only when shown, so ViewModels and
 * repositories don't need a Context and the text follows the app's current language
 * (English, Spanish or Catalan, see res/values*).
 */
sealed interface UiText {
    data class Res(@StringRes val id: Int, val args: List<Any> = emptyList()) : UiText
    /** Text we can't translate, e.g. an error message coming from Google. */
    data class Raw(val text: String) : UiText

    fun resolve(context: Context): String = when (this) {
        is Raw -> text
        is Res -> context.getString(id, *args.map { if (it is UiText) it.resolve(context) else it }.toTypedArray())
    }

    companion object {
        fun res(@StringRes id: Int, vararg args: Any): UiText = Res(id, args.toList())
    }
}

@Composable
fun UiText.asString(): String = resolve(LocalContext.current)

/** An exception whose message can be shown to the user in their language. */
open class LocalizedException(val text: UiText, cause: Throwable? = null) :
    Exception(text.toString(), cause)
