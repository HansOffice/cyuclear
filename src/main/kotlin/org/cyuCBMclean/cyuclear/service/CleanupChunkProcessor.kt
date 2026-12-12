package org.cyuCBMclean.cyuclear.service

import org.bukkit.Chunk
import org.bukkit.entity.Boat
import org.bukkit.entity.Entity
import org.bukkit.entity.ExperienceOrb
import org.bukkit.entity.Item
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Minecart
import org.bukkit.entity.Player
import org.cyuCBMclean.cyuclear.config.BinEntryRules
import org.cyuCBMclean.cyuclear.config.Settings
import org.cyuCBMclean.cyuclear.bridge.StackerBridge

object CleanupChunkProcessor {

    data class CleanupPass(
        val cleanItems: Boolean,
        val cleanEntities: Boolean,
        val collectItemsForRecovery: Boolean,
        val honorItemGrace: Boolean
    )

    data class Result(
        val items: Int,
        val entities: Int,
        val scannedEntities: Int,
        val breakdownItems: Int = 0,
        val breakdownXpOrbs: Int = 0,
        val breakdownVehicles: Int = 0,
        val breakdownMobs: Int = 0
    )

    private data class RecoveryPreparation(
        val eligible: Boolean,
        val item: VoidBinManager.RecoveryItem?
    )

    fun process(
        chunk: Chunk,
        pass: CleanupPass,
        run: CleanupRunManager.RunHandle
    ): Result = process(chunk, pass, run, null)

    fun processWhileCurrent(
        chunk: Chunk,
        pass: CleanupPass,
        run: CleanupRunManager.RunHandle,
        isRunCurrent: () -> Boolean
    ): Result = process(chunk, pass, run, isRunCurrent)

    private fun process(
        chunk: Chunk,
        pass: CleanupPass,
        run: CleanupRunManager.RunHandle,
        isRunCurrent: (() -> Boolean)?
    ): Result {
        var itemCount = 0
        var entityCount = 0
        var visited = 0
        var breakdownItems = 0
        var breakdownXpOrbs = 0
        var breakdownVehicles = 0
        var breakdownMobs = 0
        val stageTimings = Settings.cleanupStageTimings
        val snapshotStart = if (stageTimings) System.nanoTime() else 0L
        val entities = chunk.entities
        if (stageTimings) CleanupTimings.snapshotSince(snapshotStart)
        val auditBatch = CleanupAudit.newBatch()
        val runBatch = run.batch()
        var recoveryItems: ArrayList<VoidBinManager.RecoveryItem>? = null

        try {
            for (entity in entities) {
                if (isRunCurrent != null && !isRunCurrent()) break
                visited++
                when (entity) {
                    is Item -> breakdownItems++
                    is ExperienceOrb -> breakdownXpOrbs++
                    is Minecart, is Boat -> breakdownVehicles++
                    is LivingEntity -> if (entity !is Player) breakdownMobs++
                }
                if (entity is Item) {
                    if (!pass.cleanItems) continue
                    val decision = explainItem(entity, pass.honorItemGrace, stageTimings)
                    if (!decision.remove) continue

                    val removal = StackerBridge.prepare(entity)
                    val quantity = removal.quantity()
                    val recovery = prepareRecovery(entity, decision.itemIds, quantity, pass.collectItemsForRecovery)
                    if (recovery.eligible && recovery.item == null) continue
                    if (recovery.item != null) {
                        val items = recoveryItems
                            ?: ArrayList<VoidBinManager.RecoveryItem>().also { recoveryItems = it }
                        items.add(recovery.item)
                    }
                    runBatch.item(decision, quantity)
                    auditBatch?.record("掉落物", decision.id, decision.reason, quantity)
                    if (run.capturesRecovery) runBatch.capture(entity, decision, quantity)
                    removeEntity(removal, stageTimings)
                    itemCount += quantity
                    breakdownItems = (breakdownItems - 1).coerceAtLeast(0)
                } else if (pass.cleanEntities) {
                    val decision = explainEntity(entity, stageTimings)
                    if (!decision.remove) continue

                    val removal = StackerBridge.prepare(entity)
                    val quantity = removal.quantity()
                    runBatch.entity(decision, quantity)
                    auditBatch?.record("实体", decision.id, decision.reason, quantity)
                    removeEntity(removal, stageTimings)
                    entityCount += quantity
                    when (entity) {
                        is ExperienceOrb -> breakdownXpOrbs = (breakdownXpOrbs - 1).coerceAtLeast(0)
                        is Minecart, is Boat -> breakdownVehicles = (breakdownVehicles - 1).coerceAtLeast(0)
                        is LivingEntity -> if (entity !is Player) breakdownMobs = (breakdownMobs - 1).coerceAtLeast(0)
                    }
                }
            }

            if ((pass.cleanItems || pass.cleanEntities) && (isRunCurrent == null || isRunCurrent())) {
                if (Settings.xpMergeEnabled && Settings.xpMergeOnScan && breakdownXpOrbs >= Settings.xpMergeMinOrbs) {
                    val mergedOrbs = XpOrbMergeService.mergeInChunk(entities)
                    if (mergedOrbs > 0) {
                        breakdownXpOrbs = (breakdownXpOrbs - mergedOrbs).coerceAtLeast(0)
                    }
                }
            }

            if (pass.cleanEntities && (isRunCurrent == null || isRunCurrent())) {
                val minVehicleLimit = minPositive(Settings.vehicleStackMaxMinecarts, Settings.vehicleStackMaxBoats)
                if (Settings.vehicleStackEnabled && Settings.vehicleStackCleanOnScan && minVehicleLimit > 0 && breakdownVehicles > minVehicleLimit) {
                    val excessVehicles = VehicleStackService.cleanExcessInChunk(entities)
                    for (vehicle in excessVehicles) {
                        if (!vehicle.isValid) continue
                        val id = org.cyuCBMclean.cyuclear.util.EntityUtils.getNamespaceId(vehicle)
                        val reason = if (org.cyuCBMclean.cyuclear.config.Language.isEnglish) "Per-block vehicle stack excess" else "单方块载具超限清理"
                        val decision = CleanupFilter.FilterDecision(true, id, reason, CleanupFilter.ReasonKey.VEHICLE_STACK_EXCESS)
                        val removal = StackerBridge.prepare(vehicle)
                        val quantity = removal.quantity()
                        runBatch.entity(decision, quantity)
                        auditBatch?.record("实体", id, decision.reason, quantity)
                        removeEntity(removal, stageTimings)
                        entityCount += quantity
                        breakdownVehicles = (breakdownVehicles - 1).coerceAtLeast(0)
                    }
                }
                if (Settings.mobStackEnabled && Settings.mobStackCleanOnScan && Settings.mobStackMaxPerBlock > 0 && breakdownMobs > Settings.mobStackMaxPerBlock) {
                    val excessMobs = MobStackService.cleanExcessInChunk(entities)
                    for (mob in excessMobs) {
                        if (!mob.isValid) continue
                        val id = org.cyuCBMclean.cyuclear.util.EntityUtils.getNamespaceId(mob)
                        val reason = if (org.cyuCBMclean.cyuclear.config.Language.isEnglish) "Per-block mob stack excess" else "单方块生物超限清理"
                        val decision = CleanupFilter.FilterDecision(true, id, reason, CleanupFilter.ReasonKey.MOB_STACK_EXCESS)
                        val removal = StackerBridge.prepare(mob)
                        val quantity = removal.quantity()
                        runBatch.entity(decision, quantity)
                        auditBatch?.record("实体", id, decision.reason, quantity)
                        removeEntity(removal, stageTimings)
                        entityCount += quantity
                        breakdownMobs = (breakdownMobs - 1).coerceAtLeast(0)
                    }
                }
            }
        } finally {
            runBatch.scanned(visited)
            val stillCurrent = isRunCurrent == null || isRunCurrent()
            if (stillCurrent) {
                CandidateChunkIndex.consume(chunk.world.uid, chunk.x, chunk.z)
            }
            try {
                try {
                    storeRecovery(recoveryItems, stageTimings)
                } finally {
                    commitAudit(auditBatch, stageTimings)
                }
            } finally {
                runBatch.commit()
            }
        }

        return Result(itemCount, entityCount, visited, breakdownItems, breakdownXpOrbs, breakdownVehicles, breakdownMobs)
    }

    private fun prepareRecovery(
        item: Item,
        itemIds: List<String>,
        quantity: Int,
        collectItems: Boolean
    ): RecoveryPreparation {
        if (!collectItems) return RecoveryPreparation(false, null)
        val location = item.location
        val eligible = BinEntryRules.evaluate(
            item.itemStack,
            BinEntryRules.Source.CLEANUP_RECOVERY,
            item.world.name,
            location.blockX,
            location.blockY,
            location.blockZ,
            itemIds
        ).allowed
        return RecoveryPreparation(eligible, if (eligible) VoidBinManager.prepareRecovery(item.itemStack, quantity) else null)
    }

    private fun storeRecovery(items: List<VoidBinManager.RecoveryItem>?, stageTimings: Boolean) {
        if (!stageTimings) {
            items?.let(VoidBinManager::storeBatch)
            return
        }

        val started = System.nanoTime()
        items?.let(VoidBinManager::storeBatch)
        CleanupTimings.recoverySince(started)
    }

    private fun commitAudit(auditBatch: CleanupAudit.Batch?, stageTimings: Boolean) {
        if (!stageTimings) {
            auditBatch?.commit()
            return
        }

        val started = System.nanoTime()
        auditBatch?.commit()
        CleanupTimings.auditSince(started)
    }

    private fun explainEntity(entity: Entity, stageTimings: Boolean): CleanupFilter.FilterDecision {
        if (!stageTimings) return CleanupFilter.explainEntity(entity)
        val started = System.nanoTime()
        return CleanupFilter.explainEntity(entity).also { CleanupTimings.filterSince(started) }
    }

    private fun explainItem(item: Item, honorGrace: Boolean, stageTimings: Boolean): CleanupFilter.FilterDecision {
        if (!stageTimings) return CleanupFilter.explainItem(item, honorGrace)
        val started = System.nanoTime()
        return CleanupFilter.explainItem(item, honorGrace).also { CleanupTimings.filterSince(started) }
    }

    private fun removeEntity(removal: StackerBridge.Prepared, stageTimings: Boolean) {
        if (!stageTimings) {
            removal.remove()
            return
        }

        val started = System.nanoTime()
        removal.remove()
        CleanupTimings.removeSince(started)
    }

    private fun minPositive(a: Int, b: Int): Int = when {
        a > 0 && b > 0 -> minOf(a, b)
        a > 0 -> a
        b > 0 -> b
        else -> 0
    }
}
