package com.barta.keyboard

import com.barta.keyboard.ai.Punctuation.keepWords
import org.junit.Assert.assertEquals
import org.junit.Test

class PunctuationTest {

    @Test
    fun `the marks go in`() {
        assertEquals("ভাই, কেমন আছেন? কাজ শুরু করেছি।", keepWords("ভাই কেমন আছেন কাজ শুরু করেছি", "ভাই, কেমন আছেন?\n\nকাজ শুরু করেছি।"))
        assertEquals("Facebook, thik ache.", keepWords("facebook thik ache", "Facebook, thik ache."))
        assertEquals("হ্যাঁ।", keepWords("হ্যাঁ", "হ্যাঁ।"))
    }

    @Test
    fun `a word the AI changed, left out or added stays the user's`() {
        // changed
        assertEquals("আমি যাই নাই, তুমি গেছিলা নাকি?", keepWords("আমি যাই নাই তুমি গেছিলা নাকি", "আমি যাইনি, তুমি গিয়েছিলে নাকি?"))
        assertEquals("কাল আসবা না?", keepWords("কাল আসবা না", "কাল আসবে না?"))
        // left out
        assertEquals("আমি আমি আসলে যাবো না, তুই যা।", keepWords("আমি আমি আসলে যাবো না তুই যা", "আমি আসলে যাবো না, তুই যা।"))
        // added
        assertEquals("কাজ শেষ, দেখেন।", keepWords("কাজ শেষ দেখেন", "ভাই, কাজ শেষ, দয়া করে দেখেন।"))
    }

    @Test
    fun `an answer or a translation is not taken`() {
        assertEquals("এটা ইংলিশে লেখো", keepWords("এটা ইংলিশে লেখো", "Write this in English."))
        assertEquals("কেমন আছো", keepWords("কেমন আছো", ""))
    }

    @Test
    fun `marks the recognizer wrote are replaced`() {
        assertEquals("কাজটা হয়েছে? আমি আসছি।", keepWords("কাজটা হয়েছে। আমি আসছি", "কাজটা হয়েছে? আমি আসছি।"))
        assertEquals("কাজটা হইছে? আমি আসছি।", keepWords("কাজটা হইছে । আমি আসছি", "কাজটা হয়েছে? আমি আসছি।"))
    }

    @Test
    fun `both ways to write য় are one word`() {
        assertEquals("হ\u09DFেছে?", keepWords("হ\u09AF\u09BCেছে", "হ\u09DFেছে?"))
    }
}
