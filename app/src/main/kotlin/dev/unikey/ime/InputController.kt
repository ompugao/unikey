package dev.unikey.ime

import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import dev.unikey.converter.HybridConversionPipeline
import dev.unikey.converter.input.GraphemeCluster
import dev.unikey.converter.input.KanaFlickComposer
import dev.unikey.converter.input.KanaFlickKey
import dev.unikey.converter.model.Candidate
import dev.unikey.converter.model.CandidateSource
import dev.unikey.converter.model.FlickDirection
import dev.unikey.converter.model.KeyboardMode
import dev.unikey.converter.model.QuickSymbolAction
import dev.unikey.converter.model.QuickSymbolSpec
import dev.unikey.data.UnikeySettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Abstraction over Android's [InputConnection] so [InputController] can be unit-tested on the JVM.
 */
interface EditorBridge {
    fun getTextBeforeCursor(maxChars: Int): String
    fun getTextAfterCursor(maxChars: Int): String
    fun setComposingText(text: String)
    fun finishComposingText()
    fun commitText(text: String, cursorOffsetFromEnd: Int = 0)
    fun deleteBeforeCursor(length: Int)
    fun deleteOneGraphemeBeforeCursor()
    fun sendKeyEvent(keyCode: Int)
    fun performEditorAction(actionId: Int): Boolean
}

class AndroidEditorBridge(
    private val inputConnectionProvider: () -> InputConnection?,
) : EditorBridge {
    private val ic: InputConnection? get() = inputConnectionProvider()

    override fun getTextBeforeCursor(maxChars: Int): String =
        ic?.getTextBeforeCursor(maxChars, 0)?.toString().orEmpty()

    override fun getTextAfterCursor(maxChars: Int): String =
        ic?.getTextAfterCursor(maxChars, 0)?.toString().orEmpty()

    override fun setComposingText(text: String) {
        ic?.setComposingText(text, 1)
    }

    override fun finishComposingText() {
        ic?.finishComposingText()
    }

    override fun commitText(text: String, cursorOffsetFromEnd: Int) {
        val conn = ic ?: return
        if (cursorOffsetFromEnd <= 0 || cursorOffsetFromEnd >= text.length) {
            conn.commitText(text, 1)
            return
        }
        val splitIdx = text.length - cursorOffsetFromEnd
        val before = text.substring(0, splitIdx)
        val after = text.substring(splitIdx)
        conn.beginBatchEdit()
        conn.commitText(before, 1)
        conn.commitText(after, 0)
        conn.endBatchEdit()
    }

    override fun deleteBeforeCursor(length: Int) {
        val conn = ic ?: return
        if (length <= 0) return
        val selected = conn.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            conn.commitText("", 1)
        } else {
            conn.deleteSurroundingText(length, 0)
        }
    }

    override fun deleteOneGraphemeBeforeCursor() {
        val conn = ic ?: return
        val selected = conn.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            conn.commitText("", 1)
            return
        }
        val before = conn.getTextBeforeCursor(32, 0)
        if (before.isNullOrEmpty()) {
            sendKeyEvent(KeyEvent.KEYCODE_DEL)
            return
        }
        val codeUnitLen = GraphemeCluster.lastCodeUnitLength(before)
        if (codeUnitLen > 0) {
            conn.deleteSurroundingText(codeUnitLen, 0)
        }
    }

    override fun sendKeyEvent(keyCode: Int) {
        val conn = ic ?: return
        conn.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        conn.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    override fun performEditorAction(actionId: Int): Boolean =
        ic?.performEditorAction(actionId) ?: false
}

enum class ShiftState {
    OFF,
    SINGLE,
    CAPS_LOCK,
}

private sealed interface UndoRecord {
    data class Committed(val reading: String, val committedText: String) : UndoRecord
    data class DeletedText(val text: String) : UndoRecord
    data class ClearedComposing(val reading: String) : UndoRecord
}

data class ImeUiState(
    val mode: KeyboardMode = KeyboardMode.KANA,
    val composingReading: String = "",
    val displayedComposing: String = "",
    val candidates: List<Candidate> = emptyList(),
    val nextWordCandidates: List<Candidate> = emptyList(),
    val alphaSuggestCandidates: List<Candidate> = emptyList(),
    val inspectedCandidate: Candidate? = null,
    val selectedCandidateIndex: Int = -1,
    val isCandidateExpanded: Boolean = false,
    val isNeuralPending: Boolean = false,
    val isZenzaiLoaded: Boolean = false,
    val shiftState: ShiftState = ShiftState.OFF,
    val symbolCategory: SymbolCategory = SymbolCategory.BASIC,
    val emojiCategory: EmojiCategory = EmojiCategory.RECENT,
    val recentEmojis: List<String> = emptyList(),
    val canUndo: Boolean = false,
    val enterActionLabel: String = "改行",
    val fieldPolicy: InputFieldPolicy = InputFieldPolicy(),
    val settings: UnikeySettings = UnikeySettings(),
) {
    val isComposing: Boolean get() = composingReading.isNotEmpty()
    val effectiveEnterLabel: String get() = if (isComposing) "確定" else enterActionLabel
}

/**
 * Single source of truth for Unikey IME state and actions.
 * Enforces manual-only mode switching for maximum predictability.
 */
class InputController(
    private val scope: CoroutineScope,
    private val pipeline: HybridConversionPipeline,
    private val editor: EditorBridge,
    private val onRecentEmojisChanged: (List<String>) -> Unit = {},
) {
    private val _uiState = MutableStateFlow(ImeUiState())
    val uiState: StateFlow<ImeUiState> = _uiState.asStateFlow()

    private var conversionJob: Job? = null
    private var lastUndo: UndoRecord? = null
    private var lastCommittedSurface: String = ""
    private var hasTypedAlphaSinceBoundary: Boolean = false
    private var cachedLeftContext: String? = null
    private var cachedRightContext: String? = null
    private var imeActionId: Int = EditorInfo.IME_ACTION_NONE
    private var isMultiLine: Boolean = true

    fun updateSettings(settings: UnikeySettings) {
        _uiState.update { state ->
            val mergedRecents = if (state.recentEmojis.isEmpty() && settings.recentEmojis.isNotEmpty()) {
                settings.recentEmojis
            } else {
                state.recentEmojis
            }
            val nextWords = if (settings.nextWordPredictionEnabled) state.nextWordCandidates else emptyList()
            state.copy(
                settings = settings,
                recentEmojis = mergedRecents,
                nextWordCandidates = nextWords,
            )
        }
    }

    fun updateZenzaiLoaded(loaded: Boolean) {
        _uiState.update { it.copy(isZenzaiLoaded = loaded) }
    }

    fun onStartInput(editorInfo: EditorInfo?) {
        onStartInputFlags(
            inputType = editorInfo?.inputType ?: 0,
            imeOptions = editorInfo?.imeOptions ?: 0,
        )
    }

    fun onStartInputFlags(inputType: Int, imeOptions: Int) {
        clearComposingInternal(finishInEditor = false)
        lastUndo = null
        lastCommittedSurface = ""
        hasTypedAlphaSinceBoundary = false

        val action = imeOptions and EditorInfo.IME_MASK_ACTION
        val noEnterAction = (imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        isMultiLine = (inputType and EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE) != 0

        imeActionId = if (noEnterAction) EditorInfo.IME_ACTION_NONE else action
        val label = when (imeActionId) {
            EditorInfo.IME_ACTION_SEARCH -> "検索"
            EditorInfo.IME_ACTION_SEND -> "送信"
            EditorInfo.IME_ACTION_GO -> "移動"
            EditorInfo.IME_ACTION_NEXT -> "次へ"
            EditorInfo.IME_ACTION_DONE -> "完了"
            else -> "改行"
        }

        val policy = InputFieldPolicy.fromFlags(inputType, imeOptions)

        _uiState.update {
            it.copy(
                canUndo = false,
                enterActionLabel = label,
                shiftState = ShiftState.OFF,
                fieldPolicy = policy,
                nextWordCandidates = emptyList(),
                alphaSuggestCandidates = emptyList(),
                inspectedCandidate = null,
            )
        }
    }

    fun onFinishInput() {
        learnTrailingAlphaTokenIfEligible()
        conversionJob?.cancel()
        pipeline.cancelActiveNeuralInference()
        lastCommittedSurface = ""
        hasTypedAlphaSinceBoundary = false
        clearComposingInternal(finishInEditor = false)
        _uiState.update {
            it.copy(
                nextWordCandidates = emptyList(),
                alphaSuggestCandidates = emptyList(),
                inspectedCandidate = null,
            )
        }
    }

    /**
     * Explicit, manual-only mode switch from the Invariant Bottom Dock.
     */
    fun selectMode(target: KeyboardMode) {
        if (_uiState.value.mode == target) return
        if (_uiState.value.isComposing) {
            commitCurrentComposing()
        }
        learnTrailingAlphaTokenIfEligible()
        hasTypedAlphaSinceBoundary = false
        _uiState.update {
            it.copy(
                mode = target,
                nextWordCandidates = emptyList(),
                alphaSuggestCandidates = emptyList(),
                inspectedCandidate = null,
            )
        }
    }

    fun selectSymbolCategory(category: SymbolCategory) {
        _uiState.update { it.copy(symbolCategory = category) }
    }

    fun selectEmojiCategory(category: EmojiCategory) {
        _uiState.update { it.copy(emojiCategory = category) }
    }

    fun onEmojiTap(emoji: String) {
        if (_uiState.value.isComposing) {
            commitCurrentComposing()
        }
        learnTrailingAlphaTokenIfEligible()
        editor.commitText(emoji)
        clearTransientSuggestions()
        clearUndo()
        val base = _uiState.value.recentEmojis.ifEmpty { EmojiCatalog.defaultRecents }
        val updated = (listOf(emoji) + base.filterNot { it == emoji }).take(32)
        _uiState.update { it.copy(recentEmojis = updated) }
        onRecentEmojisChanged(updated)
    }

    fun onKanaFlick(key: KanaFlickKey, direction: FlickDirection) {
        val text = KanaFlickComposer.resolveFlick(key, direction)
        // Never send password fields through composing, dictionary, or Zenzai context
        if (_uiState.value.fieldPolicy.shouldBypassConversionAndContext) {
            editor.commitText(text)
            clearTransientSuggestions()
            clearUndo()
            return
        }
        if (key == KanaFlickKey.PUNCT) {
            if (_uiState.value.isComposing) {
                commitCurrentComposing()
            }
            editor.commitText(text)
            clearTransientSuggestions()
            clearUndo()
            return
        }
        appendToComposing(text)
    }

    fun onCycleKanaModifier() {
        val reading = _uiState.value.composingReading
        if (reading.isEmpty()) return
        val updated = KanaFlickComposer.cycleLastCharModifier(reading)
        if (updated != reading) {
            updateComposingReading(updated)
        }
    }

    fun onCycleScript() {
        val state = _uiState.value
        if (!state.isComposing) return
        val reading = state.composingReading
        val kata = KanaFlickComposer.hiraganaToKatakana(reading)
        val halfKata = KanaFlickComposer.toHalfWidthKatakana(reading)
        val nextText = when (state.displayedComposing) {
            reading -> kata
            kata -> if (halfKata != kata) halfKata else reading
            else -> reading
        }
        editor.setComposingText(nextText)
        _uiState.update { it.copy(displayedComposing = nextText, selectedCandidateIndex = -1) }
    }

    fun onAlphaKey(baseLower: String) {
        val state = _uiState.value
        if (state.isComposing) {
            commitCurrentComposing()
        }
        val output = when (state.shiftState) {
            ShiftState.OFF -> baseLower
            ShiftState.SINGLE, ShiftState.CAPS_LOCK -> baseLower.uppercase()
        }
        editor.commitText(output)
        lastCommittedSurface = ""
        hasTypedAlphaSinceBoundary = true
        if (state.shiftState == ShiftState.SINGLE) {
            _uiState.update { it.copy(shiftState = ShiftState.OFF) }
        }
        _uiState.update { it.copy(nextWordCandidates = emptyList(), inspectedCandidate = null) }
        clearUndo()
        refreshAlphaSuggestions()
    }

    fun onShiftTap() {
        _uiState.update {
            val next = when (it.shiftState) {
                ShiftState.OFF -> ShiftState.SINGLE
                ShiftState.SINGLE -> ShiftState.CAPS_LOCK
                ShiftState.CAPS_LOCK -> ShiftState.OFF
            }
            it.copy(shiftState = next)
        }
    }

    fun onDirectTextCommit(text: String) {
        if (_uiState.value.isComposing) {
            commitCurrentComposing()
        }
        val continuesAlphaToken = _uiState.value.mode == KeyboardMode.ALPHA &&
            text.isNotEmpty() &&
            text.all { isAlphaTriggerChar(it) }
        if (!continuesAlphaToken) {
            learnTrailingAlphaTokenIfEligible()
        }
        editor.commitText(text)
        if (continuesAlphaToken) {
            lastCommittedSurface = ""
            hasTypedAlphaSinceBoundary = true
            _uiState.update { it.copy(nextWordCandidates = emptyList(), inspectedCandidate = null) }
            clearUndo()
            refreshAlphaSuggestions()
        } else {
            clearTransientSuggestions()
            clearUndo()
        }
    }

    fun onQuickSymbol(spec: QuickSymbolSpec, direction: FlickDirection) {
        val state = _uiState.value
        val action = spec.resolveAction(
            mode = state.mode,
            direction = direction,
            autoAsciiInAlpha = state.settings.autoAsciiQuickPunctuation,
        )
        onSymbolAction(action)
    }

    fun onSymbolAction(action: QuickSymbolAction) {
        if (_uiState.value.isComposing) {
            commitCurrentComposing()
        }
        val continuesAlphaToken = _uiState.value.mode == KeyboardMode.ALPHA &&
            action.cursorOffsetFromEnd == 0 &&
            action.text.isNotEmpty() &&
            action.text.all { isAlphaTriggerChar(it) }
        if (!continuesAlphaToken) {
            learnTrailingAlphaTokenIfEligible()
        }
        editor.commitText(action.text, action.cursorOffsetFromEnd)
        if (continuesAlphaToken) {
            lastCommittedSurface = ""
            hasTypedAlphaSinceBoundary = true
            _uiState.update { it.copy(nextWordCandidates = emptyList(), inspectedCandidate = null) }
            clearUndo()
            refreshAlphaSuggestions()
        } else {
            clearTransientSuggestions()
            clearUndo()
        }
    }

    fun toggleCandidateExpanded() {
        _uiState.update { state ->
            if (state.candidates.isEmpty()) {
                state.copy(isCandidateExpanded = false)
            } else {
                state.copy(isCandidateExpanded = !state.isCandidateExpanded, inspectedCandidate = null)
            }
        }
    }

    fun closeCandidateExpanded() {
        _uiState.update { it.copy(isCandidateExpanded = false) }
    }

    fun onCandidateLongPress(candidate: Candidate) {
        _uiState.update { it.copy(inspectedCandidate = candidate) }
    }

    fun dismissCandidateAction() {
        _uiState.update { it.copy(inspectedCandidate = null) }
    }

    fun onForgetInspectedCandidate() {
        val state = _uiState.value
        val cand = state.inspectedCandidate ?: return
        _uiState.update { it.copy(inspectedCandidate = null) }

        when (cand.source) {
            CandidateSource.NEXT_WORD -> {
                pipeline.forgetNextWord(cand.matchedReading, cand.text)
                val updated = if (lastCommittedSurface.isNotEmpty() && state.settings.nextWordPredictionEnabled) {
                    pipeline.lookupNextWords(lastCommittedSurface)
                } else {
                    emptyList()
                }
                _uiState.update { it.copy(nextWordCandidates = updated) }
            }

            CandidateSource.ALPHA_SUGGEST -> {
                pipeline.forgetSelection(cand.matchedReading, cand.text)
                refreshAlphaSuggestions()
            }

            else -> {
                pipeline.forgetSelection(cand.matchedReading, cand.text)
                if (state.isComposing) {
                    updateComposingReading(state.composingReading)
                }
            }
        }
    }

    fun onCandidateSelected(index: Int) {
        val state = _uiState.value
        val candidate = state.candidates.getOrNull(index) ?: return
        val reading = state.composingReading
        if (candidate.isPartial) {
            val consumedLen = candidate.consumedReadingLength.coerceIn(1, reading.length - 1)
            val consumedReading = reading.substring(0, consumedLen)
            val remainingReading = reading.substring(consumedLen)
            if (!state.fieldPolicy.shouldDisableLearning) {
                pipeline.recordSelection(consumedReading, candidate.text)
                if (lastCommittedSurface.isNotEmpty()) {
                    pipeline.recordNextWord(lastCommittedSurface, candidate.text)
                }
            }
            lastCommittedSurface = candidate.text
            conversionJob?.cancel()
            pipeline.cancelActiveNeuralInference()
            editor.commitText(candidate.text)
            cachedLeftContext = null
            cachedRightContext = null
            clearUndo()
            updateComposingReading(remainingReading)
            return
        }
        if (!state.fieldPolicy.shouldDisableLearning) {
            pipeline.recordSelection(candidate.matchedReading, candidate.text)
        }
        commitResolvedText(reading = reading, surface = candidate.text)
    }

    fun onNextWordSelected(index: Int) {
        val state = _uiState.value
        val candidate = state.nextWordCandidates.getOrNull(index) ?: return
        if (!state.fieldPolicy.shouldDisableLearning && lastCommittedSurface.isNotEmpty()) {
            pipeline.recordNextWord(lastCommittedSurface, candidate.text)
        }
        editor.commitText(candidate.text)
        lastCommittedSurface = candidate.text
        val chained = if (state.settings.nextWordPredictionEnabled && !state.fieldPolicy.shouldBypassConversionAndContext) {
            pipeline.lookupNextWords(candidate.text)
        } else {
            emptyList()
        }
        _uiState.update {
            it.copy(
                nextWordCandidates = chained,
                inspectedCandidate = null,
            )
        }
        clearUndo()
    }

    fun onAlphaSuggestSelected(index: Int) {
        val state = _uiState.value
        val candidate = state.alphaSuggestCandidates.getOrNull(index) ?: return
        if (candidate.replaceBeforeCursorLength > 0) {
            editor.deleteBeforeCursor(candidate.replaceBeforeCursorLength)
        }
        editor.commitText(candidate.text)
        if (!state.fieldPolicy.shouldDisableLearning) {
            pipeline.recordSelection(candidate.matchedReading, candidate.text)
        }
        lastCommittedSurface = candidate.text
        hasTypedAlphaSinceBoundary = false
        val nextWords = if (state.settings.nextWordPredictionEnabled && !state.fieldPolicy.shouldBypassConversionAndContext) {
            pipeline.lookupNextWords(candidate.text)
        } else {
            emptyList()
        }
        _uiState.update {
            it.copy(
                alphaSuggestCandidates = emptyList(),
                nextWordCandidates = nextWords,
                inspectedCandidate = null,
            )
        }
        clearUndo()
    }

    fun onSpaceTap() {
        val state = _uiState.value
        if (state.isComposing) {
            val candidates = state.candidates
            if (candidates.isEmpty()) {
                commitCurrentComposing()
                return
            }
            val nextIdx = (state.selectedCandidateIndex + 1) % candidates.size
            val cand = candidates[nextIdx]
            val preview = if (cand.isPartial) {
                val consumed = cand.consumedReadingLength.coerceIn(1, state.composingReading.length)
                cand.text + state.composingReading.substring(consumed)
            } else {
                cand.text
            }
            editor.setComposingText(preview)
            _uiState.update {
                it.copy(
                    selectedCandidateIndex = nextIdx,
                    displayedComposing = preview,
                    inspectedCandidate = null,
                )
            }
        } else {
            learnTrailingAlphaTokenIfEligible()
            editor.commitText(" ")
            clearTransientSuggestions()
            clearUndo()
        }
    }

    fun onCursorMoveSteps(steps: Int) {
        if (steps == 0) return
        if (_uiState.value.isComposing) {
            commitCurrentComposing()
        }
        clearTransientSuggestions()
        val keyCode = if (steps < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        repeat(kotlin.math.abs(steps)) {
            editor.sendKeyEvent(keyCode)
        }
    }

    fun onEnterTap() {
        val state = _uiState.value
        if (state.isComposing) {
            commitCurrentComposing(allowPartial = true)
            return
        }
        learnTrailingAlphaTokenIfEligible()
        clearTransientSuggestions()
        if (imeActionId != EditorInfo.IME_ACTION_NONE && !isMultiLine) {
            if (editor.performEditorAction(imeActionId)) {
                return
            }
        }
        editor.sendKeyEvent(KeyEvent.KEYCODE_ENTER)
        clearUndo()
    }

    fun onBackspaceTap() {
        val state = _uiState.value
        if (state.isComposing) {
            val next = GraphemeCluster.dropLastGrapheme(state.composingReading)
            if (next.isEmpty()) {
                clearComposingInternal(finishInEditor = false)
                editor.setComposingText("")
            } else {
                updateComposingReading(next)
            }
        } else {
            editor.deleteOneGraphemeBeforeCursor()
            clearTransientSuggestions()
            if (state.mode == KeyboardMode.ALPHA) {
                hasTypedAlphaSinceBoundary = true
                refreshAlphaSuggestions()
            }
        }
    }

    /**
     * Left-swipe on the invariant top-right Backspace key:
     * - While composing: clears the entire composing buffer (undoable).
     * - When idle: deletes the preceding word/clause up to a natural boundary (undoable except on password fields).
     */
    fun onBackspaceSwipeClear() {
        val state = _uiState.value
        if (state.isComposing) {
            val oldReading = state.composingReading
            clearComposingInternal(finishInEditor = false)
            editor.setComposingText("")
            setUndo(UndoRecord.ClearedComposing(oldReading))
            return
        }
        clearTransientSuggestions()
        val before = editor.getTextBeforeCursor(24)
        if (before.isEmpty()) return
        val deleteLen = computeWordDeleteLength(before)
        if (deleteLen > 0) {
            val deleted = before.takeLast(deleteLen)
            editor.deleteBeforeCursor(deleteLen)
            if (!state.fieldPolicy.shouldBypassConversionAndContext) {
                setUndo(UndoRecord.DeletedText(deleted))
            }
        }
    }

    fun onUndoTap() {
        val record = lastUndo ?: return
        lastUndo = null
        clearTransientSuggestions()
        _uiState.update { it.copy(canUndo = false) }
        when (record) {
            is UndoRecord.Committed -> {
                val before = editor.getTextBeforeCursor(record.committedText.length)
                if (before == record.committedText) {
                    editor.deleteBeforeCursor(record.committedText.length)
                    updateComposingReading(record.reading)
                }
            }
            is UndoRecord.DeletedText -> {
                editor.commitText(record.text)
            }
            is UndoRecord.ClearedComposing -> {
                updateComposingReading(record.reading)
            }
        }
    }

    private fun refreshAlphaSuggestions() {
        val state = _uiState.value
        if (state.mode != KeyboardMode.ALPHA || state.isComposing || state.fieldPolicy.shouldBypassConversionAndContext) {
            if (state.alphaSuggestCandidates.isNotEmpty()) {
                _uiState.update { it.copy(alphaSuggestCandidates = emptyList()) }
            }
            return
        }
        val before = editor.getTextBeforeCursor(MAX_ALPHA_TOKEN_LEN)
        val token = extractTrailingAlphaToken(before)
        val hits = if (token.isNotEmpty()) pipeline.lookupAlphaSuggestions(token) else emptyList()
        _uiState.update { it.copy(alphaSuggestCandidates = hits) }
    }

    /**
     * Automatically learns user-typed alpha words, email addresses, and URLs at word boundaries
     * while skipping passwords, incognito fields, and pure numeric strings (OTP/card/phone numbers).
     */
    private fun learnTrailingAlphaTokenIfEligible() {
        if (!hasTypedAlphaSinceBoundary) return
        hasTypedAlphaSinceBoundary = false
        val state = _uiState.value
        if (state.mode != KeyboardMode.ALPHA || state.isComposing) return
        if (state.fieldPolicy.shouldDisableLearning || state.fieldPolicy.shouldBypassConversionAndContext) return

        val before = editor.getTextBeforeCursor(MAX_ALPHA_TOKEN_LEN)
        val rawToken = extractTrailingAlphaToken(before)
        val cleaned = normalizeLearnableAlphaToken(rawToken) ?: return
        pipeline.recordSelection(cleaned.lowercase(), cleaned)
    }

    private fun clearTransientSuggestions() {
        lastCommittedSurface = ""
        hasTypedAlphaSinceBoundary = false
        _uiState.update {
            if (it.nextWordCandidates.isEmpty() && it.alphaSuggestCandidates.isEmpty() && it.inspectedCandidate == null) {
                it
            } else {
                it.copy(
                    nextWordCandidates = emptyList(),
                    alphaSuggestCandidates = emptyList(),
                    inspectedCandidate = null,
                )
            }
        }
    }

    private fun appendToComposing(text: String) {
        updateComposingReading(_uiState.value.composingReading + text)
    }

    private fun updateComposingReading(newReading: String) {
        conversionJob?.cancel()
        pipeline.cancelActiveNeuralInference()

        val liveEnabled = _uiState.value.settings.liveConversionEnabled
        editor.setComposingText(newReading)
        _uiState.update {
            it.copy(
                composingReading = newReading,
                displayedComposing = newReading,
                selectedCandidateIndex = -1,
                isCandidateExpanded = false,
                nextWordCandidates = emptyList(),
                alphaSuggestCandidates = emptyList(),
                inspectedCandidate = null,
            )
        }

        val leftContext = cachedLeftContext ?: extractLeftContextExcludingComposing(newReading.length).also {
            cachedLeftContext = it
        }
        val rightContext = cachedRightContext ?: editor.getTextAfterCursor(20).also {
            cachedRightContext = it
        }
        val profile = _uiState.value.settings.userProfile

        conversionJob = scope.launch {
            pipeline.convert(
                reading = newReading,
                leftContext = leftContext,
                rightContext = rightContext,
                profile = profile,
            ).collect { result ->
                if (_uiState.value.composingReading != newReading) return@collect
                val currentSel = _uiState.value.selectedCandidateIndex
                var display = _uiState.value.displayedComposing
                val firstFull = result.candidates.firstOrNull { !it.isPartial }
                if (liveEnabled && currentSel < 0 && firstFull != null) {
                    display = firstFull.text
                    editor.setComposingText(display)
                }
                _uiState.update {
                    it.copy(
                        candidates = result.candidates,
                        displayedComposing = display,
                        isNeuralPending = result.isNeuralPending,
                        isZenzaiLoaded = result.neuralAvailable,
                    )
                }
            }
        }
    }

    private fun extractLeftContextExcludingComposing(composingLen: Int): String {
        val raw = editor.getTextBeforeCursor(40 + composingLen)
        return if (raw.length > composingLen) raw.dropLast(composingLen) else ""
    }

    private fun commitCurrentComposing(allowPartial: Boolean = false) {
        val state = _uiState.value
        if (!state.isComposing) return
        if (allowPartial && state.selectedCandidateIndex in state.candidates.indices) {
            val selected = state.candidates[state.selectedCandidateIndex]
            if (selected.isPartial) {
                onCandidateSelected(state.selectedCandidateIndex)
                return
            }
        }
        val reading = state.composingReading
        var recordKey = reading
        val surface = when {
            state.selectedCandidateIndex in state.candidates.indices -> {
                val selected = state.candidates[state.selectedCandidateIndex]
                if (selected.isPartial) {
                    val consumed = selected.consumedReadingLength.coerceIn(1, reading.length)
                    selected.text + reading.substring(consumed)
                } else {
                    recordKey = selected.matchedReading
                    selected.text
                }
            }
            state.settings.liveConversionEnabled && state.candidates.any { !it.isPartial } -> {
                val first = state.candidates.first { !it.isPartial }
                recordKey = first.matchedReading
                first.text
            }
            else -> state.displayedComposing.ifEmpty { reading }
        }
        if (surface != reading && !state.fieldPolicy.shouldDisableLearning) {
            pipeline.recordSelection(recordKey, surface)
        }
        commitResolvedText(reading = reading, surface = surface)
    }

    private fun commitResolvedText(reading: String, surface: String) {
        val state = _uiState.value
        conversionJob?.cancel()
        pipeline.cancelActiveNeuralInference()
        cachedLeftContext = null
        cachedRightContext = null
        editor.commitText(surface)

        if (!state.fieldPolicy.shouldDisableLearning && lastCommittedSurface.isNotEmpty()) {
            pipeline.recordNextWord(lastCommittedSurface, surface)
        }
        lastCommittedSurface = surface

        val nextWords = if (
            state.settings.nextWordPredictionEnabled &&
            !state.fieldPolicy.shouldBypassConversionAndContext
        ) {
            pipeline.lookupNextWords(surface)
        } else {
            emptyList()
        }

        _uiState.update {
            it.copy(
                composingReading = "",
                displayedComposing = "",
                candidates = emptyList(),
                nextWordCandidates = nextWords,
                alphaSuggestCandidates = emptyList(),
                inspectedCandidate = null,
                selectedCandidateIndex = -1,
                isCandidateExpanded = false,
                isNeuralPending = false,
            )
        }
        setUndo(UndoRecord.Committed(reading = reading, committedText = surface))
    }

    private fun clearComposingInternal(finishInEditor: Boolean) {
        conversionJob?.cancel()
        pipeline.cancelActiveNeuralInference()
        cachedLeftContext = null
        cachedRightContext = null
        if (finishInEditor) {
            editor.finishComposingText()
        }
        _uiState.update {
            it.copy(
                composingReading = "",
                displayedComposing = "",
                candidates = emptyList(),
                inspectedCandidate = null,
                selectedCandidateIndex = -1,
                isCandidateExpanded = false,
                isNeuralPending = false,
            )
        }
    }

    private fun setUndo(record: UndoRecord) {
        lastUndo = record
        _uiState.update { it.copy(canUndo = true) }
    }

    private fun clearUndo() {
        if (lastUndo != null) {
            lastUndo = null
            _uiState.update { it.copy(canUndo = false) }
        }
    }

    companion object {
        private const val MAX_ALPHA_TOKEN_LEN = 64

        internal fun extractTrailingAlphaToken(before: String): String {
            if (before.isEmpty()) return ""
            var start = before.length
            while (start > 0 && isAlphaTriggerChar(before[start - 1])) {
                start--
            }
            val token = before.substring(start)
            return if (token.length in 1..MAX_ALPHA_TOKEN_LEN) token else ""
        }

        internal fun normalizeLearnableAlphaToken(raw: String): String? {
            val trimmed = raw.trimEnd('.', '-', ':', '/')
            if (trimmed.length !in 3..MAX_ALPHA_TOKEN_LEN) return null
            // Must contain at least one Latin letter so OTPs, card numbers, and phone numbers are never learned
            if (!trimmed.any { it in 'a'..'z' || it in 'A'..'Z' }) return null
            return trimmed
        }

        private fun isAlphaTriggerChar(ch: Char): Boolean =
            ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' ||
                ch == '_' || ch == '-' || ch == '@' || ch == '.' || ch == '+' || ch == '%' || ch == ':' || ch == '/'

        internal fun computeWordDeleteLength(before: String): Int {
            if (before.isEmpty()) return 0
            var idx = before.length - 1
            // Skip trailing spaces first
            while (idx > 0 && before[idx].isWhitespace()) {
                idx--
            }
            val boundaryChars = setOf(' ', '\n', '\t', '、', '。', ',', '.', '？', '！', '?', '!', '「', '」', '(', ')')
            if (before[idx] in boundaryChars) {
                return before.length - idx
            }
            while (idx > 0 && before[idx - 1] !in boundaryChars) {
                idx--
            }
            return before.length - idx
        }
    }
}
