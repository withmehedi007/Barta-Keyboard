package com.barta.keyboard.suggest

import android.content.Context

/**
 * A built-in word list (assets/words_<lang>.txt, most frequent first), searchable by prefix.
 * Words are stored in [BanglaText.normalize] form and found by [BanglaText.key], so "i" finds "I"
 * and text typed by other keyboards still matches.
 *
 * words_banglish.txt has several spellings of one word on a line ("kichu kisu"), the usual one
 * first: they share the line's rank, so the rank also says which spellings belong together.
 */
class WordList private constructor(
    private val keys: Array<String>,
    private val words: Array<String>,
    private val ranks: IntArray,
    /** The place in the file: by rank, then the usual spelling first. */
    private val places: IntArray,
) {

    /** A built-in word with its rank (0 = most frequent). */
    class Found(val word: String, val key: String, val rank: Int)

    /** Up to [limit] words whose key starts with [prefixKey], most frequent first. */
    fun complete(prefixKey: String, limit: Int): List<Found> {
        if (prefixKey.isEmpty()) return emptyList()
        var i = lowerBound(prefixKey)
        val at = ArrayList<Int>()
        while (i < keys.size && keys[i].startsWith(prefixKey)) at += i++
        at.sortBy { places[it] }
        return at.take(limit).map(::found)
    }

    /**
     * [found] (best first) with one spelling of each word: once "kisu" is there, "kichu" goes,
     * unless [keep] says it stands for itself.
     */
    fun oneSpelling(found: List<String>, keep: (String) -> Boolean): List<String> {
        val seen = HashSet<Int>()
        return found.filter { key ->
            val rank = rank(key)
            rank < 0 || seen.add(rank) || keep(key)
        }
    }

    /** The rank of the word with [key] (0 = most frequent), or -1 when it is not in the list. */
    fun rank(key: String): Int {
        val i = lowerBound(key)
        return if (i < keys.size && keys[i] == key) ranks[i] else -1
    }

    /** The stored spelling of the word with [key] ("i" → "I"), or null. */
    fun word(key: String): String? {
        val i = lowerBound(key)
        return if (i < keys.size && keys[i] == key) words[i] else null
    }

    private fun lowerBound(key: String): Int {
        var lo = 0
        var hi = keys.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (keys[mid] < key) lo = mid + 1 else hi = mid
        }
        return lo
    }

    val size: Int get() = keys.size

    /** The word at [i], in the order of the keys. */
    fun found(i: Int) = Found(words[i], keys[i], ranks[i])

    companion object {
        fun load(context: Context, lang: String): WordList = read(context.assets.open("words_$lang.txt"))

        fun read(file: java.io.InputStream): WordList {
            val seen = HashSet<String>()
            val ranked = ArrayList<String>()
            val rankedKeys = ArrayList<String>()
            val rankOf = ArrayList<Int>()
            var rank = 0
            file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    if (line.isEmpty() || line.startsWith("#")) continue
                    val before = ranked.size
                    for (spelling in line.trim().split(' ')) {
                        val word = BanglaText.normalize(spelling)
                        if (word.isEmpty()) continue
                        val key = BanglaText.key(word)
                        if (!seen.add(key)) continue
                        ranked += word
                        // Bangla keys equal their words: share one String to save memory.
                        rankedKeys += if (key == word) word else key
                        rankOf += rank
                    }
                    if (ranked.size > before) rank++
                }
            }
            val order = ranked.indices.sortedBy { rankedKeys[it] }
            return WordList(
                keys = Array(order.size) { rankedKeys[order[it]] },
                words = Array(order.size) { ranked[order[it]] },
                ranks = IntArray(order.size) { rankOf[order[it]] },
                places = IntArray(order.size) { order[it] },
            )
        }
    }
}
