package org.cyuCBMclean.cyuclear.platform

import org.bukkit.Material
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.BlockStateMeta

object ContainerContentsBridge {
    fun isNonEmpty(stack: ItemStack): Boolean {
        val meta = stack.itemMeta ?: return false
        if (meta is BlockStateMeta) {
            val state = meta.blockState
            if (state is InventoryHolder) {
                return state.inventory.contents.any { it != null && it.type != Material.AIR }
            }
        }
        return false
    }
}
