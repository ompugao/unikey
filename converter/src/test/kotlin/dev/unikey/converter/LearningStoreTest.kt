package dev.unikey.converter

import dev.unikey.converter.dict.FastDictionaryConverter
import dev.unikey.converter.dict.LearningStore
import dev.unikey.converter.dict.UserDictEntry
import dev.unikey.converter.model.CandidateSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LearningStoreTest {

    @Test
    fun frecencyKeepsHighFrequencyWordAboveSingleRecentSelectionAndDecaysOverTime() {
        var nowSec = 1_700_000_000L
        val store = LearningStore(clockSeconds = { nowSec })

        // Select "構成" 10 times
        repeat(10) {
            store.recordSelection("こうせい", "構成")
        }
        // Advance 2 hours, then select "江青" once
        nowSec += 7_200L
        store.recordSelection("こうせい", "江青")

        // High-frequency "構成" must still outrank one-off "江青"
        assertEquals(listOf("構成", "江青"), store.lookupExact("こうせい"))

        // Advance 90 days and select "公正" 4 times -> "公正" overtakes heavily decayed "構成"
        nowSec += 90L * 86_400L
        repeat(4) {
            store.recordSelection("こうせい", "公正")
        }
        assertEquals("公正", store.lookupExact("こうせい").first())
    }

    @Test
    fun singleCharPrefixSuggestsFrequentWordsAndAllowsForgettingAndEditing() {
        val store = LearningStore(clockSeconds = { 1_700_000_000L })
        val dict = FastDictionaryConverter(learningStore = store)

        // Count=1 should not clutter 1-char suggestions
        dict.recordSelection("おつかれさま", "お疲れ様です")
        assertFalse(dict.lookup("お").any { it.text == "お疲れ様です" })

        // Count>=2 surfaces on the very first character with matchedReading preserved
        dict.recordSelection("おつかれさま", "お疲れ様です")
        val oneChar = dict.lookup("お")
        val hit = oneChar.firstOrNull { it.text == "お疲れ様です" }
        assertTrue(hit != null)
        assertEquals(CandidateSource.USER_HISTORY, hit!!.source)
        assertEquals("おつかれさま", hit.matchedReading)
        assertFalse(hit.isPartial)

        // Editing reading & surface updates suggestion immediately
        assertTrue(store.updateSelection("おつかれさま", "お疲れ様です", "おつ", "お疲れ様でした！"))
        assertTrue(dict.lookup("お").any { it.text == "お疲れ様でした！" })
        assertFalse(dict.lookup("お").any { it.text == "お疲れ様です" })

        // Forgetting removes it cleanly
        assertTrue(dict.forgetSelection("おつ", "お疲れ様でした！"))
        assertFalse(dict.lookup("お").any { it.text == "お疲れ様でした！" })
    }

    @Test
    fun bigramNextWordPredictionAndForgetWork() {
        val store = LearningStore(clockSeconds = { 1_700_000_000L })
        val dict = FastDictionaryConverter(learningStore = store)

        repeat(3) { dict.recordNextWord("よろしく", "お願いします") }
        dict.recordNextWord("よろしく", "どうぞ")

        val next = dict.lookupNextWords("よろしく")
        assertEquals(listOf("お願いします", "どうぞ"), next.map { it.text })
        assertTrue(next.all { it.source == CandidateSource.NEXT_WORD })

        assertTrue(dict.forgetNextWord("よろしく", "どうぞ"))
        assertEquals(listOf("お願いします"), dict.lookupNextWords("よろしく").map { it.text })
    }

    @Test
    fun alphaTriggerSuggestionsMatchCaseInsensitively() {
        val dict = FastDictionaryConverter()
        dict.setUserDictionary(
            listOf(
                UserDictEntry("mail", "user@example.com"),
                UserDictEntry("gh", "https://github.com/ompugao"),
            )
        )

        val exact = dict.lookupAlphaSuggestions("MAIL")
        assertEquals(1, exact.size)
        assertEquals("user@example.com", exact.first().text)
        assertEquals(CandidateSource.ALPHA_SUGGEST, exact.first().source)
        assertEquals(4, exact.first().replaceBeforeCursorLength)

        val prefix = dict.lookupAlphaSuggestions("ma")
        assertEquals("user@example.com", prefix.first().text)
        assertEquals(2, prefix.first().replaceBeforeCursorLength)
    }
}
