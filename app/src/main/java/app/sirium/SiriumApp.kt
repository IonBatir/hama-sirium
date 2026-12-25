package app.sirium

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import app.sirium.cast.CastService
import app.sirium.playback.Artwork
import app.sirium.playback.CastState
import app.sirium.playback.Controls
import app.sirium.playback.playbackOf
import app.sirium.speaker.Prefs
import app.sirium.speaker.SpeakerRepository
import app.sirium.speaker.WifiMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn

/** Holds the objects that outlive any one screen or service. */
class SiriumApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val prefs by lazy { Prefs(this) }
    val speaker by lazy { SpeakerRepository(prefs, WifiMonitor(this), scope) }
    val cast = MutableStateFlow(CastState())
    val controls by lazy { Controls(this) }

    val playback by lazy {
        combine(speaker.state, cast, ::playbackOf)
            .stateIn(scope, SharingStarted.Eagerly, playbackOf(speaker.state.value, cast.value))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val artwork by lazy {
        playback.map { it.artSource }.distinctUntilChanged()
            .mapLatest { source -> if (source.isEmpty()) null else Artwork.load(source) }
            .flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.Eagerly, null)
    }

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_STATUS, "Casting", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "Shown while this phone sends sound to the speaker"; setShowBadge(false) },
        )
    }

    fun stopCast() = CastService.stop(this)

    companion object { const val CHANNEL_STATUS = "status" }
}

val Context.app get() = applicationContext as SiriumApp
