package org.cyuCBMclean.cyuclear.bootstrap

import org.bukkit.Bukkit
import org.cyuCBMclean.cyuclear.Cyuclear
import org.cyuCBMclean.cyuclear.bridge.CraftEngineFurnitureHook
import org.cyuCBMclean.cyuclear.bridge.CraftEngineMenuHook
import org.cyuCBMclean.cyuclear.bridge.MythicMobsHook
import org.cyuCBMclean.cyuclear.bridge.PapiBridge
import org.cyuCBMclean.cyuclear.bridge.StackerBridge
import org.cyuCBMclean.cyuclear.cluster.BuildInfo
import org.cyuCBMclean.cyuclear.command.CyuclearCommand
import org.cyuCBMclean.cyuclear.command.CyuclearTabCompleter
import org.cyuCBMclean.cyuclear.config.ConfigDoctor
import org.cyuCBMclean.cyuclear.config.ConfigFiles
import org.cyuCBMclean.cyuclear.config.ConfigUpgradeManager
import org.cyuCBMclean.cyuclear.config.Language
import org.cyuCBMclean.cyuclear.config.Settings
import org.cyuCBMclean.cyuclear.listener.ActivationReminderListener
import org.cyuCBMclean.cyuclear.listener.BinClaimRecoveryListener
import org.cyuCBMclean.cyuclear.listener.CandidateChunkListener
import org.cyuCBMclean.cyuclear.listener.ChunkLimitListener
import org.cyuCBMclean.cyuclear.listener.DepositBufferRecoveryListener
import org.cyuCBMclean.cyuclear.listener.FailsafeListener
import org.cyuCBMclean.cyuclear.listener.RealtimeCleanupListener
import org.cyuCBMclean.cyuclear.menu.AdminMenu
import org.cyuCBMclean.cyuclear.menu.BinMenu
import org.cyuCBMclean.cyuclear.menu.CleanupRunMenu
import org.cyuCBMclean.cyuclear.menu.DepositBufferMenu
import org.cyuCBMclean.cyuclear.menu.HotspotMenu
import org.cyuCBMclean.cyuclear.menu.MenuClickGuard
import org.cyuCBMclean.cyuclear.menu.MenuHeadFactory
import org.cyuCBMclean.cyuclear.menu.MenuReloadService
import org.cyuCBMclean.cyuclear.menu.RuleMenu
import org.cyuCBMclean.cyuclear.scheduler.CyuScheduler
import org.cyuCBMclean.cyuclear.service.ActivationReminder
import org.cyuCBMclean.cyuclear.service.ActivationService
import org.cyuCBMclean.cyuclear.service.BinNoticeManager
import org.cyuCBMclean.cyuclear.service.CandidateChunkIndex
import org.cyuCBMclean.cyuclear.service.ChunkLimitService
import org.cyuCBMclean.cyuclear.service.CleanupNoticeManager
import org.cyuCBMclean.cyuclear.service.CleanupRunManager
import org.cyuCBMclean.cyuclear.service.DepositBufferManager
import org.cyuCBMclean.cyuclear.service.HeuristicProtection
import org.cyuCBMclean.cyuclear.service.HotspotTracker
import org.cyuCBMclean.cyuclear.service.NexuUpdateChecker
import org.cyuCBMclean.cyuclear.platform.PlatformInfo
import org.cyuCBMclean.cyuclear.service.SoundNoticeManager
import org.cyuCBMclean.cyuclear.service.TeleportService
import org.cyuCBMclean.cyuclear.service.VehicleStackService
import org.cyuCBMclean.cyuclear.service.VoidBinManager
import org.cyuCBMclean.cyuclear.util.ItemIdentity

internal object CyuclearLifecycle {

    fun enable(plugin: Cyuclear) {
        val firstInstall = !java.io.File(plugin.dataFolder, "config.yml").exists()
        loadRuntime(plugin)
        val papiHooked = registerEntrypoints(plugin)
        ActivationService.reload()
        printStartup(plugin, papiHooked, firstInstall)
        NexuUpdateChecker.register(plugin, "cyuclear", "CyuClear", plugin.description.version, Settings.updateCheck)
    }

    fun disable(plugin: Cyuclear) {
        NexuUpdateChecker.unregister("cyuclear")
        PapiBridge.unregister()
        HeuristicProtection.reset()
        DepositBufferManager.shutdown()
        BinMenu.closeOpenMenus()
        VoidBinManager.shutdown()
        ActivationService.stop()
        ActivationReminder.clear()
        MenuHeadFactory.clearCache()
        MenuClickGuard.clear()
        CleanupRunManager.flush()
        CandidateChunkIndex.reset()
        ChunkLimitService.reset()
        VehicleStackService.reset()
        HotspotTracker.reset()
        TeleportService.reset()
        BinNoticeManager.shutdown()
        CleanupNoticeManager.shutdown()
        CyuScheduler.cancelAll(plugin)
        printShutdown()
    }

    private fun loadRuntime(plugin: Cyuclear) {
        ConfigUpgradeManager.prepare()
        val configFile = java.io.File(plugin.dataFolder, "config.yml")
        if (!configFile.exists()) {
            org.cyuCBMclean.cyuclear.config.LocaleResources.saveLocalizedResource("config.yml", configFile)
        }
        ConfigFiles.prepare()
        Language.load()
        Settings.load()
        CleanupRunManager.initialize()
        CraftEngineFurnitureHook.clearCache()
        MythicMobsHook.reset()
        ItemIdentity.reloadExternalResolvers()
        SoundNoticeManager.reload()
        val craftEnginePresent = CraftEngineMenuHook.register(MenuReloadService::reload)
        MenuReloadService.reload()
        if (craftEnginePresent) {
            CyuScheduler.runTask(plugin, Runnable { MenuReloadService.reload() })
        }
        StackerBridge.reload()
        val doctor = ConfigDoctor.inspect()
        if (!doctor.healthy || doctor.warnings > 0) {
            if (Language.isEnglish) {
                plugin.logger.warning("Configuration check found ${doctor.errors} error(s) and ${doctor.warnings} warning(s), run /cc doctor for details")
            } else {
                plugin.logger.warning("配置检查发现 ${doctor.errors} 个错误、${doctor.warnings} 项注意，可使用 /cc doctor 查看")
            }
        }
    }

    private fun registerEntrypoints(plugin: Cyuclear): Boolean {
        val pluginManager = Bukkit.getPluginManager()
        pluginManager.registerEvents(ChunkLimitListener, plugin)
        pluginManager.registerEvents(CandidateChunkListener, plugin)
        pluginManager.registerEvents(FailsafeListener, plugin)
        pluginManager.registerEvents(RealtimeCleanupListener, plugin)
        pluginManager.registerEvents(BinClaimRecoveryListener, plugin)
        pluginManager.registerEvents(DepositBufferRecoveryListener, plugin)
        pluginManager.registerEvents(ActivationReminderListener, plugin)
        pluginManager.registerEvents(TeleportService, plugin)
        registerMenus(plugin)

        val tabCompleter = CyuclearTabCompleter()
        plugin.getCommand("cyuclear")?.let {
            it.setExecutor(CyuclearCommand)
            it.setTabCompleter(tabCompleter)
        }

        return PapiBridge.register()
    }

    private fun registerMenus(plugin: Cyuclear) {
        val pluginManager = Bukkit.getPluginManager()
        VoidBinManager.bindViewController(BinMenu)
        pluginManager.registerEvents(BinMenu, plugin)
        pluginManager.registerEvents(DepositBufferMenu, plugin)
        pluginManager.registerEvents(RuleMenu, plugin)
        pluginManager.registerEvents(AdminMenu, plugin)
        pluginManager.registerEvents(CleanupRunMenu, plugin)
        pluginManager.registerEvents(HotspotMenu, plugin)
    }

    private fun printStartup(plugin: Cyuclear, papiHooked: Boolean, firstInstall: Boolean) {
        val isEn = Language.isEnglish
        val console = Bukkit.getConsoleSender()
        console.sendMessage("")
        console.sendMessage("§8--------------------------------------------------")
        console.sendMessage(if (isEn) "§b CyuClear §f- Lag-Free Cleanup & Void Bin Recovery" else "§b CyuClear §f- 轻量清理与虚空回收")
        console.sendMessage("§f")
        console.sendMessage(if (isEn) "§7 ▸ §fVersion §b${plugin.description.version} §8| §fPlatform §b${PlatformInfo.id}" else "§7 ▸ §f版本 §b${plugin.description.version} §8| §f平台 §b${PlatformInfo.id}")
        console.sendMessage(if (isEn) "§7 ▸ §fModules §b${moduleText()} §8| §fLists §b${listModeText()}" else "§7 ▸ §f功能 §b${moduleText()} §8| §f名单 §b${listModeText()}")
        if (Settings.clusterEnabled) {
            console.sendMessage(if (isEn) {
                "§7 ▸ §fCluster §bEnabled / ${Settings.clusterId} / ${Settings.clusterServerId.ifBlank { "No Node ID" }}"
            } else {
                "§7 ▸ §f跨服 §b已开启 / ${Settings.clusterId} / ${Settings.clusterServerId.ifBlank { "未配置节点" }}"
            })
        }
        val mmHooked = Settings.entityMythicEnabled && pluginEnabled("MythicMobs")
        val ceHooked = Settings.entityCraftEngineEnabled && (pluginEnabled("CraftEngine") || pluginEnabled("CE"))
        val pokeHooked = Settings.entityPokemonActive
        val modsHooked = Settings.entityModsActive
        val stackerNames = StackerBridge.activeNames()
        val stackerText = if (stackerNames.isNotEmpty()) "§b" + stackerNames.joinToString(" / ") else (if (isEn) "§7None" else "§7未接入")
        console.sendMessage(if (isEn) {
            "§7 ▸ §fIntegrations §fMythicMobs ${if (mmHooked) "§bOn" else "§7Off"} §8| §fCraftEngine ${if (ceHooked) "§bOn" else "§7Off"} §8| §fPokemon ${if (pokeHooked) "§bOn" else "§7Off"} §8| §fMods ${if (modsHooked) "§bOn" else "§7Off"} §8| §fStacker $stackerText"
        } else {
            "§7 ▸ §f联动 §fMythicMobs ${if (mmHooked) "§b已接入" else "§7未接入"} §8| §fCraftEngine ${if (ceHooked) "§b已接入" else "§7未接入"} §8| §f宝可梦 ${if (pokeHooked) "§b已开启" else "§7未开启"} §8| §f模组 ${if (modsHooked) "§b已开启" else "§7未开启"} §8| §f堆叠 $stackerText"
        })
        console.sendMessage(if (isEn) {
            "§7 ▸ §fPlaceholderAPI ${if (papiHooked) "§bConnected" else "§7None"} §8| §fSite §bnexu.cyucloud.cn §8| §fGroup §b331910315"
        } else {
            "§7 ▸ §fPlaceholderAPI ${if (papiHooked) "§b已接入" else "§7未接入"} §8| §f资源站 §bnexu.cyucloud.cn §8| §f交流群 §b331910315"
        })
        console.sendMessage("§f")
        if (ActivationService.isActive()) {
            console.sendMessage(if (isEn) "§7 ▸ §fStatus §bReady" else "§7 ▸ §f状态 §b启动完成")
        } else {
            console.sendMessage(if (isEn) {
                "§7 ▸ §fStatus §7Standby §8(Disabled in config.yml, run /cc reload to enable)"
            } else {
                "§7 ▸ §f状态 §7安全就绪 §8(未开启，在 config.yml 启用 enabled 后重载)"
            })
        }
        if (firstInstall) {
            console.sendMessage(if (isEn) "§7 ▸ §fFirst Install §bConfig generated" else "§7 ▸ §f首次安装 §b配置已生成")
        }
        console.sendMessage("§8--------------------------------------------------")
        console.sendMessage("")
    }

    private fun printShutdown() {
        val isEn = Language.isEnglish
        val console = Bukkit.getConsoleSender()
        console.sendMessage("")
        console.sendMessage("§8--------------------------------------------------")
        console.sendMessage(if (isEn) "§b CyuClear §f- Lag-Free Cleanup & Void Bin Recovery" else "§b CyuClear §f- 轻量清理与虚空回收")
        console.sendMessage("§f")
        console.sendMessage(if (isEn) "§7 ▸ §fStatus §7Saved and unloaded" else "§7 ▸ §f状态 §7已保存并卸载")
        console.sendMessage("§8--------------------------------------------------")
        console.sendMessage("")
    }

    private fun moduleText(): String {
        val isEn = Language.isEnglish
        val modules = ArrayList<String>()
        if (Settings.itemModuleEnabled) modules.add(if (isEn) "Items" else "掉落物")
        if (Settings.entityModuleEnabled) modules.add(if (isEn) "Entities" else "实体")
        if (Settings.binEnabled) modules.add(if (isEn) "Void Bin" else "虚空桶")
        if (Settings.panicEnabled) modules.add(if (isEn) "Panic Overload" else "过载保护")
        if (Settings.entityRealtimeCleanupEnabled) modules.add(if (isEn) "Realtime Throttling" else "实时拦截")
        return modules.takeIf { it.isNotEmpty() }?.joinToString(" / ") ?: (if (isEn) "Disabled" else "未开启")
    }

    private fun listModeText(): String {
        val isEn = Language.isEnglish
        val realtime = if (Settings.entityRealtimeCleanupEnabled) {
            if (isEn) " / Realtime ${Settings.entityRealtimeListModeName}" else " / 实时 ${Settings.entityRealtimeListModeName}"
        } else ""
        return if (isEn) {
            "Items ${Settings.itemListModeName} / Entities ${Settings.entityListModeName}$realtime"
        } else {
            "掉落物 ${Settings.itemListModeName} / 实体 ${Settings.entityListModeName}$realtime"
        }
    }

    private fun pluginEnabled(name: String): Boolean = Bukkit.getPluginManager().isPluginEnabled(name)
}
