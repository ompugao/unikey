package dev.unikey.ime

import dev.unikey.converter.model.QuickSymbolAction

enum class SymbolCategory(val label: String) {
    BASIC("基本"),
    BRACKETS("括弧"),
    MATH_CODE("計算"),
    ARROWS("矢印"),
}

data class SymbolTile(
    val label: String,
    val action: QuickSymbolAction,
)

/**
 * Single-screen categorized symbol palette (3 rows x 8 tiles per category = 24 fixed positions,
 * no multi-page paging required).
 */
object SymbolCatalog {
    private val map: Map<SymbolCategory, List<SymbolTile>> = mapOf(
        SymbolCategory.BASIC to listOf(
            tile("!"), tile("?"), tile("@"), tile("#"), tile("$"), tile("%"), tile("&"), tile("*"),
            tile("_"), tile("="), tile("~"), tile("^"), tile("|"), tile("\\"), tile(";"), tile(":"),
            tile("\""), tile("'"), tile("`"), tile("・"), tile("…"), tile("ー"), tile("〜"), tile("々"),
        ),
        SymbolCategory.BRACKETS to listOf(
            pairTile("「」"), tile("「"), tile("」"), pairTile("『』"), tile("『"), tile("』"), pairTile("【】"), pairTile("（）"),
            pairTile("()"), tile("("), tile(")"), pairTile("[]"), tile("["), tile("]"), pairTile("{}"), pairTile("<>"),
            pairTile("〈〉"), pairTile("《》"), pairTile("〔〕"), pairTile("“”"), pairTile("\"\""), pairTile("''"), tile("【"), tile("】"),
        ),
        SymbolCategory.MATH_CODE to listOf(
            tile("+"), tile("-"), tile("×"), tile("÷"), tile("="), tile("≠"), tile("≒"), tile("±"),
            tile("<"), tile(">"), tile("≦"), tile("≧"), tile("≤"), tile("≥"), tile("∞"), tile("√"),
            tile("¥"), tile("$"), tile("€"), tile("£"), tile("°"), tile("℃"), tile("‰"), tile("№"),
        ),
        SymbolCategory.ARROWS to listOf(
            tile("→"), tile("←"), tile("↑"), tile("↓"), tile("↔"), tile("↕"), tile("⇒"), tile("⇐"),
            tile("↗"), tile("↘"), tile("↙"), tile("↖"), tile("★"), tile("☆"), tile("○"), tile("●"),
            tile("△"), tile("▲"), tile("□"), tile("■"), tile("✓"), tile("✔"), tile("※"), tile("♪"),
        ),
    )

    fun tilesFor(category: SymbolCategory): List<SymbolTile> = map[category].orEmpty()

    private fun tile(text: String) = SymbolTile(label = text, action = QuickSymbolAction(text))

    private fun pairTile(pair: String) = SymbolTile(
        label = pair,
        action = QuickSymbolAction(text = pair, cursorOffsetFromEnd = pair.length / 2),
    )
}
