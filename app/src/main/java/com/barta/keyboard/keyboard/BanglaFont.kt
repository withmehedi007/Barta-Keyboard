package com.barta.keyboard.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.text.TextRunShaper
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.content.res.ResourcesCompat
import com.barta.keyboard.R

/**
 * The font for Bangla text on the keys, popups and suggestions: Kalpurush (SIL Open Font
 * License, by Tanbin Islam Siyam / OmicronLab, `res/font/kalpurush.ttf`). Its strokes go from thick
 * to thin like Ridmik's Bangla keys, so it reads smoother than the phone's Noto Sans Bengali.
 * Latin text keeps the system font (Kalpurush's Latin letters are a serif face).
 */
object BanglaFont {
    /** Kalpurush draws a little larger than Noto Sans Bengali at the same size. */
    const val SCALE = 0.92f

    @Volatile private var cached: Typeface? = null

    fun typeface(context: Context): Typeface =
        cached ?: (runCatching { ResourcesCompat.getFont(context.applicationContext, R.font.kalpurush) }.getOrNull()
            ?: Typeface.DEFAULT).also { cached = it }

    fun isBangla(text: CharSequence): Boolean = text.any { it in 'ঀ'..'৿' }

    /**
     * Draws [text] like Canvas.drawText (x follows the paint's alignment). A lone vowel sign or
     * other mark comes in from [drawableText] on a no-break space. Kalpurush has no no-break space,
     * so the phone would draw a dotted circle under the mark. Here the mark is shaped on
     * Kalpurush's own dotted circle (U+25CC) as its base, and every glyph except that circle is
     * drawn, so the mark sits where it would next to a letter. Android 12+ only; older phones
     * draw the mark in the system font, which shows no circle. Reph is the one mark typed before
     * its letter, so its base comes after it.
     */
    fun drawText(canvas: Canvas, text: String, x: Float, y: Float, paint: Paint) {
        if (text.length < 2 || text[0] != '\u00A0' || cached == null || !isBangla(text)) {
            canvas.drawText(text, x, y, paint)
            return
        }
        val mark = text.substring(1)
        fun on(base: String) = if (mark == REPH) mark + base else base + mark
        if (Build.VERSION.SDK_INT < 31) {
            val face = paint.typeface
            paint.typeface = Typeface.DEFAULT
            canvas.drawText(on("\u00A0"), x, y, paint)
            paint.typeface = face
            return
        }
        val shaped = on("\u25CC")
        val width = paint.measureText(shaped)
        val left = when (paint.textAlign) {
            Paint.Align.CENTER -> x - width / 2f
            Paint.Align.RIGHT -> x - width
            else -> x
        }
        drawWithoutCircle(canvas, shaped, left, y, paint)
    }

    @RequiresApi(31)
    private fun drawWithoutCircle(canvas: Canvas, shaped: String, left: Float, y: Float, paint: Paint) {
        val circle = TextRunShaper.shapeTextRun("\u25CC", 0, 1, 0, 1, 0f, 0f, false, paint)
        val circleId = if (circle.glyphCount() > 0) circle.getGlyphId(0) else -1
        val run = TextRunShaper.shapeTextRun(shaped, 0, shaped.length, 0, shaped.length, left, y, false, paint)
        for (i in 0 until run.glyphCount()) {
            val id = run.getGlyphId(i)
            if (id == circleId) continue
            canvas.drawGlyphs(intArrayOf(id), 0, floatArrayOf(run.getGlyphX(i), run.getGlyphY(i)), 0, 1, run.getFont(i), paint)
        }
    }

    /**
     * Sets [paint]'s typeface for [text] (Kalpurush for Bangla, [latin] otherwise) and returns
     * the size factor to apply to its text size.
     */
    fun apply(context: Context, paint: Paint, text: CharSequence, latin: Typeface = Typeface.DEFAULT): Float =
        if (isBangla(text)) {
            paint.typeface = if (latin.isBold) Typeface.create(typeface(context), Typeface.BOLD) else typeface(context)
            SCALE
        } else {
            paint.typeface = latin
            1f
        }
}
