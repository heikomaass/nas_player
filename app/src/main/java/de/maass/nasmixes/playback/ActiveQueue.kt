package de.maass.nasmixes.playback

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Paths of the tracks currently in the player's queue (in this process).
 * Cleanup must not delete their files, even if their mix was just replaced:
 * a mix refresh at night may run while you are listening to yesterday's mix.
 * Those files are removed by the next cleanup once they left the queue.
 */
@Singleton
class ActiveQueue @Inject constructor() {
    @Volatile
    var paths: Set<String> = emptySet()
}
