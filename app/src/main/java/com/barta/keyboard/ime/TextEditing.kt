package com.barta.keyboard.ime

import android.icu.text.BreakIterator

/** Small text helpers that need no Android framework state, so they are easy to reason about. */
object TextEditing {

    /**
     * How many chars backspace removes from the end of [before].
     * A whole emoji (flags, skin tones, ZWJ families) goes at once. Everything else, including
     * Bangla conjuncts, goes one code point at a time, so "ক্ষ" deletes as ষ, ্, ক.
     * The one Bangla exception is a letter with nukta (ড় ঢ় য়), which goes as one letter.
     */
    fun charsToDelete(before: CharSequence): Int {
        if (before.isEmpty()) return 0
        val text = before.toString()
        val end = text.length
        val breaks = BreakIterator.getCharacterInstance()
        breaks.setText(text)
        val start = breaks.preceding(end).let { if (it == BreakIterator.DONE) 0 else it }
        if (start < end && isEmojiCluster(text, start, end)) return end - start
        // ড় ঢ় য় are a letter plus nukta: delete them as one letter.
        if (end >= 2 && text[end - 1] == NUKTA) return 2
        return Character.charCount(Character.codePointBefore(text, end))
    }

    /**
     * How many chars go when ⌫ deletes a word: the spaces at the end of [before] and the word in
     * front of them, with its punctuation. The space before the word stays. A new line is a step
     * of its own, so a held ⌫ does not run from one paragraph into the next unseen.
     */
    fun wordToDelete(before: CharSequence): Int {
        var i = before.length
        while (i > 0 && before[i - 1].isWhitespace() && before[i - 1] != '\n') i--
        if (i > 0 && before[i - 1] == '\n') return before.length - i + 1
        while (i > 0 && !before[i - 1].isWhitespace()) i--
        // [before] can start inside an emoji: leave that half alone.
        if (i == 0 && before.length > 1 && Character.isLowSurrogate(before[0])) i = 1
        return before.length - i
    }

    private const val NUKTA = '\u09BC'

    private fun isEmojiCluster(text: String, start: Int, end: Int): Boolean {
        var i = start
        while (i < end) {
            val cp = text.codePointAt(i)
            if (cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF || cp in 0x2B00..0x2BFF ||
                cp == 0x200D || cp == 0xFE0F || cp == 0x20E3 || cp in 0xE0020..0xE007F
            ) {
                return true
            }
            i += Character.charCount(cp)
        }
        return false
    }

    /** Moves [pos] by [steps] code points inside [text], clamped to its bounds. */
    fun moveByCodePoints(text: CharSequence, pos: Int, steps: Int): Int {
        var p = pos.coerceIn(0, text.length)
        if (steps > 0) {
            repeat(steps) {
                if (p >= text.length) return p
                p += Character.charCount(Character.codePointAt(text, p))
            }
        } else {
            repeat(-steps) {
                if (p <= 0) return p
                p -= Character.charCount(Character.codePointBefore(text, p))
            }
        }
        return p
    }
}
