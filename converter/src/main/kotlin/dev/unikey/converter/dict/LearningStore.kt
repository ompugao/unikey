package dev.unikey.converter.dict

import java.util.LinkedHashMap

data class LearnedEntry(
    val reading: String,
    val surface: String,
    val count: Int,
    val lastUsedEpochSec: Long,
)

data class BigramEntry(
    val prevSurface: String,
    val nextSurface: String,
    val count: Int,
    val lastUsedEpochSec: Long,
)

/**
 * Frecency-ranked (frequency x time decay) learning store for conversion selections
 * and next-word (bigram) predictions. Pure Kotlin with injectable clock for JVM tests.
 */
class LearningStore(
    private val maxReadings: Int = 1024,
    private val maxPerReading: Int = 8,
    private val maxBigramPrevs: Int = 512,
    private val maxPerBigramPrev: Int = 6,
    private val clockSeconds: () -> Long = { System.currentTimeMillis() / 1000L },
    private val onSelectionsChanged: ((List<LearnedEntry>) -> Unit)? = null,
    private val onBigramsChanged: ((List<BigramEntry>) -> Unit)? = null,
) {
    private val selections = LinkedHashMap<String, MutableList<LearnedEntry>>(128, 0.75f, true)
    private val bigrams = LinkedHashMap<String, MutableList<BigramEntry>>(64, 0.75f, true)

    @Synchronized
    fun recordSelection(reading: String, surface: String) {
        val r = reading.trim()
        val s = surface.trim()
        if (r.isEmpty() || s.isEmpty()) return

        val now = clockSeconds()
        val bucket = selections.getOrPut(r) { mutableListOf() }
        val existingIdx = bucket.indexOfFirst { it.surface == s }
        if (existingIdx >= 0) {
            val prev = bucket[existingIdx]
            bucket[existingIdx] = prev.copy(
                count = (prev.count + 1).coerceAtMost(MAX_COUNT),
                lastUsedEpochSec = now,
            )
        } else {
            bucket.add(LearnedEntry(reading = r, surface = s, count = 1, lastUsedEpochSec = now))
        }
        sortAndTrimSelectionBucket(bucket, now)
        trimMapToCapacity(selections, maxReadings)
        onSelectionsChanged?.invoke(snapshotEntriesInternal(now))
    }

    @Synchronized
    fun forgetSelection(reading: String, surface: String): Boolean {
        val r = reading.trim()
        val s = surface.trim()
        if (r.isEmpty() || s.isEmpty()) return false

        var removed = false
        val bucket = selections[r]
        if (bucket != null) {
            removed = bucket.removeAll { it.surface == s }
            if (bucket.isEmpty()) {
                selections.remove(r)
            }
        }
        // If triggered from a prefix suggestion whose Candidate.reading was the short prefix,
        // also forget any longer reading starting with r that maps to surface.
        if (!removed) {
            val emptyKeys = mutableListOf<String>()
            for ((key, list) in selections) {
                if (key.startsWith(r) && list.removeAll { it.surface == s }) {
                    removed = true
                    if (list.isEmpty()) emptyKeys.add(key)
                }
            }
            emptyKeys.forEach { selections.remove(it) }
        }
        if (removed) {
            onSelectionsChanged?.invoke(snapshotEntriesInternal(clockSeconds()))
        }
        return removed
    }

    @Synchronized
    fun updateSelection(
        oldReading: String,
        oldSurface: String,
        newReading: String,
        newSurface: String,
    ): Boolean {
        val oldR = oldReading.trim()
        val oldS = oldSurface.trim()
        val newR = newReading.trim()
        val newS = newSurface.trim()
        if (oldR.isEmpty() || oldS.isEmpty() || newR.isEmpty() || newS.isEmpty()) return false

        val oldBucket = selections[oldR] ?: return false
        val idx = oldBucket.indexOfFirst { it.surface == oldS }
        if (idx < 0) return false

        val oldEntry = oldBucket.removeAt(idx)
        if (oldBucket.isEmpty()) {
            selections.remove(oldR)
        }

        val now = clockSeconds()
        val targetBucket = selections.getOrPut(newR) { mutableListOf() }
        val existingIdx = targetBucket.indexOfFirst { it.surface == newS }
        if (existingIdx >= 0) {
            val existing = targetBucket[existingIdx]
            targetBucket[existingIdx] = existing.copy(
                count = (existing.count + oldEntry.count).coerceAtMost(MAX_COUNT),
                lastUsedEpochSec = maxOf(existing.lastUsedEpochSec, now),
            )
        } else {
            targetBucket.add(
                LearnedEntry(
                    reading = newR,
                    surface = newS,
                    count = oldEntry.count,
                    lastUsedEpochSec = now,
                )
            )
        }
        sortAndTrimSelectionBucket(targetBucket, now)
        trimMapToCapacity(selections, maxReadings)
        onSelectionsChanged?.invoke(snapshotEntriesInternal(now))
        return true
    }

    @Synchronized
    fun lookupExact(reading: String): List<String> {
        val bucket = selections[reading] ?: return emptyList()
        val now = clockSeconds()
        return bucket
            .sortedByDescending { frecencyScore(it.count, it.lastUsedEpochSec, now) }
            .map { it.surface }
    }

    @Synchronized
    fun lookupPrefix(
        prefix: String,
        minCountForSingleChar: Int = 2,
        maxResults: Int = 4,
    ): List<LearnedEntry> {
        if (prefix.isEmpty() || maxResults <= 0) return emptyList()
        val now = clockSeconds()
        val minCount = if (prefix.length == 1) minCountForSingleChar else 1
        val matches = ArrayList<Pair<LearnedEntry, Double>>()

        for ((reading, bucket) in selections) {
            if (reading.length > prefix.length && reading.startsWith(prefix)) {
                for (entry in bucket) {
                    if (entry.count >= minCount) {
                        matches.add(entry to frecencyScore(entry.count, entry.lastUsedEpochSec, now))
                    }
                }
            }
        }
        if (matches.isEmpty()) return emptyList()
        matches.sortByDescending { it.second }
        val seenSurfaces = HashSet<String>()
        val result = ArrayList<LearnedEntry>(maxResults)
        for ((entry, _) in matches) {
            if (seenSurfaces.add(entry.surface)) {
                result.add(entry)
                if (result.size >= maxResults) break
            }
        }
        return result
    }

    @Synchronized
    fun lookupAlphaMatches(token: String, maxResults: Int = 5): List<LearnedEntry> {
        if (token.isEmpty() || maxResults <= 0) return emptyList()
        val lower = token.lowercase()
        val now = clockSeconds()
        val exact = ArrayList<Pair<LearnedEntry, Double>>()
        val prefix = ArrayList<Pair<LearnedEntry, Double>>()

        for ((reading, bucket) in selections) {
            val rLower = reading.lowercase()
            if (rLower == lower) {
                for (entry in bucket) {
                    exact.add(entry to frecencyScore(entry.count, entry.lastUsedEpochSec, now))
                }
            } else if (rLower.length > lower.length && rLower.startsWith(lower)) {
                for (entry in bucket) {
                    if (entry.count >= 2 || lower.length >= 2) {
                        prefix.add(entry to frecencyScore(entry.count, entry.lastUsedEpochSec, now))
                    }
                }
            }
        }
        exact.sortByDescending { it.second }
        prefix.sortByDescending { it.second }

        val seen = HashSet<String>()
        val out = ArrayList<LearnedEntry>(maxResults)
        for ((entry, _) in exact) {
            if (seen.add(entry.surface)) {
                out.add(entry)
                if (out.size >= maxResults) return out
            }
        }
        for ((entry, _) in prefix) {
            if (seen.add(entry.surface)) {
                out.add(entry)
                if (out.size >= maxResults) return out
            }
        }
        return out
    }

    @Synchronized
    fun recordBigram(prevSurface: String, nextSurface: String) {
        val prev = prevSurface.trim()
        val next = nextSurface.trim()
        if (prev.isEmpty() || next.isEmpty()) return
        if (prev.length > MAX_BIGRAM_TOKEN_LEN || next.length > MAX_BIGRAM_TOKEN_LEN) return

        val now = clockSeconds()
        val bucket = bigrams.getOrPut(prev) { mutableListOf() }
        val idx = bucket.indexOfFirst { it.nextSurface == next }
        if (idx >= 0) {
            val cur = bucket[idx]
            bucket[idx] = cur.copy(
                count = (cur.count + 1).coerceAtMost(MAX_COUNT),
                lastUsedEpochSec = now,
            )
        } else {
            bucket.add(BigramEntry(prevSurface = prev, nextSurface = next, count = 1, lastUsedEpochSec = now))
        }
        bucket.sortByDescending { frecencyScore(it.count, it.lastUsedEpochSec, now) }
        if (bucket.size > maxPerBigramPrev) {
            bucket.subList(maxPerBigramPrev, bucket.size).clear()
        }
        trimMapToCapacity(bigrams, maxBigramPrevs)
        onBigramsChanged?.invoke(snapshotBigramsInternal(now))
    }

    @Synchronized
    fun forgetBigram(prevSurface: String, nextSurface: String): Boolean {
        val prev = prevSurface.trim()
        val next = nextSurface.trim()
        if (prev.isEmpty() || next.isEmpty()) return false
        val bucket = bigrams[prev] ?: return false
        val removed = bucket.removeAll { it.nextSurface == next }
        if (bucket.isEmpty()) {
            bigrams.remove(prev)
        }
        if (removed) {
            onBigramsChanged?.invoke(snapshotBigramsInternal(clockSeconds()))
        }
        return removed
    }

    @Synchronized
    fun lookupNextWords(prevSurface: String, maxResults: Int = 5): List<String> {
        val prev = prevSurface.trim()
        if (prev.isEmpty() || maxResults <= 0) return emptyList()
        val bucket = bigrams[prev] ?: return emptyList()
        val now = clockSeconds()
        return bucket
            .sortedByDescending { frecencyScore(it.count, it.lastUsedEpochSec, now) }
            .take(maxResults)
            .map { it.nextSurface }
    }

    @Synchronized
    fun listTopEntries(limit: Int = 200): List<LearnedEntry> =
        snapshotEntriesInternal(clockSeconds()).take(limit)

    @Synchronized
    fun snapshotEntries(): List<LearnedEntry> = snapshotEntriesInternal(clockSeconds())

    @Synchronized
    fun snapshotBigrams(): List<BigramEntry> = snapshotBigramsInternal(clockSeconds())

    @Synchronized
    fun loadEntries(entries: List<LearnedEntry>) {
        selections.clear()
        val now = clockSeconds()
        for (entry in entries) {
            val r = entry.reading.trim()
            val s = entry.surface.trim()
            if (r.isEmpty() || s.isEmpty() || entry.count <= 0) continue
            val bucket = selections.getOrPut(r) { mutableListOf() }
            val existingIdx = bucket.indexOfFirst { it.surface == s }
            if (existingIdx >= 0) {
                val cur = bucket[existingIdx]
                bucket[existingIdx] = cur.copy(
                    count = maxOf(cur.count, entry.count).coerceAtMost(MAX_COUNT),
                    lastUsedEpochSec = maxOf(cur.lastUsedEpochSec, entry.lastUsedEpochSec),
                )
            } else {
                bucket.add(
                    LearnedEntry(
                        reading = r,
                        surface = s,
                        count = entry.count.coerceAtMost(MAX_COUNT),
                        lastUsedEpochSec = entry.lastUsedEpochSec,
                    )
                )
            }
        }
        for (bucket in selections.values) {
            sortAndTrimSelectionBucket(bucket, now)
        }
        trimMapToCapacity(selections, maxReadings)
    }

    @Synchronized
    fun loadLegacyHistory(legacy: Map<String, List<String>>) {
        val now = clockSeconds()
        val migrated = ArrayList<LearnedEntry>()
        for ((reading, surfaces) in legacy) {
            surfaces.forEachIndexed { idx, surface ->
                // Preserve relative ordering from legacy list via slight timestamp offset
                migrated.add(
                    LearnedEntry(
                        reading = reading,
                        surface = surface,
                        count = 1,
                        lastUsedEpochSec = now - idx.toLong(),
                    )
                )
            }
        }
        loadEntries(migrated)
    }

    @Synchronized
    fun snapshotLegacyHistory(): Map<String, List<String>> {
        val now = clockSeconds()
        val copy = LinkedHashMap<String, List<String>>(selections.size)
        for ((reading, bucket) in selections) {
            copy[reading] = bucket
                .sortedByDescending { frecencyScore(it.count, it.lastUsedEpochSec, now) }
                .map { it.surface }
        }
        return copy
    }

    @Synchronized
    fun loadBigrams(entries: List<BigramEntry>) {
        bigrams.clear()
        val now = clockSeconds()
        for (entry in entries) {
            val prev = entry.prevSurface.trim()
            val next = entry.nextSurface.trim()
            if (prev.isEmpty() || next.isEmpty() || entry.count <= 0) continue
            val bucket = bigrams.getOrPut(prev) { mutableListOf() }
            val existingIdx = bucket.indexOfFirst { it.nextSurface == next }
            if (existingIdx >= 0) {
                val cur = bucket[existingIdx]
                bucket[existingIdx] = cur.copy(
                    count = maxOf(cur.count, entry.count).coerceAtMost(MAX_COUNT),
                    lastUsedEpochSec = maxOf(cur.lastUsedEpochSec, entry.lastUsedEpochSec),
                )
            } else {
                bucket.add(
                    BigramEntry(
                        prevSurface = prev,
                        nextSurface = next,
                        count = entry.count.coerceAtMost(MAX_COUNT),
                        lastUsedEpochSec = entry.lastUsedEpochSec,
                    )
                )
            }
        }
        for (bucket in bigrams.values) {
            bucket.sortByDescending { frecencyScore(it.count, it.lastUsedEpochSec, now) }
            if (bucket.size > maxPerBigramPrev) {
                bucket.subList(maxPerBigramPrev, bucket.size).clear()
            }
        }
        trimMapToCapacity(bigrams, maxBigramPrevs)
    }

    @Synchronized
    fun clearAll() {
        selections.clear()
        bigrams.clear()
        onSelectionsChanged?.invoke(emptyList())
        onBigramsChanged?.invoke(emptyList())
    }

    private fun snapshotEntriesInternal(now: Long): List<LearnedEntry> {
        val all = ArrayList<LearnedEntry>()
        for (bucket in selections.values) {
            all.addAll(bucket)
        }
        all.sortByDescending { frecencyScore(it.count, it.lastUsedEpochSec, now) }
        return all
    }

    private fun snapshotBigramsInternal(now: Long): List<BigramEntry> {
        val all = ArrayList<BigramEntry>()
        for (bucket in bigrams.values) {
            all.addAll(bucket)
        }
        all.sortByDescending { frecencyScore(it.count, it.lastUsedEpochSec, now) }
        return all
    }

    private fun sortAndTrimSelectionBucket(bucket: MutableList<LearnedEntry>, now: Long) {
        bucket.sortByDescending { frecencyScore(it.count, it.lastUsedEpochSec, now) }
        if (bucket.size > maxPerReading) {
            bucket.subList(maxPerReading, bucket.size).clear()
        }
    }

    private fun <T> trimMapToCapacity(map: LinkedHashMap<String, T>, capacity: Int) {
        val it = map.entries.iterator()
        while (map.size > capacity && it.hasNext()) {
            it.next()
            it.remove()
        }
    }

    companion object {
        private const val MAX_COUNT = 100_000
        private const val MAX_BIGRAM_TOKEN_LEN = 32
        private const val HALF_LIFE_SECONDS = 7.0 * 86_400.0
        private const val RECENT_WINDOW_SECONDS = 3_600.0
        private const val RECENT_BONUS = 1.5

        fun frecencyScore(count: Int, lastUsedEpochSec: Long, nowEpochSec: Long): Double {
            val ageSec = (nowEpochSec - lastUsedEpochSec).coerceAtLeast(0L).toDouble()
            val decay = 1.0 / (1.0 + ageSec / HALF_LIFE_SECONDS)
            val recentBonus = if (ageSec < RECENT_WINDOW_SECONDS) RECENT_BONUS else 0.0
            return count.toDouble() * decay + recentBonus
        }
    }
}
