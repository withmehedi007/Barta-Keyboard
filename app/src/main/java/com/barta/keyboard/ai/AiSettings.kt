package com.barta.keyboard.ai

import android.content.Context
import android.content.SharedPreferences

/** The voice button's output language. */
enum class VoiceMode(val label: String, val language: String) {
    BN("বাংলা", "Bangla"),
    BANGLISH("BN", "Banglish"),
    EN("EN", "English"),
    VI("VI", "Vietnamese"),
}

/**
 * How voice typing turns speech into text.
 * - PHONE: the phone's own speech recognition writes the words, then the AI fixes the text (fast).
 * - AI_AUDIO: the whole recording goes to the AI (slower, often more accurate).
 */
enum class VoiceEngine { PHONE, AI_AUDIO }

/** Which AI service answers. Only Gemini for now; a new provider is a new class plus a value here. */
enum class AiProviderId(val label: String) { GEMINI("Gemini") }

/**
 * Voice and AI settings that are not secret (model names, style guide, last voice mode).
 * Keys are in [SecureStore], never here.
 */
class AiSettings private constructor(context: Context) {

    private val sp = prefs(context)

    var provider: AiProviderId
        get() = AiProviderId.entries.firstOrNull { it.name == sp.getString(K_PROVIDER, null) } ?: AiProviderId.GEMINI
        set(v) = sp.edit().putString(K_PROVIDER, v.name).apply()

    /** A saved old default counts as "not set", so it moves to the new default. */
    var model: String
        get() = (sp.getString(K_MODEL, null) ?: "").takeUnless { it == OLD_DEFAULT_MODEL }.orEmpty().ifBlank { DEFAULT_MODEL }
        set(v) = sp.edit().putString(K_MODEL, v.trim().removePrefix("models/")).apply()

    /** Asked too when the main model is slow or busy; more than one with commas, the first one first. */
    var fallbackModel: String
        get() = sp.getString(K_FALLBACK, null).takeUnless { it in OLD_DEFAULT_FALLBACKS } ?: DEFAULT_FALLBACK
        set(v) = sp.edit().putString(K_FALLBACK, v.trim().removePrefix("models/")).apply()

    var styleGuide: String
        get() = sp.getString(K_STYLE, null) ?: DEFAULT_STYLE
        set(v) = sp.edit().putString(K_STYLE, v).apply()

    var examples: String
        get() = sp.getString(K_EXAMPLES, "") ?: ""
        set(v) = sp.edit().putString(K_EXAMPLES, v).apply()

    /** Starts on বাংলা and remembers the last choice. */
    var voiceMode: VoiceMode
        get() = VoiceMode.entries.firstOrNull { it.name == sp.getString(K_VOICE_MODE, null) } ?: VoiceMode.BN
        set(v) = sp.edit().putString(K_VOICE_MODE, v.name).apply()

    /** Voice typing puts the words in as they were spoken, only with punctuation. Remembered like [voiceMode]. */
    var asSpoken: Boolean
        get() = sp.getBoolean(K_AS_SPOKEN, false)
        set(v) = sp.edit().putBoolean(K_AS_SPOKEN, v).apply()

    var voiceEngine: VoiceEngine
        get() = VoiceEngine.entries.firstOrNull { it.name == sp.getString(K_VOICE_ENGINE, null) } ?: VoiceEngine.PHONE
        set(v) = sp.edit().putString(K_VOICE_ENGINE, v.name).apply()

    companion object {
        const val K_VOICE_ENGINE = "voice_engine"
        private const val FILE = "barta_ai"
        const val K_PROVIDER = "provider"
        const val K_MODEL = "model"
        const val K_FALLBACK = "fallback_model"
        const val K_STYLE = "style_guide"
        const val K_EXAMPLES = "examples"
        private const val K_VOICE_MODE = "voice_mode"
        private const val K_AS_SPOKEN = "voice_as_spoken"

        /**
         * Gemini 3.5 Flash-Lite (changed 2026-12-19). With it set on the S25, voice and AI
         * answered in 2–3 s, about 10× faster than the old "gemini-flash-lite-latest" alias.
         */
        const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
        /**
         * Changed 2026-12-22, measured on the TECNO. Gemini 3.1 Flash-Lite: 1–3 s, and never "busy"
         * while 3.5 was (Google keeps it until May 2027; after that it is skipped). Gemini Helium
         * writes well in 2–6 s, but a free key gets only a few calls a day. Gemini 3.8 Flash before
         * them costs double from January 2027.
         */
        const val DEFAULT_FALLBACK = "gemini-3.1-flash-lite, gemini-helium"

        /** Earlier defaults, moved to the new ones when found saved. */
        private const val OLD_DEFAULT_MODEL = "gemini-flash-lite-latest"
        private val OLD_DEFAULT_FALLBACKS = setOf("gemini-flash-latest", "gemini-3.8-flash")

        /** The first text of the instructions setting; the user puts their own work and wishes there. */
        val DEFAULT_STYLE = """
            - Keep my own tone. For messages to clients or about work: calm, polite and professional.
            - Simple, clear wording.
            - Emojis only if I used them. No sign-off at the end (these are chat messages).
            - Start with "Hi <name>," only when I mention the client's name.
            - Never promise a guaranteed result or an exact time unless I said it.
        """.trimIndent()

        fun prefs(context: Context): SharedPreferences =
            context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

        @Volatile
        private var instance: AiSettings? = null

        fun get(context: Context): AiSettings =
            instance ?: synchronized(this) {
                instance ?: AiSettings(context).also { instance = it }
            }
    }
}
