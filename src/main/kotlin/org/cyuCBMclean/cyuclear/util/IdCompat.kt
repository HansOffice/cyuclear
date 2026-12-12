package org.cyuCBMclean.cyuclear.util

import org.bukkit.Material
import org.bukkit.entity.EntityType
import org.cyuCBMclean.cyuclear.platform.ItemIdBridge
import java.util.EnumMap
import java.util.Locale

object IdCompat {
    private val materialIds: EnumMap<Material, String> = EnumMap<Material, String>(Material::class.java).apply {
        for (material in Material.values()) {
            val id = runCatching { ItemIdBridge.materialId(material) }
                .getOrElse { "minecraft:${material.name.lowercase(Locale.ROOT)}" }
            put(material, id)
        }
    }

    private val entityTypeIds: EnumMap<EntityType, String> = EnumMap<EntityType, String>(EntityType::class.java).apply {
        for (type in EntityType.values()) {
            val id = runCatching { ItemIdBridge.entityTypeId(type) }
                .getOrElse { "minecraft:${type.name.lowercase(Locale.ROOT)}" }
            put(type, id)
        }
    }

    fun materialId(material: Material): String = materialIds[material] ?: runCatching {
        ItemIdBridge.materialId(material)
    }.getOrElse { "minecraft:${material.name.lowercase(Locale.ROOT)}" }

    fun entityTypeId(type: EntityType): String = entityTypeIds[type] ?: runCatching {
        ItemIdBridge.entityTypeId(type)
    }.getOrElse { "minecraft:${type.name.lowercase(Locale.ROOT)}" }

    fun namespace(id: String): String {
        return id.substringBefore(':', "minecraft")
    }
}
