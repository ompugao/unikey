package dev.unikey.data

import android.content.Context
import dev.unikey.converter.dict.BigramEntry
import dev.unikey.converter.dict.BinaryDictionaryStore
import dev.unikey.converter.dict.LearnedEntry
import dev.unikey.converter.dict.LearningStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.GZIPInputStream

/**
 * Extracts and memory-maps the bundled Mozc UKD1 binary dictionary from APK assets,
 * and persists Frecency conversion learning history + Bigram next-word pairs.
 */
class DictionaryManager(private val context: Context) {
    private val dictDir: File = File(context.filesDir, "dict").apply { mkdirs() }
    private val extractedDictFile: File = File(dictDir, EXTRACTED_DICT_FILENAME)
    private val historyFile: File = File(dictDir, HISTORY_FILENAME)
    private val bigramFile: File = File(dictDir, BIGRAM_FILENAME)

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
            extractedDictFile.delete()
        }.getOrNull()
    }

    fun close() {
        runCatching { activeStore?.close() }
        activeStore = null
    }

    /**
     * Loads Frecency learned entries from disk, seamlessly migrating legacy v1 TSV lines if found.
     */
    suspend fun loadLearnedEntries(): List<LearnedEntry> = withContext(Dispatchers.IO) {
        if (!historyFile.exists()) return@withContext emptyList()
        val now = System.currentTimeMillis() / 1000L
        val entries = ArrayList<LearnedEntry>()
        runCatching {
            historyFile.bufferedReader(Charsets.UTF_8).useLines { lines ->
                val iter = lines.iterator()
                if (!iter.hasNext()) return@useLines
                val first = iter.next()
                if (first == HISTORY_V2_HEADER) {
                    while (iter.hasNext()) {
                        parseV2LearnedLine(iter.next(), now)?.let { entries.add(it) }
                    }
                } else {
                    // Legacy v1 format: reading\tsurface1\u001Fsurface2...
                    parseLegacyHistoryLine(first, now, entries)
                    while (iter.hasNext()) {
                        parseLegacyHistoryLine(iter.next(), now, entries)
                    }
                }
            }
        }
        entries
    }

    suspend fun saveLearnedEntries(entries: List<LearnedEntry>) = withContext(Dispatchers.IO) {
        val temp = File(dictDir, "$HISTORY_FILENAME.tmp")
        runCatching {
            temp.bufferedWriter(Charsets.UTF_8).use { writer ->
                writer.append(HISTORY_V2_HEADER).append('\n')
                for (entry in entries) {
                    val r = sanitizeTsvField(entry.reading)
                    val s = sanitizeTsvField(entry.surface)
                    if (r.isNotEmpty() && s.isNotEmpty() && entry.count > 0) {
                        writer.append(r).append('\t')
                            .append(s).append('\t')
                            .append(entry.count.toString()).append('\t')
                            .append(entry.lastUsedEpochSec.toString()).append('\n')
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

    suspend fun loadBigrams(): List<BigramEntry> = withContext(Dispatchers.IO) {
        if (!bigramFile.exists()) return@withContext emptyList()
        val now = System.currentTimeMillis() / 1000L
        val entries = ArrayList<BigramEntry>()
        runCatching {
            bigramFile.bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEach { line ->
                    if (line.isBlank() || line.startsWith('#')) return@forEach
                    val parts = line.split('\t')
                    if (parts.size >= 4) {
                        val prev = parts[0]
                        val next = parts[1]
                        val count = parts[2].toIntOrNull() ?: 1
                        val ts = parts[3].toLongOrNull() ?: now
                        if (prev.isNotEmpty() && next.isNotEmpty() && count > 0) {
                            entries.add(BigramEntry(prev, next, count, ts))
                        }
                    }
                }
            }
        }
        entries
    }

    suspend fun saveBigrams(entries: List<BigramEntry>) = withContext(Dispatchers.IO) {
        val temp = File(dictDir, "$BIGRAM_FILENAME.tmp")
        runCatching {
            temp.bufferedWriter(Charsets.UTF_8).use { writer ->
                writer.append(BIGRAM_V1_HEADER).append('\n')
                for (entry in entries) {
                    val prev = sanitizeTsvField(entry.prevSurface)
                    val next = sanitizeTsvField(entry.nextSurface)
                    if (prev.isNotEmpty() && next.isNotEmpty() && entry.count > 0) {
                        writer.append(prev).append('\t')
                            .append(next).append('\t')
                            .append(entry.count.toString()).append('\t')
                            .append(entry.lastUsedEpochSec.toString()).append('\n')
                    }
                }
            }
            if (!temp.renameTo(bigramFile)) {
                temp.copyTo(bigramFile, overwrite = true)
                temp.delete()
            }
        }.onFailure {
            temp.delete()
        }
    }

    suspend fun updateLearnedEntry(
        oldReading: String,
        oldSurface: String,
        newReading: String,
        newSurface: String,
    ): List<LearnedEntry> = withContext(Dispatchers.IO) {
        val store = LearningStore()
        store.loadEntries(loadLearnedEntries())
        store.updateSelection(oldReading, oldSurface, newReading, newSurface)
        val updated = store.snapshotEntries()
        saveLearnedEntries(updated)
        updated
    }

    suspend fun deleteLearnedEntry(reading: String, surface: String): List<LearnedEntry> = withContext(Dispatchers.IO) {
        val store = LearningStore()
        store.loadEntries(loadLearnedEntries())
        store.forgetSelection(reading, surface)
        val updated = store.snapshotEntries()
        saveLearnedEntries(updated)
        updated
    }

    suspend fun clearAllLearning() = withContext(Dispatchers.IO) {
        historyFile.delete()
        bigramFile.delete()
    }

    private fun parseV2LearnedLine(line: String, fallbackNow: Long): LearnedEntry? {
        if (line.isBlank() || line.startsWith('#')) return null
        val parts = line.split('\t')
        if (parts.size < 4) return null
        val reading = parts[0]
        val surface = parts[1]
        val count = parts[2].toIntOrNull() ?: return null
        val ts = parts[3].toLongOrNull() ?: fallbackNow
        if (reading.isEmpty() || surface.isEmpty() || count <= 0) return null
        return LearnedEntry(reading = reading, surface = surface, count = count, lastUsedEpochSec = ts)
    }

    private fun parseLegacyHistoryLine(line: String, now: Long, out: MutableList<LearnedEntry>) {
        val tab = line.indexOf('\t')
        if (tab <= 0 || tab >= line.length - 1) return
        val reading = line.substring(0, tab)
        val surfaces = line.substring(tab + 1).split(LEGACY_SURFACE_SEP).filter { it.isNotEmpty() }
        surfaces.forEachIndexed { idx, surface ->
            out.add(
                LearnedEntry(
                    reading = reading,
                    surface = surface,
                    count = 1,
                    lastUsedEpochSec = now - idx.toLong(),
                )
            )
        }
    }

    private fun sanitizeTsvField(value: String): String =
        value.trim().replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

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
        private const val BIGRAM_FILENAME = "bigram_history.tsv"
        private const val HISTORY_V2_HEADER = "#UKH2"
        private const val BIGRAM_V1_HEADER = "#UKB1"
        private const val LEGACY_SURFACE_SEP = "\u001F"
    }
}
