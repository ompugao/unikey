package dev.unikey.converter.input

import dev.unikey.converter.model.FlickDirection

enum class KanaFlickKey(
    val centerLabel: String,
    val center: String,
    val left: String,
    val up: String,
    val right: String,
    val down: String,
) {
    A("あ", "あ", "い", "う", "え", "お"),
    KA("か", "か", "き", "く", "け", "こ"),
    SA("さ", "さ", "し", "す", "せ", "そ"),
    TA("た", "た", "ち", "つ", "て", "と"),
    NA("な", "な", "に", "ぬ", "ね", "の"),
    HA("は", "は", "ひ", "ふ", "へ", "ほ"),
    MA("ま", "ま", "み", "む", "め", "も"),
    YA("や", "や", "「", "ゆ", "」", "よ"),
    RA("ら", "ら", "り", "る", "れ", "ろ"),
    WA("わ", "わ", "を", "ん", "ー", "ゎ"),
    PUNCT("、。", "、", "。", "？", "！", "…"),
    DASH("ー〜", "ー", "〜", "・", "「", "」");

    fun resolve(direction: FlickDirection): String = when (direction) {
        FlickDirection.CENTER -> center
        FlickDirection.LEFT -> left
        FlickDirection.UP -> up
        FlickDirection.RIGHT -> right
        FlickDirection.DOWN -> down
    }
}

object KanaFlickComposer {
    private val modifierCycle: Map<Char, Char> = mapOf(
        // Vowels -> small -> (u also cycles through vu)
        'あ' to 'ぁ', 'ぁ' to 'あ',
        'い' to 'ぃ', 'ぃ' to 'い',
        'う' to 'ぅ', 'ぅ' to 'ゔ', 'ゔ' to 'う',
        'え' to 'ぇ', 'ぇ' to 'え',
        'お' to 'ぉ', 'ぉ' to 'お',
        // K-row
        'か' to 'が', 'が' to 'か',
        'き' to 'ぎ', 'ぎ' to 'き',
        'く' to 'ぐ', 'ぐ' to 'く',
        'け' to 'げ', 'げ' to 'け',
        'こ' to 'ご', 'ご' to 'こ',
        // S-row
        'さ' to 'ざ', 'ざ' to 'さ',
        'し' to 'じ', 'じ' to 'し',
        'す' to 'ず', 'ず' to 'す',
        'せ' to 'ぜ', 'ぜ' to 'せ',
        'そ' to 'ぞ', 'ぞ' to 'そ',
        // T-row (tsu cycles tsu -> small tsu -> dzu -> tsu)
        'た' to 'だ', 'だ' to 'た',
        'ち' to 'ぢ', 'ぢ' to 'ち',
        'つ' to 'っ', 'っ' to 'づ', 'づ' to 'つ',
        'て' to 'で', 'で' to 'て',
        'と' to 'ど', 'ど' to 'と',
        // H-row (base -> dakuten -> handakuten -> base)
        'は' to 'ば', 'ば' to 'ぱ', 'ぱ' to 'は',
        'ひ' to 'び', 'び' to 'ぴ', 'ぴ' to 'ひ',
        'ふ' to 'ぶ', 'ぶ' to 'ぷ', 'ぷ' to 'ふ',
        'へ' to 'べ', 'べ' to 'ぺ', 'ぺ' to 'へ',
        'ほ' to 'ぼ', 'ぼ' to 'ぽ', 'ぽ' to 'ほ',
        // Y-row & W-row small variants
        'や' to 'ゃ', 'ゃ' to 'や',
        'ゆ' to 'ゅ', 'ゅ' to 'ゆ',
        'よ' to 'ょ', 'ょ' to 'よ',
        'わ' to 'ゎ', 'ゎ' to 'わ',
    )

    fun resolveFlick(key: KanaFlickKey, direction: FlickDirection): String = key.resolve(direction)

    fun cycleLastCharModifier(composing: String): String {
        if (composing.isEmpty()) return composing
        val last = composing.last()
        val cycled = modifierCycle[last] ?: return composing
        return composing.dropLast(1) + cycled
    }

    fun canModifyLastChar(composing: String): Boolean =
        composing.isNotEmpty() && modifierCycle.containsKey(composing.last())

    /**
     * Converts Hiragana to full-width Katakana for Zenzai input tags (\uEE00<katakana>\uEE01).
     */
    fun hiraganaToKatakana(input: String): String {
        if (input.isEmpty()) return input
        val sb = StringBuilder(input.length)
        for (ch in input) {
            if (ch in '\u3041'..'\u3096' || ch in '\u309D'..'\u309E') {
                sb.append((ch.code + 0x60).toChar())
            } else {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun katakanaToHiragana(input: String): String {
        if (input.isEmpty()) return input
        val sb = StringBuilder(input.length)
        for (ch in input) {
            if (ch in '\u30A1'..'\u30F6' || ch in '\u30FD'..'\u30FE') {
                sb.append((ch.code - 0x60).toChar())
            } else {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    private val halfWidthMap: Map<Char, String> = mapOf(
        'ア' to "ｱ", 'イ' to "ｲ", 'ウ' to "ｳ", 'エ' to "ｴ", 'オ' to "ｵ",
        'ァ' to "ｧ", 'ィ' to "ｨ", 'ゥ' to "ｩ", 'ェ' to "ｪ", 'ォ' to "ｫ",
        'カ' to "ｶ", 'キ' to "ｷ", 'ク' to "ｸ", 'ケ' to "ｹ", 'コ' to "ｺ",
        'ガ' to "ｶﾞ", 'ギ' to "ｷﾞ", 'グ' to "ｸﾞ", 'ゲ' to "ｹﾞ", 'ゴ' to "ｺﾞ",
        'サ' to "ｻ", 'シ' to "ｼ", 'ス' to "ｽ", 'セ' to "ｾ", 'ソ' to "ｿ",
        'ザ' to "ｻﾞ", 'ジ' to "ｼﾞ", 'ズ' to "ｽﾞ", 'ゼ' to "ｾﾞ", 'ゾ' to "ｿﾞ",
        'タ' to "ﾀ", 'チ' to "ﾁ", 'ツ' to "ﾂ", 'テ' to "ﾃ", 'ト' to "ﾄ",
        'ダ' to "ﾀﾞ", 'ヂ' to "ﾁﾞ", 'ヅ' to "ﾂﾞ", 'デ' to "ﾃﾞ", 'ド' to "ﾄﾞ",
        'ッ' to "ｯ",
        'ナ' to "ﾅ", 'ニ' to "ﾆ", 'ヌ' to "ﾇ", 'ネ' to "ﾈ", 'ノ' to "ﾉ",
        'ハ' to "ﾊ", 'ヒ' to "ﾋ", 'フ' to "ﾌ", 'ヘ' to "ﾍ", 'ホ' to "ﾎ",
        'バ' to "ﾊﾞ", 'ビ' to "ﾋﾞ", 'ブ' to "ﾌﾞ", 'ベ' to "ﾍﾞ", 'ボ' to "ﾎﾞ",
        'パ' to "ﾊﾟ", 'ピ' to "ﾋﾟ", 'プ' to "ﾌﾟ", 'ペ' to "ﾍﾟ", 'ポ' to "ﾎﾟ",
        'マ' to "ﾏ", 'ミ' to "ﾐ", 'ム' to "ﾑ", 'メ' to "ﾒ", 'モ' to "ﾓ",
        'ヤ' to "ﾔ", 'ユ' to "ﾕ", 'ヨ' to "ﾖ",
        'ャ' to "ｬ", 'ュ' to "ｭ", 'ョ' to "ｮ",
        'ラ' to "ﾗ", 'リ' to "ﾘ", 'ル' to "ﾙ", 'レ' to "ﾚ", 'ロ' to "ﾛ",
        'ワ' to "ﾜ", 'ヲ' to "ｦ", 'ン' to "ﾝ", 'ヴ' to "ｳﾞ",
        'ー' to "ｰ", '、' to "､", '。' to "｡", '「' to "｢", '」' to "｣", '・' to "･",
    )

    fun toHalfWidthKatakana(input: String): String {
        val katakana = hiraganaToKatakana(input)
        val sb = StringBuilder(katakana.length)
        for (ch in katakana) {
            sb.append(halfWidthMap[ch] ?: ch)
        }
        return sb.toString()
    }
}
