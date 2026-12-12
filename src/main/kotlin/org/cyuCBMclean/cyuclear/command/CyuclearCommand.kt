package org.cyuCBMclean.cyuclear.command

import org.bukkit.command.Command
import org.bukkit.command.CommandExecutor
import org.bukkit.command.CommandSender
import org.cyuCBMclean.cyuclear.cluster.ClusterManager
import org.cyuCBMclean.cyuclear.command.sub.AdminSubCommands
import org.cyuCBMclean.cyuclear.command.sub.CleanupSubCommands
import org.cyuCBMclean.cyuclear.command.sub.HelpRenderer
import org.cyuCBMclean.cyuclear.config.ConfigDoctor
import org.cyuCBMclean.cyuclear.config.Language
import org.cyuCBMclean.cyuclear.menu.AdminMenu
import org.cyuCBMclean.cyuclear.menu.MenuActionExecutor
import org.cyuCBMclean.cyuclear.service.ActivationService
import org.cyuCBMclean.cyuclear.service.SoundNoticeManager
import org.cyuCBMclean.cyuclear.service.StatusReporter

object CyuclearCommand : CommandExecutor {

    private val helpRenderer = HelpRenderer()

    private val adminCommands = setOf(
        "items", "entities", "all", "cluster", "admin", "menu", "runs", "run", "recover", "hotspots",
        "cancel", "doctor", "validate", "snapshot", "history", "status", "reload", "check", "inspect",
        "preview", "lang", "language", "tp", "teleport", "goto", "here", "back"
    )

    override fun onCommand(sender: CommandSender, command: Command, label: String, args: Array<out String>): Boolean {
        if (args.isEmpty()) {
            sendHelp(sender, null)
            return true
        }
        val sub = args[0].lowercase()
        if (sub == "help" || sub == "?") {
            sendHelp(sender, args.getOrNull(1), args.getOrNull(2))
            return true
        }
        if (sub in adminCommands && !requireAdmin(sender)) return true

        when (sub) {
            "bin" -> {
                if (!canUse(sender)) {
                    sender.sendMessage(Language.get("no-permission"))
                    return true
                }
                val player = CleanupSubCommands.requirePlayer(sender) ?: return true
                if (MenuActionExecutor.openBin(player)) {
                    SoundNoticeManager.play(player, SoundNoticeManager.Event.BIN_OPEN)
                }
            }
            "items" -> if (requireActive(sender)) CleanupSubCommands.cleanManual(sender, cleanItems = true, cleanEntities = false)
            "entities" -> if (requireActive(sender)) CleanupSubCommands.cleanManual(sender, cleanItems = false, cleanEntities = true)
            "all" -> if (requireActive(sender)) CleanupSubCommands.cleanManual(sender, cleanItems = true, cleanEntities = true)
            "here" -> if (requireActive(sender)) CleanupSubCommands.here(sender, args.getOrNull(1))
            "preview" -> CleanupSubCommands.preview(sender)
            "cancel" -> CleanupSubCommands.cancel(sender)
            "check", "inspect" -> CleanupSubCommands.check(sender)
            "tp", "teleport", "goto" -> CleanupSubCommands.teleport(sender, args)
            "back" -> CleanupSubCommands.back(sender)
            "admin", "menu" -> CleanupSubCommands.requirePlayer(sender)?.let(AdminMenu::open)
            "cluster" -> ClusterManager.statusLines().forEach(sender::sendMessage)
            "lang", "language" -> AdminSubCommands.lang(sender, args)
            "runs" -> AdminSubCommands.runs(sender, args.getOrNull(1))
            "run" -> AdminSubCommands.run(sender, args)
            "recover" -> AdminSubCommands.recover(sender, args.getOrNull(1))
            "hotspots" -> AdminSubCommands.hotspots(sender, args.getOrNull(1))
            "doctor", "validate" -> ConfigDoctor.send(sender)
            "snapshot" -> AdminSubCommands.snapshot(sender)
            "history" -> AdminSubCommands.history(sender, args)
            "status" -> StatusReporter.send(sender)
            "reload" -> AdminSubCommands.reload(sender)
            else -> sendHelp(sender, null)
        }
        return true
    }

    private fun sendHelp(sender: CommandSender, arg1: String? = null, arg2: String? = null) {
        if (!canUse(sender)) {
            sender.sendMessage(Language.get("no-permission"))
            return
        }
        helpRenderer.render(sender = sender, arg1 = arg1, arg2 = arg2, baseCommand = "/cc")
    }

    private fun requireActive(sender: CommandSender): Boolean {
        if (ActivationService.isActive()) return true
        sender.sendMessage(Language.get("plugin-disabled"))
        return false
    }

    private fun requireAdmin(sender: CommandSender): Boolean {
        if (sender.hasPermission("cyuclear.admin")) return true
        sender.sendMessage(Language.get("no-permission"))
        return false
    }

    private fun canUse(sender: CommandSender): Boolean =
        sender.hasPermission("cyuclear.use") || sender.hasPermission("cyuclear.admin")
}
