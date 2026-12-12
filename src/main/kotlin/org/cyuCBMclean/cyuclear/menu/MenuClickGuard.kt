package org.cyuCBMclean.cyuclear.menu

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

internal object MenuClickGuard {
    private const val COOLDOWN_MILLIS = 250L
    private val lastClickAt = ConcurrentHashMap<UUID, Long>()

    fun allow(playerId: UUID): Boolean {
        val now = System.currentTimeMillis()
        val previous = lastClickAt[playerId]
        if (previous != null && now - previous < COOLDOWN_MILLIS) {
            return false
        }
        lastClickAt[playerId] = now
        return true
    }

    fun onQuit(playerId: UUID) {
        lastClickAt.remove(playerId)
    }

    fun clear() {
        lastClickAt.clear()
    }
}
