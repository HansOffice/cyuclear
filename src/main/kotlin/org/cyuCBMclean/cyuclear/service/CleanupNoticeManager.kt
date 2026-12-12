package org.cyuCBMclean.cyuclear.service

import org.bukkit.Bukkit
import org.cyuCBMclean.cyuclear.Cyuclear
import org.cyuCBMclean.cyuclear.config.Language
import org.cyuCBMclean.cyuclear.config.Settings
import org.cyuCBMclean.cyuclear.platform.NoticeBossBar
import org.cyuCBMclean.cyuclear.platform.NoticeBossBarColor
import org.cyuCBMclean.cyuclear.platform.NoticeBossBarStyle
import org.cyuCBMclean.cyuclear.platform.NoticeBridgeProvider
import org.cyuCBMclean.cyuclear.scheduler.CyuScheduler

abstract class WarningNoticeChannel(
    private val keyPrefix: String,
    private val soundEvent: SoundNoticeManager.Event
) {
    private var bossBar: NoticeBossBar? = null

    protected abstract fun shouldAbortVisual(): Boolean
    protected abstract fun totalDurationSeconds(): Int
    protected abstract fun chatEnabled(): Boolean
    protected abstract fun actionBarEnabled(): Boolean
    protected abstract fun bossBarEnabled(): Boolean
    protected abstract fun bossBarColor(): NoticeBossBarColor
    protected abstract fun bossBarStyle(): NoticeBossBarStyle

    fun sendWarning(remainingSeconds: Int) {
        if (chatEnabled()) {
            PlayerMessageDispatcher.broadcast(resolve("$keyPrefix-chat", keyPrefix, remainingSeconds, withPrefix = true))
        }
        sendVisualWarning(remainingSeconds)
        SoundNoticeManager.broadcast(soundEvent)
    }

    fun sendVisualWarning(remainingSeconds: Int) {
        CyuScheduler.runTask(Cyuclear.instance, Runnable { sendVisualWarningNow(remainingSeconds) })
    }

    fun clearBossBar() {
        if (Cyuclear.instance.isEnabled) {
            CyuScheduler.runTask(Cyuclear.instance, Runnable { clearBossBarNow() })
        } else {
            clearBossBarNow()
        }
    }

    fun shutdown() = clearBossBarNow()

    private fun sendVisualWarningNow(remainingSeconds: Int) {
        if (shouldAbortVisual()) {
            clearBossBarNow()
            return
        }
        val chatOn = chatEnabled()
        val actionBarOn = actionBarEnabled()
        if (actionBarOn && (NoticeBridgeProvider.bridge.supportsActionBar || !chatOn)) {
            sendActionBar(remainingSeconds)
        }
        if (!bossBarEnabled()) {
            clearBossBarNow()
            return
        }
        val progress = (remainingSeconds.toDouble() / totalDurationSeconds().coerceAtLeast(1).toDouble()).coerceIn(0.0, 1.0)
        val title = resolve("$keyPrefix-bossbar", keyPrefix, remainingSeconds, withPrefix = false)
        val bar = bossBar ?: NoticeBridgeProvider.bridge.createBossBar(title, bossBarColor(), bossBarStyle())?.also {
            bossBar = it
        } ?: run {
            if (!actionBarOn && !chatOn) sendActionBar(remainingSeconds)
            return
        }
        bar.update(title, progress)
        bar.addOnlinePlayers(Cyuclear.instance, Bukkit.getOnlinePlayers())
    }

    private fun clearBossBarNow() {
        bossBar?.clear(Cyuclear.instance)
        bossBar = null
    }

    private fun sendActionBar(remainingSeconds: Int) {
        val message = resolve("$keyPrefix-actionbar", keyPrefix, remainingSeconds, withPrefix = false)
        NoticeBridgeProvider.bridge.sendActionBar(Cyuclear.instance, Bukkit.getOnlinePlayers(), message)
    }

    private fun resolve(specificKey: String, fallbackKey: String, remainingSeconds: Int, withPrefix: Boolean): String {
        val key = if (Language.has(specificKey)) specificKey else fallbackKey
        return if (withPrefix) Language.get(key, "time" to remainingSeconds.toString())
        else Language.getRaw(key, "time" to remainingSeconds.toString())
    }
}

object CleanupNoticeManager : WarningNoticeChannel("countdown-warn", SoundNoticeManager.Event.CLEANUP_WARNING) {
    override fun shouldAbortVisual() = WindowScanner.isRunning
    override fun totalDurationSeconds() = Settings.intervalSeconds
    override fun chatEnabled() = Settings.cleanupWarningChatEnabled
    override fun actionBarEnabled() = Settings.cleanupWarningActionBarEnabled
    override fun bossBarEnabled() = Settings.cleanupWarningBossBarEnabled
    override fun bossBarColor() = Settings.cleanupWarningBossBarColor
    override fun bossBarStyle() = Settings.cleanupWarningBossBarStyle
}

object BinNoticeManager : WarningNoticeChannel("bin-closing-warn", SoundNoticeManager.Event.BIN_WARNING) {
    override fun shouldAbortVisual() = VoidBinManager.expireTime == 0L
    override fun totalDurationSeconds() = VoidBinManager.activeDurationSeconds
    override fun chatEnabled() = Settings.binWarningChatEnabled
    override fun actionBarEnabled() = Settings.binWarningActionBarEnabled
    override fun bossBarEnabled() = Settings.binWarningBossBarEnabled
    override fun bossBarColor() = Settings.binWarningBossBarColor
    override fun bossBarStyle() = Settings.binWarningBossBarStyle
}
