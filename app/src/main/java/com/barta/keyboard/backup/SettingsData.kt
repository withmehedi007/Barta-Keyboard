package com.barta.keyboard.backup

import android.content.Context
import android.content.SharedPreferences
import com.barta.keyboard.ai.AiProviderId
import com.barta.keyboard.ai.AiSettings
import com.barta.keyboard.ai.VoiceEngine
import com.barta.keyboard.settings.BanglaTyping
import com.barta.keyboard.settings.ClipKeep
import com.barta.keyboard.settings.FeedbackMode
import com.barta.keyboard.settings.KeyboardSettings as K

/**
 * The settings that go into a backup, as text by name ("kb.long_press_ms" → "230"). A setting
 * that was never changed is not in the map. Left out on purpose: the keyboard language in use,
 * Log taps and the last voice mode, which belong to one phone.
 */
object SettingsData {

    private sealed interface Kind
    private object Bool : Kind
    private class Number(val range: IntRange) : Kind
    private class Choice(val names: List<String>) : Kind
    private object Text : Kind

    private inline fun <reified E : Enum<E>> choice() = Choice(enumValues<E>().map { it.name })

    private val keyboard: Map<String, Kind> = mapOf(
        K.NUMBER_ROW to Bool,
        K.LARGE_NUMBER_ROW to Bool,
        K.HIDE_HINTS to Bool,
        K.HEIGHT_PORTRAIT to Number(50..130),
        K.HEIGHT_LANDSCAPE to Number(50..130),
        K.LETTER_SIZE to Number(80..130),
        K.ALWAYS_SHOW_ENTER to Bool,
        K.LONG_PRESS_MS to Number(100..700),
        K.DELETE_SPEED to Number(K.DELETE_SPEEDS),
        K.DELETE_SPEED_UP to Number(K.DELETE_SPEEDS),
        K.DELETE_SPEED_TOP to Number(K.DELETE_SPEEDS),
        K.DELETE_STEP_LENGTH to Number(K.DELETE_STEP_LENGTHS),
        K.KEY_POPUP to Bool,
        K.POPUP_DISMISS_MS to Number(0..500),
        K.POPUP_ANIM_MS to Number(0..300),
        K.SPACE_CURSOR_DELAY_MS to Number(300..2000),
        K.SPACE_CURSOR_SPEED to Number(50..300),
        K.VIBRATION to choice<FeedbackMode>(),
        K.SOUND to choice<FeedbackMode>(),
        K.BANGLA_TYPING to choice<BanglaTyping>(),
        K.PHONETIC_FIX to Bool,
        K.CLIPBOARD_KEEP to choice<ClipKeep>(),
        K.SHOW_SUGGESTIONS to Bool,
        K.PERSONALIZED_SUGGESTIONS to Bool,
        K.NEXT_WORD_SUGGESTIONS to Bool,
        K.PAUSE_LEARNING to Bool,
    )

    private val ai: Map<String, Kind> = mapOf(
        AiSettings.K_PROVIDER to choice<AiProviderId>(),
        AiSettings.K_VOICE_ENGINE to choice<VoiceEngine>(),
        AiSettings.K_MODEL to Text,
        AiSettings.K_FALLBACK to Text,
        AiSettings.K_STYLE to Text,
        AiSettings.K_EXAMPLES to Text,
    )

    val names: Set<String> = keyboard.keys.map { "kb.$it" }.toSet() + ai.keys.map { "ai.$it" }

    private fun parts(context: Context) = listOf(
        Triple("kb.", K.prefs(context), keyboard),
        Triple("ai.", AiSettings.prefs(context), ai),
    )

    fun read(context: Context): Map<String, String> = buildMap {
        for ((prefix, prefs, kinds) in parts(context)) {
            val all = prefs.all
            for (name in kinds.keys) all[name]?.let { put(prefix + name, it.toString()) }
        }
    }

    /** Sets every setting to its value in [values], or back to the default when it is not there. */
    fun write(context: Context, values: Map<String, String>) {
        for ((prefix, prefs, kinds) in parts(context)) {
            val before = prefs.all
            val edit = prefs.edit()
            var changed = false
            for ((name, kind) in kinds) {
                val value = values[prefix + name]
                if (value == before[name]?.toString()) continue
                if (value == null) edit.remove(name) else if (!edit.put(name, kind, value)) continue
                changed = true
            }
            if (changed) edit.apply()
        }
    }

    /** False when [value] does not fit: the setting stays as it is. */
    private fun SharedPreferences.Editor.put(name: String, kind: Kind, value: String): Boolean {
        when (kind) {
            Bool -> putBoolean(name, value.toBooleanStrictOrNull() ?: return false)
            is Number -> putInt(name, value.toIntOrNull()?.takeIf { it in kind.range } ?: return false)
            is Choice -> putString(name, value.takeIf { it in kind.names } ?: return false)
            Text -> putString(name, value)
        }
        return true
    }
}

/**
 * Joins the settings of this phone and the file. [base] is what both had after the last sync, so
 * it shows who changed what: a setting not changed on this phone takes the file's value.
 */
object SettingsMerge {

    fun merge(names: Set<String>, phone: Map<String, String>, file: Map<String, String>, base: Map<String, String>): Map<String, String> =
        // Names this version does not know (from a newer Barta) are passed on untouched.
        file.filterKeys { it !in names } + pick(names) { if (phone[it] == base[it]) file[it] else phone[it] }

    /** Without a [base][merge] one side is taken whole: a setting missing in [winner] has its default there. */
    fun whole(names: Set<String>, winner: Map<String, String>, file: Map<String, String>): Map<String, String> =
        file.filterKeys { it !in names } + pick(names) { winner[it] }

    private fun pick(names: Set<String>, value: (String) -> String?): Map<String, String> =
        buildMap { for (n in names) value(n)?.let { put(n, it) } }
}
