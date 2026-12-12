package org.cyuCBMclean.cyuclear.platform

import org.bukkit.inventory.meta.ItemMeta

object CustomModelDataBridge {
    fun read(meta: ItemMeta): Int? = if (meta.hasCustomModelData()) meta.customModelData else null

    fun write(meta: ItemMeta, value: Int): Boolean {
        meta.setCustomModelData(value)
        return true
    }
}
