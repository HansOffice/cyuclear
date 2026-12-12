package org.cyuCBMclean.cyuclear.service

import net.md_5.bungee.api.chat.BaseComponent
import net.md_5.bungee.api.chat.ClickEvent
import net.md_5.bungee.api.chat.HoverEvent
import net.md_5.bungee.api.chat.TextComponent
import org.bukkit.Bukkit
import org.cyuCBMclean.cyuclear.Cyuclear
import org.cyuCBMclean.cyuclear.config.Language
import org.cyuCBMclean.cyuclear.config.Settings
import org.cyuCBMclean.cyuclear.scheduler.CyuScheduler

object VoidBinNoticeManager {

    sealed class OpenState {
        object Closed : OpenState()
        data class Timed(val seconds: Int) : OpenState()
        object AlwaysOpen : OpenState()
    }

    internal data class ResolvedNotice(
        val clickMessage: Language.ClickMessage?,
        val fallbackHint: String
    )

    fun currentOpenState(): OpenState = when {
        !VoidBinManager.isOpen() || !VoidBinManager.hasItems() -> OpenState.Closed
        Settings.binAlwaysOpen -> OpenState.AlwaysOpen
        else -> OpenState.Timed(Settings.voidBinExpireSeconds)
    }

    fun broadcastCleanupSummary(summaryMessage: String, state: OpenState) {
        if (state is OpenState.Closed) {
            PlayerMessageDispatcher.broadcast(summaryMessage)
            return
        }
        broadcast(summaryMessage, state)
    }

    fun broadcastOpenHint(state: OpenState) {
        if (state is OpenState.Closed) return
        broadcast(null, state)
    }

    internal fun resolveOpenNotice(state: OpenState): ResolvedNotice? {
        val (clickKey, hintKey, placeholders) = when (state) {
            is OpenState.Closed -> return null
            is OpenState.AlwaysOpen -> Triple("bin-open-click-always", "bin-open-hint-always", emptyArray<Pair<String, String>>())
            is OpenState.Timed -> {
                if (state.seconds <= 0) return null
                Triple("bin-open-click", "bin-open-hint", arrayOf("time" to state.seconds.toString()))
            }
        }
        val clickMessage = Language.getClickMessage(clickKey, *placeholders)
        val fallbackHint = Language.get(hintKey, *placeholders)
        val clickable = if (Settings.binOpenClickEnabled && clickMessage.text.isNotBlank() && Settings.binOpenClickCommand.isNotBlank()) {
            clickMessage
        } else {
            null
        }
        return ResolvedNotice(clickable, fallbackHint)
    }

    private fun broadcast(summaryMessage: String?, state: OpenState) {
        val notice = resolveOpenNotice(state)
        if (notice == null) {
            if (summaryMessage != null) PlayerMessageDispatcher.broadcast(summaryMessage)
            return
        }
        val clickMessage = notice.clickMessage
        if (clickMessage == null) {
            if (summaryMessage != null) PlayerMessageDispatcher.broadcast(summaryMessage)
            PlayerMessageDispatcher.broadcast(notice.fallbackHint)
            return
        }
        val hintArray = (TextComponent.fromLegacyText(Language.prefix).toList() +
            createOpenButton(clickMessage.text, clickMessage.hover)).toTypedArray()

        CyuScheduler.runTask(Cyuclear.instance, Runnable {
            Bukkit.getOnlinePlayers().forEach { player ->
                CyuScheduler.runEntityTask(Cyuclear.instance, player, Runnable {
                    if (player.isOnline) {
                        if (summaryMessage != null) player.sendMessage(summaryMessage)
                        player.spigot().sendMessage(*hintArray)
                    }
                })
            }
            if (summaryMessage != null) Bukkit.getConsoleSender().sendMessage(summaryMessage)
            Bukkit.getConsoleSender().sendMessage(notice.fallbackHint)
        })
    }

    private fun createOpenButton(text: String, hover: String): Array<BaseComponent> {
        val clickEvent = ClickEvent(ClickEvent.Action.RUN_COMMAND, Settings.binOpenClickCommand)
        val hoverEvent = hover.takeIf { it.isNotBlank() }?.let {
            HoverEvent(HoverEvent.Action.SHOW_TEXT, TextComponent.fromLegacyText(it))
        }
        return TextComponent.fromLegacyText(text).apply {
            forEach { component ->
                component.clickEvent = clickEvent
                if (hoverEvent != null) component.hoverEvent = hoverEvent
            }
        }
    }
}
