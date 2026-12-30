package dev.unikey.zenz

internal object ZenzNative {
    @Volatile
    var libraryAvailable: Boolean = false
        private set

    init {
        libraryAvailable = try {
            System.loadLibrary("ggml-base")
            System.loadLibrary("ggml-cpu")
            System.loadLibrary("ggml")
            System.loadLibrary("llama")
            System.loadLibrary("zenz_bridge")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    external fun nativeInitModel(modelPathUtf8: ByteArray, nThreads: Int): Boolean
    external fun nativeRelease()
    external fun nativeIsLoaded(): Boolean
    external fun nativeCancel()
    external fun nativeGenerateCandidates(
        promptUtf8: ByteArray,
        maxTokens: Int,
        maxCandidates: Int,
    ): ByteArray?
}
