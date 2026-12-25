package com.barta.keyboard.suggest

import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Picks the suggestions for the strip: completions of the word being typed, or next words after a
 * space. Built-in word and pair lists give the start; the user's own words and word pairs push
 * their choices up (spec D7). Words one letter off are found too (D3). No autocorrect: a
 * suggestion is only used when tapped. English letters also find Bangla words written with them
 * ("kemon", the Banglish list, v0.7.15).
 *
 * [suggest] runs on a background thread (the service's suggestion thread); the lists it reads are
 * either read-only or synchronized.
 */
class Suggester(context: Context) {

    private val app = context.applicationContext
    private val lists = ConcurrentHashMap<String, WordList>()
    private val pairLists = ConcurrentHashMap<String, PairList>()
    val user = UserDictionary.get(app)

    init {
        // Load the lists in the background so the first keystrokes are not slowed down.
        Thread {
            for (lang in listOf("bn", "en")) {
                runCatching { lists[lang] = WordList.load(app, lang) }
                pairLists[lang] = PairList.load(app, lang)
            }
            runCatching { lists[BANGLISH] = WordList.load(app, BANGLISH) }
        }.start()
    }

    /** The Bangla words by their sound, for phonetic typing. Read when it is first used. */
    @Volatile
    private var sounds: SoundIndex? = null

    /** Gets the phonetic index ready. Takes a moment: not on the main thread. */
    fun prepareSounds() {
        if (sounds == null) lists["bn"]?.let { sounds = SoundIndex(it) }
    }

    /**
     * Phonetic typing: the word meant by [word], typed as [letters], when that is no Bangla word (or
     * a far less common one) and another one sounds the same: জাব → যাব. Null: leave it as it is.
     * Quick enough for a key press.
     */
    fun soundFix(word: String, letters: String): String? {
        val key = BanglaText.key(word)
        if ((user.entry("bn", key)?.count ?: 0) >= 2) return null // the user's own word
        return SoundFix.find(letters, key, lists["bn"] ?: return null, sounds ?: return null) { user.isBlocked("bn", it) }
    }

    /**
     * Up to [MAX] suggestions, best first. [keyboardLang] decides the language when nothing is
     * typed yet ("bn" or "en"). [phonetic]: the word was typed with English letters, so words that
     * sound the same count, not neighbour keys. [fix]: its letters, when a space will put it right;
     * then the first suggestion is what the space puts in ([soundFix]) and the second the word as typed.
     */
    fun suggest(ctx: WordContext, keyboardLang: String, personalized: Boolean, nextWord: Boolean, phonetic: Boolean = false, fix: String? = null): List<String> {
        val started = SystemClock.elapsedRealtimeNanos()
        val prev = ctx.previous?.let(BanglaText::normalize)
        val result = if (ctx.prefix.isEmpty()) {
            if (!nextWord || prev == null) emptyList() else nextWords(WordText.lang(prev), BanglaText.key(prev), personalized)
        } else {
            if (phonetic) prepareSounds()
            val fixed = fix?.let { soundFix(ctx.prefix, it) }
            val found = completions(ctx.prefix, prev, personalized, phonetic)
            if (fixed == null) found else (listOf(fixed, ctx.prefix) + (found - fixed)).take(MAX)
        }
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Log.d(TAG, "suggest '${ctx.prefix}' in ${(SystemClock.elapsedRealtimeNanos() - started) / 1000} µs")
        }
        return result
    }

    /** Nothing typed after a space: built-in and the user's next words after [prevKey]. */
    private fun nextWords(lang: String, prevKey: String, personalized: Boolean): List<String> {
        val list = lists[lang]
        val scores = HashMap<String, Double>()
        val shown = HashMap<String, String>()
        pairLists[lang]?.next(prevKey)?.forEachIndexed { pos, word ->
            val key = BanglaText.key(word)
            scores[key] = (scores[key] ?: 0.0) + builtInPair(pos)
            shown.putIfAbsent(key, word)
        }
        if (personalized) {
            for (e in user.next(lang, prevKey, 40)) {
                val key = BanglaText.key(e.word)
                scores[key] = (scores[key] ?: 0.0) + userPair(e)
                shown.putIfAbsent(key, e.word)
            }
        }
        // Tie-breaker: the built-in word's own score, a tenth of it.
        for (key in scores.keys.toList()) {
            val rank = list?.rank(key) ?: -1
            if (rank >= 0) scores[key] = scores.getValue(key) + builtInWord(rank) / 10
        }
        return scores.entries
            .filter { !user.isBlocked(lang, it.key) }
            .sortedByDescending { it.value }
            .take(MAX)
            .map { list?.word(it.key) ?: shown[it.key] ?: it.key }
    }

    /** Words starting with the typed [prefix], plus words one letter off (score ÷ 4, or ÷ 1.5 for the closest). */
    private fun completions(prefix: String, prev: String?, personalized: Boolean, phonetic: Boolean): List<String> {
        val lang = WordText.lang(prefix)
        val prefixKey = BanglaText.key(prefix)
        val list = lists[lang]
        val banglish = if (lang == "en") lists[BANGLISH] else null
        val prevKey = prev?.takeIf { WordText.lang(it) == lang }?.let(BanglaText::key)

        // Next words after the previous word, by key: they push matching completions up.
        val builtInNext = HashMap<String, Int>()
        if (prevKey != null) pairLists[lang]?.next(prevKey)?.forEachIndexed { pos, w -> builtInNext.putIfAbsent(BanglaText.key(w), pos) }
        val userNext = HashMap<String, UserDictionary.Entry>()
        if (prevKey != null && personalized) user.next(lang, prevKey, 60).forEach { userNext[BanglaText.key(it.word)] = it }

        // In the order found: with equal scores the more usual spelling stays first.
        val scores = LinkedHashMap<String, Double>()
        val shown = HashMap<String, String>()

        fun score(key: String, rank: Int): Double {
            var s = max(
                if (rank >= 0) builtInWord(rank) else 0.0,
                banglish?.rank(key)?.takeIf { it >= 0 }?.let(::builtInWord) ?: 0.0,
            )
            val e = if (personalized) user.entry(lang, key) else null
            // A learned word not in a built-in list needs two uses: hides one-off typos.
            if (s == 0.0 && (e == null || e.count < 2)) return -1.0
            if (e != null) s += userWord(e)
            builtInNext[key]?.let { s += builtInPair(it) }
            userNext[key]?.let { s += userPair(it) }
            return s
        }

        fun consider(key: String, word: String, rank: Int, divide: Double) {
            if (key == prefixKey || user.isBlocked(lang, key)) return
            val s = score(key, rank)
            if (s <= 0) return
            val v = s / divide
            if (v > (scores[key] ?: 0.0)) {
                scores[key] = v
                shown.putIfAbsent(key, word)
            }
        }

        fun search(key: String, builtInLimit: Int, userLimit: Int, divide: Double) {
            list?.complete(key, builtInLimit)?.forEach { consider(it.key, it.word, it.rank, divide) }
            banglish?.complete(key, builtInLimit)?.forEach { consider(it.key, it.word, list?.rank(it.key) ?: -1, divide) }
            if (personalized) {
                for (e in user.wordsStartingWith(lang, key, userLimit)) {
                    val k = BanglaText.key(e.word)
                    consider(k, e.word, list?.rank(k) ?: -1, divide)
                }
            }
        }

        search(prefixKey, 60, 40, 1.0)
        // The previous word's next words that start with the prefix, even if far down the list.
        for ((k, _) in builtInNext) if (k.startsWith(prefixKey)) consider(k, list?.word(k) ?: k, list?.rank(k) ?: -1, 1.0)
        for ((k, e) in userNext) if (k.startsWith(prefixKey)) consider(k, e.word, list?.rank(k) ?: -1, 1.0)

        val sounds = if (phonetic && lang == "bn") sounds else null
        if (sounds != null) {
            // Typed with English letters: a word that sounds the same is most likely the one meant.
            val sound = BanglaSound.of(prefixKey)
            sounds.same(sound).forEach { consider(it.key, it.word, it.rank, SAME_SOUND_DIVIDE) }
            sounds.starting(sound, 30).forEach { consider(it.key, it.word, it.rank, SOUND_DIVIDE) }
        }

        // Help for a mistyped letter: only words not already found by the exact prefix.
        // The closest word is a whole word one letter off ("আমী" → "আমি"): it counts more than a
        // longer word that only starts that way ("আমিও"), unless what is typed is a word itself.
        val exact = scores.keys.toHashSet()
        val typedIsWord = (list?.rank(prefixKey) ?: -1) >= 0 || (banglish?.rank(prefixKey) ?: -1) >= 0 || (personalized && (user.entry(lang, prefixKey)?.count ?: 0) >= 2)
        for (variant in if (phonetic) emptySet() else TypoVariants.of(prefixKey, lang)) {
            // Not for a letter left out: "or" is no close match while "wor(ld)" is being typed.
            val wholeDivide = if (typedIsWord || variant.length < prefixKey.length) TYPO_DIVIDE else TYPO_WHOLE_DIVIDE
            list?.complete(variant, 8)?.forEach {
                if (it.key !in exact) consider(it.key, it.word, it.rank, if (it.key == variant) wholeDivide else TYPO_DIVIDE)
            }
            banglish?.complete(variant, 8)?.forEach {
                if (it.key !in exact) consider(it.key, it.word, list?.rank(it.key) ?: -1, if (it.key == variant) wholeDivide else TYPO_DIVIDE)
            }
            if (personalized) {
                for (e in user.wordsStartingWith(lang, variant, 8)) {
                    val k = BanglaText.key(e.word)
                    if (k !in exact) consider(k, e.word, list?.rank(k) ?: -1, if (k == variant) wholeDivide else TYPO_DIVIDE)
                }
            }
        }
        TypoVariants.withoutLast(prefixKey)?.takeIf { it !in exact && !phonetic }?.let { k ->
            val word = list?.word(k) ?: banglish?.word(k) ?: user.entry(lang, k)?.word?.takeIf { personalized }
            if (word != null) consider(k, word, list?.rank(k) ?: -1, TYPO_DIVIDE)
        }

        val best = scores.entries.sortedByDescending { it.value }.map { it.key }
        // One spelling of a Bangla word is enough; a second one stays if it is an English word or the user's own.
        val once = banglish?.oneSpelling(best) { key ->
            (list?.rank(key) ?: -1) >= 0 || (personalized && (user.entry(lang, key)?.count ?: 0) >= 2)
        } ?: best
        return once.take(MAX).map { matchCase(prefix, list?.word(it) ?: shown[it] ?: it) }
    }

    /**
     * Called when a word is finished ([weight] 1) or a suggestion is picked ([weight] 2), only
     * where learning is allowed.
     */
    fun learn(word: String, previous: String?, weight: Int = 1) = user.learn(word, previous, weight)

    /** Long-press → Remove on a suggestion (spec D9). */
    fun remove(word: String) = user.block(word)

    // ---------------------------------------------------------------- scores (spec D7)

    private fun builtInWord(rank: Int): Double = 1_000_000.0 / (rank + 100)

    private fun userWord(e: UserDictionary.Entry): Double = 1_200.0 * min(e.count, 8) * fade(e.last)

    private fun builtInPair(position: Int): Double = 12_000.0 * (6 - position.coerceIn(0, 5)) / 6

    private fun userPair(e: UserDictionary.Entry): Double = 15_000.0 * min(e.count, 5) * fade(e.last)

    /** A word or pair not used for two months counts half. */
    private fun fade(last: Long): Double {
        val days = (System.currentTimeMillis() - last).coerceAtLeast(0L) / DAY_MS
        return 0.5.pow(days / 60.0)
    }

    /** "Hel" → "Hello", "HEL" → "HELLO"; Bangla has no case. */
    private fun matchCase(prefix: String, word: String): String = when {
        prefix.length > 1 && prefix.all { !it.isLetter() || it.isUpperCase() } && prefix.any { it.isLetter() } -> word.uppercase()
        prefix[0].isUpperCase() -> word.replaceFirstChar { it.uppercaseChar() }
        else -> word
    }

    companion object {
        const val MAX = 18
        private const val BANGLISH = "banglish"
        private const val TYPO_DIVIDE = 4.0
        private const val TYPO_WHOLE_DIVIDE = 1.5
        /** Phonetic typing: a word with the same sound, and one that starts with it. */
        private const val SAME_SOUND_DIVIDE = 0.25
        private const val SOUND_DIVIDE = 1.3
        private const val DAY_MS = 86_400_000.0
        private const val TAG = "BartaSuggest"
    }
}
