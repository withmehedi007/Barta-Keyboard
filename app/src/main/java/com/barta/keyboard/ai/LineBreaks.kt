package com.barta.keyboard.ai

/** A short message stays one paragraph, also when the AI split it (the rules alone do not always do it). */
object LineBreaks {

    /** [heard]: what the user said; when it asks for lines or paragraphs, the AI's own stay. */
    fun tidy(message: String, heard: String): String {
        val parts = message.split("\n\n")
        if (parts.size < 2 || parts.any { '\n' in it } || ASKED.containsMatchIn(heard)) return message
        return if (parts.sumOf(::sentences) <= SHORT) parts.joinToString(" ") { it.trim() } else message
    }

    private fun sentences(part: String) = part.split(END).count { it.isNotBlank() }

    private val END = Regex("[।.?!…]+(\\s|$)")
    private val ASKED = Regex("লাইন|প্যারা|\\blines?\\b|paragraph|\\bpara\\b", RegexOption.IGNORE_CASE)
    private const val SHORT = 4
}
