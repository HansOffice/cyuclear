package org.cyuCBMclean.cyuclear.bridge

import org.bukkit.Bukkit
import org.bukkit.entity.Entity
import org.cyuCBMclean.cyuclear.config.Settings
import java.lang.reflect.Method
import java.util.Locale
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap

object ModEnvironment {

    private const val MAX_CACHE_SIZE = 2048
    private val namespacePattern = Regex("^[a-z0-9_.-]+:[a-z0-9_./-]+$")
    private val entityTypeIdCache = ConcurrentHashMap<Any, String>()
    private val handleMethodCache = ConcurrentHashMap<Class<*>, Optional<Method>>()
    private val getTypeMethodCache = ConcurrentHashMap<Class<*>, Optional<Method>>()
    private val descIdMethodCache = ConcurrentHashMap<Class<*>, Optional<Method>>()

    @Volatile
    var hasCobblemon: Boolean = false
        private set

    @Volatile
    var hasPixelmon: Boolean = false
        private set

    @Volatile
    var isModdedServer: Boolean = false
        private set

    fun reload() {
        entityTypeIdCache.clear()
        handleMethodCache.clear()
        getTypeMethodCache.clear()
        descIdMethodCache.clear()
        val pm = Bukkit.getPluginManager()
        hasCobblemon = hasClass("com.cobblemon.mod.common.entity.pokemon.PokemonEntity") ||
            pm.getPlugin("Cobblemon") != null
        hasPixelmon = hasClass("com.pixelmonmod.pixelmon.entities.pixelmon.PixelmonEntity") ||
            hasClass("com.pixelmonmod.pixelmon.entities.pixelmon.EntityPixelmon") ||
            pm.getPlugin("Pixelmon") != null
        isModdedServer = hasCobblemon ||
            hasPixelmon ||
            hasClass("net.minecraftforge.fml.ModList") ||
            hasClass("net.neoforged.fml.ModList") ||
            hasClass("net.fabricmc.loader.api.FabricLoader") ||
            hasClass("io.izzel.arclight.api.Arclight") ||
            hasClass("com.mohistmc.MohistMC") ||
            hasClass("catserver.server.CatServer") ||
            hasClass("com.mohistmc.youer.Youer")
    }

    fun resolveModNamespaceId(entity: Entity, bukkitId: String): String {
        if (!isModdedServer) return bukkitId
        if (bukkitId != "minecraft:unknown" && bukkitId != "unknown" && !bukkitId.contains("mod_custom")) {
            return bukkitId
        }
        val handleMethod = handleMethodCache.computeIfAbsent(entity.javaClass) { clazz ->
            Optional.ofNullable(runCatching { clazz.getMethod("getHandle") }.getOrNull())
        }.orElse(null) ?: return bukkitId
        val handle = runCatching { handleMethod.invoke(entity) }.getOrNull() ?: return bukkitId
        val getTypeMethod = getTypeMethodCache.computeIfAbsent(handle.javaClass) { clazz ->
            Optional.ofNullable(runCatching { clazz.getMethod("getType") }.getOrNull())
        }.orElse(null) ?: return bukkitId
        val entityType = runCatching { getTypeMethod.invoke(handle) }.getOrNull() ?: return bukkitId
        entityTypeIdCache[entityType]?.let { return it }
        val resolved = resolveFromEntityType(entityType) ?: bukkitId
        if (entityTypeIdCache.size >= MAX_CACHE_SIZE) entityTypeIdCache.clear()
        entityTypeIdCache[entityType] = resolved
        return resolved
    }

    fun evaluateModProtection(entity: Entity, namespaceId: String): String? {
        if (!Settings.entityModsActive) return null
        val isEn = org.cyuCBMclean.cyuclear.config.Language.isEnglish
        val lower = namespaceId.lowercase(Locale.ROOT)
        if (lower.startsWith("minecraft:") && lower != "minecraft:unknown" && !Settings.modProtectedEntitiesHasVanillaRule) {
            return null
        }
        if (Settings.modProtectUnknownEntities && (lower == "minecraft:unknown" || lower == "unknown")) {
            return if (isEn) "Unknown mod entity protection" else "未知模组实体保护"
        }
        val colon = lower.indexOf(':')
        if (colon > 0) {
            val ns = lower.substring(0, colon)
            if (ns != "minecraft" && ns in Settings.modProtectedNamespaces) {
                return if (isEn) "Mod namespace protection ($ns)" else "模组命名空间保护 ($ns)"
            }
        }
        if (Settings.modProtectedEntityMatcher.matchesNormalized(lower)) {
            return if (isEn) "Mod entity protection" else "模组实体保护"
        }
        return null
    }

    fun isModProtectedForLimits(entity: Entity, namespaceId: String): Boolean {
        if (!Settings.entityModsActive) return false
        return evaluateModProtection(entity, namespaceId) != null
    }

    private fun resolveFromEntityType(entityType: Any): String? {
        return runCatching {
            val descMethod = descIdMethodCache.computeIfAbsent(entityType.javaClass) { clazz ->
                Optional.ofNullable(runCatching { clazz.getMethod("getDescriptionId") }.getOrNull())
            }.orElse(null)
            val desc = descMethod?.let { runCatching { it.invoke(entityType)?.toString() }.getOrNull() }
            extractKey(desc) ?: extractKey(entityType.toString())
        }.getOrNull()
    }

    private fun extractKey(raw: String?): String? {
        val text = raw?.trim()?.lowercase(Locale.ROOT) ?: return null
        if (namespacePattern.matches(text)) return text
        if (text.startsWith("entity.")) {
            val parts = text.removePrefix("entity.").split('.')
            if (parts.size >= 2) {
                val candidate = "${parts[0]}:${parts.drop(1).joinToString("_")}"
                if (namespacePattern.matches(candidate)) return candidate
            }
        }
        return null
    }

    private fun hasClass(name: String): Boolean = runCatching { Class.forName(name) }.isSuccess
}
