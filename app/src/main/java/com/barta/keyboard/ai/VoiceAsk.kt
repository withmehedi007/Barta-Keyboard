package com.barta.keyboard.ai

/** What the user's spoken words are for. [tag]: its name in the timing log. */
sealed class VoiceAsk(val tag: String) {
    /** A message of the user's own, in the chosen language. */
    class Write(val mode: VoiceMode) : VoiceAsk(mode.name)

    /** What to answer to [received], a message the user got. The answer is in its language. */
    class Answer(val received: String) : VoiceAsk("REPLY")

    /** How to change [text], which is already in the text box. */
    class Change(val text: String) : VoiceAsk("EDIT")
}
