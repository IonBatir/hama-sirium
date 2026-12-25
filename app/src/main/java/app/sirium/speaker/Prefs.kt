package app.sirium.speaker

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.sirium.protocol.Channel
import app.sirium.protocol.FoundSpeaker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val Context.store by preferencesDataStore("sirium")

const val DEMO_IP = "demo"
val FoundSpeaker.isDemo get() = ip == DEMO_IP

/** The few things worth remembering between launches. Never holds passwords. */
class Prefs(private val context: Context) {
    val speaker: Flow<FoundSpeaker?> = read { p ->
        p[IP]?.let {
            FoundSpeaker(
                it, p[PORT] ?: 7777, p[NAME] ?: "Speaker", p[ID].orEmpty(), p[FIRMWARE].orEmpty(),
                Channel.entries.firstOrNull { c -> c.name == p[CHANNEL] } ?: Channel.STEREO,
            )
        }
    }
    val airPlay: Flow<Boolean> = read { it[AIRPLAY] ?: false }
    val artColors: Flow<Boolean> = read { it[ART_COLORS] ?: true }

    suspend fun setSpeaker(s: FoundSpeaker?) {
        context.store.edit {
            if (s == null) {
                it.remove(IP)
            } else {
                it[IP] = s.ip
                it[PORT] = s.port
                it[NAME] = s.name
                it[ID] = s.id
                it[FIRMWARE] = s.firmware
                it[CHANNEL] = s.channel.name
            }
        }
    }

    suspend fun setAirPlay(on: Boolean) { context.store.edit { it[AIRPLAY] = on } }
    suspend fun setArtColors(on: Boolean) { context.store.edit { it[ART_COLORS] = on } }

    private fun <T> read(block: (Preferences) -> T) = context.store.data.map(block).distinctUntilChanged()

    private companion object {
        val IP = stringPreferencesKey("ip")
        val PORT = intPreferencesKey("port")
        val NAME = stringPreferencesKey("name")
        val ID = stringPreferencesKey("id")
        val FIRMWARE = stringPreferencesKey("firmware")
        val CHANNEL = stringPreferencesKey("channel")
        val AIRPLAY = booleanPreferencesKey("airplay")
        val ART_COLORS = booleanPreferencesKey("artColors")
    }
}
