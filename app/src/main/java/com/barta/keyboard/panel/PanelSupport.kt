package com.barta.keyboard.panel

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import com.barta.keyboard.keyboard.KeyboardTheme

/** What the panels (text-edit pad, clipboard, emoji) may ask the keyboard service to do. */
interface PanelActions {
    /** Inserts text (an emoji or a clipboard item) so Undo can take it back. */
    fun insertText(text: String)
    /** Inserts dictated or AI text, with a space before it when it would touch the previous word. */
    fun insertDictation(text: String)
    /** Puts [text] on the clipboard (and so in Barta's clipboard list). */
    fun copyText(text: String)
    fun deleteOne()
    fun keyFeedback(view: View)
    fun closePanel()

    // Text-edit pad
    fun moveCursor(keyCode: Int, select: Boolean)
    fun contextAction(id: Int)
    fun undo()
    fun redo()
    fun deleteAll()

    // Emoji
    fun startEmojiSearch()

    // Suggestions
    fun pickSuggestion(word: String)
    /** Long-press → Remove (spec D9): never suggest [word] again. */
    fun removeSuggestion(word: String)

    // Voice and AI
    /** Changes whenever the keyboard moves to another text box; results for an old one are dropped. */
    fun fieldToken(): Int
    fun openSettings()
    /** The text the ✨ button works on: the selection, or the text before the cursor. */
    fun aiSource(): AiSource?
    /** The text a spoken change is for: the selection, or everything in the text box. */
    fun editSource(): AiSource?
    /** The text copied last, for a spoken reply to it; null when there is none or it is secret. */
    fun lastCopied(): String?
    /** Replaces [source] with [text]; false when the field changed meanwhile. */
    fun replaceAiSource(source: AiSource, text: String): Boolean
}

/** Text taken from the field for the AI. Its last [after] characters are behind the cursor. */
class AiSource(val text: String, val isSelection: Boolean, val token: Int, val after: Int = 0) {
    /** A [reply] for a text with single line breaks only (a list, an address) keeps them single. */
    fun sameBreaks(reply: String) = if ('\n' in text && "\n\n" !in text) reply.replace("\n\n", "\n") else reply
}

/**
 * Lays out the keys (child 0) at their natural height and every other child (the open panel)
 * at exactly the same size, so opening a panel does not change the keyboard height. Only a panel
 * that needs more ([minPanelHeight]: voice and AI over a low keyboard) makes it grow.
 */
class KeyAreaLayout(context: Context) : FrameLayout(context) {
    var minPanelHeight = 0

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val keys = getChildAt(0)
        measureChild(keys, widthMeasureSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = if (childCount > 1) maxOf(keys.measuredHeight, minPanelHeight) else keys.measuredHeight
        for (i in 1 until childCount) {
            getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY),
            )
        }
        setMeasuredDimension(w, h)
    }
}

/** Small drawing helpers shared by the panels. */
object PanelUi {
    fun dp(context: Context, v: Float): Int = (v * context.resources.displayMetrics.density).toInt()

    fun rounded(fill: Int, radiusPx: Float, strokePx: Int = 0, stroke: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = radiusPx
            setColor(fill)
            if (strokePx > 0) setStroke(strokePx, stroke)
        }

    /** Background with a press ripple, for buttons and cards. */
    fun pressable(base: Drawable, theme: KeyboardTheme): Drawable =
        RippleDrawable(ColorStateList.valueOf(theme.keyPressed), base, base)

    fun icon(context: Context, res: Int, tint: Int): Drawable? =
        ContextCompat.getDrawable(context, res)?.mutate()?.apply { setTint(tint) }

    /**
     * Makes [view] fire [action] on press and keep firing while held (arrows, delete),
     * like the delete key.
     */
    @SuppressLint("ClickableViewAccessibility")
    fun repeatOnHold(view: View, action: () -> Unit) {
        val handler = Handler(Looper.getMainLooper())
        val repeat = object : Runnable {
            override fun run() {
                action()
                handler.postDelayed(this, 50L)
            }
        }
        view.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    action()
                    handler.postDelayed(repeat, 400L)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    handler.removeCallbacks(repeat)
                }
            }
            true
        }
    }
}
