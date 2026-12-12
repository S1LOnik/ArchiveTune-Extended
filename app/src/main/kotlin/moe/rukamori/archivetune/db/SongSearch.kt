package moe.rukamori.archivetune.db

import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteDatabase

// A rebuildable side index outside Room's entity schema. SQLite's lower() and
// LIKE both fold ASCII by default. Keep the final LIKE for exact semantics.
internal object SongSearch {
    // Schema repair can drop triggers while leaving auxiliary tables behind.
    const val exists = """
        SELECT count(*) = 5 FROM sqlite_master WHERE
            (type='table' AND name='song_grams_v1') OR
            (type='index' AND name='song_grams_by_id') OR
            (type='trigger' AND name IN ('grams_insert','grams_update','grams_delete'))
    """

    private fun grams(source: String) = """
        INSERT INTO song_grams_v1(gram, songId)
        WITH RECURSIVE offsets(n) AS (
            VALUES(1) UNION ALL SELECT n+1 FROM offsets WHERE n < length($source.title)-2
        )
        SELECT DISTINCT lower(substr($source.title,n,3)), $source.id FROM offsets
        WHERE length($source.title) >= 3 AND ($source.inLibrary IS NOT NULL OR $source.isLocal = 1);
    """

    fun install(db: SupportSQLiteDatabase) {
        if (db.query(exists).use { it.moveToFirst() && it.getInt(0) == 1 }) return
        db.beginTransactionNonExclusive()
        try {
            db.execSQL("DROP TRIGGER IF EXISTS grams_insert")
            db.execSQL("DROP TRIGGER IF EXISTS grams_update")
            db.execSQL("DROP TRIGGER IF EXISTS grams_delete")
            db.execSQL("DROP TABLE IF EXISTS song_grams_v1")
            db.execSQL("CREATE TABLE song_grams_v1(gram TEXT, songId TEXT, PRIMARY KEY(gram,songId)) WITHOUT ROWID")
            db.execSQL("CREATE INDEX song_grams_by_id ON song_grams_v1(songId)")
            val remove = "DELETE FROM song_grams_v1 WHERE songId = OLD.id;"
            db.execSQL("CREATE TRIGGER grams_delete AFTER DELETE ON song BEGIN $remove END")
            db.execSQL("""
                CREATE TRIGGER grams_insert AFTER INSERT ON song BEGIN
                    DELETE FROM song_grams_v1 WHERE songId = NEW.id;
                    ${grams("NEW")}
                END
            """)
            db.execSQL("""
                CREATE TRIGGER grams_update AFTER UPDATE OF title,id,inLibrary,isLocal ON song
                WHEN OLD.title != NEW.title OR OLD.id != NEW.id OR OLD.isLocal != NEW.isLocal
                    OR (OLD.inLibrary IS NULL) != (NEW.inLibrary IS NULL)
                BEGIN $remove ${grams("NEW")} END
            """)
            db.execSQL("""
                INSERT INTO song_grams_v1(gram,songId)
                WITH RECURSIVE titles(id,title,n) AS (
                    SELECT id,title,1 FROM song WHERE (inLibrary IS NOT NULL OR isLocal = 1) AND length(title)>=3
                    UNION ALL SELECT id,title,n+1 FROM titles WHERE n < length(title)-2
                )
                SELECT DISTINCT lower(substr(title,n,3)),id FROM titles
            """)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun canIndex(text: String) =
        text.codePointCount(0, text.length) >= 3 && text.none { it == '%' || it == '_' || it == '\u0000' }

    fun query(text: String, indexed: Boolean, limit: Int? = null): SimpleSQLiteQuery {
        val columns = if (limit == null) "COUNT(*)" else "*"
        val filter = if (indexed) "id IN (SELECT songId FROM song_grams_v1 WHERE gram=lower(substr(?1,-3))) AND" else ""
        val suffix = if (limit == null) "" else "ORDER BY rowid LIMIT $limit"
        return SimpleSQLiteQuery(
            "SELECT $columns FROM song WHERE $filter title LIKE '%' || ?1 || '%' AND (inLibrary IS NOT NULL OR isLocal = 1) $suffix",
            arrayOf(text),
        )
    }
}
