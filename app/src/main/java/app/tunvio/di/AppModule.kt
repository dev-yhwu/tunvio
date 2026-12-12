package app.tunvio.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import app.tunvio.diagnostics.AppLog
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideApplicationScope(): CoroutineScope =
        CoroutineScope(
            SupervisorJob() + Dispatchers.Default +
                // SupervisorJob stops sibling failure propagation, but an
                // uncaught exception in any fire-and-forget launch on this
                // scope (preload, radio refill, artwork, stats, onMain
                // transport actions) still reached the default handler and
                // killed the whole process mid-playback. Same containment
                // MusicPlaybackService already uses for its scope: swallow
                // into the on-disk log, where Share diagnostics reads it,
                // instead of crashing. Cancellation never reaches a
                // handler, so cooperative cancellation is unaffected.
                CoroutineExceptionHandler { _, error ->
                    AppLog.e("ApplicationScope", "Suppressed background coroutine failure", error)
                },
        )
}
