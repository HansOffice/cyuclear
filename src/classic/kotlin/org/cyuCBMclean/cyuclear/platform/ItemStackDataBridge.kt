package org.cyuCBMclean.cyuclear.platform

import org.bukkit.inventory.ItemStack

object ItemStackDataBridge {
    val supportsRaw: Boolean = false

    fun encode(item: ItemStack): ByteArray? = null

    fun decode(bytes: ByteArray): ItemStack = throw UnsupportedOperationException("Raw item serialization is unavailable on classic")
}
