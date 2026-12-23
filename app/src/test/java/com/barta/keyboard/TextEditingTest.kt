package com.barta.keyboard

import com.barta.keyboard.ime.TextEditing
import org.junit.Assert.assertEquals
import org.junit.Test

class TextEditingTest {

    /** What is left after each step of a held ⌫, until nothing is left. */
    private fun steps(text: String) = generateSequence(text) { it.dropLast(TextEditing.wordToDelete(it)) }
        .drop(1).takeWhile { it.isNotEmpty() }.toList()

    @Test
    fun `whole words go and the space before them stays`() {
        assertEquals(listOf("আমি ভাত ", "আমি "), steps("আমি ভাত খাই"))
        assertEquals(listOf("see you  ", "see "), steps("see you  soon  "))
        assertEquals(listOf("Tôi đang "), steps("Tôi đang làm").take(1))
    }

    @Test
    fun `punctuation and emojis go with their word`() {
        assertEquals(listOf("কেমন "), steps("কেমন আছেন?"))
        assertEquals(listOf("ok "), steps("ok thanks😀👍🏽"))
    }

    @Test
    fun `a new line is a step of its own`() {
        assertEquals(listOf("one\n\n", "one\n", "one"), steps("one\n\ntwo"))
        assertEquals(listOf("one"), steps("one\n  "))
    }

    @Test
    fun `text cut inside an emoji keeps that half`() {
        val cut = "😀".substring(1)
        assertEquals(3, TextEditing.wordToDelete(cut + "abc"))
        assertEquals(1, TextEditing.wordToDelete(cut))
        assertEquals(0, TextEditing.wordToDelete(""))
    }
}
