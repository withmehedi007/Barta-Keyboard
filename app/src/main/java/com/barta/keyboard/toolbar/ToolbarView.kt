package com.barta.keyboard.toolbar

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.barta.keyboard.R
import com.barta.keyboard.keyboard.BanglaFont
import com.barta.keyboard.keyboard.KeyboardTheme

/** The toolbar buttons, left to right. */
enum class ToolbarButton { TOGGLE, UNDO, REDO, EMOJI, CLIPBOARD, TEXT_EDIT, NUMPAD, AI, SETTINGS, MIC }

/**
 * The strip above the keys: toggle | undo | redo | emoji | clipboard | text-edit | 123 | AI ✨ | ⋮ | mic.
 * All are equally wide but ⋮, whose upright dots need less.
 *
 * The toggle hides the middle buttons (only the toggle and mic stay). Phase 5 shows the 3-slot
 * suggestion strip in [buttonArea] while typing, with the toggle and mic still visible. The strip
 * also gives the key preview and the long-press popup room above the number row.
 */
@SuppressLint("ViewConstructor")
class ToolbarView(
    context: Context,
    private val theme: KeyboardTheme,
    private val onButton: (ToolbarButton, View) -> Unit,
    /** A suggestion was tapped. */
    private val onSuggestion: (String, View) -> Unit,
    /** The ••• under the middle suggestion was tapped. */
    private val onMoreSuggestions: (View) -> Unit,
    /** "Remove" was tapped after a long-press on a suggestion (spec D9). */
    private val onRemoveSuggestion: (String) -> Unit,
) : FrameLayout(context) {

    /** The middle buttons; hidden by the toggle, and where phase 5 shows suggestions. */
    val buttonArea: LinearLayout
    private val buttons = mutableMapOf<ToolbarButton, View>()
    private val numpadLabel: TextView
    private var collapsed = false

    /** The 3-slot suggestion strip, shown in place of [buttonArea] while typing. */
    private val strip: LinearLayout
    private val slots = mutableListOf<TextView>()
    private val more: TextView
    private var suggestions: List<String> = emptyList()
    /** The word a long-press asked to remove, while Remove / Cancel show (spec D9). */
    private var removing: String? = null
    private val endRemoveRunnable = Runnable { endRemove() }
    /** The T button: a fixed T inside two arrows that turn on every tap (like Ridmik's). */
    private val toggleRing: ImageView

    init {
        setBackgroundColor(theme.background)
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        buttonArea = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        toggleRing = ImageView(context).apply {
            setImageDrawable(ContextCompat.getDrawable(context, R.drawable.ic_toolbar_toggle_ring)?.mutate()?.apply { setTint(theme.label) })
        }
        val toggle = FrameLayout(context).apply {
            setBackgroundResource(ripple())
            isClickable = true
            contentDescription = context.getString(R.string.toolbar_toggle)
            setOnClickListener { onButton(ToolbarButton.TOGGLE, it) }
            addView(toggleRing, LayoutParams(dp(TOGGLE_DP), dp(TOGGLE_DP), Gravity.CENTER))
            addView(ImageView(context).apply {
                setImageDrawable(ContextCompat.getDrawable(context, R.drawable.ic_toolbar_toggle_t)?.mutate()?.apply { setTint(theme.label) })
            }, LayoutParams(dp(TOGGLE_DP), dp(TOGGLE_DP), Gravity.CENTER))
        }
        row.addView(toggle, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        val middle = FrameLayout(context)
        middle.addView(buttonArea, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        strip = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = GONE
        }
        // Slot order: second best | best | third best (the best one sits in the middle).
        for (i in 0 until 3) {
            if (i > 0) strip.addView(View(context).apply { setBackgroundColor(theme.popup) }, LinearLayout.LayoutParams(dp(1), dp(20)))
            val slot = TextView(context).apply {
                gravity = Gravity.CENTER
                textSize = 16f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(theme.label)
                setBackgroundResource(ripple())
                setPadding(dp(4), 0, dp(4), 0)
                val index = i
                setOnClickListener { v -> onSlotTap(index, v) }
                setOnLongClickListener { v ->
                    val word = v.tag as? String
                    if (removing == null && word != null) {
                        v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                        askRemove(word)
                        true
                    } else {
                        false
                    }
                }
            }
            slots += slot
            if (i == 1) {
                val cell = FrameLayout(context)
                cell.addView(slot, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                strip.addView(cell, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1.2f))
            } else {
                strip.addView(slot, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            }
        }
        more = TextView(context).apply {
            text = "•••"
            textSize = 9f
            gravity = Gravity.CENTER
            setTextColor(theme.hint)
            contentDescription = context.getString(R.string.suggest_more)
            setOnClickListener { onMoreSuggestions(it) }
        }
        ((slots[1].parent) as FrameLayout).addView(more, LayoutParams(dp(36), dp(14), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        middle.addView(strip, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        row.addView(middle, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 7f + MORE_WEIGHT))
        row.addView(icon(ToolbarButton.MIC, R.drawable.ic_tb_mic, R.string.toolbar_mic), LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))

        addToArea(icon(ToolbarButton.UNDO, R.drawable.ic_tb_undo, R.string.edit_undo))
        addToArea(icon(ToolbarButton.REDO, R.drawable.ic_tb_redo, R.string.edit_redo))
        addToArea(icon(ToolbarButton.EMOJI, R.drawable.ic_tb_emoji, R.string.toolbar_emoji))
        addToArea(icon(ToolbarButton.CLIPBOARD, R.drawable.ic_tb_clipboard, R.string.toolbar_clipboard))
        addToArea(icon(ToolbarButton.TEXT_EDIT, R.drawable.ic_tb_text_edit, R.string.toolbar_text_edit))

        numpadLabel = TextView(context).apply {
            text = "123"
            textSize = 8f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(0, 0, 0, 0)
            contentDescription = context.getString(R.string.toolbar_numpad)
        }
        val numpad = FrameLayout(context).apply {
            setBackgroundResource(ripple())
            isClickable = true
            setOnClickListener { onButton(ToolbarButton.NUMPAD, it) }
            addView(numpadLabel, LayoutParams(dp(16), dp(16), Gravity.CENTER))
        }
        buttons[ToolbarButton.NUMPAD] = numpad
        addToArea(numpad)
        addToArea(icon(ToolbarButton.AI, R.drawable.ic_tb_ai, R.string.toolbar_ai))
        addToArea(icon(ToolbarButton.SETTINGS, R.drawable.ic_tb_more, R.string.toolbar_settings), MORE_WEIGHT)
        setActive(null)
    }

    /**
     * Highlights the button of the open page (emoji, clipboard, text-edit or numpad). Like Ridmik,
     * the icons are filled and soft grey; the mic is a darker grey and the AI icon keeps its green.
     */
    fun setActive(active: ToolbarButton?) {
        buttons.forEach { (b, v) ->
            val color = when {
                b == active -> theme.accent
                b == ToolbarButton.MIC -> ContextCompat.getColor(context, R.color.kb_toolbar_mic)
                else -> theme.label
            }
            when {
                b == ToolbarButton.AI -> Unit
                b == ToolbarButton.NUMPAD -> {
                    // A filled square with the digits cut out in the background colour.
                    numpadLabel.setTextColor(theme.background)
                    numpadLabel.background = GradientDrawable().apply {
                        cornerRadius = dp(4).toFloat()
                        setColor(color)
                    }
                }
                v is ImageButton -> v.drawable?.setTint(color)
            }
        }
    }

    /** A dot on the settings button: a new version of Barta is waiting there. */
    fun showUpdateDot(show: Boolean) {
        val button = buttons[ToolbarButton.SETTINGS] ?: return
        if (show == (button.foreground != null)) return
        button.foreground = if (!show) null else {
            val dot = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ContextCompat.getColor(context, R.color.settings_ok))
            }
            LayerDrawable(arrayOf(dot)).apply {
                setLayerSize(0, dp(7), dp(7))
                setLayerGravity(0, Gravity.CENTER)
                setLayerInset(0, dp(14), 0, 0, dp(16))
            }
        }
        button.contentDescription = context.getString(if (show) R.string.toolbar_settings_update else R.string.toolbar_settings)
    }

    /** The toggle: hide or show the middle buttons. */
    fun toggleCollapsed() {
        collapsed = !collapsed
        spinToggle()
        updateMiddle()
    }

    /** T pressed while suggestions show: back to the buttons. */
    fun showButtons() {
        collapsed = false
        suggestions = emptyList()
        spinToggle()
        updateMiddle()
    }

    /** The arrows turn half a circle; the T stays upright. */
    private fun spinToggle() {
        toggleRing.animate().cancel()
        val from = toggleRing.rotation % 360f
        toggleRing.rotation = from
        toggleRing.animate().rotation(from + 180f).setDuration(320L)
            .setInterpolator(DecelerateInterpolator(1.5f)).start()
    }

    private fun onSlotTap(index: Int, v: View) {
        val word = removing
        if (word == null) {
            (v.tag as? String)?.let { onSuggestion(it, v) }
            return
        }
        // While asking: slot 1 is Remove, slot 2 Cancel.
        v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
        if (index == 1) {
            removing = null
            removeCallbacks(endRemoveRunnable)
            onRemoveSuggestion(word)
        } else if (index == 2) {
            endRemove()
        }
    }

    /** Long-press on a suggestion: for up to 4 s the slots show the word, Remove and Cancel. */
    private fun askRemove(word: String) {
        removing = word
        val labels = listOf(word, context.getString(R.string.suggest_remove), context.getString(R.string.suggest_cancel))
        slots.forEachIndexed { i, slot ->
            slot.text = labels[i]
            slot.isClickable = i > 0
            val face = if (i == 0 && BanglaFont.isBangla(word)) BanglaFont.typeface(context) else null
            slot.setTypeface(face, if (i == 1) Typeface.BOLD else Typeface.NORMAL)
            slot.setTextColor(if (i == 0) theme.hint else theme.label)
        }
        more.visibility = GONE
        removeCallbacks(endRemoveRunnable)
        postDelayed(endRemoveRunnable, REMOVE_ASK_MS)
    }

    /** Cancel, the timeout or any key: the suggestions come back. */
    fun endRemove() {
        if (removing == null) return
        removing = null
        removeCallbacks(endRemoveRunnable)
        showSuggestions(suggestions)
    }

    /** Shows the strip with [list] (best first), or the buttons when it is empty. */
    fun showSuggestions(list: List<String>) {
        if (removing != null) {
            removing = null
            removeCallbacks(endRemoveRunnable)
        }
        suggestions = list
        val order = listOf(1, 0, 2) // best in the middle
        slots.forEachIndexed { i, slot ->
            val word = list.getOrNull(order[i])
            slot.text = word ?: ""
            slot.tag = word
            slot.isClickable = word != null
            slot.setTextColor(theme.label)
            // Bangla words in Kalpurush, like the keys; the best one (middle) is bold.
            val face = if (word != null && BanglaFont.isBangla(word)) BanglaFont.typeface(context) else null
            slot.setTypeface(face, if (i == 1) Typeface.BOLD else Typeface.NORMAL)
        }
        more.visibility = if (list.size > 3) VISIBLE else GONE
        updateMiddle()
    }

    val showingSuggestions: Boolean get() = suggestions.isNotEmpty()

    /**
     * Like Ridmik: the middle shows either the buttons or the 3-slot strip (empty when there is
     * nothing to suggest). The swap is instant; only the T's arrows move.
     */
    private fun updateMiddle() {
        val stripOn = suggestions.isNotEmpty() || collapsed
        strip.visibility = if (stripOn) VISIBLE else GONE
        buttonArea.visibility = if (stripOn) INVISIBLE else VISIBLE
    }

    private fun addToArea(v: View, weight: Float = 1f) {
        buttonArea.addView(v, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, weight))
    }

    private fun icon(button: ToolbarButton, res: Int, description: Int): ImageButton =
        ImageButton(context).apply {
            val image = ContextCompat.getDrawable(context, res)?.mutate()
            setImageDrawable(image?.let { LayerDrawable(arrayOf(it)).apply { setLayerSize(0, dp(ICON_DP), dp(ICON_DP)) } })
            setBackgroundResource(ripple())
            setPadding(0, 0, 0, 0)
            contentDescription = context.getString(description)
            setOnClickListener { onButton(button, it) }
            buttons[button] = this
        }

    private fun ripple(): Int {
        val outValue = TypedValue()
        context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, outValue, true)
        return outValue.resourceId
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        const val HEIGHT_DP = 44
        /** Ten buttons in a row: a little smaller than the 24 dp they are drawn at. */
        private const val ICON_DP = 22
        private const val TOGGLE_DP = 24
        private const val MORE_WEIGHT = 0.75f
        private const val REMOVE_ASK_MS = 4_000L
    }
}
