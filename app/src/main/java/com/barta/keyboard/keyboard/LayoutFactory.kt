package com.barta.keyboard.keyboard

import com.barta.keyboard.language.InputLanguage
import com.barta.keyboard.settings.KeyboardSettings

/**
 * Builds the full key grid for a page: number row + language rows + bottom row.
 * The symbols pages are shared by all languages; only their labels and digits come from the
 * language, so Bangla (phase 2) gets them for free.
 */
object LayoutFactory {

    const val NUMBER_ROW_FACTOR = 0.6f
    const val LARGE_NUMBER_ROW_FACTOR = 0.85f

    /**
     * @param enterAsEmoji true when "Always show Enter" is off and the field is a chat field:
     *   the Enter key then becomes an emoji key, as in Ridmik.
     * @param numpadBangla numpad page only: true for a Bangla digit grid, false for English.
     */
    fun build(
        language: InputLanguage,
        page: KeyboardPage,
        settings: KeyboardSettings,
        enterAsEmoji: Boolean,
        numpadBangla: Boolean = true,
    ): KeyboardLayout {
        val rows = mutableListOf<KeyRow>()
        val numberFactor = if (settings.largeNumberRow) LARGE_NUMBER_ROW_FACTOR else NUMBER_ROW_FACTOR
        if (page == KeyboardPage.NUMPAD) {
            if (settings.numberRow) rows += KeyRow(plainDigits(!numpadBangla), numberFactor)
            rows += numpadRows(language, numpadBangla, enterAsEmoji)
            return KeyboardLayout(page, rows)
        }
        // The symbols pages always carry the digits, so they stay reachable with the number row off.
        if (settings.numberRow || page != KeyboardPage.ALPHA) {
            rows += KeyRow(language.numberRow(), numberFactor)
        }
        when (page) {
            KeyboardPage.ALPHA -> {
                rows += language.letterRows()
                rows += alphaBottomRow(language, enterAsEmoji)
            }
            KeyboardPage.SYMBOLS -> {
                rows += symbolsRows()
                rows += symbolsBottomRow(language, enterAsEmoji)
            }
            KeyboardPage.SYMBOLS_2 -> {
                rows += moreSymbolsRows(language)
                rows += symbolsBottomRow(language, enterAsEmoji)
            }
            KeyboardPage.NUMPAD -> Unit // built above
        }
        return KeyboardLayout(page, rows)
    }

    private fun sym(label: String, hint: String? = null, popup: List<String> = emptyList()) =
        Key(KeyCode.CHAR, label = label, hint = hint, popup = popup)

    private fun enterKey(asEmoji: Boolean) =
        if (asEmoji) {
            Key(KeyCode.EMOJI, icon = KeyIcon.EMOJI, width = 1.5f)
        } else {
            Key(KeyCode.ENTER, icon = KeyIcon.ENTER, width = 1.5f)
        }

    private fun comma() = Key(KeyCode.CHAR, label = ",")

    private fun alphaBottomRow(language: InputLanguage, enterAsEmoji: Boolean) =
        KeyRow(
            listOf(
                Key(KeyCode.TO_SYMBOLS, label = language.symbolsKeyLabel, width = 1.5f, labelSize = LabelSize.SMALL),
                Key(KeyCode.EMOJI, icon = KeyIcon.EMOJI),
                comma(),
                Key(KeyCode.SPACE, width = 4f),
                language.periodKey(),
                enterKey(enterAsEmoji),
            ),
        )

    private fun symbolsBottomRow(language: InputLanguage, enterAsEmoji: Boolean) =
        KeyRow(
            listOf(
                Key(KeyCode.TO_ALPHA, label = language.alphabetKeyLabel, width = 1.5f, labelSize = LabelSize.SMALL),
                comma(),
                Key(KeyCode.SPACE, width = 5f),
                Key(KeyCode.CHAR, label = "."),
                enterKey(enterAsEmoji),
            ),
        )

    /** Symbols page 1, as in the reference screenshot. */
    private fun symbolsRows() =
        listOf(
            KeyRow(
                listOf(
                    Key.spacer(0.5f),
                    Key(KeyCode.TAB, output = "\t", icon = KeyIcon.TAB),
                    sym("~"), sym("\\"), sym("<"), sym(">"), sym("_"), sym("="), sym("["), sym("]"),
                    Key.spacer(0.5f),
                ),
            ),
            KeyRow(
                listOf(
                    sym("@"), sym("#"), sym("৳", "$", listOf("€", "£", "¥", "₹", "¢")),
                    sym("%", popup = listOf("‰")), sym("&"), sym("*", "★", listOf("†", "‡")),
                    sym("-", "–", listOf("—", "·")), sym("+", popup = listOf("±")),
                    sym("(", "<", listOf("{")), sym(")", ">", listOf("}")),
                ),
            ),
            KeyRow(
                listOf(
                    Key(KeyCode.TO_SYMBOLS_2, label = "=\\<", width = 1.5f, labelSize = LabelSize.SMALL),
                    sym("!", popup = listOf("¡")), sym("\"", popup = listOf("“", "”", "«", "»")),
                    sym("'", popup = listOf("‘", "’", "‹", "›")), sym(":", "ঃ"), sym(";"),
                    sym("/"), sym("?", popup = listOf("¿")),
                    Key(KeyCode.DELETE, icon = KeyIcon.DELETE, width = 1.5f),
                ),
            ),
        )

    /** Symbols page 2 ("=\<"). Not shown in the screenshots; a common set of extra symbols. */
    private fun moreSymbolsRows(language: InputLanguage) =
        listOf(
            KeyRow(
                listOf(
                    sym("`"), sym("|"), sym("•"), sym("√"), sym("π"),
                    sym("÷"), sym("×"), sym("¶"), sym("∆"), sym("^"),
                ),
            ),
            KeyRow(
                listOf(
                    sym("£"), sym("€"), sym("¥"), sym("¢"), sym("$"),
                    sym("°"), sym("©"), sym("®"), sym("™"), sym("✓"),
                ),
            ),
            KeyRow(
                listOf(
                    Key(KeyCode.TO_SYMBOLS, label = language.symbolsKeyLabel, width = 1.5f, labelSize = LabelSize.SMALL),
                    sym("{"), sym("}"), sym("«"), sym("»"), sym("¿"), sym("¡"), sym("…"),
                    Key(KeyCode.DELETE, icon = KeyIcon.DELETE, width = 1.5f),
                ),
            ),
        )

    private const val BANGLA_DIGITS = "১২৩৪৫৬৭৮৯০"
    private const val LATIN_DIGITS = "1234567890"

    private fun digit(index: Int, bangla: Boolean, size: LabelSize = LabelSize.LARGE): Key {
        val own = (if (bangla) BANGLA_DIGITS else LATIN_DIGITS)[index].toString()
        val other = (if (bangla) LATIN_DIGITS else BANGLA_DIGITS)[index].toString()
        // The other script's digit is a long-press choice, without a corner hint (as in Ridmik).
        return Key(KeyCode.CHAR, label = own, popup = listOf(other), width = if (size == LabelSize.LARGE) 2f else 1f, labelSize = size)
    }

    /** Number row of the numpad: the digits of the other script, no hints. */
    private fun plainDigits(bangla: Boolean) = (0 until 10).map { digit(it, bangla, LabelSize.MEDIUM) }

    /**
     * Numpad, as in the Ridmik screenshot: five equal columns.
     *   +  1 2 3  %
     *   -  4 5 6  123
     *   *  7 8 9  ⌫
     *   অকখ  .  0  space  enter
     */
    private fun numpadRows(language: InputLanguage, bangla: Boolean, enterAsEmoji: Boolean): List<KeyRow> {
        fun op(label: String) = Key(KeyCode.CHAR, label = label, width = 2f)
        val toggle = Key(KeyCode.NUMPAD_DIGITS, label = if (bangla) "123" else "১২৩", width = 2f, labelSize = LabelSize.SMALL)
        val enter = if (enterAsEmoji) {
            Key(KeyCode.EMOJI, icon = KeyIcon.EMOJI, width = 2f)
        } else {
            Key(KeyCode.ENTER, icon = KeyIcon.ENTER, width = 2f)
        }
        return listOf(
            KeyRow(listOf(op("+"), digit(0, bangla), digit(1, bangla), digit(2, bangla), op("%"))),
            KeyRow(listOf(op("-"), digit(3, bangla), digit(4, bangla), digit(5, bangla), toggle)),
            KeyRow(listOf(op("*"), digit(6, bangla), digit(7, bangla), digit(8, bangla), Key(KeyCode.DELETE, icon = KeyIcon.DELETE, width = 2f))),
            KeyRow(
                listOf(
                    Key(KeyCode.TO_ALPHA, label = language.alphabetKeyLabel, width = 2f, labelSize = LabelSize.SMALL),
                    Key(KeyCode.CHAR, label = ".", popup = listOf(",", "/", "(", ")", "#"), width = 2f),
                    digit(9, bangla),
                    Key(KeyCode.SPACE, label = "␣", width = 2f, labelSize = LabelSize.MEDIUM),
                    enter,
                ),
            ),
        )
    }
}
