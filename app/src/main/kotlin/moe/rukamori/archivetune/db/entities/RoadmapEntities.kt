/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.db.entities

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "local_lyrics_record")
data class LocalLyricsRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val payload: String,
    val provider: String,
)

@Entity(
    tableName = "local_lyrics_key",
    foreignKeys = [ForeignKey(
        entity = LocalLyricsRecord::class,
        parentColumns = ["id"],
        childColumns = ["recordId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("recordId")],
)
data class LocalLyricsKey(@PrimaryKey val lookupKey: String, val recordId: Long)

@Entity(tableName = "smart_dj_analysis")
data class SmartDjAnalysisEntity(
    @PrimaryKey val trackId: String,
    val fingerprint: String,
    val payload: String?,
)
