package org.cyuCBMclean.cyuclear.command.sub

import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.cyuCBMclean.cyuclear.bootstrap.RuntimeReloadService
import org.cyuCBMclean.cyuclear.config.ConfigSnapshotManager
import org.cyuCBMclean.cyuclear.config.ConfigUpgradeManager
import org.cyuCBMclean.cyuclear.config.Language
import org.cyuCBMclean.cyuclear.menu.CleanupRunMenu
import org.cyuCBMclean.cyuclear.menu.HotspotMenu
import org.cyuCBMclean.cyuclear.service.BinClaimAudit
import org.cyuCBMclean.cyuclear.service.CleanupRunManager
import org.cyuCBMclean.cyuclear.service.HotspotTracker

internal object AdminSubCommands {

    fun lang(sender: CommandSender, args: Array<out String>) {
        if (args.size < 2) {
            sender.sendMessage(Language.get("language-current", "lang" to Language.currentLanguageCode))
            return
        }
        val targetLang = args[1].trim()
        val rewriteFiles = args.size >= 3 && (args[2].equals("--files", ignoreCase = true) || args[2] == "文件")
        if (!Language.setLanguage(targetLang, true)) {
            sender.sendMessage(Language.get("language-invalid"))
            return
        }
        sender.sendMessage(Language.get("language-changed", "lang" to Language.currentLanguageCode))
        if (rewriteFiles) {
            val savedLang = if (targetLang.equals("auto", ignoreCase = true)) "auto" else Language.currentLanguageCode
            val result = ConfigUpgradeManager.rewriteLocalizedFiles(Language.currentLanguageCode, savedLang)
            if (result.upgraded) {
                RuntimeReloadService.reload()
                sender.sendMessage(Language.get("language-files-updated", "backup" to (result.backupFolder?.name ?: "-")))
            } else {
                sender.sendMessage(Language.get("language-files-failed"))
            }
        }
    }

    fun reload(sender: CommandSender) {
        val result = RuntimeReloadService.reload()
        sender.sendMessage(Language.get("reload-success"))
        if (result.snapshot.success) sender.sendMessage(Language.get("reload-snapshot", "count" to result.snapshot.copiedFiles.toString()))
        else sender.sendMessage(Language.get("snapshot-failed"))
        sender.sendMessage(Language.get(if (result.active) "reload-enabled" else "reload-disabled"))
    }

    fun snapshot(sender: CommandSender) {
        val result = ConfigSnapshotManager.create("manual")
        if (result.success) sender.sendMessage(Language.get("snapshot-success", "count" to result.copiedFiles.toString()))
        else sender.sendMessage(Language.get("snapshot-failed"))
    }

    fun runs(sender: CommandSender, pageArg: String?) {
        val page = pageArg?.toIntOrNull()?.minus(1) ?: 0
        if (sender is Player) {
            CleanupRunMenu.openRuns(sender, page)
            return
        }
        val safePage = page.coerceAtLeast(0)
        val (runs, totalPages) = CleanupRunManager.list(safePage, 8)
        sender.sendMessage(Language.getRaw("runs-header"))
        if (runs.isEmpty()) {
            sender.sendMessage(Language.get("runs-empty"))
        } else {
            runs.forEach { run ->
                sender.sendMessage(
                    Language.get(
                        "runs-entry",
                        "id" to run.id,
                        "origin" to CleanupRunManager.originText(run.origin),
                        "state" to run.status.display,
                        "items" to run.removedItems.toString(),
                        "entities" to run.removedEntities.toString(),
                        "recovery" to "${run.pendingRecoveryEntries}/${run.recoveryEntries}"
                    )
                )
            }
        }
        sender.sendMessage(Language.get("runs-footer", "page" to (safePage.coerceAtMost(totalPages - 1) + 1).toString(), "total" to totalPages.toString()))
    }

    fun run(sender: CommandSender, args: Array<out String>) {
        val runId = args.getOrNull(1)?.trim().orEmpty()
        val run = CleanupRunManager.find(runId)
        if (runId.isEmpty() || run == null) {
            sender.sendMessage(Language.get("run-not-found"))
            return
        }
        if (sender is Player) {
            CleanupRunMenu.openRecovery(sender, run.id, 0)
            return
        }
        val reasonsOnly = args.getOrNull(2)?.let { it.equals("reasons", ignoreCase = true) || it == "原因" } == true
        sender.sendMessage(Language.getRaw("run-header"))
        if (!reasonsOnly) {
            sender.sendMessage(Language.get("run-summary", "id" to run.id, "origin" to CleanupRunManager.originText(run.origin), "state" to run.status.display))
            sender.sendMessage(Language.get("run-counts", "chunks" to "${run.processedChunks}/${run.queuedChunks}", "items" to run.removedItems.toString(), "entities" to run.removedEntities.toString(), "recovery" to "${run.pendingRecoveryEntries}/${run.recoveryEntries}"))
            if (run.slowestWorld != null) {
                sender.sendMessage(Language.get("run-slowest", "world" to run.slowestWorld, "x" to run.slowestChunkX.toString(), "z" to run.slowestChunkZ.toString(), "millis" to run.slowestChunkMillis.toString()))
            }
            if (run.failedChunks > 0) {
                sender.sendMessage(Language.get("run-failures", "count" to run.failedChunks.toString(), "message" to (run.failureMessage ?: "-")))
            }
        }
        val itemPrefix = if (Language.isEnglish) "Item " else "掉落物 "
        val entityPrefix = if (Language.isEnglish) "Entity " else "实体 "
        val reasons = run.itemReasons.map { "$itemPrefix${it.title}" to it.count } + run.entityReasons.map { "$entityPrefix${it.title}" to it.count }
        if (reasons.isEmpty()) sender.sendMessage(Language.get("run-reasons-empty"))
        else reasons.take(10).forEach { (r, c) -> sender.sendMessage(Language.get("run-reason", "reason" to r, "count" to c.toString())) }
        sender.sendMessage(Language.getRaw("run-footer"))
    }

    fun recover(sender: CommandSender, runIdArg: String?) {
        val player = CleanupSubCommands.requirePlayer(sender) ?: return
        val runId = runIdArg?.trim().orEmpty()
        if (runId.isEmpty() || CleanupRunManager.find(runId) == null) {
            sender.sendMessage(Language.get("run-not-found"))
            return
        }
        CleanupRunMenu.openRecovery(player, runId, 0)
    }

    fun hotspots(sender: CommandSender, pageArg: String?) {
        val page = pageArg?.toIntOrNull()?.minus(1) ?: 0
        if (sender is Player) {
            HotspotMenu.openList(sender, page)
            return
        }
        val safePage = page.coerceAtLeast(0)
        val (hotspots, totalPages) = HotspotTracker.list(safePage, 8)
        sender.sendMessage(Language.getRaw("hotspots-header"))
        if (hotspots.isEmpty()) {
            sender.sendMessage(Language.get("hotspots-empty"))
        } else {
            hotspots.forEachIndexed { idx, h ->
                sender.sendMessage(
                    Language.get(
                        "hotspots-entry",
                        "index" to (idx + 1).toString(),
                        "world" to h.world,
                        "x" to h.chunkX.toString(),
                        "z" to h.chunkZ.toString(),
                        "state" to h.state.display,
                        "items" to h.itemCount.toString(),
                        "entities" to h.entityCount.toString(),
                        "triggers" to h.triggerCount.toString()
                    )
                )
            }
        }
        sender.sendMessage(Language.get("hotspots-footer", "page" to (safePage.coerceAtMost(totalPages - 1) + 1).toString(), "total" to totalPages.toString()))
    }

    fun history(sender: CommandSender, args: Array<out String>) {
        val arg1 = args.getOrNull(1)?.takeIf { it.isNotBlank() }
        val arg1AsPage = if (args.size == 2) arg1?.toIntOrNull() else null
        val playerFilter = if (arg1AsPage != null) null else arg1
        val page = (arg1AsPage ?: args.getOrNull(2)?.toIntOrNull() ?: 1).coerceAtLeast(1)
        BinClaimAudit.read(playerFilter, page) { records, totalPages ->
            CleanupSubCommands.runForSender(sender, Runnable {
                sender.sendMessage(Language.getRaw("history-header"))
                if (records.isEmpty()) {
                    sender.sendMessage(Language.get("history-empty"))
                } else {
                    records.forEach { r ->
                        sender.sendMessage(
                            Language.get(
                                "history-entry",
                                "time" to BinClaimAudit.formatTime(r.timeMillis),
                                "player" to r.playerName,
                                "server" to r.serverId,
                                "item" to r.itemId,
                                "amount" to r.amount.toString(),
                                "delivery" to r.delivery
                            )
                        )
                    }
                }
                sender.sendMessage(Language.get("history-footer", "page" to page.toString(), "total" to totalPages.toString()))
            })
        }
    }
}
