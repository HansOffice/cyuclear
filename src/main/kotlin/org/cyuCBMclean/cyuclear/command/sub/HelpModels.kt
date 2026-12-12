package org.cyuCBMclean.cyuclear.command.sub

data class HelpLine(
    val key: String,
    val fallback: String,
    val command: String,
    val permission: String?,
)

data class HelpCategory(
    val id: String,
    val nameKey: String,
    val fallbackName: String,
    val fallbackEnName: String,
    val lines: List<HelpLine>,
)

val HELP_CATEGORIES = listOf(
    HelpCategory(
        id = "basic",
        nameKey = "help-cat-basic",
        fallbackName = "常用功能",
        fallbackEnName = "General",
        lines = listOf(
            HelpLine("help-bin", "&#5B6472› &#E2E8F0/cc bin &#5B6472- &#94A3B8打开虚空垃圾桶", "/cc bin", "cyuclear.use"),
            HelpLine("help-admin", "&#5B6472› &#E2E8F0/cc admin &#5B6472- &#94A3B8打开管理菜单", "/cc admin", "cyuclear.admin"),
            HelpLine("help-menu", "&#5B6472› &#E2E8F0/cc menu &#5B6472- &#94A3B8打开管理菜单", "/cc menu", "cyuclear.admin"),
            HelpLine("help-help", "&#5B6472› &#E2E8F0/cc help &#7DD3FC[专题] [页码] &#5B6472- &#94A3B8查看帮助列表", "/cc help", "cyuclear.use")
        )
    ),
    HelpCategory(
        id = "cleanup",
        nameKey = "help-cat-cleanup",
        fallbackName = "清理恢复",
        fallbackEnName = "Cleanup",
        lines = listOf(
            HelpLine("help-items", "&#5B6472› &#E2E8F0/cc items &#5B6472- &#94A3B8手动清理全服掉落物", "/cc items", "cyuclear.admin"),
            HelpLine("help-entities", "&#5B6472› &#E2E8F0/cc entities &#5B6472- &#94A3B8手动清理全服游荡实体", "/cc entities", "cyuclear.admin"),
            HelpLine("help-all", "&#5B6472› &#E2E8F0/cc all &#5B6472- &#94A3B8手动执行全服大扫除", "/cc all", "cyuclear.admin"),
            HelpLine("help-here", "&#5B6472› &#E2E8F0/cc here &#7DD3FC[items|entities|all] &#5B6472- &#94A3B8清理当前脚下区块", "/cc here", "cyuclear.admin"),
            HelpLine("help-cancel", "&#5B6472› &#E2E8F0/cc cancel &#5B6472- &#94A3B8停止当前清理", "/cc cancel", "cyuclear.admin"),
            HelpLine("help-preview", "&#5B6472› &#E2E8F0/cc preview &#5B6472- &#94A3B8预演本次清理且不删除实体", "/cc preview", "cyuclear.admin"),
            HelpLine("help-check", "&#5B6472› &#E2E8F0/cc check &#5B6472- &#94A3B8查看准星目标的判定结果", "/cc check", "cyuclear.admin"),
            HelpLine("help-runs", "&#5B6472› &#E2E8F0/cc runs &#7DD3FC[页码] &#5B6472- &#94A3B8查看历史清理批次", "/cc runs", "cyuclear.admin"),
            HelpLine("help-run", "&#5B6472› &#E2E8F0/cc run &#7DD3FC<批次> [details|reasons] &#5B6472- &#94A3B8查看批次详情", "/cc run ", "cyuclear.admin"),
            HelpLine("help-recover", "&#5B6472› &#E2E8F0/cc recover &#7DD3FC<批次> &#5B6472- &#94A3B8打开指定批次的恢复物品", "/cc recover ", "cyuclear.admin"),
            HelpLine("help-hotspots", "&#5B6472› &#E2E8F0/cc hotspots &#7DD3FC[页码] &#5B6472- &#94A3B8查看热点区块", "/cc hotspots", "cyuclear.admin"),
            HelpLine("help-tp", "&#5B6472› &#E2E8F0/cc tp &#7DD3FC<世界> <x> [y] <z> &#5B6472- &#94A3B8安全传送至指定坐标", "/cc tp ", "cyuclear.admin"),
            HelpLine("help-back", "&#5B6472› &#E2E8F0/cc back &#5B6472- &#94A3B8返回上一次传送前的位置", "/cc back", "cyuclear.admin"),
            HelpLine("help-history", "&#5B6472› &#E2E8F0/cc history &#7DD3FC[玩家] [页码] &#5B6472- &#94A3B8查看虚空桶领取记录", "/cc history", "cyuclear.admin")
        )
    ),
    HelpCategory(
        id = "system",
        nameKey = "help-cat-system",
        fallbackName = "系统管理",
        fallbackEnName = "System",
        lines = listOf(
            HelpLine("help-status", "&#5B6472› &#E2E8F0/cc status &#5B6472- &#94A3B8查看运行状态、名单规模与联动状态", "/cc status", "cyuclear.admin"),
            HelpLine("help-cluster", "&#5B6472› &#E2E8F0/cc cluster &#5B6472- &#94A3B8查看跨服连接与集群身份", "/cc cluster", "cyuclear.admin"),
            HelpLine("help-doctor", "&#5B6472› &#E2E8F0/cc doctor &#5B6472- &#94A3B8检查配置文件和菜单", "/cc doctor", "cyuclear.admin"),
            HelpLine("help-snapshot", "&#5B6472› &#E2E8F0/cc snapshot &#5B6472- &#94A3B8备份当前配置", "/cc snapshot", "cyuclear.admin"),
            HelpLine("help-lang", "&#5B6472› &#E2E8F0/cc lang &#7DD3FC<zh_cn|en_us|auto> [--files] &#5B6472- &#94A3B8切换插件语言或重写配置注释", "/cc lang ", "cyuclear.admin"),
            HelpLine("help-reload", "&#5B6472› &#E2E8F0/cc reload &#5B6472- &#94A3B8重载配置并应用总开关", "/cc reload", "cyuclear.admin")
        )
    )
)

val MAIN_HELP_LINES = HELP_CATEGORIES.flatMap { it.lines }
