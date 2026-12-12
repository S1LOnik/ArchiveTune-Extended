package moe.rukamori.archivetune.db

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SongSearchTest {
    @Test
    fun requiresThreeLiteralCodePoints() {
        for (text in listOf("", "🐈a", "foo%", "a_b", "abc\u0000")) {
            assertFalse(SongSearch.canIndex(text))
        }
        assertTrue(SongSearch.canIndex("🐈ab"))
        assertTrue(SongSearch.canIndex("春夏秋"))
    }

    @Test
    fun previewAndCountBindInputAndSupportAnAbsentIndex() {
        val text = "it's music"
        for (indexed in listOf(true, false)) {
            val preview = SongSearch.query(text, indexed, 20).sql
            val count = SongSearch.query(text, indexed).sql
            for (sql in listOf(preview, count)) {
                assertFalse(sql.contains(text))
                assertTrue(sql.contains("song_grams_v1") == indexed)
                assertTrue(sql.contains("LIKE"))
            }
            assertTrue(preview.endsWith("LIMIT 20"))
            assertTrue(count.startsWith("SELECT COUNT(*)"))
            assertFalse(count.contains("LIMIT"))
        }
    }
}
