package dev.unikey.converter.input

/**
 * Computes UTF-16 code unit lengths for Unicode extended grapheme clusters
 * (surrogate pairs, variation selectors, ZWJ emoji sequences, skin tones, flags, keycaps).
 */
object GraphemeCluster {

    /**
     * Returns the number of UTF-16 [Char] code units occupied by the last grapheme cluster in [text].
     * Returns 0 if [text] is empty.
     */
    fun lastCodeUnitLength(text: CharSequence): Int {
        val len = text.length
        if (len == 0) return 0

        // Handle CRLF as a single cluster
        if (len >= 2 && text[len - 1] == '\n' && text[len - 2] == '\r') {
            return 2
        }

        var cursor = len

        // Regional Indicator flag pairs (e.g., 🇯🇵 = 2 regional indicators = 4 UTF-16 chars)
        val lastCp = Character.codePointBefore(text, cursor)
        if (isRegionalIndicator(lastCp)) {
            var riCount = 0
            var scan = cursor
            while (scan > 0) {
                val cp = Character.codePointBefore(text, scan)
                if (!isRegionalIndicator(cp)) break
                riCount++
                scan -= Character.charCount(cp)
            }
            val cpLen = Character.charCount(lastCp)
            return if (riCount >= 2 && riCount % 2 == 0) {
                val prevCp = Character.codePointBefore(text, cursor - cpLen)
                cpLen + Character.charCount(prevCp)
            } else {
                cpLen
            }
        }

        while (cursor > 0) {
            // 1. Consume any trailing extending/modifier code points (VS16, skin tone, combining marks, keycap, tags)
            while (cursor > 0) {
                val cp = Character.codePointBefore(text, cursor)
                if (isTrailingExtender(cp)) {
                    cursor -= Character.charCount(cp)
                } else {
                    break
                }
            }

            // 2. Consume the base code point of this segment
            if (cursor > 0) {
                val baseCp = Character.codePointBefore(text, cursor)
                cursor -= Character.charCount(baseCp)
            }

            // 3. If immediately preceded by ZWJ (U+200D), consume ZWJ and continue to include the joined emoji
            if (cursor > 0 && Character.codePointBefore(text, cursor) == ZWJ) {
                cursor -= 1
                continue
            }

            break
        }

        return (len - cursor).coerceAtLeast(1)
    }

    fun dropLastGrapheme(text: String): String {
        val count = lastCodeUnitLength(text)
        return if (count <= 0 || count >= text.length) "" else text.substring(0, text.length - count)
    }

    private const val ZWJ = 0x200D

    private fun isRegionalIndicator(cp: Int): Boolean = cp in 0x1F1E6..0x1F1FF

    private fun isTrailingExtender(cp: Int): Boolean = when {
        cp in 0xFE00..0xFE0F -> true // Variation Selectors (incl. VS15/VS16)
        cp in 0xE0100..0xE01EF -> true // Variation Selectors Supplement
        cp in 0x1F3FB..0x1F3FF -> true // Emoji Fitzpatrick skin tone modifiers
        cp == 0x20E3 -> true // Combining Enclosing Keycap
        cp in 0xE0020..0xE007F -> true // Unicode Tag characters (subdivision flags)
        cp == ZWJ -> true // Trailing orphan ZWJ
        else -> {
            val type = Character.getType(cp)
            type == Character.NON_SPACING_MARK.toInt() || type == Character.ENCLOSING_MARK.toInt()
        }
    }
}
