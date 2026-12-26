package com.barta.keyboard.ai

import java.text.Normalizer

/**
 * "As spoken": the user's own words with punctuation. The AI only puts in the marks; [keepWords]
 * makes sure that no word of the user is changed, whatever the AI sent back.
 */
object Punctuation {

    /** Blocking: call off the main thread. */
    fun add(provider: AiProvider, heard: String): AiResult {
        val reply = provider.fromText(AiPrompts.punctuateSystem(), AiPrompts.check(heard))
        return reply.copy(message = keepWords(heard, reply.message))
    }

    /** [heard] with the punctuation of [marked]. Its words stay, also where [marked] has others. */
    fun keepWords(heard: String, marked: String): String {
        val own = tokens(heard)
        val new = tokens(marked)
        if (own.joinToString("") { core(it) } == new.joinToString("") { core(it) }) return marked.trim().replace(SPACES, " ")
        val pairs = pair(own.map(::core), new.map(::core))
        // Mostly other words: a translation or an answer. Then its marks mean nothing here.
        if (pairs.count { (i, k) -> core(own[i]) == core(new[k]) } * 2 < own.size) return heard.trim()
        val marks = pairs.associate { (i, k) -> i to new[k].takeLastWhile { it in MARKS } }
        return own.mapIndexed { i, word -> word.trimEnd(*MARKS) + marks[i].orEmpty() }.joinToString(" ")
    }

    /** The words; marks that stand alone are left out. */
    private fun tokens(text: String) = text.trim().split(SPACES).filter { word -> word.any { it !in MARKS } }

    /** A word without its marks and capitals, to compare. */
    private fun core(word: String): String =
        Normalizer.normalize(word, Normalizer.Form.NFC).lowercase().filter { it.isLetterOrDigit() || it.category in SIGNS }.ifEmpty { word }

    /**
     * Which word of [a] is which word of [b]: equal ones in order (longest common subsequence), and
     * between them, changed words by their place, the last one always with the last one.
     */
    private fun pair(a: List<String>, b: List<String>): List<Pair<Int, Int>> {
        val best = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in a.indices.reversed()) for (k in b.indices.reversed()) {
            best[i][k] = if (a[i] == b[k]) best[i + 1][k + 1] + 1 else maxOf(best[i + 1][k], best[i][k + 1])
        }
        val pairs = mutableListOf<Pair<Int, Int>>()
        var fromA = 0
        var fromB = 0
        fun changed(toA: Int, toB: Int) {
            val inA = toA - fromA
            val inB = toB - fromB
            if (inA == 0 || inB == 0) return
            if (inA == inB) repeat(inA) { pairs += fromA + it to fromB + it } else pairs += toA - 1 to toB - 1
        }
        var i = 0
        var k = 0
        while (i < a.size && k < b.size) {
            when {
                a[i] == b[k] -> {
                    changed(i, k)
                    pairs += i to k
                    fromA = ++i
                    fromB = ++k
                }
                best[i + 1][k] >= best[i][k + 1] -> i++
                else -> k++
            }
        }
        changed(a.size, b.size)
        return pairs
    }

    private val SPACES = Regex("\\s+")
    private val MARKS = charArrayOf('।', '.', ',', '?', '!', ';', ':', '…')
    /** Vowel signs and hasanta: they belong to a Bangla word. */
    private val SIGNS = setOf(CharCategory.NON_SPACING_MARK, CharCategory.COMBINING_SPACING_MARK)
}
