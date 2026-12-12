package org.cyuCBMclean.cyuclear.service

import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.entity.Boat
import org.bukkit.entity.Entity
import org.bukkit.entity.Minecart
import org.bukkit.event.Cancellable
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.vehicle.VehicleCreateEvent
import org.bukkit.event.vehicle.VehicleMoveEvent
import org.bukkit.inventory.InventoryHolder
import org.cyuCBMclean.cyuclear.Cyuclear
import org.cyuCBMclean.cyuclear.bridge.StackerBridge
import org.cyuCBMclean.cyuclear.config.Settings
import org.cyuCBMclean.cyuclear.platform.EntityStateBridge
import org.cyuCBMclean.cyuclear.platform.HeuristicBridge
import org.cyuCBMclean.cyuclear.platform.PlatformInfo
import org.cyuCBMclean.cyuclear.scheduler.CyuScheduler
import org.cyuCBMclean.cyuclear.util.EntityUtils
import java.util.concurrent.ConcurrentHashMap

object VehicleStackService {

    private enum class Kind {
        MINECART,
        BOAT
    }

    private data class BlockCooldownKey(
        val world: String,
        val kind: Kind,
        val packed: Long
    )

    private const val MOVE_COOLDOWN_MILLIS = 500L
    private const val MAX_COOLDOWN_ENTRIES = 2048
    private val moveCooldowns = ConcurrentHashMap<BlockCooldownKey, Long>()
    private val moveListenerLock = Any()
    private var moveListenerRegistered = false

    private object MoveListener : Listener {
        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        fun onVehicleMove(event: VehicleMoveEvent) {
            VehicleStackService.onVehicleMove(event)
        }
    }

    fun syncMoveListener() {
        val shouldRegister = ActivationService.isActive() &&
            Settings.vehicleStackEnabled &&
            Settings.vehicleStackCleanOnMove &&
            (Settings.vehicleStackMaxMinecarts > 0 || Settings.vehicleStackMaxBoats > 0)
        synchronized(moveListenerLock) {
            if (shouldRegister && !moveListenerRegistered) {
                Bukkit.getPluginManager().registerEvents(MoveListener, Cyuclear.instance)
                moveListenerRegistered = true
            } else if (!shouldRegister && moveListenerRegistered) {
                HandlerList.unregisterAll(MoveListener)
                moveListenerRegistered = false
            }
        }
    }

    fun unregisterMoveListener() {
        synchronized(moveListenerLock) {
            if (moveListenerRegistered) {
                HandlerList.unregisterAll(MoveListener)
                moveListenerRegistered = false
            }
        }
    }

    fun onVehicleCreate(event: VehicleCreateEvent) {
        if (!ActivationService.isActive() || !Settings.vehicleStackEnabled || !Settings.vehicleStackBlockCreate) return
        val vehicle = event.vehicle
        val kind = kindOf(vehicle) ?: return
        val limit = limitOf(kind)
        if (limit <= 0) return

        val loc = vehicle.location
        val world = loc.world ?: return
        if (!Settings.isWorldEnabled(world.name)) return

        val bx = loc.blockX
        val by = loc.blockY
        val bz = loc.blockZ
        if (!world.isChunkLoaded(bx shr 4, bz shr 4)) return
        val probeLoc = Location(world, 0.0, 0.0, 0.0)
        var count = 0
        for (entity in loc.chunk.entities) {
            if (!entity.isValid || entity === vehicle || kindOf(entity) != kind) continue
            entity.getLocation(probeLoc)
            if (probeLoc.blockX == bx && probeLoc.blockY == by && probeLoc.blockZ == bz) {
                count++
                if (count >= limit) {
                    if (event is Cancellable) {
                        event.isCancelled = true
                    } else {
                        vehicle.remove()
                    }
                    return
                }
            }
        }
    }

    fun onVehicleMove(event: VehicleMoveEvent) {
        val from = event.from
        val to = event.to
        if (from.blockX == to.blockX && from.blockY == to.blockY && from.blockZ == to.blockZ) return
        if (!ActivationService.isActive() || !Settings.vehicleStackEnabled || !Settings.vehicleStackCleanOnMove) return

        val vehicle = event.vehicle
        val kind = kindOf(vehicle) ?: return
        val limit = limitOf(kind)
        if (limit <= 0) return

        val world = to.world ?: return
        if (!Settings.isWorldEnabled(world.name)) return

        val bx = to.blockX
        val by = to.blockY
        val bz = to.blockZ
        val now = System.currentTimeMillis()
        val cooldownKey = BlockCooldownKey(world.name, kind, packBlock(bx, by, bz))
        val previous = moveCooldowns[cooldownKey]
        if (previous != null && now - previous < MOVE_COOLDOWN_MILLIS) return
        if (moveCooldowns.size >= MAX_COOLDOWN_ENTRIES) moveCooldowns.clear()
        moveCooldowns[cooldownKey] = now
        val crossChunk = (from.blockX shr 4) != (bx shr 4) || (from.blockZ shr 4) != (bz shr 4)
        val task = Runnable {
            if (!world.isChunkLoaded(bx shr 4, bz shr 4)) return@Runnable
            val probeLoc = Location(world, 0.0, 0.0, 0.0)
            val sameBlock = ArrayList<Entity>()
            for (entity in world.getChunkAt(bx shr 4, bz shr 4).entities) {
                if (!entity.isValid || kindOf(entity) != kind) continue
                entity.getLocation(probeLoc)
                if (probeLoc.blockX == bx && probeLoc.blockY == by && probeLoc.blockZ == bz) {
                    sameBlock.add(entity)
                }
            }
            if (sameBlock.size <= limit) return@Runnable
            for (excess in pickExcess(sameBlock, limit)) {
                if (excess.isValid) StackerBridge.remove(excess)
            }
        }
        if (crossChunk || PlatformInfo.id == "folia") {
            CyuScheduler.runLocationTask(Cyuclear.instance, to, task)
        } else {
            task.run()
        }
    }

    fun cleanExcessInChunk(entities: Array<Entity>): List<Entity> {
        if (!Settings.vehicleStackEnabled || !Settings.vehicleStackCleanOnScan) return emptyList()
        val maxCarts = Settings.vehicleStackMaxMinecarts
        val maxBoats = Settings.vehicleStackMaxBoats
        if (maxCarts <= 0 && maxBoats <= 0) return emptyList()

        var probeLoc: Location? = null
        var cartsByBlock: HashMap<Long, ArrayList<Entity>>? = null
        var boatsByBlock: HashMap<Long, ArrayList<Entity>>? = null

        for (entity in entities) {
            if (!entity.isValid) continue
            val kind = kindOf(entity) ?: continue
            if (kind == Kind.MINECART && maxCarts > 0) {
                val map = cartsByBlock ?: HashMap<Long, ArrayList<Entity>>().also { cartsByBlock = it }
                val loc = probeLoc?.also { entity.getLocation(it) } ?: entity.location.also { probeLoc = it }
                map.getOrPut(packBlock(loc.blockX, loc.blockY, loc.blockZ)) { ArrayList(4) }.add(entity)
            } else if (kind == Kind.BOAT && maxBoats > 0) {
                val map = boatsByBlock ?: HashMap<Long, ArrayList<Entity>>().also { boatsByBlock = it }
                val loc = probeLoc?.also { entity.getLocation(it) } ?: entity.location.also { probeLoc = it }
                map.getOrPut(packBlock(loc.blockX, loc.blockY, loc.blockZ)) { ArrayList(4) }.add(entity)
            }
        }

        val toRemove = ArrayList<Entity>()
        cartsByBlock?.values?.forEach { group ->
            if (group.size > maxCarts) toRemove.addAll(pickExcess(group, maxCarts))
        }
        boatsByBlock?.values?.forEach { group ->
            if (group.size > maxBoats) toRemove.addAll(pickExcess(group, maxBoats))
        }
        return toRemove
    }

    fun reset() {
        moveCooldowns.clear()
    }

    private fun pickExcess(group: List<Entity>, limit: Int): List<Entity> {
        val excessCount = group.size - limit
        if (excessCount <= 0) return emptyList()
        val removable = ArrayList<Entity>(excessCount)
        for (entity in group) {
            if (!isProtected(entity)) {
                removable.add(entity)
                if (removable.size >= excessCount) break
            }
        }
        return removable
    }

    private fun isProtected(entity: Entity): Boolean {
        if (entity.hasMetadata("NPC")) return true
        if (Settings.vehicleStackProtectWithPassengers && EntityStateBridge.hasPassengers(entity)) return true
        if (Settings.vehicleStackProtectNamed && entity.customName != null) return true
        if (Settings.vehicleStackProtectNonEmptyContainers && entity is InventoryHolder) {
            if (entity.inventory.contents.any { it != null && it.type != Material.AIR }) return true
        }
        if (entity is Minecart && Settings.heuristicsEnabled && Settings.heuristicPoweredVehicle && HeuristicBridge.isPoweredVehicle(entity)) {
            return true
        }
        val id = EntityUtils.getNamespaceId(entity)
        if (CleanupFilter.isEntityProtectedForStack(entity, id)) return true
        return false
    }

    private fun kindOf(entity: Entity): Kind? = when (entity) {
        is Minecart -> Kind.MINECART
        is Boat -> Kind.BOAT
        else -> null
    }

    private fun limitOf(kind: Kind): Int = when (kind) {
        Kind.MINECART -> Settings.vehicleStackMaxMinecarts
        Kind.BOAT -> Settings.vehicleStackMaxBoats
    }

    private fun packBlock(x: Int, y: Int, z: Int): Long =
        ((x.toLong() and 0x3FFFFFFL) shl 38) or ((y.toLong() and 0xFFFL) shl 26) or (z.toLong() and 0x3FFFFFFL)
}
