package dev.unikey.converter

import dev.unikey.converter.dict.FastDictionaryConverter
import dev.unikey.converter.model.Candidate
import dev.unikey.converter.model.CandidateSource
import dev.unikey.converter.model.ConversionResult
import dev.unikey.converter.zenz.NeuralConverterBackend
import dev.unikey.converter.zenz.ZenzPromptBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext

/**
 * Two-stage offline conversion pipeline:
 * 1. Emits user-dictionary, learning-history, Mozc UKD1 dictionary, Viterbi, and literal candidates
 *    immediately (<5ms) for zero typing lag.
 * 2. After [debounceMs], invokes [neuralBackend] (Zenzai) and merges context-aware candidates
 *    right after explicit user-dictionary entries, keeping full homophone/kanji/partial coverage.
 */
class HybridConversionPipeline(
    val dictionary: FastDictionaryConverter = FastDictionaryConverter(),
    private val neuralBackend: NeuralConverterBackend,
    private val debounceMs: Long = 25L,
    private val lookupDispatcher: CoroutineDispatcher? = null,
) {
    fun recordSelection(reading: String, surface: String) {
        dictionary.recordSelection(reading, surface)
    }

    fun forgetSelection(reading: String, surface: String): Boolean =
        dictionary.forgetSelection(reading, surface)

    fun recordNextWord(prevSurface: String, nextSurface: String) {
        dictionary.recordNextWord(prevSurface, nextSurface)
    }

    fun forgetNextWord(prevSurface: String, nextSurface: String): Boolean =
        dictionary.forgetNextWord(prevSurface, nextSurface)

    fun lookupNextWords(prevSurface: String, maxResults: Int = 5): List<Candidate> =
        dictionary.lookupNextWords(prevSurface, maxResults = maxResults)

    fun lookupAlphaSuggestions(token: String, maxResults: Int = 5): List<Candidate> =
        dictionary.lookupAlphaSuggestions(token, maxResults = maxResults)

    fun cancelActiveNeuralInference() {
        neuralBackend.cancelPending()
    }

    fun convert(
        reading: String,
        leftContext: String = "",
        rightContext: String = "",
        profile: String = "",
        maxCandidates: Int = FastDictionaryConverter.DEFAULT_MAX_RESULTS,
    ): Flow<ConversionResult> = flow {
        if (reading.isEmpty()) {
            emit(
                ConversionResult(
                    reading = "",
                    candidates = emptyList(),
                    isNeuralPending = false,
                    neuralAvailable = neuralBackend.isLoaded,
                )
            )
            return@flow
        }

        val fastCandidates = if (lookupDispatcher != null) {
            withContext(lookupDispatcher) {
                dictionary.lookup(reading, maxResults = maxCandidates)
            }
        } else {
            dictionary.lookup(reading, maxResults = maxCandidates)
        }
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

        val tokenBudget = minOf(48, reading.length * 2 + 8)
        val neuralOutputs = try {
            neuralBackend.generateCandidates(prompt = prompt, maxTokens = tokenBudget, maxCandidates = 2)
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
        val seenFull = LinkedHashSet<String>()
        val seenPartial = LinkedHashSet<String>()
        val merged = ArrayList<Candidate>(maxCandidates)

        fun addCandidate(candidate: Candidate) {
            if (merged.size >= maxCandidates) return
            if (candidate.isPartial) {
                val key = "${candidate.consumedReadingLength}:${candidate.text}"
                if (candidate.text !in seenFull && seenPartial.add(key)) {
                    merged.add(candidate)
                }
            } else {
                if (candidate.text.isNotEmpty() && seenFull.add(candidate.text)) {
                    merged.add(candidate)
                }
            }
        }

        // 1. Explicit user dictionary entries always take top priority
        for (candidate in fastCandidates) {
            if (!candidate.isPartial && candidate.source == CandidateSource.USER_DICTIONARY) {
                addCandidate(candidate)
            }
        }

        // 2. Context-aware Zenzai neural candidates
        for (text in neuralOutputs) {
            val cleaned = text.trim()
            if (cleaned.isNotEmpty()) {
                addCandidate(
                    Candidate(
                        text = cleaned,
                        reading = reading,
                        source = CandidateSource.ZENZAI,
                        consumedReadingLength = reading.length,
                    )
                )
            }
        }

        // 3. History, full Mozc dictionary homophones/kanji, literals, Viterbi, prefix, and partial candidates
        for (candidate in fastCandidates) {
            addCandidate(candidate)
        }

        return merged
    }
}
