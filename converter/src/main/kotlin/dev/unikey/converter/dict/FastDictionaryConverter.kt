package dev.unikey.converter.dict

import dev.unikey.converter.input.KanaFlickComposer
import dev.unikey.converter.model.Candidate
import dev.unikey.converter.model.CandidateSource
import java.util.LinkedHashMap

/**
 * Lightweight, zero-latency (<5ms) on-device Japanese dictionary and user history cache.
 * Provides instant candidates before Zenzai finishes inferring, and acts as an offline fallback
 * when no GGUF model has been downloaded yet.
 */
class FastDictionaryConverter(
    private val maxHistoryEntries: Int = 512,
) {
    private val userHistory: LinkedHashMap<String, MutableList<String>> =
        object : LinkedHashMap<String, MutableList<String>>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MutableList<String>>?): Boolean =
                size > maxHistoryEntries
        }

    @Synchronized
    fun recordSelection(reading: String, surface: String) {
        if (reading.isBlank() || surface.isBlank()) return
        val list = userHistory.getOrPut(reading) { mutableListOf() }
        list.remove(surface)
        list.add(0, surface)
        if (list.size > 6) {
            list.subList(6, list.size).clear()
        }
    }

    @Synchronized
    fun lookup(reading: String, maxResults: Int = 12): List<Candidate> {
        if (reading.isEmpty()) return emptyList()
        val seen = LinkedHashSet<String>()
        val results = mutableListOf<Candidate>()

        fun addCandidate(text: String, source: CandidateSource) {
            if (text.isNotEmpty() && seen.add(text)) {
                results.add(Candidate(text = text, reading = reading, source = source))
            }
        }

        // 1. Exact user history matches
        userHistory[reading]?.forEach { addCandidate(it, CandidateSource.USER_HISTORY) }

        // 2. Exact built-in dictionary matches
        builtinEntries[reading]?.forEach { addCandidate(it, CandidateSource.DICTIONARY) }

        // 3. Greedy multi-segment fallback for longer phrases when exact match is absent
        if (reading.length >= 4 && builtinEntries[reading] == null) {
            val segmented = segmentConvert(reading)
            if (segmented != null && segmented != reading) {
                addCandidate(segmented, CandidateSource.DICTIONARY)
            }
        }

        // 4. Prefix prediction matches (for shorter inputs)
        if (reading.length in 2..8 && results.size < maxResults) {
            for ((key, surfaces) in userHistory) {
                if (key.length > reading.length && key.startsWith(reading)) {
                    surfaces.firstOrNull()?.let { addCandidate(it, CandidateSource.USER_HISTORY) }
                    if (results.size >= maxResults) break
                }
            }
            for ((key, surfaces) in builtinEntries) {
                if (key.length > reading.length && key.startsWith(reading)) {
                    surfaces.firstOrNull()?.let { addCandidate(it, CandidateSource.DICTIONARY) }
                    if (results.size >= maxResults) break
                }
            }
        }

        // 5. Literal forms: Hiragana, Katakana, Half-width Katakana
        addCandidate(reading, CandidateSource.LITERAL)
        val katakana = KanaFlickComposer.hiraganaToKatakana(reading)
        addCandidate(katakana, CandidateSource.LITERAL)
        val halfKatakana = KanaFlickComposer.toHalfWidthKatakana(reading)
        if (halfKatakana != katakana) {
            addCandidate(halfKatakana, CandidateSource.LITERAL)
        }

        return results.take(maxResults)
    }

    private fun segmentConvert(reading: String): String? {
        val sb = StringBuilder()
        var i = 0
        var convertedAny = false
        while (i < reading.length) {
            var matched = false
            val maxEnd = minOf(reading.length, i + 8)
            for (end in maxEnd downTo i + 2) {
                val sub = reading.substring(i, end)
                val hit = userHistory[sub]?.firstOrNull() ?: builtinEntries[sub]?.firstOrNull()
                if (hit != null) {
                    sb.append(hit)
                    i = end
                    matched = true
                    convertedAny = true
                    break
                }
            }
            if (!matched) {
                sb.append(reading[i])
                i++
            }
        }
        return if (convertedAny) sb.toString() else null
    }

    companion object {
        private val builtinEntries: Map<String, List<String>> = mapOf(
            // Greetings & common phrases
            "おはよう" to listOf("おはよう", "おはようございます"),
            "おはようございます" to listOf("おはようございます"),
            "こんにちは" to listOf("こんにちは"),
            "こんばんは" to listOf("こんばんは"),
            "ありがとう" to listOf("ありがとう", "ありがとうございます"),
            "ありがとうございます" to listOf("ありがとうございます"),
            "よろしく" to listOf("よろしく", "よろしくお願いします"),
            "よろしくおねがいします" to listOf("よろしくお願いします", "宜しくお願いします"),
            "おつかれさま" to listOf("お疲れ様", "お疲れ様です"),
            "おつかれさまです" to listOf("お疲れ様です", "おつかれさまです"),
            "すみません" to listOf("すみません", "済みません"),
            "ごめんなさい" to listOf("ごめんなさい"),
            "わかりました" to listOf("分かりました", "わかりました", "承知しました"),
            "りょうかい" to listOf("了解", "了解です"),
            "しょうち" to listOf("承知", "承知しました"),
            "おねがい" to listOf("お願い", "お願いします"),
            "おねがいします" to listOf("お願いします"),
            "だいじょうぶ" to listOf("大丈夫"),
            "もちろん" to listOf("勿論", "もちろん"),
            "ほんとう" to listOf("本当", "本当に"),
            // Time & dates
            "きょう" to listOf("今日", "教", "強", "京"),
            "あした" to listOf("明日", "あした"),
            "きのう" to listOf("昨日", "きのう"),
            "いま" to listOf("今", "居間"),
            "じかん" to listOf("時間"),
            "よてい" to listOf("予定"),
            "かいぎ" to listOf("会議"),
            "れんらく" to listOf("連絡"),
            "へんしん" to listOf("返信", "変身"),
            "かくにん" to listOf("確認"),
            "そうだん" to listOf("相談"),
            "ほうこく" to listOf("報告"),
            "しゅうまつ" to listOf("週末"),
            "らいしゅう" to listOf("来週"),
            "こんしゅう" to listOf("今週"),
            "せんしゅう" to listOf("先週"),
            "まいにち" to listOf("毎日"),
            "さいきん" to listOf("最近"),
            // Common nouns & verbs
            "わたし" to listOf("私", "わたし"),
            "じぶん" to listOf("自分"),
            "ひと" to listOf("人"),
            "みんな" to listOf("皆", "みんな"),
            "にほん" to listOf("日本"),
            "にほんご" to listOf("日本語"),
            "えいご" to listOf("英語"),
            "てんき" to listOf("天気", "転記"),
            "いいてんき" to listOf("いい天気", "良い天気"),
            "かんじ" to listOf("漢字", "感じ", "幹事"),
            "へんかん" to listOf("変換", "返還"),
            "にゅうりょく" to listOf("入力"),
            "せいど" to listOf("精度", "制度", "聖堂"),
            "たかい" to listOf("高い"),
            "ひくい" to listOf("低い"),
            "はやい" to listOf("早い", "速い"),
            "おそい" to listOf("遅い"),
            "おおきい" to listOf("大きい"),
            "ちいさい" to listOf("小さい"),
            "あたらしい" to listOf("新しい"),
            "むずかしい" to listOf("難しい"),
            "かんたん" to listOf("簡単"),
            "べんり" to listOf("便利"),
            "ふまん" to listOf("不満"),
            "かいけつ" to listOf("解決"),
            "せってい" to listOf("設定"),
            "きのう" to listOf("昨日", "機能", "帰納"),
            "そうさ" to listOf("操作", "捜査"),
            "もじ" to listOf("文字"),
            "きごう" to listOf("記号"),
            "すうじ" to listOf("数字"),
            "えいじ" to listOf("英字"),
            "はいれつ" to listOf("配列"),
            "きりかえ" to listOf("切替", "切り替え"),
            "こてい" to listOf("固定"),
            "いち" to listOf("位置", "一", "市"),
            "がめん" to listOf("画面"),
            "ひょうじ" to listOf("表示"),
            "さくじょ" to listOf("削除"),
            "かくてい" to listOf("確定"),
            "かいぎょう" to listOf("改行"),
            "くうはく" to listOf("空白"),
            "いどう" to listOf("移動", "異動"),
            "ぶんみゃく" to listOf("文脈"),
            "じしょ" to listOf("辞書"),
            "がくしゅう" to listOf("学習"),
            "にんち" to listOf("認知"),
            "ふか" to listOf("負荷", "付加", "不可"),
            // Tech & dev vocabulary
            "あぷり" to listOf("アプリ"),
            "きーぼーど" to listOf("キーボード"),
            "すまほ" to listOf("スマホ"),
            "たんまつ" to listOf("端末"),
            "じっき" to listOf("実機"),
            "てすと" to listOf("テスト"),
            "びるど" to listOf("ビルド"),
            "かいはつ" to listOf("開発"),
            "じっそう" to listOf("実装"),
            "せっけい" to listOf("設計"),
            "けいかく" to listOf("計画"),
            "もでる" to listOf("モデル"),
            "だうんろーど" to listOf("ダウンロード"),
            "おふらいん" to listOf("オフライン"),
            "ぷらいばしー" to listOf("プライバシー"),
            "ぱふぉーまんす" to listOf("パフォーマンス"),
            "れいあうと" to listOf("レイアウト"),
            "ふりっく" to listOf("フリック"),
            "すわいぷ" to listOf("スワイプ"),
            "かーそる" to listOf("カーソル"),
            "えみゅれーた" to listOf("エミュレータ"),
            // Symbols by reading
            "まる" to listOf("。", "○", "◯", "丸"),
            "てん" to listOf("、", "・", "点"),
            "かっこ" to listOf("「」", "()", "『』", "【】", "括弧"),
            "やじるし" to listOf("→", "←", "↑", "↓", "⇒", "矢印"),
            "ほし" to listOf("★", "☆", "星"),
            "はーと" to listOf("♡", "♥", "ハート"),
            "ちぇっく" to listOf("✓", "✔", "チェック"),
            // Common verbs/particles combos
            "いく" to listOf("行く", "いく"),
            "くる" to listOf("来る", "くる"),
            "みる" to listOf("見る", "観る", "みる"),
            "つかう" to listOf("使う", "使う"),
            "つくる" to listOf("作る", "創る", "造る"),
            "おもう" to listOf("思う"),
            "かんがえる" to listOf("考える"),
            "わかる" to listOf("分かる", "わかる"),
            "できる" to listOf("できる", "出来る"),
            "おくる" to listOf("送る", "贈る"),
            "たべる" to listOf("食べる"),
            "のむ" to listOf("飲む"),
            "かう" to listOf("買う", "飼う"),
            "よむ" to listOf("読む"),
            "かく" to listOf("書く", "描く", "欠く"),
            "きく" to listOf("聞く", "聴く", "効く"),
            "はなす" to listOf("話す", "離す"),
            "しごと" to listOf("仕事"),
            "かいしゃ" to listOf("会社"),
            "でんわ" to listOf("電話"),
            "めーる" to listOf("メール"),
            "しゃしん" to listOf("写真"),
            "ばしょ" to listOf("場所"),
            "りゆう" to listOf("理由"),
            "もんだい" to listOf("問題"),
            "けっか" to listOf("結果"),
            "ほうほう" to listOf("方法"),
            "ひつよう" to listOf("必要"),
            "かのう" to listOf("可能"),
            "じょうたい" to listOf("状態"),
            "ないよう" to listOf("内容"),
            "せつめい" to listOf("説明"),
        )
    }
}
