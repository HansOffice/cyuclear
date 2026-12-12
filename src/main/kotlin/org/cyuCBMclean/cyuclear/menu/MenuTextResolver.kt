package org.cyuCBMclean.cyuclear.menu

import org.bukkit.entity.Player
import org.cyuCBMclean.cyuclear.bridge.PapiBridge

object MenuTextResolver {

    fun resolve(player: Player?, source: String): String {
        if (source.isEmpty()) return source
        var text = source
        if (player != null) {
            text = text
                .replace("%player_name%", player.name)
                .replace("%player_uuid%", player.uniqueId.toString())
        }
        if (player == null || '%' !in text) {
            return text
        }
        return PapiBridge.applyPlaceholders(player, text)
    }
}
