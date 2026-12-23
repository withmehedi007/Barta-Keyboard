package com.barta.keyboard.language

import com.barta.keyboard.keyboard.Key
import com.barta.keyboard.keyboard.KeyCode
import com.barta.keyboard.keyboard.KeyIcon
import com.barta.keyboard.keyboard.KeyRow
import com.barta.keyboard.keyboard.LabelSize

/** English QWERTY, with the corner long-press hints from the reference screenshots. */
object EnglishLanguage : InputLanguage {
    override val id = "en"
    override val spaceBarName = "English"
    override val symbolsKeyLabel = "?123"
    override val alphabetKeyLabel = "ABC"
    override val hasLetterCase = true

    private const val BANGLA_DIGITS = "১২৩৪৫৬৭৮৯০"
    private const val LATIN_DIGITS = "1234567890"

    /** Accented letters offered after the corner hint on long-press. */
    private val accents = mapOf(
        "a" to listOf("à", "á", "â", "ä", "ã", "å", "æ", "ā"),
        "e" to listOf("è", "é", "ê", "ë", "ē"),
        "i" to listOf("ì", "í", "î", "ï", "ī"),
        "n" to listOf("ñ"),
        "o" to listOf("ò", "ó", "ô", "ö", "õ", "ø", "œ", "ō"),
        "s" to listOf("ß"),
        "u" to listOf("ù", "ú", "û", "ü", "ū"),
        "y" to listOf("ý", "ÿ"),
    )

    private fun letter(c: String, hint: String? = null) =
        Key(
            KeyCode.CHAR,
            label = c,
            shiftable = true,
            hint = hint,
            popup = accents[c].orEmpty(),
            longAction = longActions[c] ?: 0,
        )

    /** Long-press x / c / v: Cut / Copy / Paste, like Ctrl+X / C / V. */
    private val longActions = mapOf(
        "x" to android.R.id.cut,
        "c" to android.R.id.copy,
        "v" to android.R.id.paste,
    )

    override fun periodKey() =
        Key(KeyCode.CHAR, label = ".", popup = listOf("…", "!", "?", ",", ":", ";", "'", "\"", "-"))

    override fun numberRow(): List<Key> =
        LATIN_DIGITS.indices.map { i ->
            Key(
                KeyCode.CHAR,
                label = LATIN_DIGITS[i].toString(),
                hint = BANGLA_DIGITS[i].toString(),
                labelSize = LabelSize.MEDIUM,
            )
        }

    override fun letterRows(): List<KeyRow> =
        listOf(
            KeyRow(
                listOf(
                    letter("q", "৳"), letter("w", "%"), letter("e", "_"), letter("r", ";"),
                    letter("t", "<"), letter("y", ">"), letter("u", "+"), letter("i", "="),
                    letter("o", "["), letter("p", "]"),
                ),
            ),
            KeyRow(
                listOf(
                    Key.spacer(0.5f),
                    letter("a", "@"), letter("s", "#"), letter("d", "&"), letter("f", "*"),
                    letter("g", "-"), letter("h", "!"), letter("j", "?"), letter("k", "("),
                    letter("l", ")"),
                    Key.spacer(0.5f),
                ),
            ),
            // Widths as on Likhun and Ridmik (v0.7.0): shift 15 %, seven keys at 10 %, ⌫ 15 %.
            KeyRow(
                listOf(
                    Key(KeyCode.SHIFT, icon = KeyIcon.SHIFT, width = 1.5f),
                    letter("z", "\""), letter("x"), letter("c"), letter("v"),
                    letter("b", "'"), letter("n", ":"), letter("m", "/"),
                    Key(KeyCode.DELETE, icon = KeyIcon.DELETE, width = 1.5f),
                ),
            ),
        )
}
