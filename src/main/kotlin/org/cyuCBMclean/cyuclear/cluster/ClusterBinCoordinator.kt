package org.cyuCBMclean.cyuclear.cluster

import org.bukkit.inventory.ItemStack
import org.cyuCBMclean.cyuclear.Cyuclear
import org.cyuCBMclean.cyuclear.service.VoidBinManager
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.UUID

internal object ClusterBinCoordinator {
    private const val MAX_FLUSH_ITEMS = 1000
    private const val MAX_BATCH_NULL_RETRIES = 3
    private const val DATA_TTL_MILLIS = 86400000L

    private data class PendingAdd(
        val cycleId: String,
        val item: ItemStack,
        val amount: Int,
        val encodedItem: String?
    )

    private data class PendingBatch(
        val cycleId: String,
        val batchId: String,
        val items: Map<String, Int>,
        var attempts: Int = 0
    )

    private val pendingAdds = ConcurrentLinkedQueue<PendingAdd>()
    private val pendingCompletions = ConcurrentLinkedQueue<ClusterBinReservation>()
    private val pendingRestores = ConcurrentLinkedQueue<ClusterBinReservation>()
    private val pendingReleases = ConcurrentLinkedQueue<ClusterBinReservation>()
    private val loadedRevision = AtomicLong(-1L)
    private val pendingOpenUntil = AtomicLong(0L)
    private val pendingOpenCycleId = AtomicReference("")
    private val pendingBeginCycleId = AtomicReference("")

    @Volatile
    private var encodedByItem: Map<ItemStack, String> = emptyMap()
    @Volatile
    private var inFlightBatch: PendingBatch? = null

    @Volatile
    private var currentCycleId: String = ""
    @Volatile
    private var currentExpireAt: Long = 0L
    @Volatile
    private var loadedCycleId: String = ""
    private val cycleEpoch = AtomicLong(0L)

    fun reset() {
        cycleEpoch.incrementAndGet()
        pendingAdds.clear()
        pendingCompletions.clear()
        pendingRestores.clear()
        pendingReleases.clear()
        inFlightBatch = null
        pendingOpenUntil.set(0L)
        pendingOpenCycleId.set("")
        pendingBeginCycleId.set("")
        currentCycleId = ""
        currentExpireAt = 0L
        loadedCycleId = ""
        loadedRevision.set(-1L)
        encodedByItem = emptyMap()
    }

    fun currentCycleId(): String = currentCycleId

    fun beginCycle(cycleId: String) {
        cycleEpoch.incrementAndGet()
        val previousCycleId = currentCycleId
        currentCycleId = cycleId
        pendingBeginCycleId.set(cycleId)
        currentExpireAt = 0L
        loadedCycleId = ""
        loadedRevision.set(-1L)
        encodedByItem = emptyMap()
        if (previousCycleId != cycleId && pendingOpenCycleId.get() != cycleId) {
            pendingOpenCycleId.set("")
            pendingOpenUntil.set(0L)
        }
        ClusterManager.submitStorage { storage, clusterId ->
            if (previousCycleId.isNotBlank() && previousCycleId != cycleId) {
                flushPending(storage, clusterId, previousCycleId)
            }
            storage.beginBinCycle(clusterId, cycleId, DATA_TTL_MILLIS)
            pendingBeginCycleId.compareAndSet(cycleId, "")
        }
    }

    fun queueAdd(cycleId: String, item: ItemStack, amount: Int = item.amount, encodedItem: String? = null) {
        if (cycleId.isBlank()) return
        val clone = item.clone()
        val addedAmount = amount.coerceAtLeast(1)
        clone.amount = 1
        pendingAdds.add(PendingAdd(cycleId, clone, addedAmount, encodedItem))
    }

    fun openWindow(cycleId: String, durationSeconds: Int) {
        if (cycleId.isBlank()) return
        if (durationSeconds < 0) {
            pendingOpenCycleId.set(cycleId)
            pendingOpenUntil.set(-1L)
        } else {
            if (durationSeconds == 0) return
            val requestedUntil = System.currentTimeMillis() + durationSeconds * 1000L
            pendingOpenCycleId.set(cycleId)
            pendingOpenUntil.updateAndGet { current -> if (current < 0L) -1L else maxOf(current, requestedUntil) }
        }
        ClusterManager.submitStorage { storage, clusterId ->
            flushPending(storage, clusterId, cycleId)
            openPendingWindow(storage, clusterId, cycleId)
        }
    }

    fun reserve(playerId: UUID, item: ItemStack, requestedAmount: Int, callback: (ClusterBinReservation) -> Unit) {
        val cycleId = currentCycleId
        if (cycleId.isBlank() || requestedAmount <= 0) {
            callback(unavailableReservation(cycleId, playerId))
            return
        }
        val normalizedItem = item.clone().apply { amount = 1 }
        val encoded = encodedByItem[normalizedItem] ?: runCatching { ItemStackCodec.encode(normalizedItem) }.getOrElse {
            Cyuclear.instance.logger.warning("跨服垃圾桶物品编码失败：${it.message}")
            callback(unavailableReservation(cycleId, playerId))
            return
        }
        val claimId = UUID.randomUUID().toString()
        if (!ClusterManager.submitStorage(onDropped = { callback(unavailableReservation(cycleId, playerId)) }) { storage, clusterId ->
                try {
                    val result = storage.reserveBinItem(
                        clusterId,
                        cycleId,
                        encoded,
                        requestedAmount,
                        claimId,
                        playerId.toString()
                    )
                    if (result.amount > 0) {
                        loadedRevision.compareAndSet(result.revision - 1L, result.revision)
                        VoidBinManager.applyClusterClaim(item, result.amount)
                    }
                    callback(result)
                } catch (error: Throwable) {
                    callback(unavailableReservation(cycleId, playerId))
                    throw error
                }
            }) {
            callback(unavailableReservation(cycleId, playerId))
        }
    }

    fun complete(reservation: ClusterBinReservation) {
        if (reservation.amount <= 0 || reservation.claimId.isBlank()) return
        pendingCompletions.add(reservation)
        ClusterManager.submitStorage { storage, clusterId ->
            flushPendingCompletions(storage, clusterId)
        }
    }

    fun restoreReservation(reservation: ClusterBinReservation) {
        if (reservation.amount <= 0 || reservation.claimId.isBlank() || reservation.cycleId.isBlank() || reservation.playerId.isBlank() || reservation.encodedItem.isBlank()) {
            return
        }
        pendingRestores.add(reservation)
        ClusterManager.submitStorage { storage, clusterId ->
            flushPendingRestores(storage, clusterId)
        }
    }

    fun completeAtomic(reservation: ClusterBinReservation, callback: (Boolean) -> Unit) {
        if (reservation.amount <= 0 || reservation.claimId.isBlank()) {
            callback(false)
            return
        }
        if (!ClusterManager.submitStorage(onDropped = { callback(false) }) { storage, clusterId ->
                try {
                    val completed = storage.completeBinReservation(
                        clusterId,
                        reservation.cycleId,
                        reservation.claimId,
                        reservation.playerId
                    )
                    callback(completed)
                } catch (error: Throwable) {
                    callback(false)
                    throw error
                }
            }) {
            callback(false)
        }
    }

    fun release(reservation: ClusterBinReservation) {
        if (reservation.amount <= 0 || reservation.claimId.isBlank()) return
        pendingReleases.add(reservation)
        ClusterManager.submitStorage { storage, clusterId ->
            flushPendingReleases(storage, clusterId)
        }
    }

    fun findPlayerReservations(playerId: UUID, callback: (List<ClusterBinReservation>?) -> Unit) {
        if (!ClusterManager.submitStorage(onDropped = { callback(null) }) { storage, clusterId ->
                try {
                    callback(storage.findBinReservations(clusterId, playerId.toString()))
                } catch (error: Throwable) {
                    callback(null)
                    throw error
                }
            }) {
            callback(null)
        }
    }

    fun claimPendingReservations(playerId: UUID, callback: (List<ClusterBinReservation>?) -> Unit) {
        if (!ClusterManager.submitStorage(onDropped = { callback(null) }) { storage, clusterId ->
                try {
                    val reservations = storage.findBinReservations(clusterId, playerId.toString())
                    val claimed = ArrayList<ClusterBinReservation>(reservations.size)
                    for (reservation in reservations) {
                        val decodable = runCatching { ItemStackCodec.decode(reservation.encodedItem) }.isSuccess
                        if (!decodable) {
                            Cyuclear.instance.logger.warning(
                                "跨服垃圾桶预约 ${reservation.claimId} 无法解码，已保留存储记录以防吞物"
                            )
                            continue
                        }
                        if (storage.completeBinReservation(
                                clusterId,
                                reservation.cycleId,
                                reservation.claimId,
                                reservation.playerId
                            )
                        ) {
                            claimed.add(reservation)
                        }
                    }
                    callback(claimed)
                } catch (error: Throwable) {
                    callback(null)
                    throw error
                }
            }) {
            callback(null)
        }
    }

    fun pulse(storage: ClusterStorage, clusterId: String) {
        flushPendingCompletions(storage, clusterId)
        flushPendingRestores(storage, clusterId)
        flushPendingReleases(storage, clusterId)
        beginPendingCycle(storage, clusterId)
        val preferredCycle = currentCycleId
        if (preferredCycle.isNotBlank()) flushPending(storage, clusterId, preferredCycle)
        val pendingOpenCycle = pendingOpenCycleId.get()
        if (pendingOpenCycle.isNotBlank()) openPendingWindow(storage, clusterId, pendingOpenCycle)

        val epochBeforeRead = cycleEpoch.get()
        val state = storage.readBinState(clusterId, withItems = false)
        val cycleId = state.cycleId
        val expireAt = state.expireAtMillis
        val revision = state.revision
        if (cycleEpoch.get() != epochBeforeRead || pendingBeginCycleId.get().isNotBlank()) {
            return
        }
        currentCycleId = cycleId
        currentExpireAt = expireAt
        val alwaysOpen = expireAt < 0L || org.cyuCBMclean.cyuclear.config.Settings.binAlwaysOpen
        val localExpireAt = when {
            expireAt < 0L -> -1L
            expireAt > 0L -> expireAt - (state.storageNowMillis - System.currentTimeMillis())
            else -> if (alwaysOpen && cycleId.isNotBlank()) -1L else 0L
        }

        if (cycleId.isBlank() || (!alwaysOpen && expireAt > 0L && expireAt <= state.storageNowMillis)) {
            if (loadedCycleId != cycleId || loadedRevision.get() != revision || VoidBinManager.expireTime != 0L) {
                loadedCycleId = cycleId
                loadedRevision.set(revision)
                VoidBinManager.replaceClusterSnapshot(emptyMap(), 0L)
            }
            return
        }

        if (loadedCycleId == cycleId && loadedRevision.get() == revision) {
            if (expireAt > 0L) {
                VoidBinManager.applyClusterExpiry(localExpireAt, ((expireAt - state.storageNowMillis + 999L) / 1000L).toInt())
            }
            return
        }

        val snapshotState = storage.readBinState(clusterId, withItems = true)
        if (cycleEpoch.get() != epochBeforeRead || pendingBeginCycleId.get().isNotBlank()) return
        if (snapshotState.cycleId != cycleId || snapshotState.revision != revision) return
        val snapshot = LinkedHashMap<ItemStack, Int>()
        val snapshotEncoded = LinkedHashMap<ItemStack, String>()
        snapshotState.items.forEach { (encoded, amount) ->
            if (encoded.isNotEmpty() && amount > 0) {
                runCatching { ItemStackCodec.decode(encoded) }
                    .onSuccess { item ->
                        snapshot.merge(item, amount) { old, added -> safeAdd(old, added) }
                        snapshotEncoded[item] = encoded
                    }
                    .onFailure { error -> Cyuclear.instance.logger.warning("跳过无法读取的跨服垃圾桶物品：${error.message}") }
            }
        }
        encodedByItem = snapshotEncoded
        loadedCycleId = cycleId
        loadedRevision.set(revision)
        VoidBinManager.replaceClusterSnapshot(snapshot, localExpireAt)
    }

    private fun beginPendingCycle(storage: ClusterStorage, clusterId: String) {
        val cycleId = pendingBeginCycleId.get()
        if (cycleId.isBlank()) return
        storage.beginBinCycle(clusterId, cycleId, DATA_TTL_MILLIS)
        pendingBeginCycleId.compareAndSet(cycleId, "")
    }

    private fun openPendingWindow(storage: ClusterStorage, clusterId: String, cycleId: String) {
        val requestedUntil = pendingOpenUntil.get()
        if (requestedUntil == 0L) return
        val durationMillis = if (requestedUntil < 0L) {
            -1L
        } else {
            val remainingMillis = requestedUntil - System.currentTimeMillis()
            if (remainingMillis <= 0L) {
                pendingOpenUntil.compareAndSet(requestedUntil, 0L)
                pendingOpenCycleId.compareAndSet(cycleId, "")
                return
            }
            ((remainingMillis + 999L) / 1000L) * 1000L
        }
        val expireAt = storage.openBinWindow(clusterId, cycleId, durationMillis, DATA_TTL_MILLIS)
        if (expireAt != 0L) {
            currentExpireAt = expireAt
            pendingOpenUntil.compareAndSet(requestedUntil, 0L)
            pendingOpenCycleId.compareAndSet(cycleId, "")
        }
    }

    private fun flushPending(storage: ClusterStorage, clusterId: String, cycleId: String) {
        val retryBatch = inFlightBatch
        if (retryBatch != null) {
            if (retryBatch.cycleId != cycleId) {
                inFlightBatch = null
            } else {
                val applied = storage.addBinItems(clusterId, retryBatch.cycleId, retryBatch.batchId, retryBatch.items, DATA_TTL_MILLIS)
                if (applied != null) {
                    inFlightBatch = null
                } else {
                    retryBatch.attempts++
                    if (retryBatch.attempts >= MAX_BATCH_NULL_RETRIES) {
                        inFlightBatch = null
                    }
                    return
                }
            }
        }
        val retained = ArrayList<PendingAdd>()
        val aggregated = LinkedHashMap<String, Int>()
        val activeCycle = currentCycleId
        val pendingBegin = pendingBeginCycleId.get()
        var inspected = 0
        while (inspected < MAX_FLUSH_ITEMS) {
            val pending = pendingAdds.poll() ?: break
            inspected++
            if (pending.cycleId != cycleId) {
                if (pending.cycleId == activeCycle || (pendingBegin.isNotBlank() && pending.cycleId == pendingBegin)) {
                    retained.add(pending)
                }
                continue
            }
            val encoded = runCatching { pending.encodedItem ?: ItemStackCodec.encode(pending.item) }
                .onFailure { error -> Cyuclear.instance.logger.warning("跳过无法写入跨服垃圾桶的物品：${error.message}") }
                .getOrNull()
                ?: continue
            aggregated.merge(encoded, pending.amount) { old, added -> safeAdd(old, added) }
        }
        val batch = if (aggregated.isEmpty()) null else PendingBatch(cycleId, UUID.randomUUID().toString(), aggregated)
        try {
            if (batch == null) return
            inFlightBatch = batch
            val applied = storage.addBinItems(clusterId, batch.cycleId, batch.batchId, batch.items, DATA_TTL_MILLIS)
            if (applied != null) {
                inFlightBatch = null
            } else {
                batch.attempts++
            }
        } finally {
            retained.forEach(pendingAdds::add)
        }
    }

    private fun flushPendingRestores(storage: ClusterStorage, clusterId: String) {
        val drained = ArrayList<ClusterBinReservation>()
        while (drained.size < MAX_FLUSH_ITEMS) {
            val reservation = pendingRestores.poll() ?: break
            drained += reservation
        }
        if (drained.isEmpty()) return
        var index = 0
        try {
            while (index < drained.size) {
                storage.restoreBinReservation(clusterId, drained[index], DATA_TTL_MILLIS)
                index++
            }
        } catch (error: Throwable) {
            for (i in index until drained.size) pendingRestores.add(drained[i])
            throw error
        }
    }

    private fun safeAdd(first: Int, second: Int): Int =
        (first.toLong() + second.toLong()).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    private fun flushPendingCompletions(storage: ClusterStorage, clusterId: String) {
        val drained = ArrayList<ClusterBinReservation>()
        while (drained.size < MAX_FLUSH_ITEMS) {
            val reservation = pendingCompletions.poll() ?: break
            drained += reservation
        }
        if (drained.isEmpty()) return
        var index = 0
        try {
            while (index < drained.size) {
                val reservation = drained[index]
                storage.completeBinReservation(clusterId, reservation.cycleId, reservation.claimId, reservation.playerId)
                index++
            }
        } catch (error: Throwable) {
            for (i in index until drained.size) pendingCompletions.add(drained[i])
            throw error
        }
    }

    private fun flushPendingReleases(storage: ClusterStorage, clusterId: String) {
        val drained = ArrayList<ClusterBinReservation>()
        while (drained.size < MAX_FLUSH_ITEMS) {
            val reservation = pendingReleases.poll() ?: break
            drained += reservation
        }
        if (drained.isEmpty()) return
        var index = 0
        var changed = false
        try {
            while (index < drained.size) {
                val reservation = drained[index]
                if (storage.releaseBinReservation(
                        clusterId,
                        reservation.cycleId,
                        reservation.claimId,
                        reservation.playerId
                    ) != null
                ) {
                    changed = true
                }
                index++
            }
        } catch (error: Throwable) {
            for (i in index until drained.size) pendingReleases.add(drained[i])
            throw error
        } finally {
            if (changed) loadedRevision.set(-1L)
        }
    }

    private fun unavailableReservation(cycleId: String, playerId: UUID): ClusterBinReservation =
        ClusterBinReservation("", cycleId, playerId.toString(), "", -1, loadedRevision.get())
}
