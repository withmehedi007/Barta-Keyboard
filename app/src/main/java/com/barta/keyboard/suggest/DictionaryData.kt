package com.barta.keyboard.suggest

import java.util.TreeMap
import org.json.JSONArray
import org.json.JSONObject

/**
 * Everything the user dictionary holds, as plain data: for the backup file and for joining the
 * words of several phones ([merge]).
 *
 * Joining can be repeated any number of times without changing the result, because each phone
 * reads the file, joins it with its own words and writes it back, day after day:
 * - a word or pair keeps the higher count and the later time (counts are never added up);
 * - what was deleted stays deleted: [forgotten] and [clearedAt] hold when, and anything last used
 *   before that is dropped. Typing the word again later brings it back;
 * - for words removed from suggestions ([blocks]) the latest change wins.
 */
class DictionaryData {

    class Word(val lang: String, val word: String, var count: Int, var last: Long)
    class WordPair(val lang: String, val first: String, val second: String, var count: Int, var last: Long)
    /** [on]: removed from suggestions; not [on]: restored, [at] that time. */
    class Block(val lang: String, val key: String, val on: Boolean, val at: Long)
    class Mark(val lang: String, val key: String, val at: Long)

    /** All by language and lookup key ([id]), sorted, so equal data gives equal JSON. */
    val words = TreeMap<String, Word>()
    val pairs = TreeMap<String, WordPair>()
    val blocks = TreeMap<String, Block>()
    val forgotten = TreeMap<String, Mark>()
    var clearedAt = 0L

    /** For database rows: rows with the same key (spelled differently before v0.7) are added up. */
    fun addUp(w: Word) {
        val old = words.putIfAbsent(id(w.lang, BanglaText.key(w.word)), w) ?: return
        old.count += w.count
        old.last = maxOf(old.last, w.last)
    }

    fun addUp(p: WordPair) {
        val old = pairs.putIfAbsent(id(p.lang, BanglaText.key(p.first), BanglaText.key(p.second)), p) ?: return
        old.count += p.count
        old.last = maxOf(old.last, p.last)
    }

    fun setBlock(b: Block) {
        val old = blocks[id(b.lang, b.key)]
        if (old == null || b.at > old.at || (b.at == old.at && b.on)) blocks[id(b.lang, b.key)] = b
    }

    fun setForgotten(m: Mark) {
        val old = forgotten[id(m.lang, m.key)]
        if (old == null || m.at > old.at) forgotten[id(m.lang, m.key)] = m
    }

    /** Joins [other] into this. */
    fun merge(other: DictionaryData) {
        clearedAt = maxOf(clearedAt, other.clearedAt)
        other.forgotten.values.forEach(::setForgotten)
        other.blocks.values.forEach(::setBlock)
        for ((id, w) in other.words) {
            val mine = words[id]
            if (mine == null) {
                words[id] = Word(w.lang, w.word, w.count, w.last)
            } else {
                mine.count = maxOf(mine.count, w.count)
                mine.last = maxOf(mine.last, w.last)
            }
        }
        for ((id, p) in other.pairs) {
            val mine = pairs[id]
            if (mine == null) {
                pairs[id] = WordPair(p.lang, p.first, p.second, p.count, p.last)
            } else {
                mine.count = maxOf(mine.count, p.count)
                mine.last = maxOf(mine.last, p.last)
            }
        }
        dropDeleted()
    }

    /**
     * Makes this (read from a file the user chose to restore) win over deletions made in [local]
     * since: its words count as used [now]. Its own notes about deletions are left out, so a
     * restore only ever adds. Words that [local] keeps out of the suggestions stay out.
     */
    fun prepareRestore(local: DictionaryData, now: Long) {
        clearedAt = 0L
        forgotten.clear()
        fun keptOut(lang: String, word: String) = local.blocks[id(lang, BanglaText.key(word))]?.on == true
        for (w in words.values) if (local.isDeleted(w) && !keptOut(w.lang, w.word)) w.last = now
        for (p in pairs.values) if (local.isDeleted(p) && !keptOut(p.lang, p.first) && !keptOut(p.lang, p.second)) p.last = now
        val on = blocks.values.filter { it.on && local.blocks[id(it.lang, it.key)]?.on != true }
        blocks.clear()
        on.forEach { setBlock(Block(it.lang, it.key, true, now)) }
    }

    /** Until when uses of the word with [key] do not count, because it was deleted then. */
    fun deletedUntil(lang: String, key: String): Long = maxOf(clearedAt, forgotten[id(lang, key)]?.at ?: 0L)

    private fun isDeleted(w: Word) = w.last <= deletedUntil(w.lang, BanglaText.key(w.word))

    private fun isDeleted(p: WordPair) =
        p.last <= maxOf(deletedUntil(p.lang, BanglaText.key(p.first)), deletedUntil(p.lang, BanglaText.key(p.second)))

    private fun dropDeleted() {
        words.values.removeAll { isDeleted(it) }
        pairs.values.removeAll { isDeleted(it) }
        // Clear dictionary also clears these lists.
        blocks.values.removeAll { it.at <= clearedAt }
        forgotten.values.removeAll { it.at <= clearedAt }
    }

    fun toJson(): JSONObject =
        JSONObject()
            .put("cleared", clearedAt)
            .put("words", JSONArray().also { a -> words.values.forEach { a.put(row(it.lang, it.word, it.count, it.last)) } })
            .put("pairs", JSONArray().also { a -> pairs.values.forEach { a.put(row(it.lang, it.first, it.second, it.count, it.last)) } })
            .put("blocks", JSONArray().also { a -> blocks.values.forEach { a.put(row(it.lang, it.key, if (it.on) 1 else 0, it.at)) } })
            .put("forgotten", JSONArray().also { a -> forgotten.values.forEach { a.put(row(it.lang, it.key, it.at)) } })

    private fun row(vararg values: Any) = JSONArray().also { a -> values.forEach { a.put(it) } }

    companion object {
        private const val MAX_COUNT = 1_000_000

        fun id(lang: String, vararg keys: String) = lang + " " + keys.joinToString(" ")

        /** Reads [toJson] data. Rows that are no proper words are skipped; times are never later than [now]. */
        fun fromJson(json: JSONObject, now: Long): DictionaryData {
            val data = DictionaryData()
            fun rows(name: String, size: Int): List<JSONArray> {
                val all = json.optJSONArray(name) ?: return emptyList()
                return (0 until all.length()).mapNotNull { all.optJSONArray(it) }.filter { it.length() >= size }
            }
            fun word(s: String): String? = BanglaText.normalize(s).takeIf { WordText.learnable(it) }
            fun key(s: String): String? = word(s)?.let(BanglaText::key)?.takeIf { it.isNotEmpty() }
            fun lang(s: String): String? = s.takeIf { it == "bn" || it == "en" }
            fun time(v: Long) = v.coerceIn(0L, now)
            data.clearedAt = time(json.optLong("cleared"))
            for (r in rows("words", 4)) {
                val l = lang(r.optString(0)) ?: continue
                val w = word(r.optString(1))?.takeIf(WordText::worthKeeping) ?: continue
                data.addUp(Word(l, w, r.optInt(2).coerceIn(1, MAX_COUNT), time(r.optLong(3))))
            }
            for (r in rows("pairs", 5)) {
                val l = lang(r.optString(0)) ?: continue
                val a = word(r.optString(1)) ?: continue
                val b = word(r.optString(2))?.takeIf(WordText::worthKeeping) ?: continue
                data.addUp(WordPair(l, a, b, r.optInt(3).coerceIn(1, MAX_COUNT), time(r.optLong(4))))
            }
            for (r in rows("blocks", 4)) {
                val l = lang(r.optString(0)) ?: continue
                val k = key(r.optString(1)) ?: continue
                data.setBlock(Block(l, k, r.optInt(2) == 1, time(r.optLong(3))))
            }
            for (r in rows("forgotten", 3)) {
                val l = lang(r.optString(0)) ?: continue
                val k = key(r.optString(1)) ?: continue
                data.setForgotten(Mark(l, k, time(r.optLong(2))))
            }
            return data
        }
    }
}
