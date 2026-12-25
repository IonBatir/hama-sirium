package app.sirium.speaker

/**
 * While someone drags the volume, the speaker still reports the values it passed a moment ago.
 * This holds those back so the slider does not jump, then lets the speaker's last word win.
 */
class VolumeGate(private val holdMs: Long = 700, private val now: () -> Long) {
    private var changedAt = Long.MIN_VALUE / 2
    private var heldBack: Int? = null

    @Synchronized fun localChange() { changedAt = now(); heldBack = null }

    /** True if a value reported by the speaker should be shown now. */
    @Synchronized fun accept(volume: Int): Boolean {
        if (now() - changedAt >= holdMs) return true
        heldBack = volume
        return false
    }

    /** The value to settle on once the hold has passed, if the speaker reported one meanwhile. */
    @Synchronized fun settle(): Int? = if (now() - changedAt >= holdMs) heldBack.also { heldBack = null } else null
}
