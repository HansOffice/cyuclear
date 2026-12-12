package org.cyuCBMclean.cyuclear.platform

import org.bukkit.Bukkit

object ServerHealthBridge {
    private val tpsMethod by lazy {
        runCatching { Bukkit.getServer().javaClass.getMethod("getTPS") }.getOrNull()
    }

    private val msptMethod by lazy {
        runCatching { Bukkit.getServer().javaClass.getMethod("getAverageTickTime") }.getOrNull()
    }

    fun sample(): ServerHealthSnapshot? {
        val method = tpsMethod ?: return null
        val tps = runCatching { method.invoke(Bukkit.getServer()) as? DoubleArray }.getOrNull() ?: return null
        if (tps.isEmpty()) return null
        val mspt = msptMethod?.let { m ->
            runCatching { (m.invoke(Bukkit.getServer()) as? Number)?.toDouble() }.getOrNull()
        } ?: 0.0
        return ServerHealthSnapshot(tps[0], mspt)
    }
}
