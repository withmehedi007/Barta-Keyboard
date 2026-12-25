package com.barta.keyboard

import com.barta.keyboard.backup.BackupFile
import com.barta.keyboard.backup.SettingsMerge
import com.barta.keyboard.suggest.DictionaryData
import com.barta.keyboard.suggest.WordText
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupTest {

    private fun phone(vararg words: Triple<String, Int, Long>) = DictionaryData().apply {
        words.forEach { (w, n, t) -> addUp(DictionaryData.Word(if (w[0] < 'z') "en" else "bn", w, n, t)) }
    }

    private fun DictionaryData.counts() = words.values.associate { it.word to it.count }

    /** What a phone gets when it reads the file another phone wrote. */
    private fun DictionaryData.sent() = DictionaryData.fromJson(JSONObject(toJson().toString()), 1_000_000L)

    // ---- the file

    private val content = JSONObject().put("gemini_key", "SECRET-KEY").put("word", "বাংলাদেশ")

    @Test fun lockedFileOpensOnlyWithThePassword() {
        val bytes = BackupFile.write(content, "আমার pass 1")
        val text = String(bytes)
        assertFalse(text.contains("SECRET") || text.contains("বাংলাদেশ") || text.contains("pass"))
        val opened = BackupFile.read(bytes, listOf("wrong one", "আমার pass 1"))
        assertEquals("বাংলাদেশ", opened.content.getString("word"))
        assertTrue(opened.locked)
        assertThrows(BackupFile.LockedException::class.java) { BackupFile.read(bytes, listOf("wrong one")) }
        assertThrows(BackupFile.LockedException::class.java) { BackupFile.read(bytes, emptyList()) }
    }

    @Test fun changedLockedFileIsRefused() {
        val file = JSONObject(String(BackupFile.write(content, "password1")))
        val data = file.getString("data")
        file.put("data", (if (data[0] == 'A') "B" else "A") + data.drop(1))
        assertThrows(BackupFile.LockedException::class.java) { BackupFile.read(file.toString().toByteArray(), listOf("password1")) }
    }

    @Test fun unlockedFileOpensWithoutPassword() {
        val opened = BackupFile.read(BackupFile.write(content, null), listOf("anything"))
        assertEquals("বাংলাদেশ", opened.content.getString("word"))
        assertFalse(opened.locked)
        assertNull(opened.password)
    }

    @Test fun otherFilesAreRefused() {
        for (text in listOf("", "hello", "{}", "{\"app\":\"other\"}", "{\"app\":\"barta-backup\",\"format\":1,\"locked\":false,\"data\":\"AAAA\"}", "{\"app\":\"barta-backup\",\"format\":99}")) {
            assertThrows(text, BackupFile.BadFileException::class.java) { BackupFile.read(text.toByteArray(), listOf("password1")) }
        }
        val cut = BackupFile.write(content, null).let { it.copyOf(it.size / 2) }
        assertThrows(BackupFile.BadFileException::class.java) { BackupFile.read(cut, emptyList()) }
    }

    // ---- joining words

    @Test fun twoPhonesEndWithTheSameWords() {
        val a = phone(Triple("hello", 5, 100), Triple("আমি", 2, 50))
        val b = phone(Triple("hello", 3, 200), Triple("world", 1, 70))
        a.merge(b.sent())
        b.merge(a.sent())
        assertEquals(mapOf("hello" to 5, "world" to 1, "আমি" to 2), a.counts())
        assertEquals(a.toJson().toString(), b.toJson().toString())
        // Again and again: nothing grows.
        repeat(3) { a.merge(b.sent()); b.merge(a.sent()) }
        assertEquals(5, a.counts()["hello"])
    }

    @Test fun deletedWordStaysDeletedUntilTypedAgain() {
        val a = phone(Triple("secret", 9, 100), Triple("fine", 1, 100))
        val b = phone(Triple("secret", 9, 100))
        b.addUp(DictionaryData.WordPair("en", "my", "secret", 4, 100))
        a.words.remove(DictionaryData.id("en", "secret"))
        a.setForgotten(DictionaryData.Mark("en", "secret", 150))
        a.merge(b.sent())
        b.merge(a.sent())
        assertEquals(mapOf("fine" to 1), a.counts())
        assertEquals(mapOf("fine" to 1), b.counts())
        assertTrue(b.pairs.isEmpty())
        b.addUp(DictionaryData.Word("en", "secret", 1, 300))
        a.merge(b.sent())
        assertEquals(1, a.counts()["secret"])
    }

    @Test fun clearingTheDictionaryClearsTheOtherPhone() {
        val a = DictionaryData().apply { clearedAt = 500 }
        val b = phone(Triple("old", 9, 400), Triple("new", 1, 600))
        b.setBlock(DictionaryData.Block("en", "this", true, 1))
        b.merge(a.sent())
        assertEquals(mapOf("new" to 1), b.counts())
        assertTrue(b.blocks.isEmpty())
    }

    @Test fun latestChangeOfARemovedWordWins() {
        val a = DictionaryData().apply { setBlock(DictionaryData.Block("en", "this", true, 100)) }
        val b = DictionaryData().apply { setBlock(DictionaryData.Block("en", "this", false, 200)) }
        a.merge(b.sent())
        assertFalse(a.blocks.values.single().on)
        a.setBlock(DictionaryData.Block("en", "this", true, 300))
        b.merge(a.sent())
        assertTrue(b.blocks.values.single().on)
    }

    @Test fun restoreBringsBackWordsClearedSince() {
        val file = phone(Triple("mine", 7, 100), Triple("kept", 2, 100), Triple("out", 3, 100))
        file.setBlock(DictionaryData.Block("en", "gone", true, 1))
        val local = DictionaryData().apply {
            clearedAt = 500
            setBlock(DictionaryData.Block("en", "out", true, 600))
            setForgotten(DictionaryData.Mark("en", "out", 600))
        }
        val read = file.sent()
        read.prepareRestore(local, 1000)
        local.merge(read)
        assertEquals(mapOf("mine" to 7, "kept" to 2), local.counts())
        assertTrue(local.blocks.getValue(DictionaryData.id("en", "gone")).on)
        // And the next sync with a phone that knows about the clearing keeps them.
        val other = DictionaryData().apply { clearedAt = 500 }
        other.merge(local.sent())
        assertEquals(mapOf("mine" to 7, "kept" to 2), other.counts())
    }

    @Test fun badRowsAreSkipped() {
        val json = JSONObject("""{"words":[["en","ok",3,10],["en","me@mail.com",3,10],["xx","no",1,10],["en"],7,["en","big",99999999999,99999999999999]],"pairs":[["en","a",null,1,1]]}""")
        val data = DictionaryData.fromJson(json, 1000)
        assertEquals(setOf("ok", "big"), data.counts().keys)
        assertTrue(data.words.values.all { it.last <= 1000 && it.count in 1..1_000_000 })
    }

    /** Another phone, or an older file, may still have single letters: they are no words to keep. */
    @Test fun singleLettersAreNotKept() {
        for (letter in listOf("ই", "ও", "b", "I", "\u09DF", "\u09AF\u09BC", "\u0995\u200D")) assertFalse(letter, WordText.worthKeeping(letter))
        for (word in listOf("না", "কি", "এই", "ওর", "is", "I'm", "\u09A8\u09DF")) assertTrue(word, WordText.worthKeeping(word))
        val json = JSONObject("""{"words":[["bn","ই",9,10],["bn","এই",3,10]],"pairs":[["bn","তুমি","ই",9,10],["bn","এ","কাজ",4,10]],"blocks":[["bn","ই",1,10]]}""")
        val data = DictionaryData.fromJson(json, 1000)
        assertEquals(setOf("এই"), data.counts().keys)
        assertEquals(listOf("এ" to "কাজ"), data.pairs.values.map { it.first to it.second })
        assertEquals(1, data.blocks.size) // a letter the user removed from the suggestions stays out
    }

    // ---- settings

    @Test fun settingsTakeTheSideThatChanged() {
        val names = setOf("a", "b", "c", "d")
        val base = mapOf("a" to "1", "b" to "1", "c" to "1")
        val phone = mapOf("a" to "2", "b" to "1") // a changed, c back to its default
        val file = mapOf("a" to "1", "b" to "3", "c" to "1", "d" to "4", "later" to "x")
        assertEquals(mapOf("a" to "2", "b" to "3", "d" to "4", "later" to "x"), SettingsMerge.merge(names, phone, file, base))
        assertEquals(mapOf("b" to "3", "later" to "x"), SettingsMerge.whole(names, mapOf("b" to "3"), mapOf("a" to "2", "b" to "9", "later" to "x")))
    }
}
