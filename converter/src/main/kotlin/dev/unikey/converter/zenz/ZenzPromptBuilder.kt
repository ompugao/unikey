package dev.unikey.converter.zenz

import dev.unikey.converter.input.KanaFlickComposer

/**
 * Builds zenz-v3 / zenz-v3.2 / zenz-v3.5 compliant prompts for azooKey/Zenzai models.
 *
 * Format:
 * [\uEE03<profile>][\uEE02<leftContext>][\uEE07<rightContext>]\uEE00<katakanaInput>\uEE01
 */
object ZenzPromptBuilder {
    const val INPUT_TAG: String = "\uEE00"
    const val OUTPUT_TAG: String = "\uEE01"
    const val LEFT_CONTEXT_TAG: String = "\uEE02"
    const val PROFILE_TAG: String = "\uEE03"
    const val TOPIC_TAG: String = "\uEE04"
    const val STYLE_TAG: String = "\uEE05"
    const val PREFERENCE_TAG: String = "\uEE06"
    const val RIGHT_CONTEXT_TAG: String = "\uEE07"

    const val MAX_LEFT_CONTEXT_CHARS: Int = 40
    const val MAX_RIGHT_CONTEXT_CHARS: Int = 20
    const val MAX_PROFILE_CHARS: Int = 40

    fun build(
        hiraganaOrKatakanaInput: String,
        leftContext: String = "",
        rightContext: String = "",
        profile: String = "",
    ): String {
        val cleanInput = KanaFlickComposer.hiraganaToKatakana(sanitize(hiraganaOrKatakanaInput))
        val cleanLeft = sanitize(leftContext).takeLast(MAX_LEFT_CONTEXT_CHARS)
        val cleanRight = sanitize(rightContext).take(MAX_RIGHT_CONTEXT_CHARS)
        val cleanProfile = sanitize(profile).take(MAX_PROFILE_CHARS)

        return buildString(cleanProfile.length + cleanLeft.length + cleanRight.length + cleanInput.length + 8) {
            if (cleanProfile.isNotEmpty()) {
                append(PROFILE_TAG).append(cleanProfile)
            }
            if (cleanLeft.isNotEmpty()) {
                append(LEFT_CONTEXT_TAG).append(cleanLeft)
            }
            if (cleanRight.isNotEmpty()) {
                append(RIGHT_CONTEXT_TAG).append(cleanRight)
            }
            append(INPUT_TAG).append(cleanInput).append(OUTPUT_TAG)
        }
    }

    /**
     * Strips special Zenzai Private Use Area tags and control characters from raw text.
     */
    fun sanitize(text: String): String {
        if (text.isEmpty()) return ""
        val sb = StringBuilder(text.length)
        for (ch in text) {
            when {
                ch == '\n' || ch == '\r' || ch == '\t' -> continue
                ch in '\uEE00'..'\uEE0F' -> continue
                ch.code < 0x20 -> continue
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
