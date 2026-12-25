package com.barta.keyboard.panel

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.barta.keyboard.R
import com.barta.keyboard.keyboard.KeyboardTheme

/** Small building blocks shared by the voice and ✨ panels. */
internal class AiUi(private val context: Context, private val theme: KeyboardTheme, private val actions: PanelActions) {

    fun dp(v: Int) = PanelUi.dp(context, v.toFloat())

    fun text(value: CharSequence = "", size: Float = 15f, color: Int = theme.label, bold: Boolean = false) =
        TextView(context).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    /** A rounded button; [primary] is filled with the accent colour. */
    fun button(label: CharSequence, primary: Boolean = false, onClick: () -> Unit) =
        TextView(context).apply {
            text = label
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(if (primary) theme.background else theme.label)
            if (primary) typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = PanelUi.pressable(
                if (primary) {
                    PanelUi.rounded(theme.accent, dp(18).toFloat())
                } else {
                    PanelUi.rounded(theme.key, dp(18).toFloat(), dp(1), theme.popup)
                },
                theme,
            )
            setOnClickListener {
                actions.keyFeedback(it)
                onClick()
            }
        }

    /** A chip that shows whether it is selected. */
    fun chip(label: CharSequence, onClick: () -> Unit) =
        TextView(context).apply {
            text = label
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(5), dp(12), dp(5))
            setOnClickListener {
                actions.keyFeedback(it)
                onClick()
            }
        }

    fun styleChip(chip: TextView, selected: Boolean) {
        chip.setTextColor(if (selected) theme.background else theme.label)
        chip.background = if (selected) {
            PanelUi.rounded(theme.accent, dp(14).toFloat())
        } else {
            PanelUi.rounded(theme.key, dp(14).toFloat(), dp(1), theme.popup)
        }
    }

    fun row(gravity: Int = Gravity.CENTER) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        this.gravity = gravity
    }

    fun gapH(v: Int) = View(context).apply { layoutParams = LinearLayout.LayoutParams(dp(v), 1) }

    /**
     * The preview: the main text on top and, under a line, the check text (English back-translation
     * of Vietnamese, or the Bangla meaning of a voice message). [copy]: a Copy button beside each.
     */
    fun preview(main: String, checkTitle: String, check: String, checkColor: Int = theme.hint, copy: Boolean = false): View {
        fun LinearLayout.addPart(view: View, text: String) {
            if (!copy) return addView(view)
            val row = row(Gravity.TOP)
            row.addView(view, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(copyButton(text), LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginStart = dp(10) })
            addView(row)
        }
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = PanelUi.rounded(theme.key, dp(10).toFloat())
        }
        box.addPart(text(main, 16f).apply { setTextIsSelectable(false) }, main)
        box.addView(View(context).apply { setBackgroundColor(theme.popup) }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)).apply {
            topMargin = dp(10)
            bottomMargin = dp(8)
        })
        val below = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(checkTitle, 12f, theme.accent, bold = true))
            addView(text(check, 15f, checkColor))
        }
        box.addPart(below, check)
        return ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(box)
        }
    }

    private fun copyButton(text: String) = ImageView(context).apply {
        setImageDrawable(PanelUi.icon(context, R.drawable.ic_copy, theme.label))
        background = PanelUi.pressable(PanelUi.rounded(theme.popupSelected, dp(18).toFloat()), theme)
        setPadding(dp(9), dp(9), dp(9), dp(9))
        contentDescription = context.getString(R.string.edit_copy)
        setOnClickListener {
            actions.keyFeedback(it)
            actions.copyText(text)
        }
    }

    fun closeLabel() = context.getString(R.string.ai_close)
}
