package com.barta.keyboard.suggest

/** The word being typed and the word before it, read from the text before the cursor. */
data class WordContext(
    /** Letters typed so far of the current word ("" right after a space). */
    val prefix: String,
    /** The previous word in the same sentence, or null. */
    val previous: String?,
)

/** Finding words in text. Works for Bangla (letters plus vowel signs, hasanta, ZWJ) and English. */
object WordText {

    fun isWordChar(c: Char): Boolean {
        if (Character.isLetter(c)) return true
        if (c == '‌' || c == '‍') return true
        return when (Character.getType(c).toByte()) {
            Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true
            else -> false
        }
    }

    fun isBangla(word: String) = word.any { it in 'ঀ'..'৿' }

    fun lang(word: String) = if (isBangla(word)) "bn" else "en"

    /**
     * Reads the current word and the one before it. Returns null inside emails, links, numbers and
     * similar tokens (a digit, @, /, _ or . touching the word), where suggestions and learning are off.
     */
    fun context(before: CharSequence): WordContext? {
        var i = before.length
        while (i > 0 && isPartOfWord(before, i - 1)) i--
        val prefix = before.substring(i)
        if (i > 0 && isTokenGlue(before[i - 1])) return null
        if (prefix.length > MAX_WORD) return null

        // The previous word: only across spaces (not across . ? ! । , or a new line).
        var j = i
        while (j > 0 && before[j - 1] == ' ') j--
        if (j == i) return WordContext(prefix, null)
        var k = j
        while (k > 0 && isPartOfWord(before, k - 1)) k--
        if (k == j || (k > 0 && isTokenGlue(before[k - 1]))) return WordContext(prefix, null)
        return WordContext(prefix, before.substring(k, j))
    }

    private fun isPartOfWord(s: CharSequence, idx: Int) = isWordChar(s[idx]) || isInnerApostrophe(s, idx)

    /** A word fit for the learning dictionary: letters only, no digits, emails or OTPs. */
    fun learnable(word: String): Boolean =
        word.length in 1..MAX_WORD && word.all { isWordChar(it) || it == '\'' } && isWordChar(word[0])

    /**
     * A word worth keeping: [learnable] and more than one letter. A single letter ("ই", "b") is
     * no word to suggest: it would only take the place of a real one. It still counts as the word
     * before the next one ("এ কাজ").
     */
    fun worthKeeping(word: String): Boolean =
        learnable(word) && word.count { it != NUKTA && it != '\u200C' && it != '\u200D' } > 1

    private fun isInnerApostrophe(s: CharSequence, idx: Int) =
        s[idx] == '\'' && idx > 0 && idx + 1 < s.length && s[idx - 1].isLetter() && s[idx + 1].isLetter()

    private fun isTokenGlue(c: Char) = c.isDigit() || c == '@' || c == '/' || c == '_' || c == '.' || c == '#' || c == ':' || c == '\\'

    const val MAX_WORD = 30
    /** The dot of ড় ঢ় য়, a character of its own in the stored spelling. */
    private const val NUKTA = '\u09BC'
}
