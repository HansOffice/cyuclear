package org.cyuCBMclean.cyuclear.command.sub

import net.md_5.bungee.api.chat.ClickEvent
import net.md_5.bungee.api.chat.HoverEvent
import net.md_5.bungee.api.chat.TextComponent
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.cyuCBMclean.cyuclear.config.Language
import org.cyuCBMclean.cyuclear.util.ColorUtils

class HelpRenderer(
    private val pageSize: () -> Int = { Language.getInt("help-page-size", 8).coerceAtLeast(1) }
) {
    private val defaultBorder = "&#3A4352&m┈┈┈┈┈┈┈┈┈┈┈┈┈┈┈┈┈┈┈┈┈┈┈┈┈┈┈┈┈┈┈┈┈┈┈┈┈┈"

    fun visibleCategories(sender: CommandSender): List<HelpCategory> =
        HELP_CATEGORIES.mapNotNull { category ->
            val filtered = availableHelp(sender, category.lines)
            if (filtered.isEmpty()) null else category.copy(lines = filtered)
        }

    fun availableHelp(sender: CommandSender, lines: List<HelpLine>): List<HelpLine> =
        lines.filter { it.permission == null || sender.hasPermission(it.permission) }

    fun completeSecondArg(sender: CommandSender, prefix: String = ""): List<String> {
        val categories = visibleCategories(sender)
        val useChinese = !Language.isEnglish && !prefix.any { it in 'a'..'z' || it in 'A'..'Z' || it == '_' || it == '-' }
        val result = ArrayList<String>()
        categories.forEach { result.add(if (useChinese) categoryDisplayName(it) else it.id) }
        if (categories.size > 1) result.add(if (useChinese) rawLang("help-cat-all", "全部") else "all")
        val firstPages = pageCount(categories.firstOrNull()?.lines?.size ?: 0)
        for (p in 1..firstPages) result.add(p.toString())
        return result
    }

    fun completeThirdArg(sender: CommandSender, topic: String): List<String> {
        val categories = visibleCategories(sender)
        val count = if (isAllTopic(topic)) {
            categories.sumOf { it.lines.size }
        } else {
            findCategory(categories, topic)?.lines?.size ?: return emptyList()
        }
        return (1..pageCount(count)).map(Int::toString)
    }

    private fun isAllTopic(topic: String): Boolean =
        topic.equals("all", ignoreCase = true) || topic == "全部" || topic.equals(rawLang("help-cat-all", "全部"), ignoreCase = true)

    private fun findCategory(categories: List<HelpCategory>, topic: String): HelpCategory? =
        categories.firstOrNull {
            it.id.equals(topic, ignoreCase = true) ||
                categoryDisplayName(it).equals(topic, ignoreCase = true) ||
                it.fallbackName.equals(topic, ignoreCase = true) ||
                it.fallbackEnName.equals(topic, ignoreCase = true)
        }

    fun render(sender: CommandSender, arg1: String? = null, arg2: String? = null, baseCommand: String = "/cc") {
        val categories = visibleCategories(sender)
        if (categories.isEmpty()) {
            sender.sendMessage(Language.get("no-permission"))
            return
        }

        val topicArg: String?
        val rawPage: String?
        if (arg1 != null && arg1.toIntOrNull() != null && arg2 == null) {
            topicArg = null
            rawPage = arg1
        } else {
            topicArg = arg1
            rawPage = arg2
        }

        val isAll = topicArg != null && isAllTopic(topicArg)
        val selectedCategory = when {
            isAll -> null
            topicArg == null -> categories.first()
            else -> findCategory(categories, topicArg) ?: run {
                sendRaw(sender, rawLang("help-unknown-category", "&#F87171× 未知帮助专题: &#E2E8F0{category}").replace("{category}", topicArg))
                return
            }
        }

        val entries = if (isAll || selectedCategory == null) categories.flatMap { it.lines } else selectedCategory.lines
        val size = pageSize().coerceAtLeast(1)
        val totalPages = pageCount(entries.size)
        val parsed = rawPage?.toIntOrNull()
        if (rawPage != null && parsed == null) {
            sendRaw(sender, rawLang("help-invalid-page", "&#F87171× 页码无效，请输入数字"))
            return
        }
        val page = if (parsed == null || parsed in 1..totalPages) parsed ?: 1 else {
            val outOfBoundsFallback = if (Language.isEnglish) {
                "&#8A96A8Help page out of range, showing page &#D7DEE81 &#8A96A8of &#D7DEE8{total_pages}"
            } else {
                "&#8A96A8帮助页码超出范围，已为你显示第 &#D7DEE81 &#8A96A8页，共 &#D7DEE8{total_pages} &#8A96A8页"
            }
            sendRaw(sender, rawLang("help-page-out-of-bounds", outOfBoundsFallback).replace("{total_pages}", totalPages.toString()))
            1
        }

        val currentCategoryId = if (isAll || selectedCategory == null) "all" else selectedCategory.id
        val categoryName = if (isAll || selectedCategory == null) {
            rawLang("help-cat-all", if (Language.isEnglish) "All" else "全部")
        } else {
            categoryDisplayName(selectedCategory)
        }
        val pageSuffix = if (totalPages > 1) " &#5B6472($page/$totalPages)" else ""
        val title = rawLang("help-title", "<gradient:#58C7FF:#7DE2B8><bold>CyuClear</bold></gradient> &#3A4352| &#E2E8F0{category}")
            .replace("{category}", categoryName) + pageSuffix
        val border = rawLang("help-border", defaultBorder)

        sendRaw(sender, border)
        sendRaw(sender, title)
        if (categories.size > 1) {
            sendCategoryBar(sender, categories, currentCategoryId, baseCommand)
        }

        val start = (page - 1) * size
        val pageEntries = entries.subList(start, minOf(start + size, entries.size))
        if (sender is Player) {
            for (entry in pageEntries) {
                val line = ColorUtils.color(rawLang(entry.key, entry.fallback))
                val click = ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, entry.command)
                val hoverText = rawLang("help-json-hover-entry", "&#8A96A8点击在聊天框填入指令 &#D7DEE8{command}").replace("{command}", entry.command)
                val hover = HoverEvent(HoverEvent.Action.SHOW_TEXT, TextComponent.fromLegacyText(ColorUtils.color(hoverText)))
                sender.spigot().sendMessage(clickableLegacy(line, click, hover))
            }
            val pageCmd = "$baseCommand help $currentCategoryId"
            if (totalPages > 1) {
                sendMultiPageFooter(sender, page, totalPages, pageCmd)
            } else {
                sendSinglePageFooter(sender, baseCommand)
            }
        } else {
            pageEntries.forEach { sendRaw(sender, rawLang(it.key, it.fallback)) }
            if (totalPages > 1) {
                val cmdExample = if (Language.isEnglish) "$baseCommand help $currentCategoryId <page>" else "$baseCommand help $currentCategoryId <页码>"
                val consoleFallback = if (Language.isEnglish) {
                    "&#8A96A8Page &#D7DEE8{current_page}/{total_pages} &#5B6472| &#8A96A8Use &#D7DEE8{command} &#8A96A8to turn pages"
                } else {
                    "&#8A96A8第 &#D7DEE8{current_page}/{total_pages} &#8A96A8页 &#5B6472| &#8A96A8使用 &#D7DEE8{command} &#8A96A8翻页"
                }
                sendRaw(
                    sender,
                    rawLang("help-console-page-info", consoleFallback)
                        .replace("{current_page}", page.toString())
                        .replace("{total_pages}", totalPages.toString())
                        .replace("{command}", cmdExample)
                )
            }
        }
        sendRaw(sender, border)
    }

    private fun sendCategoryBar(sender: CommandSender, categories: List<HelpCategory>, currentId: String, baseCommand: String) {
        val label = rawLang("help-category-label", if (Language.isEnglish) "&#5B6472Topics: " else "&#5B6472专题: ")
        if (sender !is Player) {
            val joined = (categories.map { it.id to categoryDisplayName(it) } + ("all" to rawLang("help-cat-all", if (Language.isEnglish) "All" else "全部")))
                .joinToString(" ") { (id, name) -> if (id == currentId) "&#34D399&l[$name]" else "&#7DD3FC[$name]" }
            sendRaw(sender, label + joined)
            return
        }
        val root = TextComponent("")
        TextComponent.fromLegacyText(ColorUtils.color(label)).forEach { root.addExtra(it) }
        val items = categories.map { it.id to categoryDisplayName(it) } + ("all" to rawLang("help-cat-all", if (Language.isEnglish) "All" else "全部"))
        items.forEachIndexed { idx, (id, name) ->
            if (idx > 0) root.addExtra(TextComponent(" "))
            val text = if (id == currentId) "&#34D399&l[$name]" else "&#7DD3FC[$name]"
            val hoverText = rawLang("help-category-hover", "&#8A96A8点击切换到 &#E2E8F0{category}").replace("{category}", name)
            val hover = HoverEvent(HoverEvent.Action.SHOW_TEXT, TextComponent.fromLegacyText(ColorUtils.color(hoverText)))
            val click = ClickEvent(ClickEvent.Action.RUN_COMMAND, "$baseCommand help $id")
            root.addExtra(clickableLegacy(ColorUtils.color(text), click, hover))
        }
        sender.spigot().sendMessage(root)
    }

    private fun sendMultiPageFooter(player: Player, page: Int, totalPages: Int, pageCmd: String) {
        val footer = TextComponent("")
        if (page > 1) {
            val prevHover = HoverEvent(HoverEvent.Action.SHOW_TEXT, TextComponent.fromLegacyText(ColorUtils.color(rawLang("help-json-hover-prev", "&#8A96A8点击查看第 &#D7DEE8{page} &#8A96A8页").replace("{page}", (page - 1).toString()))))
            footer.addExtra(clickableLegacy(ColorUtils.color(rawLang("help-json-button-prev", "&#7DD3FC&l‹ 上一页")), ClickEvent(ClickEvent.Action.RUN_COMMAND, "$pageCmd ${page - 1}"), prevHover))
        } else {
            TextComponent.fromLegacyText(ColorUtils.color(rawLang("help-json-button-prev-disabled", "&#5B6472‹ 上一页"))).forEach { footer.addExtra(it) }
        }
        val infoRaw = rawLang("help-json-page-info", "&#5B6472  |  &#8A96A8第 &#E2E8F0{current_page}&#5B6472/&#8A96A8{total_pages} 页&#5B6472  |  ")
            .replace("{current_page}", page.toString())
            .replace("{total_pages}", totalPages.toString())
        TextComponent.fromLegacyText(ColorUtils.color(infoRaw)).forEach { footer.addExtra(it) }
        if (page < totalPages) {
            val nextHover = HoverEvent(HoverEvent.Action.SHOW_TEXT, TextComponent.fromLegacyText(ColorUtils.color(rawLang("help-json-hover-next", "&#8A96A8点击查看第 &#D7DEE8{page} &#8A96A8页").replace("{page}", (page + 1).toString()))))
            footer.addExtra(clickableLegacy(ColorUtils.color(rawLang("help-json-button-next", "&#7DD3FC&l下一页 ›")), ClickEvent(ClickEvent.Action.RUN_COMMAND, "$pageCmd ${page + 1}"), nextHover))
        } else {
            TextComponent.fromLegacyText(ColorUtils.color(rawLang("help-json-button-next-disabled", "&#5B6472下一页 ›"))).forEach { footer.addExtra(it) }
        }
        player.spigot().sendMessage(footer)
    }

    private fun sendSinglePageFooter(player: Player, baseCommand: String) {
        val quickCmd = if (player.hasPermission("cyuclear.admin")) "$baseCommand admin" else "$baseCommand bin"
        val tip = rawLang("help-single-footer", "&#5B6472提示: &#8A96A8点击指令填入 &#5B6472| &#7DD3FC{command}").replace("{command}", quickCmd)
        val hover = HoverEvent(HoverEvent.Action.SHOW_TEXT, TextComponent.fromLegacyText(ColorUtils.color(rawLang("help-json-hover-entry", "&#8A96A8点击在聊天框填入指令 &#D7DEE8{command}").replace("{command}", quickCmd))))
        player.spigot().sendMessage(clickableLegacy(ColorUtils.color(tip), ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, quickCmd), hover))
    }

    private fun categoryDisplayName(category: HelpCategory): String =
        rawLang(category.nameKey, if (Language.isEnglish) category.fallbackEnName else category.fallbackName)

    private fun pageCount(total: Int): Int {
        val size = pageSize().coerceAtLeast(1)
        return maxOf(1, (total + size - 1) / size)
    }

    private fun rawLang(key: String, fallback: String): String =
        if (Language.has(key)) Language.getRaw(key) else fallback

    private fun sendRaw(sender: CommandSender, message: String) =
        sender.sendMessage(ColorUtils.color(message))

    private fun clickableLegacy(text: String, click: ClickEvent, hover: HoverEvent): TextComponent {
        val root = TextComponent("")
        TextComponent.fromLegacyText(text).forEach { part ->
            part.clickEvent = click
            part.hoverEvent = hover
            root.addExtra(part)
        }
        return root
    }
}
