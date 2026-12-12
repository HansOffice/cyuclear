package org.cyuCBMclean.cyuclear.platform

import org.bukkit.Sound
import org.bukkit.enchantments.Enchantment
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.meta.ItemMeta

object MenuVisualBridge {
    fun hideTooltip(meta: ItemMeta) {
    }

    fun applyGlow(meta: ItemMeta) {
        meta.addEnchant(Enchantment.DURABILITY, 1, true)
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS)
    }

    fun applyHideFlags(meta: ItemMeta, flags: List<String>) {
        if (flags.isEmpty()) return
        if (flags.any { it.equals("all", ignoreCase = true) }) {
            runCatching { meta.addItemFlags(*ItemFlag.values()) }
            return
        }
        for (raw in flags) {
            val flag = ItemFlag.values().firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: continue
            runCatching { meta.addItemFlags(flag) }
        }
    }

    fun resolveSound(name: String): Sound? = null
}
