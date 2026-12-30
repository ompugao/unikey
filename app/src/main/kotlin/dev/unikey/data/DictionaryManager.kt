package dev.unikey.data

import android.content.Context
import dev.unikey.converter.dict.BinaryDictionaryStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.LinkedHashMap
import java.util.zip.GZIPInputStream

/**
 * Extracts and memory-maps the bundled Mozc UKD1 binary dictionary from APK assets,
 * and persists the user's conversion learning history to app-private storage.
 */
class DictionaryManager(private val context: Context) {
    private val dictDir: File = File(context.filesDir, "dict").apply { mkdirs() }
    private val extractedDictFile: File = File(dictDir, EXTRACTED_DICT_FILENAME)
    private val historyFile: File = File(dictDir, HISTORY_FILENAME)

    @Volatile
    private var activeStore: BinaryDictionaryStore? = null

    suspend fun loadOrExtractSystemDictionary(): BinaryDictionaryStore? = withContext(Dispatchers.IO) {
        activeStore?.let { return@withContext it }

        if (!isExtractedDictValid(extractedDictFile)) {
            if (!extractFromAssets()) {
                return@withContext null
            }
        }

        return@withContext runCatching {
            BinaryDictionaryStore.openFile(extractedDictFile).also { activeStore = it }
        }.onFailure {
            // Re-extract once if the cached file was corrupted
            extractedDictFile.delete()
        }.getOrNull()
    }

    fun close() {
        runCatching { activeStore?.close() }
        activeStore = null
    }

    suspend fun loadHistory(): Map<String, List<String>> = withContext(Dispatchers.IO) {
        if (!historyFile.exists()) return@withContext emptyMap()
        val result = LinkedHashMap<String, List<String>>()
        runCatching {
            historyFile.bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEach { line ->
                    val tab = line.indexOf('\t')
                    if (tab > 0 && tab < line.length - 1) {
                        val reading = line.substring(0, tab)
                        val surfaces = line.substring(tab + 1)
                            .split(SURFACE_SEP)
                            .filter { it.isNotEmpty() }
                        if (reading.isNotEmpty() && surfaces.isNotEmpty()) {
                            result[reading] = surfaces
                        }
                    }
                }
            }
        }
        result
    }

    suspend fun saveHistory(history: Map<String, List<String>>) = withContext(Dispatchers.IO) {
        val temp = File(dictDir, "$HISTORY_FILENAME.tmp")
        runCatching {
            temp.bufferedWriter(Charsets.UTF_8).use { writer ->
                for ((reading, surfaces) in history) {
                    val cleanReading = reading.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')
                    val cleanSurfaces = surfaces
                        .map { it.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').replace(SURFACE_SEP, "") }
                        .filter { it.isNotEmpty() }
                    if (cleanReading.isNotEmpty() && cleanSurfaces.isNotEmpty()) {
                        writer.append(cleanReading)
                        writer.append('\t')
                        writer.append(cleanSurfaces.joinToString(SURFACE_SEP))
                        writer.append('\n')
                    }
                }
            }
            if (!temp.renameTo(historyFile)) {
                temp.copyTo(historyFile, overwrite = true)
                temp.delete()
            }
        }.onFailure {
            temp.delete()
        }
    }

    suspend fun clearHistory() = withContext(Dispatchers.IO) {
        historyFile.delete()
    }

    private fun extractFromAssets(): Boolean {
        val tempFile = File(dictDir, "$EXTRACTED_DICT_FILENAME.part")
        return runCatching {
            context.assets.open(ASSET_DICT_PATH).use { assetStream ->
                GZIPInputStream(BufferedInputStream(assetStream, 64 * 1024), 64 * 1024).use { gz ->
                    FileOutputStream(tempFile).use { out ->
                        val buf = ByteArray(64 * 1024)
                        var read = gz.read(buf)
                        while (read >= 0) {
                            out.write(buf, 0, read)
                            read = gz.read(buf)
                        }
                        out.flush()
                    }
                }
            }
            if (!isExtractedDictValid(tempFile)) {
                tempFile.delete()
                return false
            }
            if (extractedDictFile.exists()) extractedDictFile.delete()
            if (!tempFile.renameTo(extractedDictFile)) {
                tempFile.copyTo(extractedDictFile, overwrite = true)
                tempFile.delete()
            }
            true
        }.getOrElse {
            tempFile.delete()
            false
        }
    }

    private fun isExtractedDictValid(file: File): Boolean {
        if (!file.exists() || file.length() < 16L) return false
        val magic = ByteArray(4)
        return runCatching {
            file.inputStream().use { it.read(magic) == 4 } &&
                magic[0] == 'U'.code.toByte() &&
                magic[1] == 'K'.code.toByte() &&
                magic[2] == 'D'.code.toByte() &&
                magic[3] == '1'.code.toByte()
        }.getOrDefault(false)
    }

    companion object {
        private const val ASSET_DICT_PATH = "dict/unikey_dict.ukd.z"
        private const val EXTRACTED_DICT_FILENAME = "unikey_dict_v1.bin"
        private const val HISTORY_FILENAME = "user_history.tsv"
        private const val SURFACE_SEP = "\u001F"
    }
}
