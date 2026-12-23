package com.barta.keyboard.keyboard

import android.content.Context
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.barta.keyboard.R

/**
 * Colours of the keyboard. Only the default dark navy theme exists in phase 1; phase 7 adds more
 * themes and a custom background image (add fields here, keep [navy] as the default).
 */
data class KeyboardTheme(
    val background: Int,
    val key: Int,
    val keyPressed: Int,
    val popup: Int,
    val popupSelected: Int,
    val label: Int,
    val hint: Int,
    val icon: Int,
    val accent: Int,
    /** Key preview colour: the key blended with this colour (spec A3); themes may change both. */
    val previewBlend: Int = 0xFF51607A.toInt(),
    val previewBlendRatio: Float = 0.30f,
) {
    /** The key preview and space-slide box colour. */
    val preview: Int = ColorUtils.blendARGB(key, previewBlend, previewBlendRatio)

    companion object {
        fun navy(context: Context): KeyboardTheme {
            fun c(id: Int) = ContextCompat.getColor(context, id)
            return KeyboardTheme(
                background = c(R.color.kb_background),
                key = c(R.color.kb_key),
                keyPressed = c(R.color.kb_key_pressed),
                popup = c(R.color.kb_popup),
                popupSelected = c(R.color.kb_popup_selected),
                label = c(R.color.kb_label),
                hint = c(R.color.kb_hint),
                icon = c(R.color.kb_icon),
                accent = c(R.color.kb_accent),
            )
        }
    }
}
