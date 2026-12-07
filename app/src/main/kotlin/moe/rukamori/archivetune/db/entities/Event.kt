/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.db.entities

import androidx.compose.runtime.Immutable
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDateTime

@Immutable
@Entity(
    tableName = "event",
    indices = [
        Index(value = ["songId"]),
        Index(value = ["eventUuid"], unique = true),
        Index(value = ["timestamp", "songId", "playTime"]),
    ],
    foreignKeys = [
        ForeignKey(
            entity = SongEntity::class,
            parentColumns = ["id"],
            childColumns = ["songId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class Event(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val songId: String,
    val timestamp: LocalDateTime,
    val playTime: Long,
    @ColumnInfo(defaultValue = "NULL") val eventUuid: String? = null,
    @ColumnInfo(defaultValue = "NULL") val sourceDeviceId: String? = null,
    @ColumnInfo(defaultValue = "0") val updatedAtMs: Long = 0L,
)
