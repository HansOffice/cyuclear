package org.cyuCBMclean.cyuclear.service

interface VoidBinViewController {
    fun hasOpenMenus(): Boolean = true

    fun closeOpenMenus()

    fun refreshOpenMenus(snapshot: VoidBinManager.MenuSnapshot)
}
