package dev.unikey.converter

import dev.unikey.converter.dict.FastDictionaryConverter
import dev.unikey.converter.model.Candidate
import dev.unikey.converter.model.CandidateSource
import dev.unikey.converter.model.ConversionResult
import dev.unikey.converter.zenz.NeuralConverterBackend
import dev.unikey.converter.zenz.ZenzPromptBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Two-stage offline conversion pipeline:
 * 1. Emits dictionary/history/literal candidates immediately (<5ms) for zero typing lag.
 * 2. After [debounceMs], invokes [neuralBackend] (Zenzai) and merges context-aware candidates
 *    at the top of the list with deduplication.
 */
class HybridConversionPipeline(
    private val dictionary: FastDictionaryConverter = FastDictionaryConverter(),
    private val neuralBackend: NeuralConverterBackend,
    private val debounceMs: Long = 60L,
) {
    fun recordSelection(reading: String, surface: String) {
        dictionary.recordSelection(reading, surface)
    }

    fun cancelActiveNeuralInference() {
        neuralBackend.cancelPending()
    }

    fun convert(
        reading: String,
        leftContext: String = "",
        rightContext: String = "",
        profile: String = "",
        maxCandidates: Int = 12,
    ): Flow<ConversionResult> = flow {
        if (reading.isEmpty()) {
            emit(ConversionResult(reading = "", candidates = emptyList(), isNeuralPending = false, neuralAvailable = neuralBackend.isLoaded))
            return@flow
        }

        val fastCandidates = dictionary.lookup(reading, maxResults = maxCandidates)
        val neuralReady = neuralBackend.isLoaded

        // Stage 1: instant local candidates
        emit(
            ConversionResult(
                reading = reading,
                candidates = fastCandidates,
                isNeuralPending = neuralReady,
                neuralAvailable = neuralReady,
            )
        )

        if (!neuralReady) return@flow

        // Stage 2: debounced Zenzai neural conversion
        if (debounceMs > 0L) {
            delay(debounceMs)
        }

        val prompt = ZenzPromptBuilder.build(
            hiraganaOrKatakanaInput = reading,
            leftContext = leftContext,
            rightContext = rightContext,
            profile = profile,
        )

        val neuralOutputs = try {
            neuralBackend.generateCandidates(prompt = prompt, maxTokens = 48, maxCandidates = 3)
        } catch (ce: CancellationException) {
            neuralBackend.cancelPending()
            throw ce
        } catch (_: Throwable) {
            emptyList()
        }

        val merged = mergeCandidates(
            reading = reading,
            neuralOutputs = neuralOutputs,
            fastCandidates = fastCandidates,
            maxCandidates = maxCandidates,
        )

        emit(
            ConversionResult(
                reading = reading,
                candidates = merged,
                isNeuralPending = false,
                neuralAvailable = true,
            )
        )
    }

    private fun mergeCandidates(
        reading: String,
        neuralOutputs: List<String>,
        fastCandidates: List<Candidate>,
        maxCandidates: Int,
    ): List<Candidate> {
        val seen = LinkedHashSet<String>()
        val merged = ArrayList<Candidate>(maxCandidates)

        for (text in neuralOutputs) {
            val cleaned = text.trim()
            if (cleaned.isNotEmpty() && seen.add(cleaned)) {
                merged.add(Candidate(text = cleaned, reading = reading, source = CandidateSource.ZENZAI))
            }
        }

        for (candidate in fastCandidates) {
            if (seen.add(candidate.text)) {
                merged.add(candidate)
            }
        }

        return merged.take(maxCandidates)
    }
}
