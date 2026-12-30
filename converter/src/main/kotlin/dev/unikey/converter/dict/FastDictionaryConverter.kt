package dev.unikey.converter.dict

import dev.unikey.converter.input.KanaFlickComposer
import dev.unikey.converter.model.Candidate
import dev.unikey.converter.model.CandidateSource
import java.util.LinkedHashMap

data class UserDictEntry(
    val reading: String,
    val surface: String,
)

/**
 * High-coverage, low-latency on-device Japanese dictionary, Viterbi multi-clause converter,
 * user dictionary, Frecency learning store, Bigram next-word predictor, and alpha trigger suggestions.
 */
class FastDictionaryConverter(
    maxHistoryEntries: Int = 1024,
    initialBinaryDict: BinaryDictionaryStore? = null,
    val learningStore: LearningStore = LearningStore(maxReadings = maxHistoryEntries),
) {
    @Volatile
    private var binaryDict: BinaryDictionaryStore? = initialBinaryDict

    private val userDictionary: LinkedHashMap<String, MutableList<String>> = LinkedHashMap()

    val isLargeDictionaryLoaded: Boolean
        get() = binaryDict != null

    fun attachBinaryDictionary(store: BinaryDictionaryStore) {
        binaryDict = store
    }

    @Synchronized
    fun setUserDictionary(entries: List<UserDictEntry>) {
        userDictionary.clear()
        for (entry in entries) {
            val r = entry.reading.trim()
            val s = entry.surface.trim()
            if (r.isEmpty() || s.isEmpty()) continue
            val list = userDictionary.getOrPut(r) { mutableListOf() }
            if (s !in list) {
                list.add(s)
            }
        }
    }

    fun loadHistory(entries: Map<String, List<String>>) {
        learningStore.loadLegacyHistory(entries)
    }

    fun snapshotHistory(): Map<String, List<String>> = learningStore.snapshotLegacyHistory()

    fun loadLearnedEntries(entries: List<LearnedEntry>) {
        learningStore.loadEntries(entries)
    }

    fun snapshotLearnedEntries(): List<LearnedEntry> = learningStore.snapshotEntries()

    fun loadBigrams(entries: List<BigramEntry>) {
        learningStore.loadBigrams(entries)
    }

    fun snapshotBigrams(): List<BigramEntry> = learningStore.snapshotBigrams()

    fun recordSelection(reading: String, surface: String) {
        learningStore.recordSelection(reading, surface)
    }

    fun forgetSelection(reading: String, surface: String): Boolean =
        learningStore.forgetSelection(reading, surface)

    fun recordNextWord(prevSurface: String, nextSurface: String) {
        learningStore.recordBigram(prevSurface, nextSurface)
    }

    fun forgetNextWord(prevSurface: String, nextSurface: String): Boolean =
        learningStore.forgetBigram(prevSurface, nextSurface)

    fun lookupNextWords(prevSurface: String, maxResults: Int = 5): List<Candidate> {
        if (prevSurface.isBlank()) return emptyList()
        return learningStore.lookupNextWords(prevSurface, maxResults = maxResults).map { next ->
            Candidate(
                text = next,
                reading = prevSurface,
                source = CandidateSource.NEXT_WORD,
                consumedReadingLength = prevSurface.length,
                matchedReading = prevSurface,
            )
        }
    }

    /**
     * Non-blocking trigger lookup for Alpha mode (e.g., typing "mail" or "gh" suggests
     * matching email/URL/phrase entries from the user dictionary or learned history).
     */
    @Synchronized
    fun lookupAlphaSuggestions(token: String, maxResults: Int = 5): List<Candidate> {
        if (token.isEmpty() || maxResults <= 0) return emptyList()
        val lower = token.lowercase()
        val seen = HashSet<String>()
        val results = ArrayList<Candidate>(maxResults)

        fun add(surface: String, matchedReading: String) {
            if (results.size >= maxResults || surface.isEmpty()) return
            if (surface.equals(token, ignoreCase = false)) return
            if (seen.add(surface)) {
                results.add(
                    Candidate(
                        text = surface,
                        reading = token,
                        source = CandidateSource.ALPHA_SUGGEST,
                        consumedReadingLength = token.length,
                        replaceBeforeCursorLength = token.length,
                        matchedReading = matchedReading,
                    )
                )
            }
        }

        // 1. User dictionary exact (case-insensitive)
        for ((key, surfaces) in userDictionary) {
            if (key.equals(lower, ignoreCase = true)) {
                surfaces.forEach { add(it, key) }
            }
        }
        // 2. User dictionary prefix (case-insensitive)
        for ((key, surfaces) in userDictionary) {
            if (key.length > lower.length && key.lowercase().startsWith(lower)) {
                surfaces.forEach { add(it, key) }
            }
        }
        // 3. Learned entries matching alpha triggers
        if (results.size < maxResults) {
            for (entry in learningStore.lookupAlphaMatches(token, maxResults = maxResults)) {
                add(entry.surface, entry.reading)
            }
        }
        return results
    }

    @Synchronized
    fun lookup(reading: String, maxResults: Int = DEFAULT_MAX_RESULTS): List<Candidate> {
        if (reading.isEmpty() || maxResults <= 0) return emptyList()

        val seenFull = LinkedHashSet<String>()
        val results = ArrayList<Candidate>(minOf(maxResults, 64))

        fun addFull(text: String, source: CandidateSource, matchedReading: String = reading) {
            if (text.isNotEmpty() && results.size < maxResults && seenFull.add(text)) {
                results.add(
                    Candidate(
                        text = text,
                        reading = reading,
                        source = source,
                        consumedReadingLength = reading.length,
                        matchedReading = matchedReading,
                    )
                )
            }
        }

        // 1. User dictionary exact matches (highest local priority)
        userDictionary[reading]?.forEach { addFull(it, CandidateSource.USER_DICTIONARY) }

        // 2. Frecency learning history exact matches
        learningStore.lookupExact(reading).forEach { addFull(it, CandidateSource.USER_HISTORY) }

        // 3. Collect exact dictionary matches (large binary dict + built-in fallback/symbol readings)
        val dict = binaryDict
        val exactDictSurfaces = ArrayList<String>()
        if (dict != null) {
            for (hit in dict.exactLookup(reading, maxResults = maxResults)) {
                exactDictSurfaces.add(hit.surface)
            }
        }
        builtinEntries[reading]?.forEach { exactDictSurfaces.add(it) }

        // Add top exact matches first (keep 1-char exact concise so frequent prefix suggestions surface early)
        val topBeforePrefix = if (reading.length == 1) 3 else TOP_DIRECT_BEFORE_LITERALS
        val topBatch = exactDictSurfaces.take(topBeforePrefix)
        for (surface in topBatch) {
            addFull(surface, CandidateSource.DICTIONARY)
        }

        // 4. Frequent prefix suggestions from User Dictionary + Frecency LearningStore (starting from 1st char!)
        if (reading.length in 1..10 && results.size < maxResults) {
            var userPrefixCount = 0
            for ((key, surfaces) in userDictionary) {
                if (userPrefixCount >= 3 || results.size >= maxResults) break
                if (key.length > reading.length && key.startsWith(reading)) {
                    surfaces.firstOrNull()?.let {
                        addFull(it, CandidateSource.USER_DICTIONARY, matchedReading = key)
                        userPrefixCount++
                    }
                }
            }
            for (entry in learningStore.lookupPrefix(reading, minCountForSingleChar = 2, maxResults = 4)) {
                addFull(entry.surface, CandidateSource.USER_HISTORY, matchedReading = entry.reading)
            }
        }

        // Add remaining top direct exact matches for 1-char readings before literals
        if (reading.length == 1 && exactDictSurfaces.size > topBeforePrefix) {
            val secondBatchEnd = minOf(exactDictSurfaces.size, TOP_DIRECT_BEFORE_LITERALS)
            for (i in topBeforePrefix until secondBatchEnd) {
                addFull(exactDictSurfaces[i], CandidateSource.DICTIONARY)
            }
        }

        // 5. N-best Viterbi multi-clause conversion (skip on short words that already have multiple exact hits)
        val exactNonLiteralCount = exactDictSurfaces.count { it != reading }
        val shouldRunViterbi = reading.length in 2..MAX_VITERBI_READING_LEN &&
            (reading.length >= 5 || exactNonLiteralCount < 2)
        val viterbiCandidates = if (shouldRunViterbi) {
            viterbiConvert(reading, dict, nBest = 6)
        } else {
            emptyList()
        }
        if (exactNonLiteralCount <= 1) {
            for (seg in viterbiCandidates) {
                addFull(seg, CandidateSource.DICTIONARY)
            }
        }

        // 6. Literal forms (Hiragana, Katakana, Half-width Katakana) kept reachable before long homophone/kanji tails
        addFull(reading, CandidateSource.LITERAL)
        val katakana = KanaFlickComposer.hiraganaToKatakana(reading)
        addFull(katakana, CandidateSource.LITERAL)
        val halfKatakana = KanaFlickComposer.toHalfWidthKatakana(reading)
        if (halfKatakana != katakana) {
            addFull(halfKatakana, CandidateSource.LITERAL)
        }

        // 7. Remaining exact dictionary matches (homophones, idioms, and full JIS single-kanji table)
        if (exactDictSurfaces.size > TOP_DIRECT_BEFORE_LITERALS) {
            for (i in TOP_DIRECT_BEFORE_LITERALS until exactDictSurfaces.size) {
                addFull(exactDictSurfaces[i], CandidateSource.DICTIONARY)
            }
        }

        // Add Viterbi alternatives after exact matches if not already added
        if (exactNonLiteralCount > 1) {
            for (seg in viterbiCandidates) {
                addFull(seg, CandidateSource.DICTIONARY)
            }
        }

        // 8. System dictionary prefix completion predictions (for medium-length readings)
        if (reading.length in 2..10 && results.size < maxResults) {
            val prefixBudget = 5
            if (dict != null) {
                for (hit in dict.prefixLookup(reading, maxResults = prefixBudget)) {
                    addFull(hit.entry.surface, CandidateSource.DICTIONARY, matchedReading = hit.reading)
                }
            } else {
                var addedBuiltin = 0
                for ((key, surfaces) in builtinEntries) {
                    if (addedBuiltin >= prefixBudget || results.size >= maxResults) break
                    if (key.length > reading.length && key.startsWith(reading)) {
                        surfaces.firstOrNull()?.let {
                            addFull(it, CandidateSource.DICTIONARY, matchedReading = key)
                            addedBuiltin++
                        }
                    }
                }
            }
        }

        // 9. Partial-prefix candidates (allows committing a leading word/kanji and continuing with the rest)
        if (reading.length >= 2 && results.size < maxResults) {
            addPartialPrefixCandidates(reading, dict, seenFull, results, maxResults)
        }

        return results
    }

    private fun addPartialPrefixCandidates(
        reading: String,
        dict: BinaryDictionaryStore?,
        seenFull: Set<String>,
        results: MutableList<Candidate>,
        maxResults: Int,
    ) {
        val seenPartial = HashSet<String>()
        var added = 0
        val maxPartial = minOf(8, maxResults - results.size)
        val maxPrefixLen = minOf(reading.length - 1, 10)

        for (len in maxPrefixLen downTo 1) {
            if (added >= maxPartial) break
            val sub = reading.substring(0, len)
            val hits = lookupTopSurfacesForSpan(sub, dict, maxHits = if (len >= 2) 2 else 1)
            for (surface in hits) {
                if (added >= maxPartial) break
                if (surface == sub || surface in seenFull) continue
                val key = "$len:$surface"
                if (seenPartial.add(key)) {
                    results.add(
                        Candidate(
                            text = surface,
                            reading = reading,
                            source = CandidateSource.DICTIONARY,
                            consumedReadingLength = len,
                            matchedReading = sub,
                        )
                    )
                    added++
                }
            }
        }
    }

    private fun lookupTopSurfacesForSpan(
        sub: String,
        dict: BinaryDictionaryStore?,
        maxHits: Int,
    ): List<String> {
        val out = ArrayList<String>(maxHits)
        userDictionary[sub]?.forEach { if (out.size < maxHits && it !in out) out.add(it) }
        learningStore.lookupExact(sub).forEach { if (out.size < maxHits && it !in out) out.add(it) }
        if (out.size < maxHits && dict != null) {
            for (entry in dict.exactLookup(sub, maxResults = maxHits)) {
                if (out.size >= maxHits) break
                if (entry.surface !in out) out.add(entry.surface)
            }
        }
        if (out.size < maxHits) {
            builtinEntries[sub]?.forEach { if (out.size < maxHits && it !in out) out.add(it) }
        }
        return out
    }

    private data class ViterbiPath(
        val text: String,
        val cost: Int,
    )

    private fun viterbiConvert(
        reading: String,
        dict: BinaryDictionaryStore?,
        nBest: Int,
    ): List<String> {
        val n = reading.length
        val beamWidth = nBest.coerceIn(1, 8)
        val dp = Array(n + 1) { ArrayList<ViterbiPath>(beamWidth * 2) }
        dp[0].add(ViterbiPath(text = "", cost = 0))

        for (i in 0 until n) {
            val prevPaths = dp[i]
            if (prevPaths.isEmpty()) continue

            val maxEnd = minOf(n, i + MAX_VITERBI_WORD_LEN)
            for (end in (i + 1)..maxEnd) {
                val sub = reading.substring(i, end)
                val edges = collectSpanEdges(sub, dict, allowSingleFallback = (end == i + 1))
                if (edges.isEmpty()) continue

                val targetBucket = dp[end]
                for (prev in prevPaths) {
                    for (edge in edges) {
                        val nextCost = prev.cost + edge.cost + VITERBI_SEGMENT_PENALTY
                        targetBucket.add(ViterbiPath(text = prev.text + edge.surface, cost = nextCost))
                    }
                }
                if (targetBucket.size > beamWidth * 3) {
                    pruneBeam(targetBucket, beamWidth)
                }
            }
            if (i + 1 <= n && dp[i + 1].size > beamWidth) {
                pruneBeam(dp[i + 1], beamWidth)
            }
        }

        val finalPaths = dp[n]
        pruneBeam(finalPaths, beamWidth)
        return finalPaths
            .map { it.text }
            .filter { it.isNotEmpty() && it != reading }
            .distinct()
    }

    private fun collectSpanEdges(
        sub: String,
        dict: BinaryDictionaryStore?,
        allowSingleFallback: Boolean,
    ): List<DictEntry> {
        val edges = ArrayList<DictEntry>(4)
        val seen = HashSet<String>(6)

        userDictionary[sub]?.firstOrNull()?.let { s ->
            if (seen.add(s)) edges.add(DictEntry(s, 1500))
        }
        learningStore.lookupExact(sub).firstOrNull()?.let { s ->
            if (seen.add(s)) edges.add(DictEntry(s, 2000))
        }
        if (dict != null) {
            for (entry in dict.exactLookup(sub, maxResults = 4)) {
                if (edges.size >= 4) break
                if (seen.add(entry.surface)) {
                    val adjustedCost = if (sub.length == 1 && entry.surface.length == 1 && entry.surface[0] in '\u30A1'..'\u30F6') {
                        entry.cost + 2800
                    } else {
                        entry.cost
                    }
                    edges.add(DictEntry(entry.surface, adjustedCost))
                }
            }
        } else {
            builtinEntries[sub]?.take(2)?.forEachIndexed { idx, s ->
                if (seen.add(s)) edges.add(DictEntry(s, 4000 + idx * 500))
            }
        }

        if (allowSingleFallback && seen.add(sub)) {
            edges.add(DictEntry(sub, VITERBI_UNKNOWN_CHAR_COST))
        }
        return edges
    }

    private fun pruneBeam(paths: ArrayList<ViterbiPath>, beamWidth: Int) {
        if (paths.size <= 1) return
        paths.sortBy { it.cost }
        val kept = ArrayList<ViterbiPath>(beamWidth)
        val seen = HashSet<String>(beamWidth * 2)
        for (p in paths) {
            if (seen.add(p.text)) {
                kept.add(p)
                if (kept.size >= beamWidth) break
            }
        }
        paths.clear()
        paths.addAll(kept)
    }

    companion object {
        const val DEFAULT_MAX_RESULTS: Int = 40
        private const val TOP_DIRECT_BEFORE_LITERALS: Int = 10
        private const val MAX_VITERBI_READING_LEN: Int = 40
        private const val MAX_VITERBI_WORD_LEN: Int = 14
        private const val VITERBI_SEGMENT_PENALTY: Int = 2600
        private const val VITERBI_UNKNOWN_CHAR_COST: Int = 13500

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
            "きのう" to listOf("昨日", "機能", "帰納", "きのう"),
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
            "つかう" to listOf("使う"),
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
