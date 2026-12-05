package app.tunvio.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.tunvio.util.ArtistHelper
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** What the user picked at first launch (and whether they picked at all). */
data class TastePickState(
    val artists: Set<String> = emptySet(),
    /** True once the first-launch taste pick was completed. Existing
     *  installs from before v1.17.0 never see the pick (their gate
     *  already passed), so this only ever flips during onboarding. */
    val done: Boolean = false,
)

/**
 * The pure rules of the first-launch taste pick (v1.17.0), kept free of
 * Android/DataStore so they can be unit-tested directly.
 */
object TastePick {
    /** Next stays locked until at least this many artists are picked. */
    const val MIN_PICKS = 5

    /**
     * The grid's starter set: global mainstream plus the South Asian /
     * Nepali artists a first-run user in Tunvio's home audience is
     * likely to recognise. Names only — the pick is an affinity signal,
     * not a content fetch.
     */
    val STARTER_ARTISTS: List<String> = listOf(
        "Drake",
        "The Weeknd",
        "Billie Eilish",
        "Ed Sheeran",
        "Taylor Swift",
        "Eminem",
        "Lana Del Rey",
        "EsDeeKid",
        "Kendrick Lamar",
        "SZA",
        "Dua Lipa",
        "Bruno Mars",
        "Ariana Grande",
        "Post Malone",
        "Travis Scott",
        "Bad Bunny",
        "BTS",
        "BLACKPINK",
        "Arijit Singh",
        "Badshah",
        "Diljit Dosanjh",
        "AP Dhillon",
        "Sushant KC",
        "Sajjan Raj Vaidya",
    )

    fun canContinue(selectedCount: Int): Boolean = selectedCount >= MIN_PICKS

    /**
     * Normalised artist keys for the feed's affinity/personalisation
     * channels — the same key shape (split collabs, trim, lowercase)
     * [app.tunvio.data.feed.FeedRepository] builds from play stats, so
     * a picked artist and a played artist land on the same key.
     */
    fun affinityKeys(artists: Collection<String>): Set<String> = buildSet {
        artists.forEach { name ->
            ArtistHelper.splitArtists(name).forEach { part ->
                val key = part.trim().lowercase()
                if (key.isNotBlank()) add(key)
            }
        }
    }
}

/**
 * Persists the first-launch taste picks in the shared preferences
 * DataStore. The picks are a local affinity signal only: they are
 * never uploaded as listening history and never fake play stats —
 * FeedRepository merges them into the same local-affinity map the
 * play stats feed, so a fresh install's Home leads with the user's
 * artists instead of anonymous regional browse.
 */
@Singleton
class TastePickPreferences @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    private object Keys {
        val ARTISTS = stringSetPreferencesKey("taste_pick_artists")
        val DONE = booleanPreferencesKey("taste_pick_done")
    }

    val state: Flow<TastePickState> = dataStore.data
        .recoverPreferences("TastePickPreferences")
        .map { prefs ->
            TastePickState(
                artists = prefs.readSafely(Keys.ARTISTS).orEmpty(),
                done = prefs.readSafely(Keys.DONE) ?: false,
            )
        }

    suspend fun current(): TastePickState = state.first()

    /** Saves the finished pick (≥ [TastePick.MIN_PICKS] enforced by the UI gate). */
    suspend fun savePicks(artists: Set<String>) {
        dataStore.edit {
            it[Keys.ARTISTS] = artists
            it[Keys.DONE] = true
        }
    }
}
