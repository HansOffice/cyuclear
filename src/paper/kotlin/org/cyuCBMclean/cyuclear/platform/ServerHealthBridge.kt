package org.cyuCBMclean.cyuclear.platform

import org.bukkit.Bukkit

object ServerHealthBridge {
    fun sample(): ServerHealthSnapshot? {
        val tps = Bukkit.getTPS()
        if (tps.isEmpty()) return null
        return ServerHealthSnapshot(tps[0], Bukkit.getAverageTickTime())
    }
}
