package dev.unikey.zenz

import dev.unikey.converter.zenz.NeuralConverterBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Android on-device Zenzai neural kana-kanji converter backed by azooKey/llama.cpp via JNI.
 * Serializes all native inference calls on a dedicated single-thread dispatcher and supports
 * instant cancellation when newer keystrokes arrive.
 */
class ZenzEngine : NeuralConverterBackend {
    @OptIn(ExperimentalCoroutinesApi::class)
    private val inferenceDispatcher = Dispatchers.Default.limitedParallelism(1)

    @Volatile
    private var loadedModelPath: String? = null

    override val isLoaded: Boolean
        get() = ZenzNative.libraryAvailable && loadedModelPath != null && ZenzNative.nativeIsLoaded()

    val activeModelPath: String?
        get() = loadedModelPath

    suspend fun loadModel(modelFile: File, threads: Int = 0): Boolean = withContext(inferenceDispatcher) {
        if (!ZenzNative.libraryAvailable || !modelFile.exists() || !modelFile.canRead()) {
            loadedModelPath = null
            return@withContext false
        }
        val path = modelFile.absolutePath
        if (loadedModelPath == path && ZenzNative.nativeIsLoaded()) {
            return@withContext true
        }
        val ok = ZenzNative.nativeInitModel(path.toByteArray(Charsets.UTF_8), threads)
        loadedModelPath = if (ok) path else null
        ok
    }

    suspend fun release() = withContext(inferenceDispatcher) {
        if (ZenzNative.libraryAvailable) {
            ZenzNative.nativeRelease()
        }
        loadedModelPath = null
    }

    override fun cancelPending() {
        if (ZenzNative.libraryAvailable) {
            ZenzNative.nativeCancel()
        }
    }

    override suspend fun generateCandidates(
        prompt: String,
        maxTokens: Int,
        maxCandidates: Int,
    ): List<String> = withContext(inferenceDispatcher) {
        if (!isLoaded || prompt.isEmpty()) return@withContext emptyList()
        val raw = ZenzNative.nativeGenerateCandidates(
            promptUtf8 = prompt.toByteArray(Charsets.UTF_8),
            maxTokens = maxTokens,
            maxCandidates = maxCandidates,
        ) ?: return@withContext emptyList()

        val decoded = String(raw, Charsets.UTF_8)
        if (decoded.isBlank()) emptyList() else decoded.split('\n').filter { it.isNotBlank() }
    }
}
