package app.sirium

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import app.sirium.airplay.AirPlayBridge
import app.sirium.airplay.AirPlayService
import app.sirium.cast.CastService
import app.sirium.playback.Artwork
import app.sirium.playback.CastState
import app.sirium.playback.Controls
import app.sirium.playback.playbackOf
import app.sirium.speaker.Prefs
import app.sirium.speaker.SpeakerRepository
import app.sirium.speaker.WifiMonitor
import app.sirium.speaker.isDemo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Holds the objects that outlive any one screen or service. */
class SiriumApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val prefs by lazy { Prefs(this) }
    val speaker by lazy { SpeakerRepository(prefs, WifiMonitor(this), scope) }
    val airPlay by lazy { AirPlayBridge(this) }
    val cast = MutableStateFlow(CastState())
    val controls by lazy { Controls(this) }

    val playback by lazy {
        combine(speaker.state, airPlay.state, cast, ::playbackOf)
            .stateIn(scope, SharingStarted.Eagerly, playbackOf(speaker.state.value, airPlay.state.value, cast.value))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val artwork by lazy {
        playback.map { it.artSource to it.artVersion }.distinctUntilChanged()
            .mapLatest { (source, _) -> if (source.isEmpty()) null else Artwork.load(source) }
            .flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.Eagerly, null)
    }

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_STATUS, "AirPlay and casting", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "Shown while this phone sends sound to the speaker"; setShowBadge(false) },
        )
    }

    fun setAirPlay(on: Boolean) {
        scope.launch {
            prefs.setAirPlay(on)
            if (on) startAirPlayIfWanted() else AirPlayService.stop(this@SiriumApp)
        }
    }

    /** Safe to call at any time; Android may refuse it while the app is in the background. */
    suspend fun startAirPlayIfWanted() {
        val s = prefs.speaker.first()
        if (prefs.airPlay.first() && s != null && !s.isDemo) AirPlayService.start(this)
    }

    fun stopCast() = CastService.stop(this)

    companion object { const val CHANNEL_STATUS = "status" }
}

val Context.app get() = applicationContext as SiriumApp
