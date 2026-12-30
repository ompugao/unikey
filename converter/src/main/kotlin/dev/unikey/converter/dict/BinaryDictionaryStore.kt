package dev.unikey.converter.dict

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

data class DictEntry(
    val surface: String,
    val cost: Int,
)

data class PrefixHit(
    val reading: String,
    val entry: DictEntry,
)

/**
 * Memory-mapped (or byte-array backed) reader for Unikey UKD1 compiled Japanese dictionaries.
 *
 * Binary layout (Big-Endian):
 * - Header (16 bytes): magic "UKD1", entryCount (int32), indexOffset (int32), dataOffset (int32)
 * - Index table (entryCount * 4 bytes): uint32 relative byte offsets into the data section,
 *   sorted by reading UTF-8 bytes in unsigned lexicographical order.
 * - Data records:
 *     readingLen (uint16), readingUtf8[readingLen],
 *     candCount (uint16),
 *     repeated candCount times: cost (uint16), surfaceLen (uint16), surfaceUtf8[surfaceLen]
 *
 * All reads use absolute ByteBuffer offsets so concurrent lookups are lock-free and thread-safe.
 */
class BinaryDictionaryStore private constructor(
    private val buffer: ByteBuffer,
    private val closeable: Closeable? = null,
) : Closeable {

    val entryCount: Int
    private val indexOffset: Int
    private val dataOffset: Int

    init {
        require(buffer.limit() >= 16) { "UKD1 dictionary too small: ${buffer.limit()} bytes" }
        val m0 = buffer.get(0).toInt().toChar()
        val m1 = buffer.get(1).toInt().toChar()
        val m2 = buffer.get(2).toInt().toChar()
        val m3 = buffer.get(3).toInt().toChar()
        require(m0 == 'U' && m1 == 'K' && m2 == 'D' && m3 == '1') {
            "Invalid UKD1 magic header"
        }
        entryCount = buffer.getInt(4)
        indexOffset = buffer.getInt(8)
        dataOffset = buffer.getInt(12)
        require(entryCount >= 0 && indexOffset >= 16 && dataOffset >= indexOffset + entryCount * 4) {
            "Corrupt UKD1 header (entries=$entryCount, index=$indexOffset, data=$dataOffset)"
        }
    }

    fun exactLookup(reading: String, maxResults: Int = 80): List<DictEntry> {
        if (reading.isEmpty() || entryCount == 0 || maxResults <= 0) return emptyList()
        val target = reading.toByteArray(Charsets.UTF_8)
        val idx = binarySearchExact(target)
        if (idx < 0) return emptyList()
        return readCandidatesAt(idx, maxResults)
    }

    fun prefixLookup(
        prefix: String,
        maxResults: Int = 10,
        scanWindow: Int = 96,
    ): List<PrefixHit> {
        if (prefix.isEmpty() || entryCount == 0 || maxResults <= 0) return emptyList()
        val prefixBytes = prefix.toByteArray(Charsets.UTF_8)
        val startIdx = lowerBound(prefixBytes)
        if (startIdx >= entryCount) return emptyList()

        val collected = ArrayList<PrefixHit>(minOf(scanWindow, 64))
        var idx = startIdx
        var scanned = 0
        while (idx < entryCount && scanned < scanWindow) {
            val recPos = recordOffset(idx)
            val rLen = readUShort(recPos)
            val rStart = recPos + 2
            if (!bytesStartsWith(rStart, rLen, prefixBytes)) {
                break
            }
            // Skip exact match; prefixLookup is for longer completions
            if (rLen > prefixBytes.size) {
                val readingStr = readUtf8(rStart, rLen)
                val firstCand = readFirstCandidate(recPos, rLen)
                if (firstCand != null) {
                    collected.add(PrefixHit(reading = readingStr, entry = firstCand))
                }
            }
            idx++
            scanned++
        }
        if (collected.isEmpty()) return emptyList()
        collected.sortBy { it.entry.cost }
        return collected.take(maxResults)
    }

    private fun recordOffset(index: Int): Int {
        val rel = buffer.getInt(indexOffset + index * 4)
        return dataOffset + rel
    }

    private fun binarySearchExact(target: ByteArray): Int {
        var lo = 0
        var hi = entryCount - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val cmp = compareRecordReading(mid, target)
            when {
                cmp < 0 -> lo = mid + 1
                cmp > 0 -> hi = mid - 1
                else -> return mid
            }
        }
        return -1
    }

    private fun lowerBound(target: ByteArray): Int {
        var lo = 0
        var hi = entryCount
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (compareRecordReading(mid, target) < 0) {
                lo = mid + 1
            } else {
                hi = mid
            }
        }
        return lo
    }

    private fun compareRecordReading(index: Int, target: ByteArray): Int {
        val recPos = recordOffset(index)
        val rLen = readUShort(recPos)
        val rStart = recPos + 2
        val minLen = minOf(rLen, target.size)
        for (i in 0 until minLen) {
            val a = buffer.get(rStart + i).toInt() and 0xFF
            val b = target[i].toInt() and 0xFF
            if (a != b) return a - b
        }
        return rLen - target.size
    }

    private fun bytesStartsWith(recStart: Int, recLen: Int, prefix: ByteArray): Boolean {
        if (recLen < prefix.size) return false
        for (i in prefix.indices) {
            if (buffer.get(recStart + i) != prefix[i]) return false
        }
        return true
    }

    private fun readCandidatesAt(index: Int, maxResults: Int): List<DictEntry> {
        val recPos = recordOffset(index)
        val rLen = readUShort(recPos)
        var pos = recPos + 2 + rLen
        val candCount = readUShort(pos)
        pos += 2
        val limit = minOf(candCount, maxResults)
        val out = ArrayList<DictEntry>(limit)
        for (i in 0 until limit) {
            val cost = readUShort(pos)
            pos += 2
            val sLen = readUShort(pos)
            pos += 2
            val surface = readUtf8(pos, sLen)
            pos += sLen
            out.add(DictEntry(surface = surface, cost = cost))
        }
        return out
    }

    private fun readFirstCandidate(recPos: Int, rLen: Int): DictEntry? {
        var pos = recPos + 2 + rLen
        val candCount = readUShort(pos)
        if (candCount <= 0) return null
        pos += 2
        val cost = readUShort(pos)
        pos += 2
        val sLen = readUShort(pos)
        pos += 2
        val surface = readUtf8(pos, sLen)
        return DictEntry(surface = surface, cost = cost)
    }

    private fun readUShort(pos: Int): Int {
        val hi = buffer.get(pos).toInt() and 0xFF
        val lo = buffer.get(pos + 1).toInt() and 0xFF
        return (hi shl 8) or lo
    }

    private fun readUtf8(pos: Int, len: Int): String {
        val bytes = ByteArray(len)
        for (i in 0 until len) {
            bytes[i] = buffer.get(pos + i)
        }
        return String(bytes, Charsets.UTF_8)
    }

    override fun close() {
        closeable?.close()
    }

    companion object {
        fun openFile(file: File): BinaryDictionaryStore {
            val raf = RandomAccessFile(file, "r")
            try {
                val channel = raf.channel
                val mapped = channel.map(FileChannel.MapMode.READ_ONLY, 0L, channel.size())
                mapped.order(ByteOrder.BIG_ENDIAN)
                return BinaryDictionaryStore(mapped, closeable = raf)
            } catch (t: Throwable) {
                raf.close()
                throw t
            }
        }

        fun fromBytes(bytes: ByteArray): BinaryDictionaryStore {
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
            return BinaryDictionaryStore(buf, closeable = null)
        }
    }
}
