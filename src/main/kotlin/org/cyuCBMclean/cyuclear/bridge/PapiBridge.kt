package org.cyuCBMclean.cyuclear.bridge

import org.bukkit.Bukkit
import org.bukkit.entity.Player

internal object PapiBridge {

    @Volatile
    private var expansion: Any? = null

    fun register(): Boolean {
        if (!Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) return false
        unregister()
        val hook = PapiHook()
        if (hook.register()) {
            expansion = hook
            return true
        }
        return false
    }

    fun applyPlaceholders(player: Player, text: String): String {
        if (!Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) return text
        return runCatching { PapiHook.applyPlaceholders(player, text) }.getOrDefault(text)
    }

    fun unregister() {
        val current = expansion ?: return
        expansion = null
        runCatching {
            current.javaClass.getMethod("unregister").invoke(current)
        }
    }
}
