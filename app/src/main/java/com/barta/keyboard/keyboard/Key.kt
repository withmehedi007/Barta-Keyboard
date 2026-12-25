package com.barta.keyboard.keyboard

/** What a key does. Text keys are [CHAR]; everything else is handled by the service. */
enum class KeyCode {
    CHAR,
    SHIFT,
    DELETE,
    ENTER,
    SPACE,
    TAB,
    EMOJI,
    TO_ALPHA,
    TO_SYMBOLS,
    TO_SYMBOLS_2,
    /** Numpad: switch its digit grid between Bangla and English digits. */
    NUMPAD_DIGITS,
    /** Empty gap (for example the half-key indent of the a-row). Not drawn, not touchable. */
    SPACER,
}

enum class KeyIcon { SHIFT, CAPS, DELETE, ENTER, SEARCH, SEND, EMOJI, TAB }

enum class LabelSize { LARGE, MEDIUM, SMALL }

/**
 * One key. Immutable: layouts are rebuilt whenever the page, language or settings change.
 *
 * @param label text drawn on the key (lower-case form for letters).
 * @param output text committed on tap. Defaults to [label].
 * @param shiftLabel text drawn and committed while shift is on. When null and [shiftable] is
 *   true the upper-case form of [output] is used. Bangla (phase 2) sets this to the Probhat
 *   shift character.
 * @param hint small character drawn in the top-right corner; also the first long-press choice.
 * @param shiftHint the corner hint while shift is on. Defaults to [hint]; Probhat keys show their
 *   own extra character here (ঞ, ৎ, ্য) or nothing.
 * @param popup extra long-press choices after [hint]. Not drawn on the key.
 * @param width width in key units; a full row is 10 units.
 * @param longAction a text action (android.R.id.cut / copy / paste) done on long-press instead
 *   of opening a popup. English x, c and v use it.
 */
class Key(
    val code: KeyCode,
    val label: String = "",
    val output: String = label,
    val shiftLabel: String? = null,
    val shiftable: Boolean = false,
    val hint: String? = null,
    val shiftHint: String? = hint,
    val popup: List<String> = emptyList(),
    val width: Float = 1f,
    val icon: KeyIcon? = null,
    val labelSize: LabelSize = LabelSize.LARGE,
    val longAction: Int = 0,
) {
    val isSpacer: Boolean get() = code == KeyCode.SPACER

    /** Corner hint for the current shift state. */
    fun hintFor(shifted: Boolean): String? = if (shifted) shiftHint else hint

    /** Long-press choices: the corner hint first, then the extra ones the key does not type by itself. */
    fun longPressChoices(shifted: Boolean): List<String> =
        buildList {
            hintFor(shifted)?.let { add(it) }
            popup.forEach { if (it !in this && it != outputText(shifted)) add(it) }
        }

    /** Label shown for the current shift state. */
    fun displayLabel(shifted: Boolean): String =
        when {
            !shifted -> label
            shiftLabel != null -> shiftLabel
            shiftable -> label.uppercase()
            else -> label
        }

    /** Text committed for the current shift state. */
    fun outputText(shifted: Boolean): String =
        when {
            !shifted -> output
            shiftLabel != null -> shiftLabel
            shiftable -> output.uppercase()
            else -> output
        }

    /** A long-press choice adjusted for shift (é becomes É on a shifted letter key). */
    fun choiceText(choice: String, shifted: Boolean): String =
        if (shifted && shiftable && shiftLabel == null) choice.uppercase() else choice

    /** The same key with other extra long-press choices. */
    fun withPopup(popup: List<String>) =
        Key(code, label, output, shiftLabel, shiftable, hint, shiftHint, popup, width, icon, labelSize, longAction)

    companion object {
        fun spacer(width: Float) = Key(KeyCode.SPACER, width = width)
    }
}

/**
 * Text for drawing only. A lone combining mark (ঃ, and in phase 2 the Bangla vowel signs া ি ু …)
 * is drawn on a no-break space, so the font does not add a dotted circle around it.
 * Reph (র্ before a letter) gets the no-break space too, so it is drawn as the stroke above a letter.
 * The committed text is never changed.
 */
fun drawableText(text: String): String {
    if (text.isEmpty()) return text
    if (text == REPH) return "\u00A0" + text
    return when (Character.getType(text.codePointAt(0))) {
        Character.NON_SPACING_MARK.toInt(),
        Character.COMBINING_SPACING_MARK.toInt(),
        Character.ENCLOSING_MARK.toInt(),
        -> " " + text
        else -> text
    }
}

/** র + hasanta: becomes reph on the letter typed next. */
const val REPH = "র্"

/** A row of keys. [heightFactor] scales the standard row height (the number row is shorter). */
class KeyRow(val keys: List<Key>, val heightFactor: Float = 1f)

/** Which page of the current language is shown. */
enum class KeyboardPage { ALPHA, SYMBOLS, SYMBOLS_2, NUMPAD }

class KeyboardLayout(val page: KeyboardPage, val rows: List<KeyRow>)
