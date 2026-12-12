/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.db

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import moe.rukamori.archivetune.db.entities.TrackAuditEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy

class TrackAuditMigrationTest {
    private fun schemaFile(version: Int): File {
        val candidates =
            listOf(
                File("schemas/moe.rukamori.archivetune.db.InternalDatabase/$version.json"),
                File("app/schemas/moe.rukamori.archivetune.db.InternalDatabase/$version.json"),
            )
        return candidates.firstOrNull { it.exists() } ?: candidates.first()
    }

    @Test
    fun `room exported schemas show v41 to v42 adding track_audit table`() {
        val schema41 = schemaFile(41)
        val schema42 = schemaFile(42)

        assertTrue("Missing Room schema v41 at ${schema41.absolutePath}", schema41.exists())
        assertTrue("Missing Room schema v42 at ${schema42.absolutePath}", schema42.exists())

        val json41 = schema41.readText()
        val json42 = schema42.readText()

        assertTrue(json41.contains("\"version\": 41"))
        assertFalse(json41.contains("\"tableName\": \"track_audit\""))

        assertTrue(json42.contains("\"version\": 42"))
        assertTrue(json42.contains("\"tableName\": \"track_audit\""))
        listOf(
            "songId",
            "container",
            "codec",
            "sampleRate",
            "bitDepth",
            "bitrateKbps",
            "fileSizeBytes",
            "exportedUri",
            "exportedPath",
            "sourceProvider",
            "targetQualityCeiling",
            "isDowngraded",
            "downgradeReason",
            "isFlacVerified",
            "integrityStatus",
            "lufs",
            "truePeakDb",
            "verdict",
            "cutoffHz",
            "rollOffHz",
            "nyquistHz",
            "highBandEnergyRatio",
        ).forEach { column ->
            assertTrue("Expected column '$column' in Room v42 schema", json42.contains("\"$column\""))
        }
    }

    @Test
    fun `generated auto migration 41 to 42 creates track_audit table`() {
        val migrationClass =
            Class.forName("moe.rukamori.archivetune.db.InternalDatabase_AutoMigration_41_42_Impl")
        val migration = migrationClass.getDeclaredConstructor().newInstance() as Migration

        assertEquals(41, migration.startVersion)
        assertEquals(42, migration.endVersion)

        val executedSql = migrationSql(migration)
        assertTrue(executedSql.any { it.contains("CREATE TABLE IF NOT EXISTS `track_audit`") })
        assertTrue(executedSql.none { it.contains("DROP TABLE", ignoreCase = true) })
    }

    @Test
    fun `migration 44 to 45 adds a per-download native audit cache without replacing track data`() {
        val migration = Class.forName("moe.rukamori.archivetune.db.InternalDatabase_AutoMigration_44_45_Impl")
            .getDeclaredConstructor().newInstance() as Migration
        val statements = migrationSql(migration)
        assertTrue(statements.none { it.contains("DROP TABLE", ignoreCase = true) })
        val sql = statements.single { it.startsWith("CREATE TABLE") }
        assertTrue(sql.startsWith("CREATE TABLE IF NOT EXISTS `download_audit`"))
        assertTrue(sql.contains("PRIMARY KEY(`downloadId`)"))
        for (field in listOf("fingerprint", "fileSize", "lastModified", "sampleRate", "bitDepth", "cutoffHz", "verdict")) {
            assertTrue("Missing $field", sql.contains("`$field`"))
        }
        assertTrue(schemaFile(45).readText().contains("\"tableName\": \"download_audit\""))
    }

    private fun migrationSql(migration: Migration): List<String> {
        val executedSql = mutableListOf<String>()
        val stmtProxy =
            Proxy.newProxyInstance(
                SQLiteStatement::class.java.classLoader,
                arrayOf(SQLiteStatement::class.java),
            ) { _, method, _ ->
                when (method.returnType) {
                    Boolean::class.javaPrimitiveType -> false
                    Int::class.javaPrimitiveType -> 0
                    Long::class.javaPrimitiveType -> 0L
                    else -> null
                }
            } as SQLiteStatement

        val connectionProxy =
            Proxy.newProxyInstance(
                SQLiteConnection::class.java.classLoader,
                arrayOf(SQLiteConnection::class.java),
            ) { _, method, args ->
                if (method.name == "prepare" && args != null && args.isNotEmpty() && args[0] is String) {
                    executedSql += args[0] as String
                    stmtProxy
                } else {
                    when (method.returnType) {
                        Boolean::class.javaPrimitiveType -> false
                        Int::class.javaPrimitiveType -> 0
                        Long::class.javaPrimitiveType -> 0L
                        else -> null
                    }
                }
            } as SQLiteConnection

        migration.migrate(connectionProxy)

        return executedSql
    }

    @Test
    fun `TrackAuditEntity and DatabaseDao expose expected persistence contract`() {
        val entity =
            TrackAuditEntity(
                songId = "song-42",
                container = "Native FLAC",
                codec = "FLAC",
                sampleRate = 96_000,
                bitDepth = 24,
                bitrateKbps = 2_850,
                fileSizeBytes = 51_200_000L,
                exportedUri = "content://media/external/audio/media/42",
                exportedPath = "Music/ArchiveTune/Artist/Album/01 - Title.flac",
                sourceProvider = "Qobuz",
                targetQualityCeiling = "HI_RES_24",
                isDowngraded = false,
                isFlacVerified = true,
                integrityStatus = "VALID_FLAC",
                lufs = -11.4,
                truePeakDb = -0.3,
                verdict = "TRUE_LOSSLESS",
                cutoffHz = 44_200.0,
                rollOffHz = 40_100.0,
                nyquistHz = 48_000.0,
                highBandEnergyRatio = 0.08,
                auditedAt = 1_700_000_000_000L,
                updatedAt = 1_700_000_000_000L,
            )

        assertEquals("song-42", entity.songId)
        assertEquals("Native FLAC", entity.container)
        assertTrue(entity.isFlacVerified == true)

        val daoMethods = DatabaseDao::class.java.methods.map { it.name }.toSet()
        assertTrue(daoMethods.contains("trackAudit"))
        assertTrue(daoMethods.contains("getTrackAuditBlocking"))
        assertTrue(daoMethods.contains("allTrackAudits"))
        assertTrue(daoMethods.contains("getTrackAuditsByIds"))
        assertTrue(daoMethods.contains("upsert"))
    }
}
