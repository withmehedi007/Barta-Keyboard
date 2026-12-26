package com.barta.keyboard.ai

/**
 * Shows the user what a Vietnamese client will read: a separate, literal Vietnamese → English
 * translation by the AI, of the Vietnamese text only. Since v0.7.17 also for a reply in any other
 * language the user does not write in. (Google Cloud Translation was dropped: it
 * needs a paid account.) Blocking: call off the main thread.
 */
object VietnameseCheck {

    /** Letters only Vietnamese uses (ă ơ ư đ and the stacked tone marks). */
    val VI_LETTERS = Regex("[ăơưđĂƠƯĐạảấầẩẫậắằẳẵặẹẻẽếềểễệỉịọỏốồổỗộớờởỡợụủứừửữựỳỵỷỹ]")

    fun looksVietnamese(text: String) = VI_LETTERS.containsMatchIn(text)

    /** The language of [reply] when it is none of the user's own (Bangla, Banglish, English), else null. */
    fun otherLanguage(reply: AiResult): String? {
        if (looksVietnamese(reply.message)) return VIETNAMESE
        val said = reply.language.trim()
        return said.takeIf { it.isNotEmpty() && OWN.none { own -> own in it.lowercase() } }
    }

    const val VIETNAMESE = "Vietnamese"
    private val OWN = listOf("bangl", "bengal", "বাংলা", "english")

    fun toEnglish(provider: AiProvider, text: String, language: String = VIETNAMESE): Result<String> = runCatching {
        provider.fromText(AiPrompts.checkSystem(language), AiPrompts.check(text)).message
            .ifBlank { throw AiException("The AI gave an empty translation.") }
    }
}
