package com.barta.keyboard.language

import com.barta.keyboard.keyboard.Key
import com.barta.keyboard.keyboard.KeyCode
import com.barta.keyboard.keyboard.KeyRow

/**
 * Bangla on the English letter keys: "ami" → আমি ([BanglaPhonetic] has the rules, the service shows
 * the word while it is typed). Digits and the full stop are Bangla. Capitals type other letters, so
 * shift never comes on by itself.
 */
object BanglaPhoneticLanguage : InputLanguage {
    override val id = "bn_phonetic"
    override val spaceBarName = "ফোনেটিক"
    override val symbolsKeyLabel = "?১২৩"
    override val alphabetKeyLabel = "abc"
    override val hasLetterCase = false
    override val phonetic = true

    /** Marks without a spelling of their own, on a long press after the key's symbol. */
    private val marks = mapOf("n" to listOf("ঁ"), "h" to listOf("ঃ", "্"), "t" to listOf("ৎ"))

    override fun periodKey(): Key = BanglaProbhatLanguage.periodKey()

    override fun numberRow(): List<Key> = BanglaProbhatLanguage.numberRow()

    override fun letterRows(): List<KeyRow> =
        EnglishLanguage.letterRows().map { row ->
            KeyRow(
                row.keys.map { if (it.code == KeyCode.CHAR) it.withPopup(marks[it.label].orEmpty()) else it },
                row.heightFactor,
            )
        }
}
