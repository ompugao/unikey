package dev.unikey.converter.zenz

/**
 * Abstraction for the neural kana-kanji backend (implemented by :zenz via JNI on Android,
 * and faked in pure-JVM unit tests).
 */
interface NeuralConverterBackend {
    val isLoaded: Boolean

    /**
     * Signals any currently running native decode loop to abort as soon as possible.
     */
    fun cancelPending()

    /**
     * Runs neural conversion for a zenz-v3 formatted prompt and returns ranked candidates.
     */
    suspend fun generateCandidates(
        prompt: String,
        maxTokens: Int = 48,
        maxCandidates: Int = 3,
    ): List<String>
}
