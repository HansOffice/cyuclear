package org.cyuCBMclean.cyuclear.platform

import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.block.Block
import org.bukkit.block.data.Powerable
import org.bukkit.entity.EntityType
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Minecart
import org.bukkit.entity.Villager
import org.bukkit.entity.memory.MemoryKey
import org.bukkit.event.entity.EntityDamageByEntityEvent
import java.util.EnumSet
import kotlin.math.abs

object HeuristicBridge {

    private val TARGET_RAIL_MATERIALS: EnumSet<Material> = materialSetOf(
        "POWERED_RAIL", "DETECTOR_RAIL", "ACTIVATOR_RAIL"
    )

    private val WORKSTATION_MATERIALS: EnumSet<Material> = materialSetOf(
        "LECTERN", "BLAST_FURNACE", "SMOKER", "CARTOGRAPHY_TABLE", "BREWING_STAND",
        "COMPOSTER", "BARREL", "FLETCHING_TABLE", "CAULDRON", "WATER_CAULDRON",
        "LAVA_CAULDRON", "POWDER_SNOW_CAULDRON", "SMITHING_TABLE", "LOOM",
        "STONECUTTER", "GRINDSTONE"
    )

    private val BED_MATERIALS: EnumSet<Material> = EnumSet.noneOf(Material::class.java).apply {
        for (m in Material.values()) {
            val n = m.name
            if (n.endsWith("_BED") || n == "BED" || n == "BED_BLOCK") add(m)
        }
    }

    private val OBSTRUCTING_MATERIALS: EnumSet<Material> = EnumSet.noneOf(Material::class.java).apply {
        addAll(WORKSTATION_MATERIALS)
        for (m in Material.values()) {
            val n = m.name
            if (n == "FENCE" || n.endsWith("_FENCE") ||
                n == "FENCE_GATE" || n.endsWith("_FENCE_GATE") ||
                n == "TRAPDOOR" || n == "TRAP_DOOR" || n.endsWith("_TRAPDOOR") ||
                n.endsWith("_WALL") || n.endsWith("_PANE") || n.contains("GLASS") ||
                n.endsWith("_SLAB") || n.endsWith("_STAIRS") || n.endsWith("_DOOR") ||
                n == "IRON_BARS" || n == "BARRIER" || m.isSolid || m.isOccluding
            ) {
                add(m)
            }
        }
    }

    private val THREATENING_MOBS: EnumSet<EntityType> = EnumSet.noneOf(EntityType::class.java).apply {
        for (name in arrayOf(
            "ZOMBIE", "DROWNED", "HUSK", "ZOMBIE_VILLAGER",
            "PILLAGER", "VINDICATOR", "RAVAGER", "EVOKER", "VEX", "ILLUSIONER"
        )) {
            runCatching { EntityType.valueOf(name) }.getOrNull()?.let(::add)
        }
    }

    private val CARDINAL_DX = intArrayOf(1, -1, 0, 0)
    private val CARDINAL_DZ = intArrayOf(0, 0, 1, -1)

    @Suppress("UNCHECKED_CAST")
    private val isPanickingKey: MemoryKey<Boolean>? =
        runCatching { MemoryKey.getByKey(NamespacedKey.minecraft("is_panicking")) as? MemoryKey<Boolean> }.getOrNull()
    @Suppress("UNCHECKED_CAST")
    private val dangerDetectedKey: MemoryKey<Boolean>? =
        runCatching { MemoryKey.getByKey(NamespacedKey.minecraft("danger_detected_recently")) as? MemoryKey<Boolean> }.getOrNull()
    @Suppress("UNCHECKED_CAST")
    private val golemDetectedKey: MemoryKey<Boolean>? =
        runCatching { MemoryKey.getByKey(NamespacedKey.minecraft("golem_detected_recently")) as? MemoryKey<Boolean> }.getOrNull()

    fun isTradedVillager(villager: Villager): Boolean {
        if (villager.villagerExperience > 0) return true
        return villager.recipes.any { it.uses > 0 }
    }

    fun isWorkstationVillager(villager: Villager): Boolean {
        val profession = villager.profession
        if (profession == Villager.Profession.NONE || profession == Villager.Profession.NITWIT) {
            return false
        }
        val loc = villager.location
        val world = loc.world ?: return false
        val cx = loc.blockX
        val cy = loc.blockY
        val cz = loc.blockZ
        val baseChunkX = cx shr 4
        val baseChunkZ = cz shr 4

        var hasWorkstation = false
        outer@ for (dx in -1..1) {
            val bx = cx + dx
            if ((bx shr 4) != baseChunkX) continue
            for (dz in -1..1) {
                val bz = cz + dz
                if ((bz shr 4) != baseChunkZ) continue
                for (dy in -1..1) {
                    if (world.getBlockAt(bx, cy + dy, bz).type in WORKSTATION_MATERIALS) {
                        hasWorkstation = true
                        break@outer
                    }
                }
            }
        }
        if (!hasWorkstation) return false

        var obstructedCount = 0
        for (i in 0 until 4) {
            val bx = cx + CARDINAL_DX[i]
            val bz = cz + CARDINAL_DZ[i]
            if ((bx shr 4) != baseChunkX || (bz shr 4) != baseChunkZ) continue
            val footBlock = world.getBlockAt(bx, cy, bz)
            val eyeBlock = world.getBlockAt(bx, cy + 1, bz)
            if (isObstructed(footBlock) || isObstructed(eyeBlock)) {
                obstructedCount++
                if (obstructedCount >= 2) return true
            }
        }
        return false
    }

    fun isIronFarmVillager(villager: Villager): Boolean {
        val loc = villager.location
        val world = loc.world ?: return false
        val vx = loc.x
        val vy = loc.y
        val vz = loc.z
        val cx = loc.blockX
        val cy = loc.blockY
        val cz = loc.blockZ
        val baseChunkX = cx shr 4
        val baseChunkZ = cz shr 4

        var villagerCount = 1
        var hasThreateningMob = false
        for (e in loc.chunk.entities) {
            if (e === villager) continue
            val el = e.location
            val dx = el.x - vx
            val dz = el.z - vz
            if (dx * dx + dz * dz > 100.0 || abs(el.y - vy) > 5.0) continue
            if (e is Villager) {
                villagerCount++
            } else if (!hasThreateningMob && e is LivingEntity && e.type in THREATENING_MOBS) {
                hasThreateningMob = true
            }
            if (hasThreateningMob && villagerCount >= 3) return true
        }

        if (villagerCount < 2) return false
        if (isVillagerPanicking(villager)) return true
        if (!hasThreateningMob) return false

        for (dx in -4..4) {
            val bx = cx + dx
            if ((bx shr 4) != baseChunkX) continue
            for (dz in -4..4) {
                val bz = cz + dz
                if ((bz shr 4) != baseChunkZ) continue
                for (dy in -2..2) {
                    if (world.getBlockAt(bx, cy + dy, bz).type in BED_MATERIALS) {
                        return true
                    }
                }
            }
        }
        return false
    }

    fun isPoweredVehicle(minecart: Minecart): Boolean {
        val blockAt = minecart.location.block
        val blockBelow = blockAt.getRelative(0, -1, 0)
        val rail = when {
            blockAt.type in TARGET_RAIL_MATERIALS -> blockAt
            blockBelow.type in TARGET_RAIL_MATERIALS -> blockBelow
            else -> null
        } ?: return false
        return (rail.blockData as? Powerable)?.isPowered == true || rail.isBlockPowered
    }

    private fun isVillagerPanicking(villager: Villager): Boolean {
        isPanickingKey?.let { if (villager.getMemory(it) == true) return true }
        dangerDetectedKey?.let { if (villager.getMemory(it) == true) return true }
        golemDetectedKey?.let { if (villager.getMemory(it) == true) return true }
        if (villager.noDamageTicks > 0) {
            val cause = villager.lastDamageCause
            if (cause is EntityDamageByEntityEvent && cause.damager.type in THREATENING_MOBS) {
                return true
            }
        }
        return false
    }

    private fun isObstructed(block: Block): Boolean {
        return block.type in OBSTRUCTING_MATERIALS || !block.isPassable
    }

    private fun materialSetOf(vararg names: String): EnumSet<Material> =
        EnumSet.noneOf(Material::class.java).apply {
            for (name in names) {
                runCatching { Material.valueOf(name) }.getOrNull()?.let(::add)
            }
        }
}
