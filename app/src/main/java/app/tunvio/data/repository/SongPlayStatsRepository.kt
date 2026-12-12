package app.tunvio.data.repository

import app.tunvio.data.local.db.PlayEventDao
import app.tunvio.data.local.db.PlayEventEntity
import app.tunvio.data.local.db.SongPlayStatsDao
import app.tunvio.data.local.db.SongPlayStatsEntity
import javax.inject.Inject
import javax.inject.Singleton

private fun trackKeyOf(title: String, artist: String) = "${title.trim()}|${artist.trim()}".lowercase()

/**
 * Local listening-behavior tracker: real accumulated listened time per track
 * plus how often it gets skipped. This is the signal LocalTasteSuggestionEngine
 * scores on, independent of any Last.fm/YouTube account. MusicPlayer calls
 * [recordListenedMs] on every track transition and [recordSkip] when a track
 * is abandoned early.
 */
@Singleton
class SongPlayStatsRepository @Inject constructor(
    private val dao: SongPlayStatsDao,
    private val playEventDao: PlayEventDao,
) {
    suspend fun recordListenedMs(
        title: String,
        artist: String,
        videoId: String?,
        artworkUrl: String?,
        listenedMs: Long,
        completed: Boolean,
    ) {
        if (title.isBlank() || artist.isBlank() || listenedMs <= 0L) return
        if (artist.equals("Podcast", ignoreCase = true)) return
        val key = trackKeyOf(title, artist)
        val existing = dao.find(key)
        dao.upsert(
            (existing ?: SongPlayStatsEntity(trackKey = key, title = title, artist = artist)).copy(
                // Always refresh the display metadata from the latest
                // play: a row first written with a truncated or
                // source-variant title must heal, never stay blank or
                // stale — the stats detail renders exactly these fields.
                title = title,
                artist = artist,
                videoId = videoId ?: existing?.videoId,
                artworkUrl = artworkUrl ?: existing?.artworkUrl,
                totalPlayTimeMs = (existing?.totalPlayTimeMs ?: 0L) + listenedMs,
                playCount = (existing?.playCount ?: 0) + if (completed) 1 else 0,
                lastPlayedAtMillis = System.currentTimeMillis(),
            ),
        )
        // Timestamped event for Wrapped's busiest-day / time-of-day
        // slides. Pruned to ~400 days so the table stays bounded.
        val now = System.currentTimeMillis()
        playEventDao.insert(
            PlayEventEntity(
                trackKey = key,
                title = title,
                artist = artist,
                listenedMs = listenedMs,
                completed = completed,
                playedAtMillis = now,
            ),
        )
        playEventDao.pruneBefore(now - PLAY_EVENT_RETENTION_MS)
    }

    suspend fun recordSkip(title: String, artist: String, videoId: String?) {
        if (title.isBlank() || artist.isBlank()) return
        if (artist.equals("Podcast", ignoreCase = true)) return
        val key = trackKeyOf(title, artist)
        val existing = dao.find(key)
        dao.upsert(
            (existing ?: SongPlayStatsEntity(trackKey = key, title = title, artist = artist)).copy(
                title = title,
                artist = artist,
                videoId = videoId ?: existing?.videoId,
                skipCount = (existing?.skipCount ?: 0) + 1,
                lastPlayedAtMillis = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun allStats(): List<SongPlayStatsEntity> = dao.getAll()

    /** Timestamped play events within the retention window (Wrapped). */
    suspend fun playEvents(): List<PlayEventEntity> =
        playEventDao.getSince(System.currentTimeMillis() - PLAY_EVENT_RETENTION_MS)

    /**
     * Bulk write for the history restore (v1.19.0): rows merged by
     * HistoryMerge land through the same DAO every shelf reads — the
     * restore adds no read paths of its own.
     */
    suspend fun restoreMerged(entities: List<SongPlayStatsEntity>) {
        if (entities.isNotEmpty()) dao.upsertAll(entities)
    }

    suspend fun mostPlayedSince(days: Int = 30, limit: Int = 100): List<SongPlayStatsEntity> =
        dao.mostPlayedSince(System.currentTimeMillis() - days * 86_400_000L, limit)

    suspend fun recentlyPlayed(limit: Int = 20): List<SongPlayStatsEntity> = dao.recentlyPlayed(limit)

    suspend fun skipCountFor(title: String, artist: String): Int =
        dao.find(trackKeyOf(title, artist))?.skipCount ?: 0

    private companion object {
        const val PLAY_EVENT_RETENTION_MS = 400L * 24 * 60 * 60 * 1000
    }
}
