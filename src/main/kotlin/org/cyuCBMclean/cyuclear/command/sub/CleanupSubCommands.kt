package org.cyuCBMclean.cyuclear.command.sub

import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.cyuCBMclean.cyuclear.Cyuclear
import org.cyuCBMclean.cyuclear.config.Language
import org.cyuCBMclean.cyuclear.config.Settings
import org.cyuCBMclean.cyuclear.scheduler.CyuScheduler
import org.cyuCBMclean.cyuclear.service.CleanupRequests
import org.cyuCBMclean.cyuclear.service.InspectService
import org.cyuCBMclean.cyuclear.service.PreviewReport
import org.cyuCBMclean.cyuclear.service.PreviewScanner
import org.cyuCBMclean.cyuclear.service.TeleportService
import org.cyuCBMclean.cyuclear.service.WindowScanner

internal object CleanupSubCommands {

    fun cleanManual(sender: CommandSender, cleanItems: Boolean, cleanEntities: Boolean) {
        if (WindowScanner.isRunning) {
            sender.sendMessage(Language.get("scan-running"))
            return
        }
        val effectiveItems = cleanItems && Settings.itemModuleEnabled
        val effectiveEntities = cleanEntities && Settings.entityModuleEnabled
        if (!effectiveItems && !effectiveEntities) {
            val key = when {
                cleanItems && !cleanEntities -> "module-items-disabled"
                !cleanItems && cleanEntities -> "module-entities-disabled"
                else -> "module-all-disabled"
            }
            sender.sendMessage(Language.get(key))
            return
        }
        if (!WindowScanner.startScan(CleanupRequests.manual(effectiveItems, effectiveEntities))) {
            if (WindowScanner.isRunning) sender.sendMessage(Language.get("scan-running"))
            return
        }
        sender.sendMessage(Language.get("cleanup-started"))
        if (Settings.clusterEnabled) sender.sendMessage(Language.get("cluster-local-cleanup-no-bin"))
    }

    fun here(sender: CommandSender, modeArg: String?) {
        val player = requirePlayer(sender) ?: return
        if (!Settings.hereCleanupEnabled) {
            sender.sendMessage(Language.get("here-cleanup-disabled"))
            return
        }
        if (WindowScanner.isRunning) {
            sender.sendMessage(Language.get("scan-running"))
            return
        }
        if (!Settings.isWorldEnabled(player.world.name)) {
            val fallback = if (Language.isEnglish) {
                Language.prefix + "&#F87171× Cleanup is disabled in world &#E2E8F0${player.world.name}"
            } else {
                Language.prefix + "&#F87171× 世界 &#E2E8F0${player.world.name} &#F87171未开启清理"
            }
            sender.sendMessage(if (Language.has("here-world-disabled")) Language.get("here-world-disabled", "world" to player.world.name) else fallback)
            return
        }
        val mode = modeArg?.lowercase()
        val cleanItems = (mode !in setOf("entities", "entity", "e", "mob", "mobs", "实体", "生物")) && Settings.itemModuleEnabled
        val cleanEntities = (mode !in setOf("items", "item", "i", "drop", "drops", "掉落物", "物品")) && Settings.entityModuleEnabled
        if (!cleanItems && !cleanEntities) {
            sender.sendMessage(Language.get("module-all-disabled"))
            return
        }
        val chunkX = player.location.blockX shr 4
        val chunkZ = player.location.blockZ shr 4
        if (WindowScanner.startChunkScan(CleanupRequests.manual(cleanItems, cleanEntities), player.world, chunkX, chunkZ)) {
            sender.sendMessage(Language.get("here-cleanup-started", "world" to player.world.name, "x" to chunkX.toString(), "z" to chunkZ.toString()))
        } else {
            sender.sendMessage(Language.get("scan-running"))
        }
    }

    fun preview(sender: CommandSender) {
        if (WindowScanner.isRunning || PreviewScanner.isRunning) {
            sender.sendMessage(Language.get("scan-running"))
            return
        }
        val started = PreviewScanner.start(Settings.itemModuleEnabled, Settings.entityModuleEnabled) { report ->
            runForSender(sender, Runnable { sendPreview(sender, report) })
        }
        sender.sendMessage(Language.get(if (started) "preview-start" else "preview-disabled"))
    }

    fun cancel(sender: CommandSender) {
        if (!WindowScanner.isRunning) {
            sender.sendMessage(Language.get("scan-not-running"))
            return
        }
        WindowScanner.stop()
        sender.sendMessage(Language.get("scan-cancelled"))
    }

    fun check(sender: CommandSender) {
        val player = requirePlayer(sender) ?: return
        InspectService.inspect(player)
    }

    fun teleport(sender: CommandSender, args: Array<out String>) {
        val player = requirePlayer(sender) ?: return
        if (args.size < 2) {
            sender.sendMessage(Language.get("teleport-usage"))
            return
        }
        if (args.size == 2 && (args[1].equals("back", ignoreCase = true) || args[1] == "返回")) {
            TeleportService.teleportBack(player)
            return
        }
        val worldName = args[1]
        when {
            args.size == 4 -> {
                val cx = args[2].toIntOrNull()
                val cz = args[3].toIntOrNull()
                if (cx != null && cz != null) {
                    TeleportService.teleport(player, worldName, (cx * 16 + 8).toDouble(), null, (cz * 16 + 8).toDouble())
                } else {
                    sender.sendMessage(Language.get("teleport-invalid-coords"))
                }
            }
            args.size >= 5 -> {
                val x = args[2].toDoubleOrNull()
                val y = args[3].toDoubleOrNull()
                val z = args[4].toDoubleOrNull()
                if (x != null && y != null && z != null) {
                    TeleportService.teleport(player, worldName, x, y, z)
                } else {
                    sender.sendMessage(Language.get("teleport-invalid-coords"))
                }
            }
            else -> sender.sendMessage(Language.get("teleport-usage"))
        }
    }

    fun back(sender: CommandSender) {
        val player = requirePlayer(sender) ?: return
        TeleportService.teleportBack(player)
    }

    private fun sendPreview(sender: CommandSender, report: PreviewReport) {
        sender.sendMessage(Language.getRaw("preview-header"))
        sender.sendMessage(Language.get("preview-summary", "chunks" to report.chunks.get().toString(), "scanned" to report.scanned.get().toString()))
        sender.sendMessage(Language.get("preview-remove", "items" to report.removeItems.get().toString(), "entities" to report.removeEntities.get().toString()))
        sender.sendMessage(
            Language.get(
                "preview-protected",
                "named" to report.protectedNamed.get().toString(),
                "tamed" to report.protectedTamed.get().toString(),
                "persistent" to report.protectedPersistent.get().toString(),
                "no_despawn" to report.protectedNoDespawn.get().toString(),
                "event" to report.protectedEvent.get().toString(),
                "keep" to report.protectedKeepList.get().toString()
            )
        )
        for ((reason, count) in report.topReasons(5)) {
            sender.sendMessage(Language.get("preview-reason", "reason" to reason, "count" to count.toString()))
        }
        sender.sendMessage(Language.getRaw("preview-footer"))
    }

    internal fun requirePlayer(sender: CommandSender): Player? {
        if (sender is Player) return sender
        sender.sendMessage(Language.get("player-only"))
        return null
    }

    internal fun runForSender(sender: CommandSender, task: Runnable) {
        if (sender is Player) CyuScheduler.runEntityTask(Cyuclear.instance, sender, task)
        else CyuScheduler.runTask(Cyuclear.instance, task)
    }
}
