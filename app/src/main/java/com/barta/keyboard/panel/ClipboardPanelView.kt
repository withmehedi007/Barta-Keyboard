package com.barta.keyboard.panel

import android.annotation.SuppressLint
import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.barta.keyboard.R
import com.barta.keyboard.clipboard.Clip
import com.barta.keyboard.clipboard.ClipboardHistory
import com.barta.keyboard.keyboard.KeyboardTheme

/**
 * Clipboard history: "Recent" header with a "Manage" button, then two columns of cards.
 * Tap a card to paste it; the pin keeps it. In Manage mode each card gets a delete button and
 * the header offers "Clear unpinned".
 */
@SuppressLint("ViewConstructor")
class ClipboardPanelView(
    context: Context,
    private val theme: KeyboardTheme,
    private val history: ClipboardHistory,
    private val keepMs: () -> Long,
    private val actions: PanelActions,
) : LinearLayout(context) {

    private val leftColumn = column()
    private val rightColumn = column()
    private val manageButton: TextView
    private val clearButton: TextView
    private val emptyText: TextView
    private var managing = false
    private val listener = { refresh() }

    init {
        orientation = VERTICAL
        setBackgroundColor(theme.background)

        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        header.addView(label(R.string.clip_recent, theme.label), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        clearButton = label(R.string.clip_clear_unpinned, theme.accent).apply {
            visibility = GONE
            setPadding(dp(8), dp(4), dp(12), dp(4))
            setOnClickListener {
                actions.keyFeedback(it)
                history.clearUnpinned()
            }
        }
        header.addView(clearButton)
        manageButton = label(R.string.clip_manage, theme.label).apply {
            setPadding(dp(8), dp(4), 0, dp(4))
            setOnClickListener {
                actions.keyFeedback(it)
                managing = !managing
                refresh()
            }
        }
        header.addView(manageButton)
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        val frame = FrameLayout(context)
        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val columns = LinearLayout(context).apply {
            orientation = HORIZONTAL
            setPadding(dp(6), 0, dp(6), dp(6))
        }
        columns.addView(leftColumn, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        columns.addView(rightColumn, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        scroll.addView(columns)
        frame.addView(scroll, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        emptyText = label(R.string.clip_empty, theme.hint).apply { gravity = Gravity.CENTER }
        frame.addView(emptyText, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(frame, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        history.addListener(listener)
        refresh()
    }

    override fun onDetachedFromWindow() {
        history.removeListener(listener)
        super.onDetachedFromWindow()
    }

    fun refresh() {
        val clips = history.items(keepMs())
        leftColumn.removeAllViews()
        rightColumn.removeAllViews()
        clips.forEachIndexed { i, clip ->
            (if (i % 2 == 0) leftColumn else rightColumn).addView(card(clip))
        }
        emptyText.visibility = if (clips.isEmpty()) VISIBLE else GONE
        manageButton.setText(if (managing) R.string.clip_done else R.string.clip_manage)
        clearButton.visibility = if (managing) VISIBLE else GONE
    }

    private fun card(clip: Clip): View {
        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(10))
            background = PanelUi.pressable(PanelUi.rounded(theme.popup, dp(10).toFloat()), theme)
            setOnClickListener {
                actions.keyFeedback(it)
                actions.insertText(clip.text)
            }
        }
        val top = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val pin = ImageView(context).apply {
            setImageDrawable(PanelUi.icon(context, R.drawable.ic_pin, if (clip.pinned) theme.background else theme.label))
            background = PanelUi.rounded(if (clip.pinned) theme.accent else theme.popupSelected, dp(14).toFloat())
            setPadding(dp(5), dp(5), dp(5), dp(5))
            contentDescription = context.getString(R.string.clip_pin)
            setOnClickListener {
                actions.keyFeedback(it)
                history.setPinned(clip.id, !clip.pinned)
            }
        }
        top.addView(pin, LayoutParams(dp(28), dp(28)))
        top.addView(View(context), LayoutParams(0, 1, 1f))
        if (managing) {
            val delete = ImageView(context).apply {
                setImageDrawable(PanelUi.icon(context, R.drawable.ic_close, theme.label))
                background = PanelUi.rounded(theme.popupSelected, dp(14).toFloat())
                setPadding(dp(5), dp(5), dp(5), dp(5))
                contentDescription = context.getString(R.string.clip_delete)
                setOnClickListener {
                    actions.keyFeedback(it)
                    history.delete(clip.id)
                }
            }
            top.addView(delete, LayoutParams(dp(28), dp(28)))
        }
        card.addView(top)
        val body = TextView(context).apply {
            text = if (clip.sensitive) "••••••••" else clip.text
            setTextColor(theme.label)
            textSize = 15f
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(4), dp(8), dp(4), 0)
        }
        card.addView(body)
        card.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(4), dp(4), dp(4), dp(4))
        }
        return card
    }

    private fun column() = LinearLayout(context).apply { orientation = VERTICAL }

    private fun label(res: Int, color: Int) =
        TextView(context).apply {
            setText(res)
            setTextColor(color)
            textSize = 15f
        }

    private fun dp(v: Int) = PanelUi.dp(context, v.toFloat())
}
