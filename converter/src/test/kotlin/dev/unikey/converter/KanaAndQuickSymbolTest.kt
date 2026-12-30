package dev.unikey.converter

import dev.unikey.converter.input.KanaFlickComposer
import dev.unikey.converter.input.KanaFlickKey
import dev.unikey.converter.model.FlickDirection
import dev.unikey.converter.model.InvariantQuickSymbols
import dev.unikey.converter.model.KeyboardMode
import dev.unikey.converter.zenz.ZenzPromptBuilder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class KanaAndQuickSymbolTest {

    @Test
    fun `5-way flick resolves all directions accurately`() {
        assertEquals("あ", KanaFlickComposer.resolveFlick(KanaFlickKey.A, FlickDirection.CENTER))
        assertEquals("い", KanaFlickComposer.resolveFlick(KanaFlickKey.A, FlickDirection.LEFT))
        assertEquals("う", KanaFlickComposer.resolveFlick(KanaFlickKey.A, FlickDirection.UP))
        assertEquals("え", KanaFlickComposer.resolveFlick(KanaFlickKey.A, FlickDirection.RIGHT))
        assertEquals("お", KanaFlickComposer.resolveFlick(KanaFlickKey.A, FlickDirection.DOWN))
        assertEquals("ん", KanaFlickComposer.resolveFlick(KanaFlickKey.WA, FlickDirection.UP))
        assertEquals("を", KanaFlickComposer.resolveFlick(KanaFlickKey.WA, FlickDirection.LEFT))
    }

    @Test
    fun `dakuten, handakuten, and small kana cycle properly`() {
        assertEquals("が", KanaFlickComposer.cycleLastCharModifier("か"))
        assertEquals("か", KanaFlickComposer.cycleLastCharModifier("が"))

        assertEquals("ば", KanaFlickComposer.cycleLastCharModifier("は"))
        assertEquals("ぱ", KanaFlickComposer.cycleLastCharModifier("ば"))
        assertEquals("は", KanaFlickComposer.cycleLastCharModifier("ぱ"))

        assertEquals("っ", KanaFlickComposer.cycleLastCharModifier("つ"))
        assertEquals("づ", KanaFlickComposer.cycleLastCharModifier("っ"))
        assertEquals("つ", KanaFlickComposer.cycleLastCharModifier("づ"))

        assertEquals("ぁ", KanaFlickComposer.cycleLastCharModifier("あ"))
        assertEquals("ぅ", KanaFlickComposer.cycleLastCharModifier("う"))
        assertEquals("ゔ", KanaFlickComposer.cycleLastCharModifier("ぅ"))
        assertEquals("う", KanaFlickComposer.cycleLastCharModifier("ゔ"))

        assertTrue(KanaFlickComposer.canModifyLastChar("き"))
        assertFalse(KanaFlickComposer.canModifyLastChar("ん"))
    }

    @Test
    fun `hiragana converts to katakana and half-width katakana`() {
        assertEquals("セイドガタカイ", KanaFlickComposer.hiraganaToKatakana("せいどがたかい"))
        assertEquals("せいどがたかい", KanaFlickComposer.katakanaToHiragana("セイドガタカイ"))
        assertEquals("ｾｲﾄﾞｶﾞﾀｶｲ", KanaFlickComposer.toHalfWidthKatakana("せいどがたかい"))
    }

    @Test
    fun `quick symbol bar switches leftmost 4 punctuation keys in ALPHA mode only`() {
        val specs = InvariantQuickSymbols.defaultSpecs
        assertEquals(10, specs.size)

        val kanaLabels = specs.map { it.resolveLabel(KeyboardMode.KANA, autoAsciiInAlpha = true) }
        assertEquals(listOf("、", "。", "？", "！", "「」", "()", "-", "/", "@", ":"), kanaLabels)

        val alphaLabels = specs.map { it.resolveLabel(KeyboardMode.ALPHA, autoAsciiInAlpha = true) }
        assertEquals(listOf(",", ".", "?", "!", "「」", "()", "-", "/", "@", ":"), alphaLabels)

        val alphaFixedLabels = specs.map { it.resolveLabel(KeyboardMode.ALPHA, autoAsciiInAlpha = false) }
        assertEquals(kanaLabels, alphaFixedLabels)

        val numberLabels = specs.map { it.resolveLabel(KeyboardMode.NUMBER, autoAsciiInAlpha = true) }
        assertEquals(kanaLabels, numberLabels)
    }

    @Test
    fun `bracket quick symbols insert pairs with cursor offset 1 and support single-side flicks`() {
        val jpBrackets = InvariantQuickSymbols.defaultSpecs[4]
        val tapAction = jpBrackets.resolveAction(KeyboardMode.KANA, FlickDirection.CENTER, true)
        assertEquals("「」", tapAction.text)
        assertEquals(1, tapAction.cursorOffsetFromEnd)

        assertEquals("「", jpBrackets.resolveAction(KeyboardMode.KANA, FlickDirection.LEFT, true).text)
        assertEquals(0, jpBrackets.resolveAction(KeyboardMode.KANA, FlickDirection.LEFT, true).cursorOffsetFromEnd)
        assertEquals("」", jpBrackets.resolveAction(KeyboardMode.KANA, FlickDirection.RIGHT, true).text)

        val parens = InvariantQuickSymbols.defaultSpecs[5]
        val parenTap = parens.resolveAction(KeyboardMode.ALPHA, FlickDirection.CENTER, true)
        assertEquals("()", parenTap.text)
        assertEquals(1, parenTap.cursorOffsetFromEnd)
        assertEquals("(", parens.resolveAction(KeyboardMode.ALPHA, FlickDirection.LEFT, true).text)
        assertEquals(")", parens.resolveAction(KeyboardMode.ALPHA, FlickDirection.RIGHT, true).text)
    }

    @Test
    fun `zenz prompt builder formats tags, katakana conversion, and context limits`() {
        val prompt = ZenzPromptBuilder.build(
            hiraganaOrKatakanaInput = "せいどがたかい",
            leftContext = "変換の\n",
            rightContext = "です",
            profile = "開発者",
        )
        assertEquals("\uEE03開発者\uEE02変換の\uEE07です\uEE00セイドガタカイ\uEE01", prompt)

        val longLeft = "あ".repeat(100)
        val trimmed = ZenzPromptBuilder.build("てすと", leftContext = longLeft)
        assertEquals("\uEE02" + "あ".repeat(40) + "\uEE00テスト\uEE01", trimmed)
    }
}
