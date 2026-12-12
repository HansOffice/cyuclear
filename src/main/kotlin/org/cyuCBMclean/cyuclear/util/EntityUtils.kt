package org.cyuCBMclean.cyuclear.util

import org.bukkit.entity.Entity
import org.cyuCBMclean.cyuclear.bridge.CraftEngineFurnitureHook
import org.cyuCBMclean.cyuclear.bridge.ModEnvironment
import org.cyuCBMclean.cyuclear.bridge.MythicMobsHook
import org.cyuCBMclean.cyuclear.bridge.pokemon.PokemonEntityHook
import org.cyuCBMclean.cyuclear.config.Settings

object EntityUtils {

    @JvmStatic
    fun getNamespaceId(entity: Entity): String {
        val raw = IdCompat.entityTypeId(entity.type)
        return ModEnvironment.resolveModNamespaceId(entity, raw)
    }

    @JvmStatic
    fun getMythicInternalName(entity: Entity): String? {
        if (!Settings.entityMythicEnabled) return null
        return MythicMobsHook.getInternalName(entity)
    }

    @JvmStatic
    fun craftEngineLookup(entity: Entity): CraftEngineFurnitureHook.Lookup {
        if (!Settings.entityCraftEngineEnabled) {
            return CraftEngineFurnitureHook.emptyLookup()
        }
        return CraftEngineFurnitureHook.lookup(entity)
    }

    @JvmStatic
    fun getCraftEngineFurnitureId(entity: Entity): String? = craftEngineLookup(entity).id

    @JvmStatic
    fun isCraftEngineFurniture(entity: Entity): Boolean = craftEngineLookup(entity).related

    @JvmStatic
    fun getFilterIds(entity: Entity, mythicInternalName: String? = getMythicInternalName(entity)): Set<String> {
        val ids = LinkedHashSet<String>()
        val namespaceId = getNamespaceId(entity)
        val ce = craftEngineLookup(entity)
        if (mythicInternalName != null) {
            ids.add("mythic:$mythicInternalName")
            if (!Settings.entityMythicIdOnly) {
                ids.add(namespaceId)
            }
        } else if (ce.related) {
            val ceId = ce.id
            if (ceId != null) {
                ids.add("ce:$ceId")
                ids.add("craftengine:$ceId")
            }
            if (!Settings.entityCraftEngineIdOnly || ceId == null) {
                ids.add(namespaceId)
            }
        } else {
            ids.add(namespaceId)
        }
        ids.addAll(PokemonEntityHook.getFilterIds(entity, namespaceId))
        return ids
    }

    @JvmStatic
    fun shouldIgnoreForChunkLimit(entity: Entity): Boolean = shouldIgnoreExternal(
        entity = entity,
        excludeCraftEngine = Settings.craftEngineExcludeFromChunkLimit,
        excludePokemon = Settings.pokemonExcludeFromChunkLimit,
        excludeMod = Settings.modExcludeFromChunkLimit,
        excludeMythic = Settings.mythicExcludeFromChunkLimit
    )

    @JvmStatic
    fun shouldIgnoreForPanicCount(entity: Entity): Boolean = shouldIgnoreExternal(
        entity = entity,
        excludeCraftEngine = Settings.craftEngineExcludeFromPanicCount,
        excludePokemon = Settings.pokemonExcludeFromPanicCount,
        excludeMod = Settings.modExcludeFromPanicCount,
        excludeMythic = Settings.mythicExcludeFromPanicCount
    )

    private fun shouldIgnoreExternal(
        entity: Entity,
        excludeCraftEngine: Boolean,
        excludePokemon: Boolean,
        excludeMod: Boolean,
        excludeMythic: Boolean
    ): Boolean {
        if (Settings.entityCraftEngineEnabled && excludeCraftEngine && isCraftEngineFurniture(entity)) {
            return true
        }
        val needNamespace = (Settings.entityPokemonActive && excludePokemon) || (Settings.entityModsActive && excludeMod)
        if (needNamespace) {
            val nsId = getNamespaceId(entity)
            if (Settings.entityPokemonActive && excludePokemon && PokemonEntityHook.isPokemonEntity(entity, nsId)) {
                return true
            }
            if (Settings.entityModsActive && excludeMod && ModEnvironment.isModProtectedForLimits(entity, nsId)) {
                return true
            }
        }
        return Settings.entityMythicEnabled && excludeMythic && MythicMobsHook.isMythicMob(entity)
    }
}
