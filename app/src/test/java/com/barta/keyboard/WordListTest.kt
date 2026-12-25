package com.barta.keyboard

import com.barta.keyboard.suggest.WordList
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WordListTest {

    private fun list(text: String) = WordList.read(text.byteInputStream())

    @Test
    fun plainListKeepsItsOrder() {
        val l = list("# header\nthe\nI\nthen\nthe\nthat\n")
        assertEquals(listOf("the", "then", "that"), l.complete("th", 9).map { it.word })
        assertEquals(listOf(0, 2, 3), l.complete("th", 9).map { it.rank })
        assertEquals(listOf("the"), l.complete("th", 1).map { it.word })
        assertEquals("I", l.word("i"))
        assertEquals(-1, l.rank("th"))
    }

    @Test
    fun spellingsOfOneLineShareTheRank() {
        val l = list("ki\nkichu kisu\nkinte\n")
        assertEquals(listOf("ki", "kichu", "kisu", "kinte"), l.complete("ki", 9).map { it.word })
        assertEquals(l.rank("kichu"), l.rank("kisu"))
        assertEquals(2, l.rank("kinte"))
    }

    @Test
    fun onlyOneSpellingIsOffered() {
        val l = list("ki\nkichu kisu\nkinte\n")
        assertEquals(listOf("kisu", "king", "kinte"), l.oneSpelling(listOf("kisu", "king", "kichu", "kinte")) { false })
        assertEquals(listOf("kisu", "kichu"), l.oneSpelling(listOf("kisu", "kichu")) { it == "kichu" })
    }

    /** The list in the app: the everyday words are there, with the spelling people use first. */
    @Test
    fun banglishListHasEverydayWords() {
        val l = File("src/main/assets/words_banglish.txt").inputStream().use(WordList::read)
        for (w in "ami tumi kemon korte korbo thakbo hoyechilo somossa bhalobasa jatiyo ekhon kothay kichu kisu accha dhonnobad".split(" ")) {
            assertTrue(w, l.rank(w) >= 0)
        }
        assertTrue(l.size > 10_000)
        assertEquals("kichu", l.complete("kic", 1).single().word)
    }
}
