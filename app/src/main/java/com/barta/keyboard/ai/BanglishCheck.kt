package com.barta.keyboard.ai

import java.text.Normalizer

/** Is a reply really Banglish (Bangla words in English letters)? If not, the AI is asked once more. */
object BanglishCheck {

    private val BANGLA = Regex("[\u0980-\u09FF]")
    private val WORD = Regex("[a-z']+")

    /**
     * Common English words that are not also common Banglish spellings ("to", "or", "are", "he"
     * and "ta" are Bangla words too), nor words Bangla chat often borrows ("please", "sorry").
     */
    private val ENGLISH = setOf(
        "the", "is", "am", "i", "i'm", "it's", "i'll", "don't", "you", "your", "we", "our", "my", "me", "they", "them",
        "their", "it", "this", "that", "with", "was", "were", "have", "has", "had", "will", "would", "can", "could",
        "should", "been", "be", "not", "from", "at", "on", "in", "of", "for", "and", "but", "if", "when", "what", "how",
        "know", "there", "about", "after", "before", "because", "please", "let", "see",
    )

    fun looksBanglish(text: String): Boolean {
        if (BANGLA.containsMatchIn(text) || VietnameseCheck.looksVietnamese(text)) return false
        val words = WORD.findAll(text.lowercase()).map { it.value }.toList()
        return words.size < 3 || words.count { it in ENGLISH } < words.size * ENGLISH_SHARE
    }

    /**
     * True when the user wanted Banglish and got something else. [heard] is the transcript, or
     * null when only the AI heard the voice: then its own word for the language counts. [mode] is
     * null for a reply or a changed text, which follow the other text's language.
     */
    fun missed(mode: VoiceMode?, reply: AiResult, heard: String?): Boolean {
        val said = reply.language.lowercase()
        val wanted = "banglish" in said ||
            (mode == VoiceMode.BANGLISH && if (heard == null) "bangla" in said || "bengali" in said else !namesOtherLanguage(heard))
        return wanted && reply.message.isNotBlank() && !looksBanglish(reply.message)
    }

    /** True when one of a message and the reply to it is in Bangla script and the other is not. */
    fun otherScript(received: String, reply: String) = BANGLA.containsMatchIn(received) != BANGLA.containsMatchIn(reply)

    /** The user may have asked for another language in this message ("ইংলিশে লেখো"). */
    fun namesOtherLanguage(heard: String) =
        OTHER.containsMatchIn(Normalizer.normalize(heard, Normalizer.Form.NFC))

    private val OTHER = Regex(
        Normalizer.normalize("ইংলিশ|ইংরেজি|বাংলায়|বাংলাতে|ভিয়েতনাম|english|vietnam|banglay|in bangla", Normalizer.Form.NFC),
        RegexOption.IGNORE_CASE,
    )

    private const val ENGLISH_SHARE = 0.25
}
