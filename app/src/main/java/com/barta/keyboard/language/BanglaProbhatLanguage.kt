package com.barta.keyboard.language

import com.barta.keyboard.keyboard.Key
import com.barta.keyboard.keyboard.KeyCode
import com.barta.keyboard.keyboard.KeyIcon
import com.barta.keyboard.keyboard.KeyRow
import com.barta.keyboard.keyboard.LabelSize
import com.barta.keyboard.keyboard.REPH

/**
 * Standard Probhat layout, placed as in the Ridmik screenshots.
 *
 * Each key commits one Unicode character (or a fixed sequence such as ড়), and the text renderer
 * builds conjuncts: ক + ্ + ষ shows as ক্ষ. So hasanta needs no special logic here.
 * ড় ঢ় য় are typed in their normalised two-code-point form (letter + nukta ়), the form that
 * search engines and most apps store.
 */
object BanglaProbhatLanguage : InputLanguage {
    override val id = "bn_probhat"
    override val spaceBarName = "প্রভাত"
    override val symbolsKeyLabel = "?১২৩"
    override val alphabetKeyLabel = "অকখ"
    override val hasLetterCase = false

    private const val BANGLA_DIGITS = "১২৩৪৫৬৭৮৯০"
    private const val LATIN_DIGITS = "1234567890"

    private const val RRA = "ড়" // ড়
    private const val RHA = "ঢ়" // ঢ়
    private const val YYA = "য়" // য়
    /** jo-phola: hasanta + য. On the য় key itself since v0.7.4 (the user's choice), not only on shift. */
    private const val JOPHOLA = "্য"

    /**
     * A Probhat key: [normal] on tap, [shifted] with shift. The shifted character is also the
     * corner hint and the long-press choice, unless [hint] names another one: then the shifted
     * character is the second choice. [shiftHint] is the hint shown on the shift page.
     */
    private fun bn(normal: String, shifted: String?, shiftHint: String? = null, hint: String? = shifted) =
        Key(
            KeyCode.CHAR,
            label = normal,
            shiftLabel = shifted,
            hint = hint?.takeIf { it != normal },
            shiftHint = shiftHint,
            popup = if (hint != shifted && shifted != null) listOf(shifted) else emptyList(),
        )

    override fun periodKey() =
        Key(KeyCode.CHAR, label = "।", popup = listOf(".", "?", "!", "॥", "…", ",", ":", ";"))

    override fun numberRow(): List<Key> =
        BANGLA_DIGITS.indices.map { i ->
            Key(
                KeyCode.CHAR,
                label = BANGLA_DIGITS[i].toString(),
                hint = LATIN_DIGITS[i].toString(),
                labelSize = LabelSize.MEDIUM,
            )
        }

    override fun letterRows(): List<KeyRow> =
        listOf(
            KeyRow(
                listOf(
                    bn("দ", "ধ"), bn("ূ", "ঊ"), bn("ী", "ঈ"), bn("র", RRA, shiftHint = REPH), bn("ট", "ঠ"),
                    bn("এ", "ঐ", shiftHint = "ঞ"), bn("ু", "উ", shiftHint = "ৎ"), bn("ি", "ই"),
                    bn("ও", "ঔ"), bn("প", "ফ"), bn("ে", "ৈ"), bn("ো", "ৌ"),
                ),
            ),
            KeyRow(
                listOf(
                    Key.spacer(0.5f),
                    bn("া", "অ"), bn("স", "ষ"), bn("ড", "ঢ"), bn("ত", "থ"), bn("গ", "ঘ"),
                    bn("হ", "ঃ"), bn("জ", "ঝ"), bn("ক", "খ"), bn("ল", "ং"),
                    Key.spacer(0.5f),
                ),
            ),
            // Widths as on Likhun and Ridmik (the user's typing reference, v0.7.0): shift 14 %,
            // nine keys at 8 %, ⌫ 14 % of the row. Before, the keys sat up to half a key further
            // left, so taps aimed at য় শ চ আ often landed on the key to their right.
            KeyRow(
                listOf(
                    Key(KeyCode.SHIFT, icon = KeyIcon.SHIFT, width = 1.75f),
                    bn(YYA, "য", shiftHint = JOPHOLA, hint = JOPHOLA), bn("শ", RHA), bn("চ", "ছ"), bn("আ", "ঋ"),
                    bn("ব", "ভ"), bn("ন", "ণ"), bn("ম", "ঙ"), bn("ৃ", "ৃ"), bn("্", "ঁ"),
                    Key(KeyCode.DELETE, icon = KeyIcon.DELETE, width = 1.75f),
                ),
            ),
        )
}
