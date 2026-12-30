package dev.unikey.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo

/**
 * Privacy & input policy derived from Android's EditorInfo bitflags.
 * Kept pure on primitive Int flags so it is 100% JVM unit-testable without Robolectric.
 */
data class InputFieldPolicy(
    val isPasswordField: Boolean = false,
    val isNoPersonalizedLearning: Boolean = false,
) {
    val shouldBypassConversionAndContext: Boolean get() = isPasswordField
    val shouldDisableLearning: Boolean get() = isPasswordField || isNoPersonalizedLearning

    companion object {
        fun fromEditorInfo(info: EditorInfo?): InputFieldPolicy =
            if (info == null) InputFieldPolicy() else fromFlags(info.inputType, info.imeOptions)

        fun fromFlags(inputType: Int, imeOptions: Int): InputFieldPolicy {
            val clazz = inputType and InputType.TYPE_MASK_CLASS
            val variation = inputType and InputType.TYPE_MASK_VARIATION

            val isPassword = when (clazz) {
                InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD

                InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
                else -> false
            }

            val noLearning = (imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0

            return InputFieldPolicy(
                isPasswordField = isPassword,
                isNoPersonalizedLearning = noLearning,
            )
        }
    }
}
