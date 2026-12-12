package app.tunvio.data.local.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query

/**
 * One row per listened track transition — the timestamped history Wrapped
 * needs for its busiest-day / time-of-day slides. `song_play_stats` only
 * keeps per-track aggregates plus the *last* played time, which cannot
 * honestly answer "when do you listen?".
 *
 * Written alongside the aggregate update in SongPlayStatsRepository.
 * Rows older than ~400 days are pruned on insert, so the table stays
 * bounded at roughly a year of listening.
 */
@Entity(
    tableName = "play_events",
    indices = [Index(value = ["playedAtMillis"])],
)
data class PlayEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val trackKey: String,
    val title: String = "",
    val artist: String = "",
    val listenedMs: Long = 0L,
    val completed: Boolean = false,
    val playedAtMillis: Long = 0L,
)

@Dao
interface PlayEventDao {
    @Insert
    suspend fun insert(event: PlayEventEntity)

    @Query("SELECT * FROM play_events WHERE playedAtMillis >= :sinceMillis ORDER BY playedAtMillis ASC")
    suspend fun getSince(sinceMillis: Long): List<PlayEventEntity>

    @Query("DELETE FROM play_events WHERE playedAtMillis < :beforeMillis")
    suspend fun pruneBefore(beforeMillis: Long)

    @Query("DELETE FROM play_events")
    suspend fun clearAll()
}
