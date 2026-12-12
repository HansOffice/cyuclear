package org.cyuCBMclean.cyuclear.service

import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.entity.ArmorStand
import org.bukkit.entity.EnderDragon
import org.bukkit.entity.Entity
import org.bukkit.entity.EntityType
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.entity.Tameable
import org.bukkit.entity.Villager
import org.bukkit.entity.Wither
import org.bukkit.event.entity.EntitySpawnEvent
import org.cyuCBMclean.cyuclear.bridge.ModEnvironment
import org.cyuCBMclean.cyuclear.bridge.pokemon.PokemonEntityHook
import org.cyuCBMclean.cyuclear.config.Settings
import org.cyuCBMclean.cyuclear.platform.EntityStateBridge
import org.cyuCBMclean.cyuclear.util.EntityUtils

object MobStackService {

    private data class GroupKey(
        val packedBlock: Long,
        val type: EntityType?
    )

    private val protectedTypeNames = setOf("WARDEN", "WANDERING_TRADER", "ELDER_GUARDIAN")

    fun onEntitySpawn(event: EntitySpawnEvent) {
        if (!ActivationService.isActive() || !Settings.mobStackEnabled || !Settings.mobStackBlockSpawn) return
        val limit = Settings.mobStackMaxPerBlock
        if (limit <= 0) return

        val entity = event.entity
        if (!isCheapCandidate(entity)) return

        val loc = event.location
        val world = loc.world ?: return
        if (!Settings.isWorldEnabled(world.name)) return

        val bx = loc.blockX
        val by = loc.blockY
        val bz = loc.blockZ
        if (!world.isChunkLoaded(bx shr 4, bz shr 4)) return

        val sameTypeOnly = Settings.mobStackSameTypeOnly
        val targetType = entity.type
        val probeLoc = Location(world, 0.0, 0.0, 0.0)
        var sameBlock: ArrayList<Entity>? = null
        for (existing in loc.chunk.entities) {
            if (!existing.isValid || existing === entity) continue
            if (sameTypeOnly && existing.type != targetType) continue
            if (!isCheapCandidate(existing)) continue
            existing.getLocation(probeLoc)
            if (probeLoc.blockX == bx && probeLoc.blockY == by && probeLoc.blockZ == bz) {
                val list = sameBlock ?: ArrayList<Entity>(limit + 1).also { sameBlock = it }
                list.add(existing)
            }
        }
        val candidates = sameBlock ?: return
        if (candidates.size < limit) return
        if (!isHeavyEligible(entity)) return

        var eligibleCount = 0
        for (existing in candidates) {
            if (!isHeavyEligible(existing)) continue
            eligibleCount++
            if (eligibleCount >= limit) {
                event.isCancelled = true
                return
            }
        }
    }

    fun cleanExcessInChunk(entities: Array<Entity>): List<Entity> {
        if (!Settings.mobStackEnabled || !Settings.mobStackCleanOnScan) return emptyList()
        val limit = Settings.mobStackMaxPerBlock
        if (limit <= 0) return emptyList()

        val sameTypeOnly = Settings.mobStackSameTypeOnly
        var probeLoc: Location? = null
        var byGroup: HashMap<GroupKey, ArrayList<LivingEntity>>? = null
        for (entity in entities) {
            if (!entity.isValid || entity !is LivingEntity) continue
            if (!isCheapCandidate(entity)) continue
            val loc = probeLoc?.also { entity.getLocation(it) } ?: entity.location.also { probeLoc = it }
            val key = GroupKey(packBlock(loc.blockX, loc.blockY, loc.blockZ), if (sameTypeOnly) entity.type else null)
            val map = byGroup ?: HashMap<GroupKey, ArrayList<LivingEntity>>().also { byGroup = it }
            map.getOrPut(key) { ArrayList() }.add(entity)
        }

        val groups = byGroup ?: return emptyList()
        val excess = ArrayList<Entity>()
        for (candidates in groups.values) {
            if (candidates.size <= limit) continue
            val eligible = ArrayList<LivingEntity>(candidates.size)
            for (mob in candidates) {
                if (isHeavyEligible(mob)) eligible.add(mob)
            }
            if (eligible.size <= limit) continue
            eligible.sortWith(
                compareByDescending<LivingEntity> { hasEquipment(it) }
                    .thenBy { it.ticksLived }
            )
            for (i in limit until eligible.size) {
                excess.add(eligible[i])
            }
        }
        return excess
    }

    private fun isCheapCandidate(entity: Entity): Boolean {
        if (entity !is LivingEntity) return false
        if (entity is Player || entity is ArmorStand || entity is Villager || entity is EnderDragon || entity is Wither) return false
        if (entity.type.name in protectedTypeNames) return false
        if (entity.hasMetadata("NPC")) return false
        if (entity.customName != null) return false
        if (entity.isLeashed) return false
        if (EntityStateBridge.hasPassengers(entity)) return false
        if (entity is Tameable && entity.isTamed) return false
        return true
    }

    private fun isHeavyEligible(entity: Entity): Boolean {
        if (EntityStateBridge.isPersistent(entity) || EntityStateBridge.isInRaid(entity)) return false
        val id = EntityUtils.getNamespaceId(entity)
        if (PokemonEntityHook.isPokemonEntity(entity, id) || PokemonEntityHook.evaluateProtection(entity, id) != null) return false
        if (ModEnvironment.isModProtectedForLimits(entity, id)) return false
        if (EntityUtils.getMythicInternalName(entity) != null) return false
        if (EntityUtils.isCraftEngineFurniture(entity)) return false
        if (CleanupFilter.isEntityProtectedForStack(entity, id)) return false
        return true
    }

    private val offHandMethod: java.lang.reflect.Method? = runCatching {
        org.bukkit.inventory.EntityEquipment::class.java.getMethod("getItemInOffHand")
    }.getOrNull()

    private fun hasEquipment(entity: LivingEntity): Boolean {
        val eq = entity.equipment ?: return false
        for (item in eq.armorContents) {
            if (item != null && item.type != Material.AIR) return true
        }
        val hand = eq.itemInHand
        if (hand != null && hand.type != Material.AIR) return true
        val off = offHandMethod?.let { runCatching { it.invoke(eq) as? org.bukkit.inventory.ItemStack }.getOrNull() }
        return off != null && off.type != Material.AIR
    }

    private fun packBlock(x: Int, y: Int, z: Int): Long {
        return ((x.toLong() and 0x3FFFFFFL) shl 38) or ((z.toLong() and 0x3FFFFFFL) shl 12) or (y.toLong() and 0xFFFL)
    }
}
