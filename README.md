# CyuClear 使用文档

> [!NOTE]
> 本 GitHub 仓库源码归档停留在 `1.5.1`，后续不再同步更新；最新版本发布、运行包下载与使用文档请前往 CyuCloud 资源站：`https://nexu.cyucloud.cn/`

CyuClear 用于 Minecraft 服务端清理地面掉落物与多余实体，提供定时分批清理、虚空垃圾桶找回、历史批次还原、新掉落物保护、密集区块限制、热点区块定位与跨服数据同步

---

## 安装与部署

1. **部署运行包**
   根据服务端核心与 MC 版本选择对应 jar 放入 `plugins` 目录
2. **首次启动生成**
   启动服务器生成配置与规则文件；首次安装时 `config.yml` 中的总开关 `enabled` 默认为 `false`，方便先核对规则
3. **核对保护规则**
   打开 `rules.yml`，确认贵重掉落物与实体保留名单符合服内玩法
4. **开启并分配权限**
   将 `config.yml` 中的 `enabled` 设为 `true` 后执行 `/cc reload`；玩家默认拥有 `cyuclear.use` 与 `cyuclear.bin.deposit` 权限

### 运行包选择

| 文件 | 适用环境 |
| :--- | :--- |
| `cyuclear-paper-1.5.1.jar` | 1.21 及以上的 Paper / Purpur 服务端（Java 17+） |
| `cyuclear-folia-1.5.1.jar` | 1.21 及以上的 Folia 服务端（Java 17+） |
| `cyuclear-classic-1.5.1.jar` | 1.16 至 1.20 的 Spigot / Paper / Purpur 服务端（Java 8+） |
| `cyuclear-legacy-1.5.1.jar` | 1.8 至 1.15 的经典 Spigot / Bukkit 服务端（Java 8+） |

四类运行包只需部署其中一个；当前文档对应版本为 `1.5.1`，四端功能与配置语法一致

### 主要生成文件

| 文件 | 负责内容 | 常用配置 |
| :--- | :--- | :--- |
| `config.yml` | 总开关、清理周期、性能预算、备份恢复与传送保护 | `enabled`、`cleanup`、`performance`、`recovery`、`worlds`、`here-cleanup` |
| `rules.yml` | 掉落物与实体过滤名单、宽限时间、区块限制与紧急拦截 | `targets`、`hooks`、`limits.chunk`、`limits.realtime`、`limits.panic` |
| `void-bin.yml` | 虚空垃圾桶开放时长、折叠显示、投放缓冲区与入桶过滤 | `always-open`、`stacked-mode`、`deposit-buffer`、`entry-rules` |
| `areas.yml` | 世界与三维坐标区域的独立清理与进桶规则 | `priority`、`worlds`、`area`、`items`、`entities`、`void-bin` |
| `storage.yml` | 跨服集群同步与存储连接 | `cluster.id`、`cluster.server-id`、`cluster.storage`、`redis`、`mysql` |
| `sounds.yml` | 清理提示、报警与垃圾桶交互音效 | `sounds.enabled` 与各事件音效名/音量/音调 |
| `lang/` | 中英双语提示文本 | `zh_cn.yml`、`en_us.yml` |
| `menus/` | 字符画图形菜单布局 | `main.yml`、`bin.yml`、`runs.yml`、`recovery.yml`、`hotspots.yml` 等 10 个文件 |

## 快速上手校验

开启 `enabled: true` 并重载后，可按顺序执行以下命令验证核心流程：

```bash
/cc status
/cc preview
/cc bin
/cc doctor
```

| 命令 | 检查项 |
| :--- | :--- |
| `/cc status` | 查看运行状态、下次清理倒计时、性能档位与 Hook 识别状态 |
| `/cc preview` | 预演全服扫描清理清单，不实际删除任何物品或实体 |
| `/cc bin` | 确认虚空垃圾桶菜单可正常打开与翻页 |
| `/cc doctor` | 检查配置文件与菜单是否存在语法错误、拼写错误或规则冲突 |

## 权限体系

| 权限节点 | 说明 | 默认归属 |
| :--- | :--- | :--- |
| `cyuclear.use` | 查看 `/cc help`、打开 `/cc bin` 虚空垃圾桶翻找并取回物品 | 全体玩家 |
| `cyuclear.bin.deposit` | 允许通过 `/cc bin` 手动向虚空垃圾桶投放物品 | 全体玩家 |
| `cyuclear.admin` | 全部管理命令（手动清理、预演、准星检测、批次还原、热点定位、快照与重载） | OP |

## 核心清理与保护规则

定时清理会在执行前通过聊天广播、ActionBar 或 BossBar 发送倒计时提示（默认 `60, 30, 10, 3` 秒），支持通过 `/cc items`、`/cc entities`、`/cc all`、`/cc here` 手动执行或用 `/cc cancel` 中断当前扫描

### 刚掉落保护与默认保留

- **宽限期保护 (`grace`)**：掉落时长不足 `minimum-age-seconds`（默认 10 秒）的物品不会被清理；列入 `high-value-list`（钻石、下界之星、鞘翅、下界合金锭）的物品享有 `high-value-minimum-age-seconds`（默认 60 秒）保护
- **默认保留掉落物 (`targets.items.keep-list`)**：默认保留钻石、下界之星、玩家头颅、附魔金苹果、鞘翅、龙蛋、海洋之心、不死图腾、三叉戟、信标、潮涌核心、下界合金锭/碎片、全系列潜影盒（`*_shulker_box`）、锻造模板（`*_smithing_template`）与刷怪蛋（`*_spawn_egg`）
- **默认保留实体 (`targets.entities`)**：默认开启 `named`（命名生物）、`tamed`（驯服宠物）、`no-despawn`（不自然消失实体）、`events.raid`（袭击生物）与 `player-owned-pokemon`（玩家放出的宝可梦），并保留盔甲架、展示框、画、村民、流浪商人、末影龙、凋灵、船、矿车、展示实体等，以及开启智能识别（已交易村民、工位村民、刷铁机核心村民、动力运输矿车）

### 名单模式与匹配语法 (`rules.yml`)

`targets.items` 与 `targets.entities` 均支持三种过滤模式：
- `黑名单`（`BLACKLIST`）：默认清理全部，仅保留命中 `keep-list` 的目标
- `白名单`（`WHITELIST`）：默认保留全部，仅清理命中 `clean-list` 的目标
- `并行名单`（`PARALLEL`）：同时比对两张名单，同时命中时以 `keep-list` 优先

支持原版 ID 与外部插件 ID（ItemsAdder `ia:`、CraftEngine `ce:`、Oraxen `ox:`、MythicMobs `mythic:`、宝可梦 `pokemon:`），可用前缀指定匹配方式：
- `精确:`：完整匹配目标 ID（如 `minecraft:diamond`）
- `通配:`：通配符 `*` 模糊匹配（如 `通配:minecraft:*_shulker_box`）
- `正则:`：正则表达式匹配（如 `正则:^ia:custom_.+`）
- **名称与 Lore 过滤**：`name-rules` 与 `lore-rules` 支持按展示名和 Lore 独立过滤，支持去除/保留颜色代码（`strip` / `keep`）与强制清理覆盖

### 单区块限制、实时拦截与紧急拦截 (`rules.yml`)

| 配置节点 | 默认值 | 说明 |
| :--- | :--- | :--- |
| `limits.chunk.items.soft-threshold` / `threshold` | `1000` / `1600` | 单区块掉落物软警报阈值与硬上限（填 `0` 关闭） |
| `limits.chunk.entities.mode` | `安全` | 单区块实体限制模式：`安全`（仅统计压力）/ `严格`（硬上限拦截）/ `关闭` |
| `limits.chunk.entities.soft-threshold` / `threshold` | `300` / `500` | 单区块实体软警报阈值与硬上限，`spawn-window-millis` 默认 `1000` ms |
| `limits.chunk.hotspot` | `enabled: true` | 记录高负载热点区块，`retention-seconds: 300`，`max-records: 80` |
| `limits.realtime.enabled` | `false` | 高频射弹/实体生成实时拦截开关，默认清单含箭、三叉戟、火球等 |
| `limits.panic.enabled` | `false` | 全服实体超过 `5000` 或开启 `tps-trigger` 后持续低 TPS / 高 MSPT 时触发应急清理（优先清热点） |
| `limits.vehicle-stack` | `enabled: true`（矿车 `4` / 船 `3`） | 单方块载具堆叠上限，拦截或清理同格超限矿车与船，自动保护带乘客、带容器或命名载具 |
| `limits.mob-stack` | `enabled: false`（单格 `12` 只） | 单方块生物挤压上限，治理刷怪塔或养殖坑挤爆，自动避开保护与保留生物 |
| `limits.xp-merge` | `enabled: true`（同格 ≥ `4` 颗合并） | 合并同格经验球不丢经验，单颗上限 `32767` |
| `hooks.mythic-mobs` / `craft-engine` | `true` / `true` | 控制 MythicMobs 实体识别、CraftEngine 家具保护与区块计数排除策略 |
| `hooks.pokemon` / `hooks.mods` | `auto` / `auto` | 自动探测 Cobblemon / Pixelmon（8 项一键保护）与混合端模组实体，纯原版服自动跳过 |

## 虚空垃圾桶与误清恢复 (`void-bin.yml` / `config.yml`)

被定时清理的掉落物默认会按入桶规则暂存进虚空垃圾桶，玩家可执行 `/cc bin` 翻找并取回；管理员可在 `recovery.enabled: true` 时通过 `/cc runs` 与 `/cc recover <批次ID>` 按清理批次查看并还原物品

| 配置项 | 默认值 | 说明 |
| :--- | :--- | :--- |
| `void-bin.enabled` / `always-open` | `true` / `false` | 是否开启垃圾桶，以及是否常开（`false` 时每次清理后开放 `expire-seconds: 60` 秒） |
| `void-bin.stacked-mode` | `false` | 开启后将同类同属性物品合并显示总数 |
| `void-bin.deposit-buffer.enabled` | `true` | 开启后玩家手动丢弃物品先进入个人确认缓冲区，点击确认后再入桶 |
| `void-bin.entry-rules.cleanup-recovery` | `default: "允许"` | 控制清理产物是否进桶，可通过 `deny-list` 直接销毁低价值杂物 |
| `void-bin.entry-rules.player-deposit` | `default: "允许"` | 控制玩家手动投放，`protect-cleanup-kept-items` 与 `deny-non-empty-containers` 默认 `false` |
| `void-bin.claim-cooldown` / `claim-audit` | `false` (`10s`) / `true` | 取回冷却（`cyuclear.admin` 绕过）与领取审计日志（`/cc history` 查询） |
| `recovery.enabled` | `false` | 误清恢复开关，捕获 `scheduled`/`manual`/`panic` 批次，默认保留 `72` 小时、最多 `50` 批 |

## 独立区域规则 (`areas.yml`)

可在 `areas.yml` 为不同世界或三维坐标区间设置独立清理与进桶策略（未填写 `area` 时对指定世界全境生效）：

```yaml
areas:
  enabled: false
  rules:
    spawn-zone:
      enabled: true
      priority: 100
      worlds: ["world"]
      area:
        min: { x: -100, y: -64, z: -100 }
        max: { x: 100, y: 320, z: 100 }
      items:
        mode: blacklist
        keep: ["DIAMOND", "NETHERITE_INGOT"]
      entities:
        mode: keep_all
      void-bin:
        cleanup-recovery: { mode: inherit }
```

| 字段 | 说明 |
| :--- | :--- |
| `priority` | 规则优先级，数值越大越先匹配 |
| `worlds` / `area` | 生效世界列表及可选三维对角坐标 `min` / `max` |
| `items.mode` / `entities.mode` | 支持 `inherit`（继承全局）/ `keep_all` / `clean_all` / `blacklist` / `whitelist` / `parallel` |
| `void-bin` | 分别控制区域内的 `cleanup-recovery` 与 `player-deposit` 策略 |

## 跨服集群同步 (`storage.yml`)

多子服网络可在 `storage.yml` 开启集群同步，共享清理周期倒计时与虚空垃圾桶物品（仅支持同游戏大版本与兼容域子服加入，可用 `/cc cluster` 查看）：

```yaml
cluster:
  enabled: true
  id: "default"
  server-id: "survival-1"
  heartbeat-seconds: 1
  member-timeout-seconds: 20
  storage: "redis"
  redis:
    host: "127.0.0.1"
    port: 6379
```

| 配置项 | 默认值 | 说明 |
| :--- | :--- | :--- |
| `cluster.enabled` / `id` / `server-id` | `false` / `"default"` / `""` | 集群总开关、同组集群标识、当前子服唯一节点名 |
| `cluster.heartbeat-seconds` / `member-timeout-seconds` | `1` / `20` | 心跳上报周期与判定节点离线超时时间（秒） |
| `cluster.storage` | `"redis"` | 同步后端：`redis` 或 `mysql`（MySQL 需 `8.0+`，默认表前缀 `cyuclear_`） |

若需要在 Velocity 或 BungeeCord 代理端控制台集中巡检集群状态，可配套部署 `CyuClear-Proxy`

## 常用配置参考 (`config.yml`)

```yaml
config-version: 150
config-layout: 7
enabled: false
language: "zh_cn"
cleanup:
  interval-seconds: 600
  warning-times: [60, 30, 10, 3]
performance:
  profile: "快速"
  scan:
    max-chunks-per-tick: 600
    max-millis-per-tick: 15
```

| 配置项 | 默认值 | 说明 |
| :--- | :--- | :--- |
| `enabled` / `language` | `false` / `"zh_cn"` | 清理总开关与默认语言（`zh_cn` / `en_us` / `auto`，首次安装按系统语言释放配置与菜单） |
| `update-check` | `true` | 开服时检查新版本提示，不影响插件运行 |
| `cleanup.interval-seconds` / `warning-times` | `600` / `[60, 30, 10, 3]` | 自动清理间隔（秒）与清理前提示时间点 |
| `cleanup.warning-output` | `chat: true` | 可独立开启 `chat`、`actionbar`、`bossbar`（颜色与分段样式） |
| `performance.profile` | `"快速"` | 吞吐档位：`保守` / `均衡` / `快速` / `极限` |
| `performance.scan` | `600` 区块 / `15` ms | 每 tick 最大扫描区块数与时间预算，未加载区块自动跳过 |
| `performance.candidate-index` | `enabled: true` / `6` | 优先扫描有玩家和实体的活跃区块，每隔指定轮次做全量巡检 |
| `performance.folia` | `1024` / `1024` | Folia 并发区域任务与每 tick 分发上限 |
| `emergency.chunk-load-sweep` / `chunk-unload-sweep` | `false` / `false` | 区块加载或卸载时同步执行轻量清扫 |
| `worlds.mode` / `list` | `blacklist` / `["test_world"]` | 世界过滤模式（`blacklist` / `whitelist`），列表支持 `*` 或 `all` |
| `teleport.landing-protection` / `back` | `true` (`5s`) / `true` (`300s`) | 热点传送落地免伤时长与 `/cc back` 原点记忆保留时长 |
| `here-cleanup.enabled` | `true` | 是否允许管理员执行 `/cc here` 就地清理脚下区块 |

## 指令速查表

主命令为 `/cyuclear`，支持别名 `/cc` 与 `/cbin`；帮助列表支持点击回填指令并按权限过滤

| 指令语法 | 执行主体 | 权限节点 | 功能说明 |
| :--- | :--- | :--- | :--- |
| `/cc help [分组] [页码]` | 通用 | `cyuclear.use` | 按分组查看交互式指令帮助（别名 `?`） |
| `/cc bin` | 玩家 | `cyuclear.use` | 打开虚空垃圾桶（待确认投放物品会先打开确认缓冲区） |
| `/cc check` | 玩家 | `cyuclear.admin` | 检测准星目标是否会被清理及命中规则（别名 `inspect`） |
| `/cc preview` | 通用 | `cyuclear.admin` | 全服预演清理统计，不实际删除任何对象 |
| `/cc items` / `entities` / `all` | 通用 | `cyuclear.admin` | 立即手动清理掉落物 / 实体 / 全量目标 |
| `/cc here [items\|entities\|all]` | 玩家 | `cyuclear.admin` | 仅清理当前脚下所在区块（默认全量） |
| `/cc cancel` | 通用 | `cyuclear.admin` | 取消当前正在运行的扫描清理任务 |
| `/cc menu` | 玩家 | `cyuclear.admin` | 打开图形化管理面板（别名 `admin`） |
| `/cc runs [页码]` | 通用 | `cyuclear.admin` | 分页查看历史清理批次列表 |
| `/cc run <批次ID> [details\|reasons]` | 通用 | `cyuclear.admin` | 查看指定批次明细或清理原因统计（玩家打开恢复面板） |
| `/cc recover <批次ID>` | 玩家 | `cyuclear.admin` | 打开指定批次的物品恢复面板 |
| `/cc hotspots [页码]` | 通用 | `cyuclear.admin` | 列出当前实体最密集的热点区块 |
| `/cc tp <世界> <区块X> <区块Z>` | 玩家 | `cyuclear.admin` | 传送至指定区块（也支持 `<x> [y] <z>` 或 `back`，别名 `teleport`/`goto`） |
| `/cc back` | 玩家 | `cyuclear.admin` | 返回热点传送前的位置 |
| `/cc history [玩家] [页码]` | 通用 | `cyuclear.admin` | 查询虚空垃圾桶领取审计日志 |
| `/cc status` | 通用 | `cyuclear.admin` | 查看当前状态、倒计时、性能参数与 Hook 状态 |
| `/cc doctor` | 通用 | `cyuclear.admin` | 校验配置文件、菜单与规则冲突（别名 `validate`） |
| `/cc snapshot` | 通用 | `cyuclear.admin` | 手动备份当前全部配置到 `backup/` 目录 |
| `/cc lang <zh_cn\|en_us\|auto> [--files]` | 通用 | `cyuclear.admin` | 即时切换语言（别名 `language`；加 `--files` 会先备份再保值切换配置注释与菜单语言） |
| `/cc cluster` | 通用 | `cyuclear.admin` | 查看跨服集群节点、Leader 与同步状态 |
| `/cc reload` | 通用 | `cyuclear.admin` | 自动备份并热重载全部配置、规则、语言与菜单 |

## PlaceholderAPI 变量

安装 PlaceholderAPI 后支持以下变量（标识符 `cyuclear`）：

| 占位符 | 说明 |
| :--- | :--- |
| `%cyuclear_enabled%` / `%cyuclear_active%` | 总开关状态 / 运行激活状态（`true` / `false`） |
| `%cyuclear_interval_seconds%` / `%cyuclear_countdown%` / `%cyuclear_countdown_text%` | 清理周期总秒数 / 剩余秒数 / 格式化倒计时（如 `4 分钟`） |
| `%cyuclear_is_running%` / `%cyuclear_run_id%` / `%cyuclear_run_origin%` / `%cyuclear_run_status%` | 是否运行中 / 当前批次 ID / 来源 / 状态 |
| `%cyuclear_run_queued_chunks%` / `processed_chunks` / `failed_chunks` | 当前批次待处理 / 已处理 / 失败区块数 |
| `%cyuclear_run_scanned_entities%` / `run_items` / `run_entities` | 当前批次已扫描实体 / 已清理掉落物 / 已清理实体 |
| `%cyuclear_last_items%` / `last_entities` / `last_total` | 上次清理掉落物 / 实体 / 总数量 |
| `%cyuclear_last_time%` / `last_time_text%` | 上次清理耗时（毫秒） / 格式化耗时 |
| `%cyuclear_bin_enabled%` / `bin_open%` / `bin_always_open%` / `bin_stacked%` | 垃圾桶开关 / 是否开放 / 是否常开 / 是否堆叠显示 |
| `%cyuclear_bin_countdown%` / `bin_countdown_text%` / `bin_claim_cooldown%` | 垃圾桶剩余开放秒数 / 格式化时间 / 玩家取回冷却秒数 |
| `%cyuclear_bin_has_items%` / `bin_item_types%` | 垃圾桶是否有物品 / 当前物品种类数 |
| `%cyuclear_candidate_index%` / `candidate_chunks%` / `profile%` | 活跃区块索引开关 / 候选区块数 / 性能档位 |
| `%cyuclear_scan_chunks_per_tick%` / `scan_budget_millis%` | 单 tick 最大扫描区块数 / 时间预算（毫秒） |
| `%cyuclear_items_enabled%` / `entities_enabled%` / `realtime_enabled%` / `recovery_enabled%` | 掉落物 / 实体 / 实时拦截 / 误清恢复开关 |
| `%cyuclear_cluster_enabled%` / `cluster_active%` / `heuristics_enabled%` | 集群开关 / 连接是否活跃 / 智能生物识别开关 |
| `%cyuclear_rules_total%` / `rules_items%` / `rules_entities%` | 已加载规则总数 / 掉落物规则数 / 实体规则数 |
| `%cyuclear_platform%` / `version%` / `config_version%` | 运行平台（`paper`/`folia`/`classic`/`legacy`）/ 插件版本 / 配置版本 |
| `%cyuclear_chunk_x%` / `chunk_z%` / `chunk_world%` | 玩家所在区块 X / Z 坐标与世界名 |
| `%cyuclear_chunk_state%` / `chunk_is_hotspot%` / `chunk_is_breaker%` | 玩家所在区块状态 / 是否热点 / 是否紧急拦截 |
| `%cyuclear_chunk_triggers%` / `chunk_cleaned_total%` | 玩家所在区块触发次数 / 累计清理总数 |
| `%cyuclear_hotspots_total%` / `hotspots_breakers%` / `has_breakers%` | 全服热点区块数 / 紧急拦截区块数 / 是否存在紧急拦截区块 |

## 常见故障排查

| 常见问题 | 排查方向 |
| :--- | :--- |
| 初次安装后不自动清理 | `config.yml` 中 `enabled` 默认为 `false`，核对 `rules.yml` 后改为 `true` 并执行 `/cc reload` |
| 玩家误丢或被清理的物品如何找回 | 开放时间内玩家执行 `/cc bin` 自行取回；开启 `recovery.enabled: true` 时管理员可通过 `/cc runs` 与 `/cc recover <批次ID>` 还原 |
| 特定物品或自定义生物被误判清理 | 对准目标执行 `/cc check` 查看命中的规则原因，将对应 ID、名称或 Lore 加入 `rules.yml` 的 `keep-list` 后重载 |
| 特定区域刷怪卡服或堆叠严重 | 执行 `/cc hotspots` 查看高负载区块并 `/cc tp` 前往查看，可调整 `limits.chunk` 上限或用 `/cc here` 就地清理 |
| 跨核心迁移与版本升级 | 四端运行包共享相同的配置与规则文件，跨核心迁移直接替换对应运行包 jar 即可；从 1.4.7 升级时旧版 `menu/` 目录会自动平滑迁移到 `menus/` |
