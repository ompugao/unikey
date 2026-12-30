package dev.unikey.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

sealed interface ModelInstallState {
    data object NotInstalled : ModelInstallState
    data class Downloading(val bytesRead: Long, val totalBytes: Long) : ModelInstallState {
        val progress: Float
            get() = if (totalBytes > 0L) (bytesRead.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }
    data class Installed(val file: File, val sizeBytes: Long) : ModelInstallState
    data class Error(val message: String) : ModelInstallState
}

/**
 * Manages downloading, importing via SAF, and deleting Zenzai GGUF models inside app-private storage.
 */
class ModelManager(private val context: Context) {
    private val modelsDir: File = File(context.filesDir, "models").apply { mkdirs() }
    val defaultModelFile: File = File(modelsDir, DEFAULT_MODEL_FILENAME)
    val importedModelFile: File = File(modelsDir, IMPORTED_MODEL_FILENAME)

    private val _state = MutableStateFlow<ModelInstallState>(ModelInstallState.NotInstalled)
    val state: StateFlow<ModelInstallState> = _state.asStateFlow()

    init {
        refreshState()
    }

    fun resolveActiveModelFile(customPath: String = ""): File? {
        if (customPath.isNotBlank()) {
            val custom = File(customPath)
            if (custom.exists() && custom.length() > MIN_VALID_GGUF_BYTES) return custom
        }
        if (importedModelFile.exists() && importedModelFile.length() > MIN_VALID_GGUF_BYTES) {
            return importedModelFile
        }
        if (defaultModelFile.exists() && defaultModelFile.length() > MIN_VALID_GGUF_BYTES) {
            return defaultModelFile
        }
        return null
    }

    fun refreshState(customPath: String = "") {
        val active = resolveActiveModelFile(customPath)
        _state.value = if (active != null) {
            ModelInstallState.Installed(active, active.length())
        } else {
            ModelInstallState.NotInstalled
        }
    }

    suspend fun downloadDefaultModel(): Result<File> = withContext(Dispatchers.IO) {
        val tempFile = File(modelsDir, "$DEFAULT_MODEL_FILENAME.part")
        _state.value = ModelInstallState.Downloading(0L, -1L)
        try {
            val connection = openFollowingRedirects(DEFAULT_MODEL_URL)
            val totalBytes = connection.contentLengthLong
            var bytesReadTotal = 0L

            connection.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var read = input.read(buffer)
                    while (read >= 0) {
                        output.write(buffer, 0, read)
                        bytesReadTotal += read
                        _state.value = ModelInstallState.Downloading(bytesReadTotal, totalBytes)
                        read = input.read(buffer)
                    }
                    output.flush()
                }
            }
            connection.disconnect()

            if (!isGgufHeaderValid(tempFile)) {
                tempFile.delete()
                val err = "ダウンロードしたファイルが有効な GGUF 形式ではありません。"
                _state.value = ModelInstallState.Error(err)
                return@withContext Result.failure(IllegalStateException(err))
            }

            if (defaultModelFile.exists()) defaultModelFile.delete()
            if (!tempFile.renameTo(defaultModelFile)) {
                tempFile.copyTo(defaultModelFile, overwrite = true)
                tempFile.delete()
            }

            _state.value = ModelInstallState.Installed(defaultModelFile, defaultModelFile.length())
            Result.success(defaultModelFile)
        } catch (t: Throwable) {
            tempFile.delete()
            val msg = t.message ?: "モデルのダウンロードに失敗しました"
            _state.value = ModelInstallState.Error(msg)
            Result.failure(t)
        }
    }

    suspend fun importLocalModel(uri: Uri): Result<File> = withContext(Dispatchers.IO) {
        val tempFile = File(modelsDir, "$IMPORTED_MODEL_FILENAME.part")
        _state.value = ModelInstallState.Downloading(0L, -1L)
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("ファイルを開けませんでした")
            var copied = 0L
            input.use { src ->
                FileOutputStream(tempFile).use { dst ->
                    val buffer = ByteArray(64 * 1024)
                    var read = src.read(buffer)
                    while (read >= 0) {
                        dst.write(buffer, 0, read)
                        copied += read
                        _state.value = ModelInstallState.Downloading(copied, -1L)
                        read = src.read(buffer)
                    }
                    dst.flush()
                }
            }

            if (!isGgufHeaderValid(tempFile)) {
                tempFile.delete()
                val err = "選択されたファイルは有効な GGUF モデルではありません。"
                _state.value = ModelInstallState.Error(err)
                return@withContext Result.failure(IllegalArgumentException(err))
            }

            if (importedModelFile.exists()) importedModelFile.delete()
            if (!tempFile.renameTo(importedModelFile)) {
                tempFile.copyTo(importedModelFile, overwrite = true)
                tempFile.delete()
            }

            _state.value = ModelInstallState.Installed(importedModelFile, importedModelFile.length())
            Result.success(importedModelFile)
        } catch (t: Throwable) {
            tempFile.delete()
            val msg = t.message ?: "モデルの読み込みに失敗しました"
            _state.value = ModelInstallState.Error(msg)
            Result.failure(t)
        }
    }

    suspend fun deleteAllModels() = withContext(Dispatchers.IO) {
        defaultModelFile.delete()
        importedModelFile.delete()
        _state.value = ModelInstallState.NotInstalled
    }

    private fun openFollowingRedirects(urlStr: String, maxRedirects: Int = 5): HttpURLConnection {
        var current = urlStr
        repeat(maxRedirects) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", "Unikey-Android/0.1")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val location = conn.getHeaderField("Location")
                    ?: throw IllegalStateException("Redirect missing Location header")
                conn.disconnect()
                current = if (location.startsWith("http")) location else URL(URL(current), location).toString()
            } else if (code in 200..299) {
                return conn
            } else {
                conn.disconnect()
                throw IllegalStateException("HTTP $code によりダウンロード失敗")
            }
        }
        throw IllegalStateException("リダイレクト回数が上限を超えました")
    }

    private fun isGgufHeaderValid(file: File): Boolean {
        if (!file.exists() || file.length() < MIN_VALID_GGUF_BYTES) return false
        val magic = ByteArray(4)
        file.inputStream().use { if (it.read(magic) < 4) return false }
        return magic[0] == 'G'.code.toByte() &&
            magic[1] == 'G'.code.toByte() &&
            magic[2] == 'U'.code.toByte() &&
            magic[3] == 'F'.code.toByte()
    }

    companion object {
        const val DEFAULT_MODEL_NAME = "zenz-v3.5-xsmall (Q8_0, 約58MB)"
        const val DEFAULT_MODEL_FILENAME = "zenz-v3.5-xsmall-Q8_0.gguf"
        const val IMPORTED_MODEL_FILENAME = "custom-zenz.gguf"
        const val DEFAULT_MODEL_URL =
            "https://huggingface.co/Miwa-Keita/zenz-v3.5-xsmall-gguf/resolve/main/ggml-model-Q8_0.gguf"
        private const val MIN_VALID_GGUF_BYTES = 1024 * 1024L // 1MB sanity floor
    }
}
