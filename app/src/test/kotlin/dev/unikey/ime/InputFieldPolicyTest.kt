package dev.unikey.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InputFieldPolicyTest {

    @Test
    fun detectsAllPasswordVariations() {
        val variations = listOf(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD,
        )
        for (inputType in variations) {
            val policy = InputFieldPolicy.fromFlags(inputType, 0)
            assertTrue("Expected password field for $inputType", policy.isPasswordField)
            assertTrue(policy.shouldBypassConversionAndContext)
            assertTrue(policy.shouldDisableLearning)
        }
    }

    @Test
    fun normalTextFieldAllowsConversionAndLearning() {
        val policy = InputFieldPolicy.fromFlags(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            EditorInfo.IME_ACTION_NEXT,
        )
        assertFalse(policy.isPasswordField)
        assertFalse(policy.isNoPersonalizedLearning)
        assertFalse(policy.shouldBypassConversionAndContext)
        assertFalse(policy.shouldDisableLearning)
    }

    @Test
    fun incognitoFlagDisablesLearningWithoutBlockingConversion() {
        val policy = InputFieldPolicy.fromFlags(
            InputType.TYPE_CLASS_TEXT,
            EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING,
        )
        assertFalse(policy.isPasswordField)
        assertTrue(policy.isNoPersonalizedLearning)
        assertFalse(policy.shouldBypassConversionAndContext)
        assertTrue(policy.shouldDisableLearning)
    }
}
