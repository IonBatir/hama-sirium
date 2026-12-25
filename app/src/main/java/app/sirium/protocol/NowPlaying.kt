package app.sirium.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** What the speaker says it is playing (MID 42, "CMD ID" 3). */
data class NowPlaying(
    val title: String, val artist: String, val album: String,
    val artUrl: String, val playUrl: String,
    val source: Int?, val playState: Int?,
    val durationMs: Long,
    val canSeek: Boolean, val canPrevious: Boolean, val canNext: Boolean,
)

object NowPlayingParser {
    fun parse(json: String): NowPlaying? {
        val root = runCatching { Json.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return null
        if (root.int("CMD ID") != 3) return null
        val c = root["Window CONTENTS"] as? JsonObject ?: return null
        return NowPlaying(
            c.text("TrackName"), c.text("Artist"), c.text("Album"), c.text("CoverArtUrl"), c.text("PlayUrl"),
            c.int("Current Source"), c.int("PlayState"), c.int("TotalTime")?.toLong()?.coerceAtLeast(0) ?: 0,
            c.flag("Seek"), c.flag("Prev"), c.flag("Next"),
        )
    }

    private fun JsonObject.primitive(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull

    /** The 1000ABT sends the literal string "null" for missing values. */
    private fun JsonObject.text(key: String) = primitive(key)?.trim()?.takeUnless { it.equals("null", true) }.orEmpty()
    private fun JsonObject.int(key: String) = primitive(key)?.toDoubleOrNull()?.toInt()
    private fun JsonObject.flag(key: String) = primitive(key) in setOf("true", "1")
}

enum class Source(val id: Int) {
    NONE(0), AIRPLAY(1), STREAM(2), SPOTIFY(4), BLUETOOTH(19), EXTERNAL(25), ALEXA(28), OTHER(-1);

    companion object {
        fun of(id: Int) = entries.firstOrNull { it.id == id } ?: OTHER
    }
}

enum class PlayState(val id: Int) {
    PLAYING(0), STOPPED(1), PAUSED(2), IDLE(4);

    companion object {
        fun of(id: Int) = entries.firstOrNull { it.id == id } ?: IDLE
    }
}
