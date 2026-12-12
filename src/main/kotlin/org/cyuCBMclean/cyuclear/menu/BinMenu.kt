package org.cyuCBMclean.cyuclear.menu

import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.inventory.ClickType
import org.bukkit.event.inventory.InventoryAction
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import org.cyuCBMclean.cyuclear.Cyuclear
import org.cyuCBMclean.cyuclear.config.Language
import org.cyuCBMclean.cyuclear.config.Settings
import org.cyuCBMclean.cyuclear.service.ActivationService
import org.cyuCBMclean.cyuclear.service.BinClaimAudit
import org.cyuCBMclean.cyuclear.service.DepositBufferManager
import org.cyuCBMclean.cyuclear.service.PlayerDepositService
import org.cyuCBMclean.cyuclear.service.SoundNoticeManager
import org.cyuCBMclean.cyuclear.service.VoidBinManager
import org.cyuCBMclean.cyuclear.service.VoidBinViewController
import org.cyuCBMclean.cyuclear.scheduler.CyuScheduler
import org.cyuCBMclean.cyuclear.cluster.ClusterManager
import kotlin.math.ceil

class BinMenu(requestedPage: Int = 0) : InventoryHolder {

    private val realItemMap = HashMap<Int, ItemStack>()
    private val trashSlots = ArrayList<Int>()
    private val customButtonSlots = HashMap<Int, BinMenuDefinition.Button>()
    private val menuDefinition = BinMenuDefinition.snapshot()
    private val inventory: Inventory
    var totalPages: Int
        private set
    var page: Int
        private set

    companion object : Listener, VoidBinViewController {
        private val openViewers = ConcurrentHashMap.newKeySet<UUID>()

        @EventHandler
        fun onClick(event: InventoryClickEvent) {
            val holder = event.view.topInventory.holder as? BinMenu ?: return
            holder.handleClick(event)
        }

        @EventHandler
        fun onClose(event: InventoryCloseEvent) {
            if (event.inventory.holder is BinMenu) {
                openViewers.remove(event.player.uniqueId)
            }
        }

        @EventHandler
        fun onQuit(event: PlayerQuitEvent) {
            openViewers.remove(event.player.uniqueId)
        }

        @EventHandler
        fun onDrag(event: InventoryDragEvent) {
            val holder = event.inventory.holder
            if (holder is BinMenu && event.rawSlots.any { it < event.view.topInventory.size }) {
                event.isCancelled = true
            }
        }

        override fun hasOpenMenus(): Boolean = openViewers.isNotEmpty()

        fun refreshOpenMenus() {
            if (openViewers.isEmpty()) return
            CyuScheduler.runTask(Cyuclear.instance, Runnable {
                if (openViewers.isNotEmpty()) {
                    refreshOpenMenus(VoidBinManager.createMenuSnapshot())
                }
            })
        }

        override fun refreshOpenMenus(snapshot: VoidBinManager.MenuSnapshot) {
            if (openViewers.isEmpty()) return
            for (viewerId in openViewers.toList()) {
                val player = Bukkit.getPlayer(viewerId)
                if (player == null || !player.isOnline) {
                    openViewers.remove(viewerId)
                    continue
                }
                CyuScheduler.runEntityTask(Cyuclear.instance, player, Runnable {
                    val holder = player.openInventory.topInventory.holder as? BinMenu
                    if (holder != null) {
                        holder.redrawContent(snapshot)
                        holder.renderButtons(player)
                        player.updateInventory()
                    } else {
                        openViewers.remove(viewerId)
                    }
                })
            }
        }

        override fun closeOpenMenus() {
            val viewers = openViewers.toList()
            openViewers.clear()
            for (viewerId in viewers) {
                val player = Bukkit.getPlayer(viewerId) ?: continue
                CyuScheduler.runEntityTask(Cyuclear.instance, player, Runnable {
                    if (player.openInventory.topInventory.holder is BinMenu) player.closeInventory()
                })
            }
        }
    }

    init {
        var trashCapacity = 0
        for ((rowIndex, rowStr) in menuDefinition.layout.withIndex()) {
            for ((colIndex, char) in rowStr.withIndex()) {
                if (colIndex >= 9) break
                val slot = rowIndex * 9 + colIndex
                if (char == '*') {
                    trashSlots.add(slot)
                    trashCapacity++
                } else {
                    val customButton = menuDefinition.button(char)
                    if (customButton != null) {
                        customButtonSlots[slot] = customButton
                    }
                }
            }
        }

        val itemsPerPage = maxOf(1, trashCapacity)
        val snapshot = VoidBinManager.createMenuSnapshot()

        totalPages = if (Settings.binStackedMode) {
            maxOf(1, ceil(snapshot.stackedItems.size.toDouble() / itemsPerPage).toInt())
        } else {
            maxOf(1, ceil(snapshot.flatItems.size.toDouble() / itemsPerPage).toInt())
        }
        page = requestedPage.coerceIn(0, totalPages - 1)

        val parsedTitle = menuDefinition.title
            .replace("{page}", (page + 1).toString())
            .replace("{total}", totalPages.toString())

        inventory = org.bukkit.Bukkit.createInventory(this, menuDefinition.height * 9, parsedTitle)

        redrawContent(snapshot)
    }

    private fun redrawContent(snapshot: VoidBinManager.MenuSnapshot) {
        realItemMap.clear()
        for (slot in trashSlots) {
            inventory.setItem(slot, ItemStack(Material.AIR))
        }

        val itemsPerPage = maxOf(1, trashSlots.size)
        val totalItems = if (Settings.binStackedMode) snapshot.stackedItems.size else snapshot.flatItems.size
        totalPages = maxOf(1, ceil(totalItems.toDouble() / itemsPerPage).toInt())
        if (page >= totalPages) page = totalPages - 1
        val startIndex = page * itemsPerPage
        var trashSlotIndex = 0

        if (Settings.binStackedMode) {
            val endIndex = minOf(startIndex + itemsPerPage, snapshot.stackedItems.size)
            for (i in startIndex until endIndex) {
                if (trashSlotIndex < trashSlots.size) {
                    val pair = snapshot.stackedItems[i]
                    val slot = trashSlots[trashSlotIndex]
                    updateSlot(slot, pair.first, pair.second)
                    trashSlotIndex++
                }
            }
            return
        }

        val endIndex = minOf(startIndex + itemsPerPage, snapshot.flatItems.size)
        for (i in startIndex until endIndex) {
            if (trashSlotIndex < trashSlots.size) {
                val slot = trashSlots[trashSlotIndex]
                val item = snapshot.flatItems[i]
                inventory.setItem(slot, item.clone())
                realItemMap[slot] = item
                trashSlotIndex++
            }
        }
    }

    fun updateSlot(slot: Int, baseItem: ItemStack, amount: Int = VoidBinManager.getAmount(baseItem)) {
        if (amount <= 0) {
            inventory.setItem(slot, ItemStack(Material.AIR))
            realItemMap.remove(slot)
        } else {
            val displayItem = baseItem.clone()
            val meta = displayItem.itemMeta
            val lore = meta?.lore?.toMutableList() ?: ArrayList()

            lore.add(Language.get("bin-lore-amount", "amount" to amount.toString()))
            lore.add(Language.get("bin-lore-left"))
            lore.add(Language.get("bin-lore-right"))
            lore.add(Language.get("bin-lore-shift"))

            meta?.lore = lore
            displayItem.itemMeta = meta
            inventory.setItem(slot, displayItem)
            realItemMap[slot] = baseItem
        }
    }

    override fun getInventory(): Inventory = inventory

    fun open(player: Player) {
        renderButtons(player)
        player.openInventory(inventory)
        openViewers.add(player.uniqueId)
    }

    private fun renderButtons(player: Player) {
        val hasPrev = page > 0
        val hasNext = page < totalPages - 1
        val borderButton = menuDefinition.button('#')
        for ((slot, button) in customButtonSlots) {
            val item = if (button.shouldShow(hasPrev, hasNext)) {
                button.render(player, page + 1, totalPages)
            } else {
                borderButton?.render(player)
            }
            inventory.setItem(slot, item)
        }
    }

    private fun handleClick(event: InventoryClickEvent) {
        val top = event.view.topInventory
        val player = event.whoClicked as? Player ?: return

        if (event.action == InventoryAction.COLLECT_TO_CURSOR || event.click == ClickType.DOUBLE_CLICK) {
            event.isCancelled = true
            return
        }

        if (event.clickedInventory == event.view.bottomInventory) {
            if (event.isShiftClick) {
                event.isCancelled = true
                if (!MenuClickGuard.allow(player.uniqueId)) return
                if (!ensureCanUseBin(player)) return
                val clickedItem = event.currentItem ?: return
                if (clickedItem.type == Material.AIR) return

                if (Settings.clusterEnabled) {
                    if (!ClusterManager.isActive()) {
                        player.sendMessage(Language.get("bin-sync-unavailable"))
                    } else {
                        player.sendMessage(Language.get("bin-deposit-cluster-disabled"))
                    }
                    return
                }
                val decision = PlayerDepositService.check(player, clickedItem)
                if (!decision.allowed) {
                    val reason = if (decision.messageKey == "bin-deposit-denied") decision.reason else ""
                    player.sendMessage(Language.get(decision.messageKey, "reason" to reason))
                    return
                }
                if (Settings.binDepositBufferEnabled) {
                    when (DepositBufferManager.stage(player, clickedItem.clone())) {
                        DepositBufferManager.StageStatus.STAGED -> {
                            event.clickedInventory?.setItem(event.slot, ItemStack(Material.AIR))
                            if (Settings.binDepositFeedbackEnabled) {
                                player.sendMessage(Language.get("bin-deposit-buffer-staged"))
                            }
                            SoundNoticeManager.play(player, SoundNoticeManager.Event.BIN_DEPOSIT)
                            CyuScheduler.runEntityTask(Cyuclear.instance, player, Runnable {
                                if (player.isOnline) DepositBufferMenu.open(player)
                            })
                        }
                        DepositBufferManager.StageStatus.LIMIT -> player.sendMessage(Language.get("bin-deposit-limit"))
                        DepositBufferManager.StageStatus.PERSIST_FAILED -> player.sendMessage(Language.get("bin-buffer-persist-failed"))
                        DepositBufferManager.StageStatus.INVALID -> Unit
                    }
                    return
                }
                if (!VoidBinManager.storeManual(clickedItem.clone())) {
                    player.sendMessage(Language.get("bin-deposit-limit"))
                    return
                }
                event.clickedInventory?.setItem(event.slot, ItemStack(Material.AIR))
                if (Settings.binDepositFeedbackEnabled) {
                    player.sendMessage(Language.get("bin-deposit-success"))
                }
                SoundNoticeManager.play(player, SoundNoticeManager.Event.BIN_DEPOSIT)
                return
            }
            return
        }

        event.isCancelled = true
        val slot = event.rawSlot
        if (slot < 0 || slot >= top.size) return
        if (!MenuClickGuard.allow(player.uniqueId)) return

        if (customButtonSlots.containsKey(slot)) {
            val button = customButtonSlots[slot] ?: return
            val hasPrev = page > 0
            val hasNext = page < totalPages - 1
            if (!button.shouldShow(hasPrev, hasNext)) return
            MenuActionExecutor.execute(
                player,
                button.actions,
                MenuActionBindings(
                    refresh = { target -> MenuActionExecutor.openBin(target, page) },
                    openPreviousPage = if (page > 0) {
                        { target -> MenuActionExecutor.openBin(target, page - 1) }
                    } else {
                        null
                    },
                    openNextPage = if (page < totalPages - 1) {
                        { target -> MenuActionExecutor.openBin(target, page + 1) }
                    } else {
                        null
                    }
                )
            )
            return
        }

        if (trashSlots.contains(slot)) {
            if (!ensureCanUseBin(player)) return
            val cursor: ItemStack? = event.cursor
            if (cursor != null && cursor.type != Material.AIR) return
            if (isClaimCoolingDown(player)) return

            val clickedItem = event.currentItem ?: return
            if (clickedItem.type == Material.AIR) return

            val baseItem: ItemStack
            val requestedAmount: Int
            val clearSlotOnSuccess: Boolean
            if (Settings.binStackedMode) {
                baseItem = realItemMap[slot] ?: run {
                    player.sendMessage(Language.get("bin-item-gone"))
                    refreshOpenMenus()
                    return
                }
                requestedAmount = when (event.click) {
                    ClickType.SHIFT_LEFT, ClickType.SHIFT_RIGHT -> baseItem.maxStackSize.coerceAtLeast(1)
                    ClickType.RIGHT -> maxOf(1, baseItem.maxStackSize.coerceAtLeast(1) / 2)
                    ClickType.LEFT -> 1
                    else -> return
                }
                clearSlotOnSuccess = false
            } else {
                if (event.click != ClickType.LEFT && event.click != ClickType.RIGHT && event.click != ClickType.SHIFT_LEFT && event.click != ClickType.SHIFT_RIGHT) return
                baseItem = realItemMap[slot]?.clone() ?: run {
                    player.sendMessage(Language.get("bin-item-gone"))
                    refreshOpenMenus()
                    return
                }
                requestedAmount = baseItem.amount.coerceAtLeast(1)
                baseItem.amount = 1
                clearSlotOnSuccess = true
            }

            if (!VoidBinManager.beginClaim(player)) {
                player.sendMessage(Language.get("bin-claim-pending"))
                return
            }
            claimItem(player, baseItem, requestedAmount, slot, clearSlotOnSuccess)
        }
    }

    private fun ensureCanUseBin(player: Player): Boolean {
        if (!player.hasPermission("cyuclear.use") && !player.hasPermission("cyuclear.admin")) {
            player.closeInventory()
            player.sendMessage(Language.get("no-permission"))
            return false
        }
        if (!ActivationService.isActive()) {
            player.closeInventory()
            player.sendMessage(Language.get("plugin-disabled"))
            return false
        }
        if (Settings.clusterEnabled && !ClusterManager.isActive()) {
            player.closeInventory()
            player.sendMessage(Language.get("bin-sync-unavailable"))
            return false
        }
        if (!VoidBinManager.isOpen()) {
            player.closeInventory()
            player.sendMessage(Language.get(if (VoidBinManager.expireTime == 0L) "bin-empty" else "bin-expired"))
            return false
        }
        return true
    }

    private fun claimItem(player: Player, baseItem: ItemStack, requestedAmount: Int, slot: Int, clearSlotOnSuccess: Boolean) {
        val expectedCycle = VoidBinManager.currentCycleVersion()
        VoidBinManager.takeAmountAsync(player, baseItem, requestedAmount) { reservation ->
            CyuScheduler.runEntityTask(Cyuclear.instance, player, Runnable {
                val takenAmount = reservation.amount
                if (!player.isOnline) {
                    VoidBinManager.finishClaim(player)
                    VoidBinManager.releaseClaim(reservation, baseItem, expectedCycle)
                    return@Runnable
                }
                if (takenAmount < 0) {
                    VoidBinManager.finishClaim(player)
                    player.sendMessage(Language.get("bin-sync-unavailable"))
                    return@Runnable
                }
                if (takenAmount == 0) {
                    VoidBinManager.finishClaim(player)
                    player.sendMessage(Language.get("bin-item-gone"))
                    refreshOpenMenus()
                    return@Runnable
                }

                if (!Settings.clusterEnabled) {
                    VoidBinManager.finishClaim(player)
                    if (clearSlotOnSuccess && realItemMap[slot]?.isSimilar(baseItem) == true) {
                        inventory.setItem(slot, ItemStack(Material.AIR))
                    }
                    val allInInventory = VoidBinManager.giveItemSafely(player, baseItem, takenAmount)
                    BinClaimAudit.record(player, baseItem, takenAmount, reservation, if (allInInventory) "inventory" else "inventory_and_drop")
                    startClaimCooldown(player)
                    return@Runnable
                }

                VoidBinManager.completeClaimAtomic(reservation) { completed ->
                    CyuScheduler.runEntityTask(Cyuclear.instance, player, Runnable {
                        VoidBinManager.finishClaim(player)
                        if (!completed) {
                            player.sendMessage(Language.get("bin-item-gone"))
                            refreshOpenMenus()
                            return@Runnable
                        }
                        if (!player.isOnline) {
                            ClusterManager.restoreSharedBinReservation(reservation)
                            return@Runnable
                        }
                        if (clearSlotOnSuccess && realItemMap[slot]?.isSimilar(baseItem) == true) {
                            inventory.setItem(slot, ItemStack(Material.AIR))
                        }
                        val allInInventory = VoidBinManager.giveItemSafely(player, baseItem, takenAmount)
                        BinClaimAudit.record(player, baseItem, takenAmount, reservation, if (allInInventory) "inventory" else "inventory_and_drop")
                        startClaimCooldown(player)
                    }, Runnable {
                        VoidBinManager.finishClaim(player)
                        if (completed) {
                            ClusterManager.restoreSharedBinReservation(reservation)
                        }
                    })
                }
            }, Runnable {
                VoidBinManager.finishClaim(player)
                VoidBinManager.releaseClaim(reservation, baseItem, expectedCycle)
            })
        }
    }

    private fun isClaimCoolingDown(player: Player): Boolean {
        val remainingSeconds = VoidBinManager.getClaimCooldownRemainingSeconds(player)
        if (remainingSeconds <= 0) {
            return false
        }

        player.sendMessage(Language.get("bin-claim-cooldown", "time" to remainingSeconds.toString()))
        return true
    }

    private fun startClaimCooldown(player: Player) {
        val seconds = VoidBinManager.startClaimCooldown(player)
        if (seconds > 0) {
            player.sendMessage(Language.get("bin-claim-success", "time" to seconds.toString()))
        }
    }
}
