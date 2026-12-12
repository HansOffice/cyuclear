package org.cyuCBMclean.cyuclear.service

import org.bukkit.Bukkit
import org.bukkit.World
import io.papermc.paper.threadedregions.scheduler.ScheduledTask
import org.cyuCBMclean.cyuclear.Cyuclear
import org.cyuCBMclean.cyuclear.bridge.pokemon.PokemonEntityHook
import org.cyuCBMclean.cyuclear.config.Language
import org.cyuCBMclean.cyuclear.config.Settings
import org.cyuCBMclean.cyuclear.util.TimeFormat
import org.cyuCBMclean.cyuclear.cluster.ClusterManager
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.function.Consumer

object WindowScanner {

    private val chunkQueue = ConcurrentLinkedQueue<ChunkRef>()
    private var foliaTask: ScheduledTask? = null
    private val remainingQueue = AtomicInteger(0)
    private val activeTasks = AtomicInteger(0)
    private val finishQueued = AtomicBoolean(false)
    private val localItems = AtomicInteger(0)
    private val localEntities = AtomicInteger(0)
    private val processedChunks = AtomicInteger(0)
    private val scannedEntities = AtomicInteger(0)
    private val processNanos = AtomicLong(0L)
    private val maxChunkNanos = AtomicLong(0L)
    private val dispatchedChunks = AtomicInteger(0)
    private val tickRounds = AtomicInteger(0)
    private val scanGeneration = AtomicLong(0L)
    private val pendingGeneration = AtomicLong(0L)
    private val startPending = AtomicBoolean(false)
    private val stateLock = Any()
    @Volatile
    private var usedFullScan = true
    @Volatile
    private var collector: CandidateChunkIndex.Collector? = null

    @Volatile
    private var scanRunning = false

    val isRunning: Boolean
        get() = scanRunning || startPending.get()

    private var clearedItems = 0
    private var clearedEntities = 0
    private var startTimeStamp = 0L
    private var queuedChunks = 0

    @Volatile
    var lastClearedItems = 0
        private set
    @Volatile
    var lastClearedEntities = 0
        private set
    @Volatile
    var lastTimeCost = 0L
        private set

    fun startScan(request: CleanupRequest): Boolean = startScan(request, null)

    fun startChunkScan(request: CleanupRequest, world: World, chunkX: Int, chunkZ: Int): Boolean {
        return startScan(request, listOf(ChunkRef(world, chunkX, chunkZ)))
    }

    fun startChunksScan(request: CleanupRequest, targets: List<CandidateChunkIndex.ChunkCoord>): Boolean {
        if (targets.isEmpty()) return false
        return startScan(request, targets.map { ChunkRef(it.world, it.x, it.z) })
    }

    private fun startScan(request: CleanupRequest, targets: List<ChunkRef>?): Boolean {
        if (!ActivationService.isActive()) return false
        val effectiveCleanItems = request.cleanItems && Settings.itemModuleEnabled
        val effectiveCleanEntities = request.cleanEntities && Settings.entityModuleEnabled
        if (!effectiveCleanItems && !effectiveCleanEntities) {
            return false
        }

        val generation = synchronized(stateLock) {
            if (scanRunning || activeTasks.get() > 0 || !startPending.compareAndSet(false, true)) {
                return false
            }
            scanGeneration.incrementAndGet().also { pendingGeneration.set(it) }
        }

        return try {
            Bukkit.getGlobalRegionScheduler().execute(Cyuclear.instance, Runnable {
                startScanOnGlobal(generation, request, targets)
            })
            true
        } catch (ex: Exception) {
            clearPendingStart(generation)
            Cyuclear.instance.logger.warning("清理任务启动失败：${ex.message}")
            false
        }
    }

    private fun startScanOnGlobal(generation: Long, request: CleanupRequest, targets: List<ChunkRef>?) {
        if (!isPendingStart(generation) || !ActivationService.isActive()) {
            clearPendingStart(generation)
            return
        }

        val effectiveCleanItems = request.cleanItems && Settings.itemModuleEnabled
        val effectiveCleanEntities = request.cleanEntities && Settings.entityModuleEnabled
        if (!effectiveCleanItems && !effectiveCleanEntities) {
            clearPendingStart(generation)
            return
        }

        val selection = if (targets == null) CandidateChunkIndex.selection(request.origin) else null
        val queueStart = System.nanoTime()
        val nextCollector = try {
            selection?.let(CandidateChunkIndex::collector)
        } catch (ex: Exception) {
            clearPendingStart(generation)
            Cyuclear.instance.logger.warning("清理区块收集失败：${ex.message}")
            return
        }
        synchronized(stateLock) {
            if (!isPendingStart(generation) || !ActivationService.isActive() || scanRunning || activeTasks.get() > 0) {
                clearPendingStart(generation)
                return
            }

            chunkQueue.clear()
            remainingQueue.set(0)
            finishQueued.set(false)
            localItems.set(0)
            localEntities.set(0)
            processedChunks.set(0)
            scannedEntities.set(0)
            processNanos.set(0L)
            maxChunkNanos.set(0L)
            dispatchedChunks.set(0)
            tickRounds.set(0)
            usedFullScan = selection?.fullScan ?: false
            collector = nextCollector
            clearedItems = 0
            clearedEntities = 0
            startTimeStamp = System.currentTimeMillis()
            queuedChunks = 0
            if (targets != null) {
                targets.forEach(chunkQueue::add)
                remainingQueue.set(targets.size)
                queuedChunks = targets.size
            }

            val run = CleanupRunManager.begin(request, usedFullScan)
            val collectItemsForRecovery = Settings.binEnabled && effectiveCleanItems
            val cleanupPass = CleanupChunkProcessor.CleanupPass(
                effectiveCleanItems,
                effectiveCleanEntities,
                collectItemsForRecovery,
                request.origin != CleanupOrigin.PANIC
            )
            val isRunCurrent = { isCurrent(generation) }
            run.updateQueuedChunks(queuedChunks)
            scanRunning = true
            PokemonEntityHook.beginScanHold()
            clearPendingStart(generation)

            CleanupNoticeManager.clearBossBar()
            if (collectItemsForRecovery) {
                VoidBinManager.beginScan()
            }
            CleanupAudit.begin()
            CleanupTimings.reset(Settings.cleanupStageTimings)
            if (Settings.cleanupStageTimings) {
                CleanupTimings.queueSince(queueStart)
            }
            SoundNoticeManager.broadcast(SoundNoticeManager.Event.CLEANUP_START)

            if (chunkQueue.isEmpty()) {
                val source = collector
                if (source == null || source.done()) {
                    finishScan(generation, collectItemsForRecovery, run)
                    return
                }
            }
            try {
                foliaTask = Bukkit.getGlobalRegionScheduler().runAtFixedRate(
                    Cyuclear.instance,
                    Consumer<ScheduledTask> {
                        pump(
                            generation,
                            cleanupPass,
                            collectItemsForRecovery,
                            run,
                            isRunCurrent
                        )
                    },
                    1L,
                    1L
                )
            } catch (ex: Exception) {
                run.recordFailure("系统", 0, 0, ex.message)
                CleanupRunManager.cancelActive()
                scanRunning = false
                finishQueued.set(true)
                chunkQueue.clear()
                remainingQueue.set(0)
                collector = null
                PokemonEntityHook.endScanHold()
                Cyuclear.instance.logger.warning("清理任务调度失败：${ex.message}")
            }
        }
    }

    fun stop() {
        val releaseHold = synchronized(stateLock) {
            val wasRunning = scanRunning
            scanGeneration.incrementAndGet()
            pendingGeneration.set(0L)
            startPending.set(false)
            CleanupRunManager.cancelActive()
            scanRunning = false
            finishQueued.set(true)
            foliaTask?.cancel()
            foliaTask = null
            chunkQueue.clear()
            remainingQueue.set(0)
            collector = null
            wasRunning
        }
        if (releaseHold) PokemonEntityHook.endScanHold()
    }

    private fun pump(
        generation: Long,
        cleanupPass: CleanupChunkProcessor.CleanupPass,
        collectItemsForRecovery: Boolean,
        run: CleanupRunManager.RunHandle,
        isRunCurrent: () -> Boolean
    ) {
        if (!isCurrent(generation)) return
        tickRounds.incrementAndGet()
        fillQueue(run)

        var dispatchedThisTick = 0
        val maxDispatch = Settings.foliaDispatchChunksPerTick
        val maxActive = Settings.foliaMaxActiveRegionTasks
        val regionScheduler = Bukkit.getRegionScheduler()

        while (isCurrent(generation) && dispatchedThisTick < maxDispatch && activeTasks.get() < maxActive) {
            val ref = chunkQueue.poll() ?: break
            activeTasks.incrementAndGet()
            remainingQueue.decrementAndGet()
            dispatchedChunks.incrementAndGet()
            dispatchedThisTick++

            try {
                regionScheduler.execute(Cyuclear.instance, ref.world, ref.x, ref.z, Runnable {
                    runRegionChunk(generation, ref, cleanupPass, collectItemsForRecovery, run, isRunCurrent)
                })
            } catch (ex: Exception) {
                synchronized(stateLock) {
                    activeTasks.decrementAndGet()
                }
                if (Language.isEnglish) {
                    Cyuclear.instance.logger.warning("Chunk cleanup dispatch failed: ${ref.world.name} ${ref.x},${ref.z} - ${ex.message}")
                } else {
                    Cyuclear.instance.logger.warning("区块清理派发失败：${ref.world.name} ${ref.x},${ref.z} - ${ex.message}")
                }
                run.recordFailure(ref.world.name, ref.x, ref.z, ex.message)
            }
        }

        tryFinish(generation, collectItemsForRecovery, run)
    }

    private fun runRegionChunk(
        generation: Long,
        ref: ChunkRef,
        cleanupPass: CleanupChunkProcessor.CleanupPass,
        collectItemsForRecovery: Boolean,
        run: CleanupRunManager.RunHandle,
        isRunCurrent: () -> Boolean
    ) {
        var processedCount = 0
        try {
            if (isCurrent(generation)) {
                try {
                    val result = processChunk(ref, cleanupPass, run, isRunCurrent)
                    localItems.addAndGet(result.items)
                    localEntities.addAndGet(result.entities)
                    scannedEntities.addAndGet(result.scannedEntities)
                } catch (ex: Exception) {
                    if (Language.isEnglish) {
                        Cyuclear.instance.logger.warning("Chunk cleanup failed: ${ref.world.name} ${ref.x},${ref.z} - ${ex.message}")
                    } else {
                        Cyuclear.instance.logger.warning("区块清理失败：${ref.world.name} ${ref.x},${ref.z} - ${ex.message}")
                    }
                    run.recordFailure(ref.world.name, ref.x, ref.z, ex.message)
                }
                processedCount = 1
            }
        } finally {
            synchronized(stateLock) {
                activeTasks.decrementAndGet()
                if (isCurrent(generation)) {
                    processedChunks.addAndGet(processedCount)
                    tryFinish(generation, collectItemsForRecovery, run)
                }
            }
        }
    }

    private fun processChunk(
        ref: ChunkRef,
        cleanupPass: CleanupChunkProcessor.CleanupPass,
        run: CleanupRunManager.RunHandle,
        isRunCurrent: () -> Boolean
    ): CleanupChunkProcessor.Result {
        if (!isRunCurrent()) return CleanupChunkProcessor.Result(0, 0, 0)
        if (!ref.world.isChunkLoaded(ref.x, ref.z)) {
            return CleanupChunkProcessor.Result(0, 0, 0)
        }

        val chunkStart = System.nanoTime()
        val chunk = ref.world.getChunkAt(ref.x, ref.z)
        val result = CleanupChunkProcessor.processWhileCurrent(chunk, cleanupPass, run, isRunCurrent)

        val chunkNanos = System.nanoTime() - chunkStart
        processNanos.addAndGet(chunkNanos)
        updateMax(maxChunkNanos, chunkNanos)
        HotspotTracker.recordCleanup(
            ref.world.name,
            ref.x,
            ref.z,
            result.items,
            result.entities,
            chunkNanos,
            result.breakdownItems,
            result.breakdownXpOrbs,
            result.breakdownVehicles,
            result.breakdownMobs,
            true
        )
        run.recordChunk(ref.world.name, ref.x, ref.z, chunkNanos)

        return result
    }

    private fun tryFinish(generation: Long, collectItemsForRecovery: Boolean, run: CleanupRunManager.RunHandle) {
        if (!isCurrent(generation)) return
        val source = collector
        if ((source != null && !source.done()) || remainingQueue.get() > 0 || activeTasks.get() > 0) return
        if (!finishQueued.compareAndSet(false, true)) return

        Bukkit.getGlobalRegionScheduler().execute(Cyuclear.instance, Runnable {
            finishScan(generation, collectItemsForRecovery, run)
        })
    }

    private fun fillQueue(run: CleanupRunManager.RunHandle) {
        val source = collector ?: return
        if (source.done()) return
        if (remainingQueue.get() >= Settings.foliaDispatchChunksPerTick) return
        val batch = source.poll(Settings.foliaDispatchChunksPerTick)
        if (batch.isEmpty()) return
        for (coord in batch) {
            chunkQueue.add(ChunkRef(coord.world, coord.x, coord.z))
            remainingQueue.incrementAndGet()
        }
        queuedChunks += batch.size
        run.updateQueuedChunks(queuedChunks)
    }

    private fun isCurrent(generation: Long): Boolean {
        return scanRunning && ActivationService.isActive() && scanGeneration.get() == generation
    }

    private fun finishScan(generation: Long, collectItemsForRecovery: Boolean, run: CleanupRunManager.RunHandle) {
        val finalItems: Int
        val finalEntities: Int
        val finalQueued: Int
        val finalProcessed: Int
        val timeCost: Long
        synchronized(stateLock) {
            if (!isCurrent(generation)) return
            scanRunning = false
            chunkQueue.clear()
            remainingQueue.set(0)
            collector = null
            foliaTask?.cancel()
            foliaTask = null

            finalItems = localItems.get()
            finalEntities = localEntities.get()
            clearedItems = finalItems
            clearedEntities = finalEntities
            finalQueued = queuedChunks
            finalProcessed = processedChunks.get()
            timeCost = System.currentTimeMillis() - startTimeStamp
            lastClearedItems = finalItems
            lastClearedEntities = finalEntities
            lastTimeCost = timeCost
        }
        PokemonEntityHook.endScanHold()
        run.finish(CleanupRunManager.Status.COMPLETED, finalQueued, finalProcessed, timeCost)

        logDetailStats(timeCost)
        CleanupAudit.flush()
        ClusterManager.completeSynchronizedScan(finalItems, finalEntities, timeCost)

        val summaryMessage = Language.get(
            "cleanup-summary",
            "time" to timeCost.toString(),
            "time_text" to TimeFormat.cleanupDuration(timeCost),
            "items" to finalItems.toString(),
            "entities" to finalEntities.toString()
        )
        SoundNoticeManager.broadcast(SoundNoticeManager.Event.CLEANUP_COMPLETE)

        val openState = if (collectItemsForRecovery && (finalItems > 0 || Settings.binAlwaysOpen) && VoidBinManager.hasItems()) {
            VoidBinManager.openWindow(Settings.voidBinExpireSeconds)
            VoidBinNoticeManager.currentOpenState()
        } else {
            VoidBinNoticeManager.OpenState.Closed
        }

        VoidBinNoticeManager.broadcastCleanupSummary(summaryMessage, openState)
    }

    private fun isPendingStart(generation: Long): Boolean {
        return startPending.get() && pendingGeneration.get() == generation
    }

    private fun clearPendingStart(generation: Long) {
        if (pendingGeneration.compareAndSet(generation, 0L)) {
            startPending.set(false)
        }
    }

    private fun logDetailStats(timeCost: Long) {
        if (!Settings.cleanupDetailStats) return
        val isEn = Language.isEnglish
        val header = if (isEn) "Cleanup Performance Stats" else "清理性能统计"
        Cyuclear.instance.logger.info(
            "$header: profile=${Settings.performanceProfile}, chunks=${processedChunks.get()}/$queuedChunks, " +
                "dispatched=${dispatchedChunks.get()}, entitiesScanned=${scannedEntities.get()}, " +
                "work=${TimeFormat.compactMillis(processNanos.get() / 1_000_000L)}, maxChunk=${TimeFormat.compactMillis(maxChunkNanos.get() / 1_000_000L)}, " +
                "rounds=${tickRounds.get()}, total=${TimeFormat.compactMillis(timeCost)}, activeLimit=${Settings.foliaMaxActiveRegionTasks}, " +
                "dispatchPerTick=${Settings.foliaDispatchChunksPerTick}, index=${if (usedFullScan) "full" else "candidate"}, " +
                "pendingCandidates=${CandidateChunkIndex.size()}"
        )
        if (Settings.cleanupStageTimings) {
            val stageHeader = if (isEn) "Cleanup Stage Breakdown" else "清理阶段耗时"
            Cyuclear.instance.logger.info("$stageHeader: ${CleanupTimings.text(timeCost)}")
        }
    }

    private fun updateMax(target: AtomicLong, value: Long) {
        while (true) {
            val current = target.get()
            if (value <= current || target.compareAndSet(current, value)) {
                return
            }
        }
    }

    private data class ChunkRef(val world: World, val x: Int, val z: Int)

}
