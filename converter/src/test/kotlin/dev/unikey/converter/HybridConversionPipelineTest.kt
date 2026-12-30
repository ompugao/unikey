package dev.unikey.converter

import dev.unikey.converter.dict.FastDictionaryConverter
import dev.unikey.converter.model.CandidateSource
import dev.unikey.converter.zenz.NeuralConverterBackend
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HybridConversionPipelineTest {

    private class FakeNeuralBackend(
        override val isLoaded: Boolean = true,
        private val response: List<String> = emptyList(),
        private val delayMs: Long = 0L,
    ) : NeuralConverterBackend {
        var lastPrompt: String? = null
        var cancelCount: Int = 0

        override fun cancelPending() {
            cancelCount++
        }

        override suspend fun generateCandidates(
            prompt: String,
            maxTokens: Int,
            maxCandidates: Int,
        ): List<String> {
            lastPrompt = prompt
            if (delayMs > 0) delay(delayMs)
            return response
        }
    }

    @Test
    fun `emits dictionary candidates immediately when neural backend is unavailable`() = runTest {
        val backend = FakeNeuralBackend(isLoaded = false)
        val pipeline = HybridConversionPipeline(FastDictionaryConverter(), backend, debounceMs = 10L)

        val emissions = pipeline.convert("せいど").toList()
        assertEquals(1, emissions.size)
        val result = emissions.first()
        assertFalse(result.isNeuralPending)
        assertFalse(result.neuralAvailable)
        assertTrue(result.candidates.any { it.text == "精度" && it.source == CandidateSource.DICTIONARY })
        assertTrue(result.candidates.any { it.text == "セイド" && it.source == CandidateSource.LITERAL })
    }

    @Test
    fun `emits fast candidates first then merges zenzai neural candidates at top without duplicates`() = runTest {
        val backend = FakeNeuralBackend(
            isLoaded = true,
            response = listOf("精度が高い", "精度"),
        )
        val pipeline = HybridConversionPipeline(FastDictionaryConverter(), backend, debounceMs = 20L)

        val emissions = pipeline.convert(
            reading = "せいどがたかい",
            leftContext = "変換の",
        ).toList()

        assertEquals(2, emissions.size)
        assertTrue(emissions[0].isNeuralPending)
        assertFalse(emissions[1].isNeuralPending)
        assertEquals("精度が高い", emissions[1].candidates.first().text)
        assertEquals(CandidateSource.ZENZAI, emissions[1].candidates.first().source)
        assertEquals("\uEE02変換の\uEE00セイドガタカイ\uEE01", backend.lastPrompt)

        val texts = emissions[1].candidates.map { it.text }
        assertEquals(texts.distinct(), texts)
    }

    @Test
    fun `records user selection in history and prioritizes it in fast lookup`() = runTest {
        val dict = FastDictionaryConverter()
        dict.recordSelection("せいど", "制度")
        val candidates = dict.lookup("せいど")
        assertEquals("制度", candidates.first().text)
        assertEquals(CandidateSource.USER_HISTORY, candidates.first().source)
    }
}
