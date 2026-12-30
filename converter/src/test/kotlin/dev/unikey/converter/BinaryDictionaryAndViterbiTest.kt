package dev.unikey.converter

import dev.unikey.converter.dict.BinaryDictionaryStore
import dev.unikey.converter.dict.FastDictionaryConverter
import dev.unikey.converter.dict.UserDictEntry
import dev.unikey.converter.model.CandidateSource
import dev.unikey.converter.zenz.NeuralConverterBackend
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.util.zip.GZIPInputStream

class BinaryDictionaryAndViterbiTest {

    private fun buildSyntheticUkd1(entries: List<Pair<String, List<Pair<String, Int>>>>): BinaryDictionaryStore {
        val sorted = entries.map { (r, cands) ->
            r.toByteArray(Charsets.UTF_8) to cands.map { (s, cost) -> s.toByteArray(Charsets.UTF_8) to cost }
        }.sortedWith { a, b ->
            val minLen = minOf(a.first.size, b.first.size)
            for (i in 0 until minLen) {
                val cmp = (a.first[i].toInt() and 0xFF) - (b.first[i].toInt() and 0xFF)
                if (cmp != 0) return@sortedWith cmp
            }
            a.first.size - b.first.size
        }

        val dataBaos = ByteArrayOutputStream()
        val dataOut = DataOutputStream(dataBaos)
        val offsets = IntArray(sorted.size)
        for ((idx, item) in sorted.withIndex()) {
            offsets[idx] = dataBaos.size()
            dataOut.writeShort(item.first.size)
            dataOut.write(item.first)
            dataOut.writeShort(item.second.size)
            for ((sBytes, cost) in item.second) {
                dataOut.writeShort(cost)
                dataOut.writeShort(sBytes.size)
                dataOut.write(sBytes)
            }
        }
        dataOut.flush()

        val indexOffset = 16
        val dataOffset = indexOffset + sorted.size * 4
        val outBaos = ByteArrayOutputStream()
        val out = DataOutputStream(outBaos)
        out.writeBytes("UKD1")
        out.writeInt(sorted.size)
        out.writeInt(indexOffset)
        out.writeInt(dataOffset)
        for (off in offsets) {
            out.writeInt(off)
        }
        out.write(dataBaos.toByteArray())
        out.flush()
        return BinaryDictionaryStore.fromBytes(outBaos.toByteArray())
    }

    @Test
    fun ukd1BinaryLookupAndViterbiAndPartialCandidatesWork() {
        val store = buildSyntheticUkd1(
            listOf(
                "こうせい" to listOf("構成" to 3000, "校正" to 3500, "公正" to 3800, "厚生" to 4000),
                "へんかん" to listOf("変換" to 3200),
                "で" to listOf("で" to 2000),
                "みつからない" to listOf("見つからない" to 4200),
                "かんじ" to listOf("漢字" to 3100, "感じ" to 3400),
                "じゅくご" to listOf("熟語" to 3600),
                "こうせいしゅ" to listOf("構成主" to 5000),
            )
        )

        val dict = FastDictionaryConverter(initialBinaryDict = store)

        // Exact lookup returns all homophones in cost order
        val homophones = dict.lookup("こうせい").map { it.text }
        assertTrue(homophones.containsAll(listOf("構成", "校正", "公正", "厚生", "こうせい", "コウセイ")))

        // Viterbi segments multi-word phrases cleanly
        val phrase = dict.lookup("へんかんでみつからないかんじ").filterNot { it.isPartial }.map { it.text }
        assertTrue("変換で見つからない漢字" in phrase) { "Expected Viterbi conversion, got $phrase" }

        // Partial prefix candidates allow committing leading word while keeping remaining reading
        val partials = dict.lookup("へんかんじゅくご").filter { it.isPartial }
        assertTrue(partials.any { it.text == "変換" && it.consumedReadingLength == 4 })
    }

    @Test
    fun userDictionaryOverridesZenzaiAndHistoryPersistsRoundTrip() = runTest {
        val dict = FastDictionaryConverter()
        dict.setUserDictionary(listOf(UserDictEntry(reading = "ゆにきー", surface = "Unikey")))
        dict.recordSelection("せいど", "制度")

        // Round-trip history snapshot
        val snapshot = dict.snapshotHistory()
        val restored = FastDictionaryConverter()
        restored.loadHistory(snapshot)
        assertEquals("制度", restored.lookup("せいど").first().text)

        val fakeZenz = object : NeuralConverterBackend {
            override val isLoaded: Boolean = true
            override fun cancelPending() {}
            override suspend fun generateCandidates(prompt: String, maxTokens: Int, maxCandidates: Int): List<String> =
                listOf("ユニキー")
        }
        val pipeline = HybridConversionPipeline(dictionary = dict, neuralBackend = fakeZenz, debounceMs = 0L)
        val emissions = pipeline.convert(reading = "ゆにきー").toList()
        val finalCands = emissions.last().candidates
        assertEquals("Unikey", finalCands.first().text)
        assertEquals(CandidateSource.USER_DICTIONARY, finalCands.first().source)
        assertTrue(finalCands.any { it.text == "ユニキー" && it.source == CandidateSource.ZENZAI })
    }

    @Test
    fun bundledMozcUkd1CoversCompoundsIdiomsAndSingleKanji() {
        val candidates = listOf(
            File("../app/src/main/assets/dict/unikey_dict.ukd.z"),
            File("app/src/main/assets/dict/unikey_dict.ukd.z"),
        )
        val gzFile = candidates.firstOrNull { it.exists() } ?: return
        val raw = GZIPInputStream(gzFile.inputStream().buffered()).use { it.readBytes() }
        val store = BinaryDictionaryStore.fromBytes(raw)
        val dict = FastDictionaryConverter(initialBinaryDict = store)

        assertTrue(store.entryCount > 400_000) { "Expected >400k Mozc readings, got ${store.entryCount}" }

        val kousei = dict.lookup("こうせい", maxResults = 40).map { it.text }
        assertTrue(kousei.containsAll(listOf("構成", "校正", "公正", "厚生"))) {
            "Missing 構成/校正/公正/厚生 in $kousei"
        }

        assertTrue("曖昧" in dict.lookup("あいまい").map { it.text })
        assertTrue("躊躇" in dict.lookup("ちゅうちょ").map { it.text })
        assertTrue("齟齬" in dict.lookup("そご").map { it.text })
        assertTrue("脆弱性" in dict.lookup("ぜいじゃくせい").map { it.text })
        assertTrue("魑魅魍魎" in dict.lookup("ちみもうりょう").map { it.text })
        assertTrue("薔薇" in dict.lookup("ばら").map { it.text })

        // Single kanji coverage
        val kaCands = dict.lookup("か", maxResults = 40).map { it.text }
        assertTrue(kaCands.containsAll(listOf("化", "可", "科", "課", "家"))) {
            "Missing common single kanji for か: $kaCands"
        }

        // Homophone coverage for かんじ
        val kanjiCands = dict.lookup("かんじ", maxResults = 40).map { it.text }
        assertTrue(kanjiCands.containsAll(listOf("漢字", "感じ", "幹事"))) {
            "Missing homophones for かんじ: $kanjiCands"
        }

        // Long phrase Viterbi without Zenzai
        val sentence = dict.lookup("へんかんでみつからないかんじやじゅくご", maxResults = 20)
            .filterNot { it.isPartial }
            .map { it.text }
        assertTrue(sentence.any { "変換" in it && "見つから" in it && "熟語" in it }) {
            "Expected multi-clause kanji conversion, got $sentence"
        }
    }
}
