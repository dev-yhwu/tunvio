package app.tunvio.data.autopicks

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The Auto Picks DJ voice: Android TextToSpeech, pitch dropped a touch
 * for the radio-host feel. Deliberately best-effort — every failure path
 * (no engine installed, init error, missing language data, utterance
 * error, timeout) resolves to "not spoken" and the caller carries on
 * with the text card only. Playback never waits on this class beyond
 * [SPEAK_TIMEOUT_MS], and ducking the music is the caller's job.
 */
@Singleton
class DjVoice @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    @Volatile private var tts: TextToSpeech? = null
    @Volatile private var ready: Boolean = false
    @Volatile private var initFailed: Boolean = false
    private val utteranceCounter = AtomicInteger(0)
    @Volatile private var pending: CompletableDeferred<Boolean>? = null

    val isReady: Boolean get() = ready

    /**
     * Starts engine init if needed. Async by nature: the first segment
     * intro may land before the engine is ready and stays text-only —
     * that is accepted behaviour, not an error. Safe to call repeatedly;
     * after a failure it stays failed for the process (retrying a broken
     * engine every segment would only add latency).
     */
    @Synchronized
    fun ensureInit() {
        if (tts != null || initFailed) return
        try {
            var engine: TextToSpeech? = null
            engine = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    val configured = runCatching {
                        engine?.let { configure(it) } ?: false
                    }.getOrDefault(false)
                    if (configured) {
                        ready = true
                    } else {
                        initFailed = true
                    }
                } else {
                    initFailed = true
                }
            }
            tts = engine
        } catch (error: Exception) {
            // Some ROMs throw instead of reporting init failure.
            android.util.Log.w(TAG, "TTS init threw; DJ voice disabled", error)
            initFailed = true
            tts = null
        }
    }

    private fun configure(engine: TextToSpeech): Boolean {
        engine.setPitch(PITCH)
        engine.setSpeechRate(RATE)
        engine.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
        // Follow the device language; if that voice data is missing, fall
        // back to the engine default rather than going silent. Only a
        // hard "language not supported" on both means no voice.
        val locale = Locale.getDefault()
        val result = engine.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA ||
            result == TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            val fallback = engine.setLanguage(Locale.US)
            if (fallback == TextToSpeech.LANG_MISSING_DATA ||
                fallback == TextToSpeech.LANG_NOT_SUPPORTED
            ) {
                return false
            }
        }
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) {
                pending?.complete(true)
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                pending?.complete(false)
            }
            override fun onError(utteranceId: String?, errorCode: Int) {
                pending?.complete(false)
            }
            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                pending?.complete(false)
            }
        })
        return true
    }

    /**
     * Speaks [line], suspending until the utterance finishes, errors, or
     * [SPEAK_TIMEOUT_MS] passes — whichever comes first. Returns whether
     * the line was actually spoken. Never throws; a not-ready engine is
     * an immediate false so music is never held up waiting for TTS.
     */
    suspend fun speak(line: String): Boolean {
        if (line.isBlank()) return false
        ensureInit()
        val engine = tts
        if (engine == null || !ready) return false
        val deferred = CompletableDeferred<Boolean>()
        pending = deferred
        val utteranceId = "auto_picks_${utteranceCounter.incrementAndGet()}"
        val queued = runCatching {
            engine.speak(line, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        }.getOrDefault(TextToSpeech.ERROR)
        if (queued != TextToSpeech.SUCCESS) {
            pending = null
            return false
        }
        return try {
            withTimeoutOrNull(SPEAK_TIMEOUT_MS) { deferred.await() } ?: run {
                runCatching { engine.stop() }
                false
            }
        } catch (cancellation: CancellationException) {
            runCatching { engine.stop() }
            throw cancellation
        } catch (_: Exception) {
            false
        } finally {
            if (pending === deferred) pending = null
        }
    }

    /** Stops any in-flight utterance (voice toggled off, session ended). */
    fun stop() {
        pending?.complete(false)
        runCatching { tts?.stop() }
    }

    /**
     * Releases the engine. Called when an Auto Picks session ends; the
     * next session re-inits from scratch via [ensureInit]. A failed
     * engine is also forgotten here, so a later session gets one fresh
     * attempt (e.g. after the user installs voice data).
     */
    @Synchronized
    fun release() {
        stop()
        runCatching { tts?.shutdown() }
        tts = null
        ready = false
        initFailed = false
    }

    companion object {
        private const val TAG = "DjVoice"

        /** Lowered pitch for the DJ feel; rate stays natural. */
        const val PITCH = 0.85f
        const val RATE = 0.98f

        /** Hard cap: music ducking never outlives this, whatever TTS does. */
        const val SPEAK_TIMEOUT_MS = 6_000L
    }
}
