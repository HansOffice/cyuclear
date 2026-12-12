package org.cyuCBMclean.cyuclear.platform

import org.bukkit.NamespacedKey
import org.bukkit.Registry
import org.bukkit.Sound
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.meta.ItemMeta
import java.util.Locale

object MenuVisualBridge {
    private val soundByKey: Map<String, Sound> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val map = HashMap<String, Sound>(2048)
        for (sound in Registry.SOUNDS) {
            val key = Registry.SOUNDS.getKey(sound)?.key?.lowercase(Locale.ROOT) ?: continue
            map[key] = sound
            map[key.replace('.', '_')] = sound
        }
        map
    }

    fun hideTooltip(meta: ItemMeta) {
        meta.isHideTooltip = true
    }

    fun applyGlow(meta: ItemMeta) {
        meta.setEnchantmentGlintOverride(true)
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

    fun resolveSound(name: String): Sound? {
        val clean = name.trim()
            .lowercase(Locale.ROOT)
            .removePrefix("minecraft:")
            .substringAfterLast(':')
            .replace('-', '_')
            .replace(' ', '_')
        if (clean.isEmpty()) return null
        soundByKey[clean]?.let { return it }
        soundByKey[clean.replace('.', '_')]?.let { return it }
        return runCatching {
            Registry.SOUNDS.get(NamespacedKey.minecraft(clean.replace('_', '.')))
        }.getOrNull()
    }
}
