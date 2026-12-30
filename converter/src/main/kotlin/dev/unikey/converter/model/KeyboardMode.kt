package dev.unikey.converter.model

enum class KeyboardMode(
    val badgeLabel: String,
    val tabLabel: String,
) {
    KANA(badgeLabel = "あ", tabLabel = "かな"),
    ALPHA(badgeLabel = "A", tabLabel = "英字"),
    NUMBER(badgeLabel = "12", tabLabel = "123"),
    SYMBOL(badgeLabel = "!?", tabLabel = "記号"),
    EMOJI(badgeLabel = "☺", tabLabel = "☺"),
}

enum class FlickDirection {
    CENTER,
    LEFT,
    UP,
    RIGHT,
    DOWN,
}

/**
 * Output produced by a quick-symbol key.
 * [cursorOffsetFromEnd] moves the cursor backwards from the end of [text] after insertion
 * (e.g. "「」" with offset 1 places the cursor right between the brackets).
 */
data class QuickSymbolAction(
    val text: String,
    val cursorOffsetFromEnd: Int = 0,
)

data class QuickSymbolSpec(
    val id: String,
    val kanaLabel: String,
    val alphaLabel: String = kanaLabel,
    val kanaTap: QuickSymbolAction,
    val alphaTap: QuickSymbolAction = kanaTap,
    val leftFlick: QuickSymbolAction? = null,
    val rightFlick: QuickSymbolAction? = null,
    val upFlick: QuickSymbolAction? = null,
) {
    fun resolveLabel(mode: KeyboardMode, autoAsciiInAlpha: Boolean): String =
        if (mode == KeyboardMode.ALPHA && autoAsciiInAlpha) alphaLabel else kanaLabel

    fun resolveAction(
        mode: KeyboardMode,
        direction: FlickDirection,
        autoAsciiInAlpha: Boolean,
    ): QuickSymbolAction {
        val baseTap = if (mode == KeyboardMode.ALPHA && autoAsciiInAlpha) alphaTap else kanaTap
        return when (direction) {
            FlickDirection.CENTER, FlickDirection.DOWN -> baseTap
            FlickDirection.LEFT -> leftFlick ?: baseTap
            FlickDirection.RIGHT -> rightFlick ?: baseTap
            FlickDirection.UP -> upFlick ?: baseTap
        }
    }
}

/**
 * Fixed 10-slot quick-symbol strip shared at the exact same coordinates across all modes.
 * When [autoAsciiInAlpha] is true and mode is [KeyboardMode.ALPHA], only the leftmost 4
 * punctuation slots switch from full-width Japanese punctuation (、。？！) to ASCII (, . ? !).
 */
object InvariantQuickSymbols {
    val defaultSpecs: List<QuickSymbolSpec> = listOf(
        QuickSymbolSpec(
            id = "comma",
            kanaLabel = "、",
            alphaLabel = ",",
            kanaTap = QuickSymbolAction("、"),
            alphaTap = QuickSymbolAction(","),
            upFlick = QuickSymbolAction(","),
        ),
        QuickSymbolSpec(
            id = "period",
            kanaLabel = "。",
            alphaLabel = ".",
            kanaTap = QuickSymbolAction("。"),
            alphaTap = QuickSymbolAction("."),
            upFlick = QuickSymbolAction("."),
        ),
        QuickSymbolSpec(
            id = "question",
            kanaLabel = "？",
            alphaLabel = "?",
            kanaTap = QuickSymbolAction("？"),
            alphaTap = QuickSymbolAction("?"),
            upFlick = QuickSymbolAction("?"),
        ),
        QuickSymbolSpec(
            id = "exclamation",
            kanaLabel = "！",
            alphaLabel = "!",
            kanaTap = QuickSymbolAction("！"),
            alphaTap = QuickSymbolAction("!"),
            upFlick = QuickSymbolAction("!"),
        ),
        QuickSymbolSpec(
            id = "jp_brackets",
            kanaLabel = "「」",
            kanaTap = QuickSymbolAction("「」", cursorOffsetFromEnd = 1),
            leftFlick = QuickSymbolAction("「"),
            rightFlick = QuickSymbolAction("」"),
            upFlick = QuickSymbolAction("『』", cursorOffsetFromEnd = 1),
        ),
        QuickSymbolSpec(
            id = "parens",
            kanaLabel = "()",
            kanaTap = QuickSymbolAction("()", cursorOffsetFromEnd = 1),
            leftFlick = QuickSymbolAction("("),
            rightFlick = QuickSymbolAction(")"),
            upFlick = QuickSymbolAction("[]", cursorOffsetFromEnd = 1),
        ),
        QuickSymbolSpec(
            id = "hyphen",
            kanaLabel = "-",
            kanaTap = QuickSymbolAction("-"),
            upFlick = QuickSymbolAction("ー"),
        ),
        QuickSymbolSpec(
            id = "slash",
            kanaLabel = "/",
            kanaTap = QuickSymbolAction("/"),
            upFlick = QuickSymbolAction("\\"),
        ),
        QuickSymbolSpec(
            id = "at",
            kanaLabel = "@",
            kanaTap = QuickSymbolAction("@"),
            upFlick = QuickSymbolAction("#"),
        ),
        QuickSymbolSpec(
            id = "colon",
            kanaLabel = ":",
            kanaTap = QuickSymbolAction(":"),
            upFlick = QuickSymbolAction(";"),
        ),
    )
}

enum class CandidateSource {
    ZENZAI,
    USER_DICTIONARY,
    USER_HISTORY,
    DICTIONARY,
    LITERAL,
    NEXT_WORD,
    ALPHA_SUGGEST,
}

data class Candidate(
    val text: String,
    val reading: String,
    val source: CandidateSource,
    val consumedReadingLength: Int = reading.length,
    val replaceBeforeCursorLength: Int = 0,
    val matchedReading: String = reading,
) {
    val isPartial: Boolean
        get() = consumedReadingLength in 1 until reading.length
}

data class ConversionResult(
    val reading: String,
    val candidates: List<Candidate>,
    val isNeuralPending: Boolean = false,
    val neuralAvailable: Boolean = false,
)
