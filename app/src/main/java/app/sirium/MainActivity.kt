package app.sirium

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.sirium.cast.CastService
import app.sirium.playback.CastPhase
import app.sirium.playback.CastState
import app.sirium.playback.SessionHold
import app.sirium.playback.VOLUME_STEP
import app.sirium.setup.SetupModel
import app.sirium.speaker.Link
import app.sirium.speaker.SpeakerRepository.Selection
import app.sirium.speaker.isDemo
import app.sirium.ui.FindScreen
import app.sirium.ui.LicencesPage
import app.sirium.ui.LogPage
import app.sirium.ui.PlayerActions
import app.sirium.ui.PlayerScreen
import app.sirium.ui.SettingsActions
import app.sirium.ui.SettingsScreen
import app.sirium.ui.SetupActions
import app.sirium.ui.SetupScreen
import app.sirium.ui.SiriumTheme
import app.sirium.ui.SourceActions
import app.sirium.ui.SourcesScreen
import kotlinx.coroutines.launch

private enum class Tab(val label: String, val icon: Int) {
    PLAYER("Player", R.drawable.ic_music), SOURCES("Sources", R.drawable.ic_sources), SETTINGS("Settings", R.drawable.ic_tune)
}

private enum class Over { NONE, FIND, SETUP, LOG, LICENCES }

class MainActivity : ComponentActivity() {
    private val setup by viewModels<SetupModel>()
    private val session by lazy { SessionHold(this) }
    private var batteryRestricted by mutableStateOf(false)

    private val captureConsent = registerForActivityResult(StartActivityForResult()) { result ->
        result.data?.takeIf { result.resultCode == RESULT_OK }?.let { CastService.start(this, it) }
    }
    private val castPermissions = registerForActivityResult(RequestMultiplePermissions()) {
        if (granted(Manifest.permission.RECORD_AUDIO)) askToCapture()
        else app.cast.value = CastState(CastPhase.PROBLEM, "Android needs the audio permission to capture sound. The microphone is not used.")
    }
    private val airPlayPermission = registerForActivityResult(RequestMultiplePermissions()) { app.setAirPlay(true) }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { Root() }
    }

    override fun onStart() {
        super.onStart()
        app.speaker.hold()
        session.start()
        app.speaker.retryNow()
        batteryRestricted = !getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        lifecycleScope.launch { app.startAirPlayIfWanted() }
    }

    override fun onStop() {
        session.stop()
        app.speaker.release()
        super.onStop()
    }

    /** With the app open the keys always mean the speaker, even when nothing is playing. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val step = when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> VOLUME_STEP
            KeyEvent.KEYCODE_VOLUME_DOWN -> -VOLUME_STEP
            else -> return super.onKeyDown(keyCode, event)
        }
        if (app.speaker.state.value.link != Link.ONLINE) return super.onKeyDown(keyCode, event)
        app.speaker.changeVolume(step)
        return true
    }

    @Composable
    private fun Root() {
        val selection by app.speaker.selection.collectAsStateWithLifecycle()
        val speaker by app.speaker.state.collectAsStateWithLifecycle()
        val playback by app.playback.collectAsStateWithLifecycle()
        val art by app.artwork.collectAsStateWithLifecycle()
        val cast by app.cast.collectAsStateWithLifecycle()
        val airPlay by app.airPlay.state.collectAsStateWithLifecycle()
        val airPlayOn by app.prefs.airPlay.collectAsStateWithLifecycle(false)
        val artColors by app.prefs.artColors.collectAsStateWithLifecycle(true)
        var tab by rememberSaveable { mutableStateOf(Tab.PLAYER) }
        var over by rememberSaveable { mutableStateOf(Over.NONE) }
        val selected = (selection as? Selection.Ready)?.speaker

        SiriumTheme(art?.seed.takeIf { artColors }) {
            val first = selection is Selection.Ready && selected == null
            BackHandler(over != Over.NONE || (tab != Tab.PLAYER && !first)) {
                if (over == Over.SETUP) setup.reset()
                if (over != Over.NONE) over = Over.NONE else tab = Tab.PLAYER
            }
            Scaffold(bottomBar = {
                if (selected != null && over == Over.NONE) NavigationBar {
                    Tab.entries.forEach {
                        NavigationBarItem(tab == it, { tab = it }, { Icon(painterResource(it.icon), null) }, label = { Text(it.label) })
                    }
                }
            }) { padding ->
                val body = Modifier.padding(padding)
                when {
                    selection is Selection.Loading -> Box(Modifier.fillMaxSize())
                    over == Over.SETUP -> {
                        val step by setup.step.collectAsStateWithLifecycle()
                        SetupScreen(step, SetupActions(setup::join, setup::rescan, setup::send, setup::reset,
                            done = { app.speaker.select(it); setup.reset(); over = Over.NONE; tab = Tab.PLAYER },
                            close = { setup.reset(); over = Over.NONE }), body)
                    }
                    over == Over.FIND || first -> {
                        val wifi by app.speaker.wifi.collectAsStateWithLifecycle()
                        FindScreen(wifi, { app.speaker.select(it); over = Over.NONE; tab = Tab.PLAYER }, { over = Over.SETUP }, body)
                    }
                    over == Over.LOG -> {
                        val log by app.airPlay.log.collectAsStateWithLifecycle()
                        LogPage(log, { over = Over.NONE }, body)
                    }
                    over == Over.LICENCES -> LicencesPage(remember { assets.open("licences.txt").bufferedReader().readText() }, { over = Over.NONE }, body)
                    tab == Tab.PLAYER -> PlayerScreen(speaker, playback, cast, art, PlayerActions(
                        app.controls::toggle, app.controls::next, app.controls::previous, app.speaker::seek,
                        app.speaker::setVolume, app.speaker::setMuted, app.speaker::retryNow, { tab = Tab.SOURCES },
                    ), body)
                    tab == Tab.SOURCES -> SourcesScreen(
                        speaker.name.ifEmpty { "your speaker" }, selected?.isDemo == true, speaker.link == Link.ONLINE, airPlayOn, airPlay, cast,
                        batteryRestricted, remember { packageManager.getLaunchIntentForPackage(SPOTIFY) != null },
                        SourceActions(::switchAirPlay, ::startCast, app::stopCast, ::openSpotify, ::askForBackground), body,
                    )
                    else -> SettingsScreen(speaker, artColors, SettingsActions(
                        app.speaker::rename, app.speaker::setChannel, app.speaker::setSpeechTone,
                        { on -> app.scope.launch { app.prefs.setArtColors(on) } },
                        { over = Over.FIND }, { over = Over.SETUP }, { over = Over.LOG }, { over = Over.LICENCES },
                    ), body)
                }
            }
        }
    }

    private fun granted(permission: String) = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private val notifications = if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray()

    private fun switchAirPlay(on: Boolean) {
        if (on && notifications.any { !granted(it) }) airPlayPermission.launch(notifications) else app.setAirPlay(on)
    }

    private fun startCast() {
        val missing = (notifications + Manifest.permission.RECORD_AUDIO).filterNot(::granted)
        if (missing.isEmpty()) askToCapture() else castPermissions.launch(missing.toTypedArray())
    }

    private fun askToCapture() {
        val manager = getSystemService(MediaProjectionManager::class.java)
        // Sharing a single app would capture only that app's sound
        captureConsent.launch(
            if (Build.VERSION.SDK_INT >= 34) manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            else manager.createScreenCaptureIntent(),
        )
    }

    private fun openSpotify() { packageManager.getLaunchIntentForPackage(SPOTIFY)?.let(::startActivity) }

    @SuppressLint("BatteryLife") // a home audio bridge is what this exemption is meant for; the user confirms it
    private fun askForBackground() {
        startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
    }

    private companion object { const val SPOTIFY = "com.spotify.music" }
}
