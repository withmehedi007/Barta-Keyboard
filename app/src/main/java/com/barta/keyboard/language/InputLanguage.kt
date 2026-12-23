package com.barta.keyboard.language

import com.barta.keyboard.keyboard.Key
import com.barta.keyboard.keyboard.KeyRow

/**
 * A typing language. The keyboard shell (number row, bottom row, symbols pages, shift, space bar)
 * is shared; a language only supplies its own keys and labels.
 *
 * Phase 2 adds `BanglaProbhatLanguage` and registers it in [LanguageRegistry]. Probhat keys use
 * [Key.shiftLabel] for their shift characters and set [hasLetterCase] to false, so no
 * auto-capitalisation happens. Hasanta conjuncts need no special handling here: each key commits
 * its code point and the text renderer forms the conjunct.
 */
interface InputLanguage {
    /** Stable id stored in settings, e.g. "en". */
    val id: String

    /** Name on the space bar, e.g. "English" or "প্রভাত". */
    val spaceBarName: String

    /** Label of the key that opens the symbols page, e.g. "?123" or "?১২৩". */
    val symbolsKeyLabel: String

    /** Label of the key that goes back to letters from the symbols page, e.g. "ABC" or "অকখ". */
    val alphabetKeyLabel: String

    /** True when shift means upper case and auto-capitalisation applies. */
    val hasLetterCase: Boolean

    /** Typed with English letters that become Bangla words, see [BanglaPhonetic]. */
    val phonetic: Boolean get() = false

    /** The full stop key on the letters page: "." for English, "।" for Bangla. */
    fun periodKey(): Key

    /** Number row for this language (digits with the other script's digits as hints). */
    fun numberRow(): List<Key>

    /** Letter rows of the letters page, without the number row and the bottom row. */
    fun letterRows(): List<KeyRow>
}
