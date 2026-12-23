package com.barta.keyboard.panel

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import com.barta.keyboard.R
import com.barta.keyboard.keyboard.KeyboardTheme

/**
 * Text-edit pad, laid out like Ridmik's, plus Undo, Redo, Cut and Delete all:
 *
 *   ←  ↑       →  Select all  Undo
 *   ←  Select  →  Copy        Redo
 *   ←  ↓       →  Paste       Cut
 *   |<  >|  Delete all  ⌫ ⌫
 */
@SuppressLint("ViewConstructor")
class EditPadView(
    context: Context,
    private val theme: KeyboardTheme,
    private val actions: PanelActions,
) : ViewGroup(context) {

    private class Cell(val col: Int, val row: Int, val colSpan: Int = 1, val rowSpan: Int = 1)

    private val cols = 5
    private val rows = 4
    private val gap = PanelUi.dp(context, 6f)
    private val radius = PanelUi.dp(context, 8f).toFloat()

    private var selecting = false
    private lateinit var selectButton: TextView

    init {
        setBackgroundColor(theme.background)
        val pad = PanelUi.dp(context, 4f)
        setPadding(pad, pad, pad, pad)

        add(iconButton(R.drawable.ic_chevron_left, R.string.edit_left, repeat = true) { move(KeyEvent.KEYCODE_DPAD_LEFT) }, Cell(0, 0, rowSpan = 3))
        add(iconButton(R.drawable.ic_arrow_up, R.string.edit_up, repeat = true) { move(KeyEvent.KEYCODE_DPAD_UP) }, Cell(1, 0))
        selectButton = textButton(R.string.edit_select) { toggleSelect() }
        add(selectButton, Cell(1, 1))
        add(iconButton(R.drawable.ic_arrow_down, R.string.edit_down, repeat = true) { move(KeyEvent.KEYCODE_DPAD_DOWN) }, Cell(1, 2))
        add(iconButton(R.drawable.ic_chevron_right, R.string.edit_right, repeat = true) { move(KeyEvent.KEYCODE_DPAD_RIGHT) }, Cell(2, 0, rowSpan = 3))

        add(textButton(R.string.edit_select_all) { actions.contextAction(android.R.id.selectAll) }, Cell(3, 0))
        add(textButton(R.string.edit_copy) { actions.contextAction(android.R.id.copy); endSelect() }, Cell(3, 1))
        add(textButton(R.string.edit_paste) { actions.contextAction(android.R.id.paste); endSelect() }, Cell(3, 2))
        add(textButton(R.string.edit_undo) { actions.undo() }, Cell(4, 0))
        add(textButton(R.string.edit_redo) { actions.redo() }, Cell(4, 1))
        add(textButton(R.string.edit_cut) { actions.contextAction(android.R.id.cut); endSelect() }, Cell(4, 2))

        add(iconButton(R.drawable.ic_line_start, R.string.edit_line_start) { move(KeyEvent.KEYCODE_MOVE_HOME) }, Cell(0, 3))
        add(iconButton(R.drawable.ic_line_end, R.string.edit_line_end) { move(KeyEvent.KEYCODE_MOVE_END) }, Cell(1, 3))
        add(textButton(R.string.edit_delete_all) { actions.deleteAll(); endSelect() }, Cell(2, 3, colSpan = 2))
        add(iconButton(R.drawable.ic_key_delete, R.string.edit_delete, repeat = true) { actions.deleteOne() }, Cell(4, 3))
    }

    private fun move(keyCode: Int) = actions.moveCursor(keyCode, selecting)

    private fun toggleSelect() {
        selecting = !selecting
        styleSelect()
    }

    private fun endSelect() {
        if (selecting) {
            selecting = false
            styleSelect()
        }
    }

    private fun styleSelect() {
        selectButton.background = buttonBackground(active = selecting)
        selectButton.setTextColor(if (selecting) theme.background else theme.label)
    }

    private fun add(view: View, cell: Cell) {
        view.tag = cell
        addView(view)
    }

    private fun buttonBackground(active: Boolean = false) =
        PanelUi.pressable(
            if (active) {
                PanelUi.rounded(theme.accent, radius)
            } else {
                PanelUi.rounded(theme.key, radius, PanelUi.dp(context, 1f), theme.popup)
            },
            theme,
        )

    private fun textButton(label: Int, onClick: () -> Unit) =
        TextView(context).apply {
            text = context.getString(label)
            gravity = Gravity.CENTER
            textSize = 14f
            setTextColor(theme.label)
            background = buttonBackground()
            setOnClickListener {
                actions.keyFeedback(it)
                onClick()
            }
        }

    private fun iconButton(icon: Int, description: Int, repeat: Boolean = false, onClick: () -> Unit) =
        ImageView(context).apply {
            setImageDrawable(PanelUi.icon(context, icon, theme.label))
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = context.getString(description)
            background = buttonBackground()
            if (repeat) {
                PanelUi.repeatOnHold(this) {
                    actions.keyFeedback(this)
                    onClick()
                }
            } else {
                setOnClickListener {
                    actions.keyFeedback(it)
                    onClick()
                }
            }
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val cw = (w - paddingLeft - paddingRight).toFloat() / cols
        val ch = (h - paddingTop - paddingBottom).toFloat() / rows
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            val c = v.tag as Cell
            v.measure(
                MeasureSpec.makeMeasureSpec((cw * c.colSpan - gap).toInt().coerceAtLeast(0), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec((ch * c.rowSpan - gap).toInt().coerceAtLeast(0), MeasureSpec.EXACTLY),
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val cw = (width - paddingLeft - paddingRight).toFloat() / cols
        val ch = (height - paddingTop - paddingBottom).toFloat() / rows
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            val c = v.tag as Cell
            val left = (paddingLeft + c.col * cw + gap / 2f).toInt()
            val top = (paddingTop + c.row * ch + gap / 2f).toInt()
            v.layout(left, top, left + v.measuredWidth, top + v.measuredHeight)
        }
    }
}
