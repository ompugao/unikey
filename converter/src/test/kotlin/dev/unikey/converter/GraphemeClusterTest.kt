package dev.unikey.converter

import dev.unikey.converter.input.GraphemeCluster
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class GraphemeClusterTest {

    @Test
    fun `computes exact UTF-16 lengths for BMP, surrogate pairs, VS16, ZWJ, skin tones, and flags`() {
        assertEquals(0, GraphemeCluster.lastCodeUnitLength(""))
        assertEquals(1, GraphemeCluster.lastCodeUnitLength("あ"))
        assertEquals(1, GraphemeCluster.lastCodeUnitLength("abc"))

        // Simple surrogate pair emoji (U+1F60A = 2 UTF-16 chars)
        assertEquals(2, GraphemeCluster.lastCodeUnitLength("😊"))
        assertEquals("abc", GraphemeCluster.dropLastGrapheme("abc😊"))

        // BMP + Variation Selector-16 (❤️ = U+2764 + U+FE0F)
        assertEquals(2, GraphemeCluster.lastCodeUnitLength("❤️"))
        assertEquals("hi", GraphemeCluster.dropLastGrapheme("hi❤️"))

        // Surrogate pair + VS16 (🖐️ = 2 + 1 = 3 UTF-16 chars)
        assertEquals(3, GraphemeCluster.lastCodeUnitLength("🖐️"))
        assertEquals("a", GraphemeCluster.dropLastGrapheme("a🖐️"))

        // ZWJ sequences (❤️‍🔥 = 5, 🧑‍💻 = 5, 👨‍👩‍👧‍👦 = 11)
        assertEquals(5, GraphemeCluster.lastCodeUnitLength("❤️‍🔥"))
        assertEquals("ok", GraphemeCluster.dropLastGrapheme("ok❤️‍🔥"))
        assertEquals(5, GraphemeCluster.lastCodeUnitLength("🧑‍💻"))
        assertEquals("dev", GraphemeCluster.dropLastGrapheme("dev🧑‍💻"))
        assertEquals(11, GraphemeCluster.lastCodeUnitLength("👨‍👩‍👧‍👦"))
        assertEquals("", GraphemeCluster.dropLastGrapheme("👨‍👩‍👧‍👦"))

        // Skin tone modifier (👍🏽 = 4)
        assertEquals(4, GraphemeCluster.lastCodeUnitLength("👍🏽"))
        assertEquals("nice", GraphemeCluster.dropLastGrapheme("nice👍🏽"))

        // Regional indicator flags (🇯🇵 = 4, 🇯🇵🇺🇸 drops only 🇺🇸)
        assertEquals(4, GraphemeCluster.lastCodeUnitLength("🇯🇵"))
        assertEquals("🇯🇵", GraphemeCluster.dropLastGrapheme("🇯🇵🇺🇸"))

        // Keycap sequence (1️⃣ = 3)
        assertEquals(3, GraphemeCluster.lastCodeUnitLength("1️⃣"))
        assertEquals("", GraphemeCluster.dropLastGrapheme("1️⃣"))
    }
}
