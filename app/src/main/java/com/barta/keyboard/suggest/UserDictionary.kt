package com.barta.keyboard.suggest

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.TreeMap
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * What Barta learns from the user's typing: word counts and word pairs (bigrams), per language,
 * each with the time it was last used. Kept in memory for fast lookups and saved to a local SQLite
 * database. Words removed from suggestions (long-press → Remove, spec D9) are kept in a blocked
 * list. The `marks` table notes when words were deleted or restored, so that a deleted word does
 * not come back from another phone ([DictionaryData], backup and sync).
 *
 * Every word is stored in [BanglaText.normalize] form (English in lower case) and looked up by
 * [BanglaText.key]. Learned words sit in a sorted map per language, so a prefix search reads only
 * its own range (spec D6).
 */
class UserDictionary private constructor(context: Context) {

    /** A learned word or pair: the stored word, how often it was used, and when last (ms). */
    class Entry(val word: String, var count: Int, var last: Long)

    private val db = Helper(context.applicationContext)
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "BartaDictionary") }

    /** lang -> key -> entry */
    private val words = HashMap<String, TreeMap<String, Entry>>()
    /** lang -> previous key -> next key -> entry */
    private val pairs = HashMap<String, HashMap<String, HashMap<String, Entry>>>()
    /** lang -> blocked keys */
    private val blocked = HashMap<String, HashSet<String>>()

    @Volatile
    var loaded = false
        private set

    init {
        io.execute { loadAll() }
    }

    /** Learned words whose key starts with [prefixKey], at most [limit], most used first. */
    @Synchronized
    fun wordsStartingWith(lang: String, prefixKey: String, limit: Int): List<Entry> {
        val map = words[lang] ?: return emptyList()
        if (prefixKey.isEmpty()) return emptyList()
        return map.subMap(prefixKey, true, prefixKey + '\uFFFF', false).values
            .sortedByDescending { it.count }
            .take(limit)
            .map { Entry(it.word, it.count, it.last) }
    }

    @Synchronized
    fun entry(lang: String, key: String): Entry? = words[lang]?.get(key)?.let { Entry(it.word, it.count, it.last) }

    /** The user's next words after the word with key [previousKey], most used first. */
    @Synchronized
    fun next(lang: String, previousKey: String, limit: Int): List<Entry> {
        val map = pairs[lang]?.get(previousKey) ?: return emptyList()
        return map.values.sortedByDescending { it.count }.take(limit).map { Entry(it.word, it.count, it.last) }
    }

    @Synchronized
    fun pair(lang: String, previousKey: String, key: String): Entry? =
        pairs[lang]?.get(previousKey)?.get(key)?.let { Entry(it.word, it.count, it.last) }

    @Synchronized
    fun isBlocked(lang: String, key: String): Boolean = blocked[lang]?.contains(key) == true

    /**
     * Counts [word] ([weight] times: 1 when typed, 2 when a suggestion was picked, spec D7), and
     * the pair [previous] → [word] when there is a previous word.
     */
    fun learn(word: String, previous: String?, weight: Int = 1) {
        val item = prepare(word, previous) ?: return
        val now = System.currentTimeMillis()
        synchronized(this) { addInMemory(item, weight, now) }
        io.execute { write(listOf(item), weight, now) }
    }

    /**
     * Learns many words and pairs in one database transaction (Learn from a text file, spec D8).
     * Runs on the dictionary thread; [done] gets the number of words learned (on that thread).
     */
    fun learnBatch(items: List<Pair<String, String?>>, done: (Int) -> Unit) {
        io.execute {
            val prepared = items.mapNotNull { (w, p) -> prepare(w, p) }
            val now = System.currentTimeMillis()
            synchronized(this) { prepared.forEach { addInMemory(it, 1, now) } }
            write(prepared, 1, now)
            done(prepared.size)
        }
    }

    /**
     * Removes [word] from suggestions (spec D9): deletes the learned word and every learned pair
     * that ends in it, and blocks it, built-in words too.
     */
    fun block(word: String) {
        val norm = BanglaText.normalize(word)
        val lang = WordText.lang(norm)
        val key = BanglaText.key(norm)
        val now = System.currentTimeMillis()
        synchronized(this) {
            words[lang]?.remove(key)
            pairs[lang]?.values?.forEach { it.remove(key) }
            blocked.getOrPut(lang) { HashSet() }.add(key)
        }
        io.execute {
            val d = db.writableDatabase
            d.beginTransaction()
            try {
                d.execSQL("DELETE FROM words WHERE lang = ? AND word = ?", arrayOf<Any>(lang, stored(norm, lang)))
                d.execSQL("DELETE FROM pairs WHERE lang = ? AND w2 = ?", arrayOf<Any>(lang, stored(norm, lang)))
                d.execSQL("INSERT OR REPLACE INTO blocked(lang, word, at) VALUES(?, ?, ?)", arrayOf<Any>(lang, key, now))
                d.delete("marks", "lang = ? AND word = ? AND kind = ?", arrayOf(lang, key, UNBLOCK))
                mark(d, lang, key, FORGET, now)
                d.setTransactionSuccessful()
            } finally {
                d.endTransaction()
            }
        }
    }

    /** "Clear dictionary" in settings: learned words, pairs and the blocked list. */
    fun clear() {
        val now = System.currentTimeMillis()
        synchronized(this) {
            words.clear()
            pairs.clear()
            blocked.clear()
        }
        io.execute {
            val d = db.writableDatabase
            d.beginTransaction()
            try {
                TABLES.forEach { d.delete(it, null, null) }
                mark(d, "", "", CLEAR, now)
                d.setTransactionSuccessful()
            } finally {
                d.endTransaction()
            }
        }
    }

    /** Runs [then] (on the dictionary thread) once the saved words are in memory. */
    fun afterLoading(then: () -> Unit) = io.execute(then)

    /** Number of learned words, for the settings screen. */
    @Synchronized
    fun size(): Int = words.values.sumOf { it.size }

    /**
     * Learned words containing [query] (all when empty), most used first, for the settings list.
     * Each comes with its language, which [forget] needs.
     */
    @Synchronized
    fun learnedWords(query: String): List<Pair<String, Entry>> {
        val q = BanglaText.key(query.trim())
        return words.flatMap { (lang, map) ->
            map.entries.filter { q.isEmpty() || it.key.contains(q) }.map { lang to Entry(it.value.word, it.value.count, it.value.last) }
        }.sortedWith(compareByDescending<Pair<String, Entry>> { it.second.count }.thenByDescending { it.second.last })
    }

    /** Words removed from suggestions (language to key), sorted, for the settings list. */
    @Synchronized
    fun removedWords(): List<Pair<String, String>> =
        blocked.flatMap { (lang, set) -> set.map { lang to it } }.sortedBy { it.second }

    /**
     * Deletes one learned word and every learned pair with it, before or after. Unlike [block],
     * the word is not kept out: typing it again learns it again.
     */
    fun forget(lang: String, word: String) {
        val key = BanglaText.key(word)
        val now = System.currentTimeMillis()
        synchronized(this) {
            words[lang]?.remove(key)
            pairs[lang]?.remove(key)
            pairs[lang]?.values?.forEach { it.remove(key) }
        }
        io.execute {
            val d = db.writableDatabase
            // Rows from before v0.7 may be spelled another way with the same key: match by key.
            fun spellings(table: String, column: String): List<String> =
                d.rawQuery("SELECT DISTINCT $column FROM $table WHERE lang = ?", arrayOf(lang)).use { c ->
                    buildList { while (c.moveToNext()) c.getString(0).let { if (BanglaText.key(it) == key) add(it) } }
                }
            d.beginTransaction()
            try {
                for (w in spellings("words", "word")) d.delete("words", "lang = ? AND word = ?", arrayOf(lang, w))
                for (w in spellings("pairs", "w1")) d.delete("pairs", "lang = ? AND w1 = ?", arrayOf(lang, w))
                for (w in spellings("pairs", "w2")) d.delete("pairs", "lang = ? AND w2 = ?", arrayOf(lang, w))
                mark(d, lang, key, FORGET, now)
                d.setTransactionSuccessful()
            } finally {
                d.endTransaction()
            }
        }
    }

    /** Lets a word removed from suggestions come back ("Restore" in settings). */
    fun unblock(lang: String, key: String) {
        val now = System.currentTimeMillis()
        synchronized(this) { blocked[lang]?.remove(key) }
        io.execute {
            val d = db.writableDatabase
            d.delete("blocked", "lang = ? AND word = ?", arrayOf(lang, key))
            mark(d, lang, key, UNBLOCK, now)
        }
    }

    // ---------------------------------------------------------------- backup and sync

    /**
     * Joins [other] (from a backup file; null: nothing) into this dictionary and returns the
     * result. [restore]: the user restores a file, so words deleted here since come back.
     * Blocks until done: never call it on the main thread.
     */
    fun merge(other: DictionaryData?, restore: Boolean = false): DictionaryData =
        io.submit(Callable {
            val d = db.writableDatabase
            val data = readAll(d)
            if (other != null) {
                val blockedBefore = data.blocks.values.filter { it.on }.map { it.lang to it.key }.toSet()
                if (restore) other.prepareRestore(data, System.currentTimeMillis())
                data.merge(other)
                writeAll(d, data)
                synchronized(this) { showInMemory(data, blockedBefore) }
            }
            data
        }).get()

    private fun readAll(d: SQLiteDatabase): DictionaryData {
        val data = DictionaryData()
        d.rawQuery("SELECT lang, word, count, last FROM words", null).use { c ->
            while (c.moveToNext()) {
                if (!WordText.worthKeeping(c.getString(1))) continue // learned before v0.7.15
                data.addUp(DictionaryData.Word(c.getString(0), BanglaText.normalize(c.getString(1)), c.getInt(2), c.getLong(3)))
            }
        }
        d.rawQuery("SELECT lang, w1, w2, count, last FROM pairs", null).use { c ->
            while (c.moveToNext()) {
                if (!WordText.worthKeeping(c.getString(2))) continue
                data.addUp(DictionaryData.WordPair(c.getString(0), BanglaText.normalize(c.getString(1)), BanglaText.normalize(c.getString(2)), c.getInt(3), c.getLong(4)))
            }
        }
        d.rawQuery("SELECT lang, word, at FROM blocked", null).use { c ->
            while (c.moveToNext()) data.setBlock(DictionaryData.Block(c.getString(0), c.getString(1), true, c.getLong(2)))
        }
        d.rawQuery("SELECT lang, word, kind, at FROM marks", null).use { c ->
            while (c.moveToNext()) {
                when (c.getString(2)) {
                    FORGET -> data.setForgotten(DictionaryData.Mark(c.getString(0), c.getString(1), c.getLong(3)))
                    UNBLOCK -> data.setBlock(DictionaryData.Block(c.getString(0), c.getString(1), false, c.getLong(3)))
                    CLEAR -> data.clearedAt = c.getLong(3)
                }
            }
        }
        return data
    }

    /** Replaces the whole database content, in one transaction. */
    private fun writeAll(d: SQLiteDatabase, data: DictionaryData) {
        d.beginTransaction()
        try {
            TABLES.forEach { d.delete(it, null, null) }
            for (w in data.words.values) d.execSQL("INSERT INTO words(lang, word, count, last) VALUES(?, ?, ?, ?)", arrayOf<Any>(w.lang, w.word, w.count, w.last))
            for (p in data.pairs.values) d.execSQL("INSERT INTO pairs(lang, w1, w2, count, last) VALUES(?, ?, ?, ?, ?)", arrayOf<Any>(p.lang, p.first, p.second, p.count, p.last))
            for (b in data.blocks.values) {
                if (b.on) d.execSQL("INSERT INTO blocked(lang, word, at) VALUES(?, ?, ?)", arrayOf<Any>(b.lang, b.key, b.at)) else mark(d, b.lang, b.key, UNBLOCK, b.at)
            }
            for (m in data.forgotten.values) mark(d, m.lang, m.key, FORGET, m.at)
            if (data.clearedAt > 0) mark(d, "", "", CLEAR, data.clearedAt)
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
    }

    /**
     * Brings the words in memory in line with [data]. Only adds, raises and drops what [data] says
     * was deleted: words typed while the merge ran are not in [data] yet, and must stay.
     */
    private fun showInMemory(data: DictionaryData, blockedBefore: Set<Pair<String, String>>) {
        for ((lang, map) in words) map.entries.removeAll { (key, e) -> e.last <= data.deletedUntil(lang, key) }
        for ((lang, map) in pairs) {
            for ((first, next) in map) {
                val until = data.deletedUntil(lang, first)
                next.entries.removeAll { (key, e) -> e.last <= maxOf(until, data.deletedUntil(lang, key)) }
            }
        }
        for (w in data.words.values) raise(words.getOrPut(w.lang) { TreeMap() }, w.word, w.count, w.last)
        for (p in data.pairs.values) {
            raise(pairs.getOrPut(p.lang) { HashMap() }.getOrPut(BanglaText.key(p.first)) { HashMap() }, p.second, p.count, p.last)
        }
        val blockedNow = data.blocks.values.filter { it.on }.map { it.lang to it.key }.toSet()
        for ((lang, key) in blockedNow - blockedBefore) blocked.getOrPut(lang) { HashSet() }.add(key)
        for ((lang, key) in blockedBefore - blockedNow) blocked[lang]?.remove(key)
    }

    private fun raise(map: MutableMap<String, Entry>, word: String, count: Int, last: Long) {
        val e = map.getOrPut(BanglaText.key(word)) { Entry(word, 0, 0L) }
        e.count = maxOf(e.count, count)
        e.last = maxOf(e.last, last)
    }

    private fun mark(d: SQLiteDatabase, lang: String, key: String, kind: String, at: Long) =
        d.execSQL("INSERT OR REPLACE INTO marks(lang, word, kind, at) VALUES(?, ?, ?, ?)", arrayOf<Any>(lang, key, kind, at))

    // ---------------------------------------------------------------- inside

    private class Item(val lang: String, val word: String, val key: String, val prevWord: String?, val prevKey: String?)

    /** English is stored in lower case (as before v0.7); Bangla as typed, normalized. */
    private fun stored(norm: String, lang: String) = if (lang == "en") norm.lowercase() else norm

    private fun prepare(word: String, previous: String?): Item? {
        if (!WordText.worthKeeping(word)) return null
        val norm = BanglaText.normalize(word)
        val lang = WordText.lang(norm)
        val p = previous?.takeIf { WordText.learnable(it) }?.let(BanglaText::normalize)?.takeIf { WordText.lang(it) == lang }
        return Item(lang, stored(norm, lang), BanglaText.key(norm), p?.let { stored(it, lang) }, p?.let(BanglaText::key))
    }

    private fun addInMemory(item: Item, weight: Int, now: Long) {
        val e = words.getOrPut(item.lang) { TreeMap() }.getOrPut(item.key) { Entry(item.word, 0, now) }
        e.count += weight
        e.last = now
        if (item.prevKey != null) {
            val pe = pairs.getOrPut(item.lang) { HashMap() }.getOrPut(item.prevKey) { HashMap() }.getOrPut(item.key) { Entry(item.word, 0, now) }
            pe.count += weight
            pe.last = now
        }
    }

    private fun write(items: List<Item>, weight: Int, now: Long) {
        if (items.isEmpty()) return
        val d = db.writableDatabase
        // Plain insert-or-ignore + update: Android 10 has no SQLite upsert.
        d.beginTransaction()
        try {
            for (it in items) {
                d.execSQL("INSERT OR IGNORE INTO words(lang, word, count, last) VALUES(?, ?, 0, ?)", arrayOf<Any>(it.lang, it.word, now))
                d.execSQL("UPDATE words SET count = count + ?, last = ? WHERE lang = ? AND word = ?", arrayOf<Any>(weight, now, it.lang, it.word))
                if (it.prevWord != null) {
                    d.execSQL("INSERT OR IGNORE INTO pairs(lang, w1, w2, count, last) VALUES(?, ?, ?, 0, ?)", arrayOf<Any>(it.lang, it.prevWord, it.word, now))
                    d.execSQL("UPDATE pairs SET count = count + ?, last = ? WHERE lang = ? AND w1 = ? AND w2 = ?", arrayOf<Any>(weight, now, it.lang, it.prevWord, it.word))
                }
            }
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
    }

    private fun loadAll() {
        val d = db.readableDatabase
        val w = HashMap<String, TreeMap<String, Entry>>()
        val p = HashMap<String, HashMap<String, HashMap<String, Entry>>>()
        val b = HashMap<String, HashSet<String>>()
        // Rows written before v0.7 may not be normalized: same-key rows are added together here.
        // Single letters, learned before v0.7.15, are left out (the next sync also drops their rows).
        d.rawQuery("SELECT lang, word, count, last FROM words", null).use { c ->
            while (c.moveToNext()) {
                val lang = c.getString(0)
                val word = BanglaText.normalize(c.getString(1))
                if (!WordText.worthKeeping(word)) continue
                val e = w.getOrPut(lang) { TreeMap() }.getOrPut(BanglaText.key(word)) { Entry(word, 0, 0L) }
                e.count += c.getInt(2)
                e.last = maxOf(e.last, c.getLong(3))
            }
        }
        d.rawQuery("SELECT lang, w1, w2, count, last FROM pairs", null).use { c ->
            while (c.moveToNext()) {
                val lang = c.getString(0)
                val w2 = BanglaText.normalize(c.getString(2))
                if (!WordText.worthKeeping(w2)) continue
                val e = p.getOrPut(lang) { HashMap() }.getOrPut(BanglaText.key(c.getString(1))) { HashMap() }
                    .getOrPut(BanglaText.key(w2)) { Entry(w2, 0, 0L) }
                e.count += c.getInt(3)
                e.last = maxOf(e.last, c.getLong(4))
            }
        }
        d.rawQuery("SELECT lang, word FROM blocked", null).use { c ->
            while (c.moveToNext()) b.getOrPut(c.getString(0)) { HashSet() }.add(c.getString(1))
        }
        synchronized(this) {
            // Merge with anything learned while loading.
            w.forEach { (lang, m) ->
                val target = words.getOrPut(lang) { TreeMap() }
                m.forEach { (k, e) ->
                    val t = target[k]
                    if (t == null) target[k] = e else { t.count += e.count; t.last = maxOf(t.last, e.last) }
                }
            }
            p.forEach { (lang, m) ->
                m.forEach { (a, inner) ->
                    val target = pairs.getOrPut(lang) { HashMap() }.getOrPut(a) { HashMap() }
                    inner.forEach { (k, e) ->
                        val t = target[k]
                        if (t == null) target[k] = e else { t.count += e.count; t.last = maxOf(t.last, e.last) }
                    }
                }
            }
            b.forEach { (lang, set) -> blocked.getOrPut(lang) { HashSet() }.addAll(set) }
            loaded = true
        }
    }

    private class Helper(context: Context) : SQLiteOpenHelper(context, "user_dictionary.db", null, 3) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE words(lang TEXT NOT NULL, word TEXT NOT NULL, count INTEGER NOT NULL, last INTEGER NOT NULL, PRIMARY KEY(lang, word))")
            db.execSQL("CREATE TABLE pairs(lang TEXT NOT NULL, w1 TEXT NOT NULL, w2 TEXT NOT NULL, count INTEGER NOT NULL, last INTEGER NOT NULL, PRIMARY KEY(lang, w1, w2))")
            createBlocked(db)
            createMarks(db)
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) createBlocked(db) else if (oldVersion < 3) db.execSQL("ALTER TABLE blocked ADD COLUMN at INTEGER NOT NULL DEFAULT 1")
            if (oldVersion < 3) createMarks(db)
        }

        /** `at`: when it was removed; 1 = before v0.7.4, time not known. */
        private fun createBlocked(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS blocked(lang TEXT NOT NULL, word TEXT NOT NULL, at INTEGER NOT NULL DEFAULT 1, PRIMARY KEY(lang, word))")
        }

        /** When a word was deleted ([FORGET]) or restored ([UNBLOCK]), or the whole dictionary cleared ([CLEAR]). */
        private fun createMarks(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE marks(lang TEXT NOT NULL, word TEXT NOT NULL, kind TEXT NOT NULL, at INTEGER NOT NULL, PRIMARY KEY(lang, word, kind))")
        }
    }

    companion object {
        private val TABLES = listOf("words", "pairs", "blocked", "marks")
        private const val FORGET = "forget"
        private const val UNBLOCK = "unblock"
        private const val CLEAR = "clear"

        @Volatile
        private var instance: UserDictionary? = null

        fun get(context: Context): UserDictionary =
            instance ?: synchronized(this) {
                instance ?: UserDictionary(context).also { instance = it }
            }
    }
}
