package dev.unikey.ime

import android.view.KeyEvent
import dev.unikey.converter.HybridConversionPipeline
import dev.unikey.converter.dict.FastDictionaryConverter
import dev.unikey.converter.input.KanaFlickKey
import dev.unikey.converter.model.FlickDirection
import dev.unikey.converter.model.InvariantQuickSymbols
import dev.unikey.converter.model.KeyboardMode
import dev.unikey.converter.zenz.NeuralConverterBackend
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class InputControllerTest {

    private class FakeEditorBridge : EditorBridge {
        val committed = StringBuilder()
        var cursor: Int = 0
        var composing: String = ""
        val sentKeyEvents = mutableListOf<Int>()
        var beforeCursorCalls: Int = 0
        var afterCursorCalls: Int = 0

        override fun getTextBeforeCursor(maxChars: Int): String {
            beforeCursorCalls++
            val full = committed.substring(0, cursor) + composing
            return full.takeLast(maxChars)
        }

        override fun getTextAfterCursor(maxChars: Int): String {
            afterCursorCalls++
            return committed.substring(cursor).take(maxChars)
        }

        override fun setComposingText(text: String) {
            composing = text
        }

        override fun finishComposingText() {
            if (composing.isNotEmpty()) {
                committed.insert(cursor, composing)
                cursor += composing.length
                composing = ""
            }
        }

        override fun commitText(text: String, cursorOffsetFromEnd: Int) {
            composing = ""
            committed.insert(cursor, text)
            cursor += text.length - cursorOffsetFromEnd
        }

        override fun deleteBeforeCursor(length: Int) {
            val count = minOf(length, cursor)
            committed.delete(cursor - count, cursor)
            cursor -= count
        }

        override fun deleteOneGraphemeBeforeCursor() {
            val before = committed.substring(0, cursor)
            val count = dev.unikey.converter.input.GraphemeCluster.lastCodeUnitLength(before)
            if (count > 0) {
                deleteBeforeCursor(count)
            }
        }

        override fun sendKeyEvent(keyCode: Int) {
            sentKeyEvents.add(keyCode)
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> if (cursor > 0) cursor--
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (cursor < committed.length) cursor++
            }
        }

        override fun performEditorAction(actionId: Int): Boolean = false
    }

    private class StubNeuralBackend : NeuralConverterBackend {
        override val isLoaded: Boolean = true
        override fun cancelPending() {}
        override suspend fun generateCandidates(
            prompt: String,
            maxTokens: Int,
            maxCandidates: Int,
        ): List<String> = listOf("今日")
    }

    private fun createController(scope: TestScope, editor: FakeEditorBridge): InputController {
        val pipeline = HybridConversionPipeline(
            dictionary = FastDictionaryConverter(),
            neuralBackend = StubNeuralBackend(),
            debounceMs = 0L,
        )
        return InputController(scope = scope, pipeline = pipeline, editor = editor)
    }

    @Test
    fun modeSwitchingIsStrictlyManual() = runTest {
        val editor = FakeEditorBridge()
        val controller = createController(this, editor)

        assertEquals(KeyboardMode.KANA, controller.uiState.value.mode)

        controller.selectMode(KeyboardMode.SYMBOL)
        assertEquals(KeyboardMode.SYMBOL, controller.uiState.value.mode)

        // Typing a symbol must NOT auto-switch back to KANA
        controller.onDirectTextCommit("!")
        assertEquals(KeyboardMode.SYMBOL, controller.uiState.value.mode)
        assertEquals("!", editor.committed.toString())

        controller.selectMode(KeyboardMode.NUMBER)
        controller.onDirectTextCommit("7")
        assertEquals(KeyboardMode.NUMBER, controller.uiState.value.mode)
        assertEquals("!7", editor.committed.toString())
    }

    @Test
    fun quickSymbolBracketPairPlacesCursorInsideAndAllowsTypingInside() = runTest {
        val editor = FakeEditorBridge()
        val controller = createController(this, editor)

        val jpBrackets = InvariantQuickSymbols.defaultSpecs[4]
        controller.onQuickSymbol(jpBrackets, FlickDirection.CENTER)
        assertEquals("「」", editor.committed.toString())
        assertEquals(1, editor.cursor)

        controller.selectMode(KeyboardMode.ALPHA)
        controller.onAlphaKey("a")
        assertEquals("「a」", editor.committed.toString())
        assertEquals(2, editor.cursor)
    }

    @Test
    fun quickPunctuationSwitchesToAsciiInAlphaModeOnly() = runTest {
        val editor = FakeEditorBridge()
        val controller = createController(this, editor)
        val commaSpec = InvariantQuickSymbols.defaultSpecs[0]

        controller.onQuickSymbol(commaSpec, FlickDirection.CENTER)
        controller.selectMode(KeyboardMode.ALPHA)
        controller.onQuickSymbol(commaSpec, FlickDirection.CENTER)
        assertEquals("、,", editor.committed.toString())
    }

    @Test
    fun spaceSwipeMovesCursorAndBackspaceSwipeClearsWithUndo() = runTest {
        val editor = FakeEditorBridge()
        val controller = createController(this, editor)

        // Type "きょ" -> "きょう"
        controller.onKanaFlick(KanaFlickKey.KA, FlickDirection.LEFT) // き
        controller.onKanaFlick(KanaFlickKey.YA, FlickDirection.DOWN) // よ
        controller.onCycleKanaModifier() // ょ
        controller.onKanaFlick(KanaFlickKey.A, FlickDirection.UP) // う
        advanceUntilIdle()

        assertEquals("きょう", controller.uiState.value.composingReading)
        assertEquals("今日", controller.uiState.value.candidates.first().text)

        // Swipe left on Backspace clears entire composing buffer and arms Undo
        controller.onBackspaceSwipeClear()
        assertFalse(controller.uiState.value.isComposing)
        assertTrue(controller.uiState.value.canUndo)

        // Undo restores composing buffer
        controller.onUndoTap()
        advanceUntilIdle()
        assertEquals("きょう", controller.uiState.value.composingReading)

        // Select top candidate and test cursor swipe
        controller.onCandidateSelected(0)
        assertEquals("今日", editor.committed.toString())
        assertEquals(2, editor.cursor)

        controller.onCursorMoveSteps(-1)
        assertEquals(1, editor.cursor)
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_LEFT), editor.sentKeyEvents)
    }

    @Test
    fun emojiModeCommitsTracksRecentsAndDeletesCleanlyWithBackspace() = runTest {
        val editor = FakeEditorBridge()
        val controller = createController(this, editor)

        controller.selectMode(KeyboardMode.EMOJI)
        assertEquals(KeyboardMode.EMOJI, controller.uiState.value.mode)

        controller.selectEmojiCategory(EmojiCategory.SMILEYS)
        assertEquals(EmojiCategory.SMILEYS, controller.uiState.value.emojiCategory)

        controller.onEmojiTap("🥳")
        controller.onEmojiTap("❤️‍🔥")
        controller.onEmojiTap("🧑‍💻")
        assertEquals("🥳❤️‍🔥🧑‍💻", editor.committed.toString())
        assertEquals(KeyboardMode.EMOJI, controller.uiState.value.mode)
        assertEquals("🧑‍💻", controller.uiState.value.recentEmojis.first())

        controller.onBackspaceTap()
        assertEquals("🥳❤️‍🔥", editor.committed.toString())
        controller.onBackspaceTap()
        assertEquals("🥳", editor.committed.toString())
        controller.onBackspaceTap()
        assertEquals("", editor.committed.toString())
    }

    @Test
    fun passwordFieldBypassesConversionAndNeverStoresUndo() = runTest {
        val editor = FakeEditorBridge()
        var neuralCalls = 0
        val spyBackend = object : NeuralConverterBackend {
            override val isLoaded: Boolean = true
            override fun cancelPending() {}
            override suspend fun generateCandidates(
                prompt: String,
                maxTokens: Int,
                maxCandidates: Int,
            ): List<String> {
                neuralCalls++
                return listOf("今日")
            }
        }
        val pipeline = HybridConversionPipeline(FastDictionaryConverter(), spyBackend, debounceMs = 0L)
        val controller = InputController(scope = this, pipeline = pipeline, editor = editor)

        controller.onStartInputFlags(
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE,
        )

        // Manual mode stays unchanged; typing commits directly without composing or neural calls
        assertEquals(KeyboardMode.KANA, controller.uiState.value.mode)
        assertTrue(controller.uiState.value.fieldPolicy.isPasswordField)

        controller.onKanaFlick(KanaFlickKey.A, FlickDirection.CENTER)
        advanceUntilIdle()
        assertEquals("あ", editor.committed.toString())
        assertFalse(controller.uiState.value.isComposing)
        assertEquals(0, neuralCalls)

        controller.onBackspaceSwipeClear()
        assertEquals("", editor.committed.toString())
        assertFalse(controller.uiState.value.canUndo)
    }

    @Test
    fun incognitoFieldSkipsUserHistoryLearning() = runTest {
        val editor = FakeEditorBridge()
        val dict = FastDictionaryConverter()
        val pipeline = HybridConversionPipeline(dict, StubNeuralBackend(), debounceMs = 0L)
        val controller = InputController(scope = this, pipeline = pipeline, editor = editor)

        controller.onStartInputFlags(
            inputType = android.text.InputType.TYPE_CLASS_TEXT,
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING,
        )

        controller.onKanaFlick(KanaFlickKey.SA, FlickDirection.RIGHT) // せ
        controller.onKanaFlick(KanaFlickKey.A, FlickDirection.LEFT) // い
        controller.onKanaFlick(KanaFlickKey.TA, FlickDirection.DOWN) // と
        controller.onCycleKanaModifier() // ど
        advanceUntilIdle()

        // Pick a non-top dictionary candidate ("制度") and confirm it is NOT recorded in history
        val targetIdx = controller.uiState.value.candidates.indexOfFirst { it.text == "制度" }
        assertTrue(targetIdx >= 0)
        controller.onCandidateSelected(targetIdx)

        val nextLookup = dict.lookup("せいど")
        assertEquals("精度", nextLookup.first().text)
    }

    @Test
    fun partialCandidateCommitKeepsRemainingReadingAndResetsExpansion() = runTest {
        val editor = FakeEditorBridge()
        val dict = FastDictionaryConverter()
        val noZenz = object : NeuralConverterBackend {
            override val isLoaded: Boolean = false
            override fun cancelPending() {}
            override suspend fun generateCandidates(prompt: String, maxTokens: Int, maxCandidates: Int): List<String> =
                emptyList()
        }
        val pipeline = HybridConversionPipeline(dict, noZenz, debounceMs = 0L)
        val controller = InputController(scope = this, pipeline = pipeline, editor = editor)

        // Type "へんかんせいど" (変換 + 制度/精度)
        controller.onKanaFlick(KanaFlickKey.HA, FlickDirection.RIGHT) // へ
        controller.onKanaFlick(KanaFlickKey.WA, FlickDirection.UP) // ん
        controller.onKanaFlick(KanaFlickKey.KA, FlickDirection.CENTER) // か
        controller.onKanaFlick(KanaFlickKey.WA, FlickDirection.UP) // ん
        controller.onKanaFlick(KanaFlickKey.SA, FlickDirection.RIGHT) // せ
        controller.onKanaFlick(KanaFlickKey.A, FlickDirection.LEFT) // い
        controller.onKanaFlick(KanaFlickKey.TA, FlickDirection.DOWN) // と
        controller.onCycleKanaModifier() // ど
        advanceUntilIdle()

        assertEquals("へんかんせいど", controller.uiState.value.composingReading)

        // Toggle expanded candidate view on
        controller.toggleCandidateExpanded()
        assertTrue(controller.uiState.value.isCandidateExpanded)

        // Select partial candidate "変換" (consumedReadingLength == 4)
        val partialIdx = controller.uiState.value.candidates.indexOfFirst {
            it.isPartial && it.text == "変換" && it.consumedReadingLength == 4
        }
        assertTrue("Expected partial candidate 変換", partialIdx >= 0)
        controller.onCandidateSelected(partialIdx)
        advanceUntilIdle()

        assertEquals("変換", editor.committed.toString())
        assertEquals("せいど", controller.uiState.value.composingReading)
        assertFalse(controller.uiState.value.isCandidateExpanded)
        assertTrue(controller.uiState.value.candidates.any { !it.isPartial && it.text == "精度" })
    }

    @Test
    fun nextWordPredictionChainsAndCanBeForgottenByLongPress() = runTest {
        val editor = FakeEditorBridge()
        val dict = FastDictionaryConverter()
        dict.recordNextWord("よろしく", "お願いします")
        dict.recordNextWord("お願いします", "！")
        val noZenz = object : NeuralConverterBackend {
            override val isLoaded: Boolean = false
            override fun cancelPending() {}
            override suspend fun generateCandidates(prompt: String, maxTokens: Int, maxCandidates: Int): List<String> =
                emptyList()
        }
        val pipeline = HybridConversionPipeline(dict, noZenz, debounceMs = 0L)
        val controller = InputController(scope = this, pipeline = pipeline, editor = editor)

        // Type "よろしく" and select literal "よろしく"
        controller.onKanaFlick(KanaFlickKey.YA, FlickDirection.DOWN) // よ
        controller.onKanaFlick(KanaFlickKey.RA, FlickDirection.DOWN) // ろ
        controller.onKanaFlick(KanaFlickKey.SA, FlickDirection.LEFT) // し
        controller.onKanaFlick(KanaFlickKey.KA, FlickDirection.UP) // く
        advanceUntilIdle()

        val idx = controller.uiState.value.candidates.indexOfFirst { it.text == "よろしく" }
        assertTrue(idx >= 0)
        controller.onCandidateSelected(idx)

        // Next-word candidate "お願いします" should appear immediately
        assertEquals(listOf("お願いします"), controller.uiState.value.nextWordCandidates.map { it.text })

        // Tap next-word -> commits and chains to "！"
        controller.onNextWordSelected(0)
        assertEquals("よろしくお願いします", editor.committed.toString())
        assertEquals(listOf("！"), controller.uiState.value.nextWordCandidates.map { it.text })

        // Long-press and forget "！"
        val bang = controller.uiState.value.nextWordCandidates.first()
        controller.onCandidateLongPress(bang)
        assertEquals(bang, controller.uiState.value.inspectedCandidate)
        controller.onForgetInspectedCandidate()
        assertTrue(controller.uiState.value.nextWordCandidates.isEmpty())
    }

    @Test
    fun alphaModeNonBlockingSuggestReplacesTriggerTokenAndIsDisabledInPasswords() = runTest {
        val editor = FakeEditorBridge()
        val dict = FastDictionaryConverter()
        dict.setUserDictionary(listOf(dev.unikey.converter.dict.UserDictEntry("mail", "user@example.com")))
        val noZenz = object : NeuralConverterBackend {
            override val isLoaded: Boolean = false
            override fun cancelPending() {}
            override suspend fun generateCandidates(prompt: String, maxTokens: Int, maxCandidates: Int): List<String> =
                emptyList()
        }
        val pipeline = HybridConversionPipeline(dict, noZenz, debounceMs = 0L)
        val controller = InputController(scope = this, pipeline = pipeline, editor = editor)

        controller.selectMode(KeyboardMode.ALPHA)
        controller.onAlphaKey("m")
        controller.onAlphaKey("a")
        controller.onAlphaKey("i")
        controller.onAlphaKey("l")

        assertEquals("mail", editor.committed.toString())
        assertEquals(listOf("user@example.com"), controller.uiState.value.alphaSuggestCandidates.map { it.text })

        controller.onAlphaSuggestSelected(0)
        assertEquals("user@example.com", editor.committed.toString())
        assertTrue(controller.uiState.value.alphaSuggestCandidates.isEmpty())

        // Switch to a password field: alpha suggestions must stay disabled
        controller.onStartInputFlags(
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD,
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE,
        )
        controller.onAlphaKey("m")
        controller.onAlphaKey("a")
        controller.onAlphaKey("i")
        controller.onAlphaKey("l")
        assertTrue(controller.uiState.value.alphaSuggestCandidates.isEmpty())
    }

    @Test
    fun alphaModeAutoLearnsEmailsAndSuggestsOnNextInput() = runTest {
        val editor = FakeEditorBridge()
        val dict = FastDictionaryConverter()
        val noZenz = object : NeuralConverterBackend {
            override val isLoaded: Boolean = false
            override fun cancelPending() {}
            override suspend fun generateCandidates(prompt: String, maxTokens: Int, maxCandidates: Int): List<String> =
                emptyList()
        }
        val pipeline = HybridConversionPipeline(dict, noZenz, debounceMs = 0L)
        val controller = InputController(scope = this, pipeline = pipeline, editor = editor)

        val dotSpec = InvariantQuickSymbols.defaultSpecs[1] // . in ALPHA
        val atSpec = InvariantQuickSymbols.defaultSpecs[8] // @

        controller.selectMode(KeyboardMode.ALPHA)
        for (ch in "alice") controller.onAlphaKey(ch.toString())
        controller.onQuickSymbol(dotSpec, FlickDirection.CENTER)
        for (ch in "smith") controller.onAlphaKey(ch.toString())
        controller.onQuickSymbol(atSpec, FlickDirection.CENTER)
        for (ch in "example") controller.onAlphaKey(ch.toString())
        controller.onQuickSymbol(dotSpec, FlickDirection.CENTER)
        for (ch in "com") controller.onAlphaKey(ch.toString())

        assertEquals("alice.smith@example.com", editor.committed.toString())

        // Finish input (e.g. moving focus from email box to next field) triggers automatic learning
        controller.onFinishInput()
        assertTrue(dict.snapshotLearnedEntries().any { it.surface == "alice.smith@example.com" })

        // Pure numeric token must NOT be auto-learned
        editor.committed.clear()
        editor.cursor = 0
        controller.onDirectTextCommit("1")
        controller.onDirectTextCommit("2")
        controller.onDirectTextCommit("3")
        controller.onDirectTextCommit("4")
        controller.onSpaceTap()
        assertFalse(dict.snapshotLearnedEntries().any { it.surface == "1234" })

        // Next time user types "al" in Alpha mode, email is suggested and replaces "al" on tap
        editor.committed.clear()
        editor.cursor = 0
        controller.onAlphaKey("a")
        controller.onAlphaKey("l")
        assertEquals(listOf("alice.smith@example.com"), controller.uiState.value.alphaSuggestCandidates.map { it.text })

        controller.onAlphaSuggestSelected(0)
        assertEquals("alice.smith@example.com", editor.committed.toString())
    }

    @Test
    fun composingCachesSurroundingContextIpcAcrossKeystrokes() = runTest {
        val editor = FakeEditorBridge()
        editor.committed.append("変換の")
        editor.cursor = editor.committed.length
        val controller = createController(this, editor)

        // Type 4 kana chars ("せいど" + "が") in a single composing session
        controller.onKanaFlick(KanaFlickKey.SA, FlickDirection.RIGHT) // せ
        controller.onKanaFlick(KanaFlickKey.A, FlickDirection.LEFT) // い
        controller.onKanaFlick(KanaFlickKey.TA, FlickDirection.DOWN) // と
        controller.onCycleKanaModifier() // ど
        advanceUntilIdle()

        assertEquals(1, editor.beforeCursorCalls)
        assertEquals(1, editor.afterCursorCalls)

        // Commit clears cache; next composing session fetches fresh context once
        controller.onCandidateSelected(0)
        controller.onKanaFlick(KanaFlickKey.KA, FlickDirection.CENTER) // か
        controller.onKanaFlick(KanaFlickKey.WA, FlickDirection.UP) // ん
        advanceUntilIdle()

        assertEquals(2, editor.beforeCursorCalls)
        assertEquals(2, editor.afterCursorCalls)
    }
}
