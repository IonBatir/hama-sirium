package app.sirium.airplay

enum class AirPlayPhase { OFF, STARTING, READY, CONNECTED, PLAYING, PROBLEM }

data class AirPlayState(
    val phase: AirPlayPhase = AirPlayPhase.OFF,
    val name: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    /** Path of the latest cover, and a counter because the bridge reuses file names. */
    val artPath: String = "",
    val artVersion: Int = 0,
    val problem: String = "",
) {
    val on get() = phase != AirPlayPhase.OFF
    val active get() = phase == AirPlayPhase.CONNECTED || phase == AirPlayPhase.PLAYING

    /** Applies one "@event<TAB>a<TAB>b<TAB>c" line from the bridge (see bridge/android.patch). */
    fun apply(line: String): AirPlayState {
        val f = line.removePrefix("@").split('\t')
        fun arg(i: Int) = f.getOrElse(i) { "" }.trim()
        return when (f[0]) {
            "ready" -> AirPlayState(AirPlayPhase.READY, name = arg(1))
            "lost" -> AirPlayState(AirPlayPhase.PROBLEM, problem = "The speaker stopped answering")
            // A new sender must not inherit the previous one's track
            "stream" -> AirPlayState(AirPlayPhase.CONNECTED, name = name, artVersion = artVersion)
            "play" -> copy(phase = AirPlayPhase.PLAYING)
            "flush" -> if (active) copy(phase = AirPlayPhase.CONNECTED) else this
            "stop" -> AirPlayState(AirPlayPhase.READY, name = name, artVersion = artVersion)
            "metadata" ->
                if (arg(1) == title && arg(2) == artist && arg(3) == album) this
                else copy(title = arg(1), artist = arg(2), album = arg(3))
            "artwork" -> copy(artPath = arg(1), artVersion = artVersion + 1)
            else -> this
        }
    }
}
