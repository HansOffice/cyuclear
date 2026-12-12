package org.cyuCBMclean.cyuclear.platform

import org.bukkit.Bukkit

object ServerHealthBridge {
    fun sample(): ServerHealthSnapshot? {
        val tps = runCatching { Bukkit.getTPS() }.getOrNull()?.firstOrNull()
        val mspt = runCatching { Bukkit.getAverageTickTime() }.getOrNull()
        if (tps == null && mspt == null) return null
        return ServerHealthSnapshot(tps ?: 20.0, mspt ?: 0.0)
    }
}
