package org.cyuCBMclean.cyuclear.service

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import org.bukkit.Bukkit
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.plugin.Plugin
import org.cyuCBMclean.cyuclear.scheduler.CyuScheduler
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.regex.Pattern
import kotlin.math.max

object NexuUpdateChecker {
    private const val REGISTRY_PROPERTY = "cyu.nexu.update.plugins"
    private const val SCHEDULED_PROPERTY = "cyu.nexu.update.scheduled"
    private const val UPDATE_THREAD_PROPERTY = "cyu.nexu.update.thread"
    private const val METRICS_SCHEDULED_PROPERTY = "cyu.nexu.metrics.scheduled"
    private const val METRICS_THREAD_PROPERTY = "cyu.nexu.metrics.thread"
    private const val UPDATES_ENDPOINT = "https://nexu.cyucloud.cn/api/v1/site/updates?names="
    private const val METRICS_ENDPOINT = "https://nexu.cyucloud.cn/api/v1/site/metrics/heartbeat"
    private const val COLLECT_DELAY_MS = 3000L
    private const val METRICS_INITIAL_MIN_DELAY_MS = 120000L
    private const val METRICS_INITIAL_JITTER_MS = 180001L
    private const val METRICS_INTERVAL_MS = 1800000L
    private const val CONNECT_TIMEOUT_MS = 3000
    private const val READ_TIMEOUT_MS = 4000
    private const val MAX_RESPONSE_BYTES = 65536
    private const val MAX_HIGHLIGHTS = 2
    private const val MAX_HIGHLIGHT_CHARS = 68

    private val gson = Gson()
    private val mcParenthesizedPattern = Pattern.compile("\\(MC:\\s*([^)\\s]+)\\)")
    private val mcVersionPattern = Pattern.compile("(?:^|[^0-9.])((?:1\\.\\d+|(?:2[6-9]|[3-9]\\d)\\.\\d+)(?:\\.\\d+)?)(?=$|[^0-9]|\\.[^0-9])")
    private val mcSnapshotPattern = Pattern.compile("\\b(\\d{2}w\\d{2}[a-z])\\b", Pattern.CASE_INSENSITIVE)
    private val leafCorePattern = Pattern.compile("\\bleaf\\b")

    fun register(
        plugin: Plugin,
        key: String,
        displayName: String,
        currentVersion: String,
        checkUpdates: Boolean = true
    ) {
        val cleanKey = key.trim().lowercase(Locale.ROOT)
        val cleanVersion = currentVersion.trim()
        if (cleanKey.isEmpty() || cleanVersion.isEmpty()) return

        val registry = sharedRegistry()
        val updateFlag = if (checkUpdates) "1" else "0"
        registry[cleanKey] = "$displayName\n$cleanVersion\n$updateFlag"

        if (checkUpdates) {
            val scheduled = sharedFlag(SCHEDULED_PROPERTY)
            if (scheduled.compareAndSet(false, true)) {
                val pluginRef = java.lang.ref.WeakReference(plugin)
                val thread = Thread(
                    { runBatchCheck(pluginRef, registry) },
                    "Cyu-Nexu-UpdateChecker"
                )
                thread.isDaemon = true
                sharedThreadRef(UPDATE_THREAD_PROPERTY).getAndSet(thread)?.interrupt()
                thread.start()
            }
        }

        val metricsScheduled = sharedFlag(METRICS_SCHEDULED_PROPERTY)
        if (metricsScheduled.compareAndSet(false, true)) {
            val pluginsRoot = plugin.dataFolder.parentFile
            val pluginRef = java.lang.ref.WeakReference(plugin)
            val metricsThread = Thread(
                { runMetricsLoop(pluginRef, pluginsRoot, registry) },
                "Cyu-Nexu-Metrics"
            )
            metricsThread.isDaemon = true
            sharedThreadRef(METRICS_THREAD_PROPERTY).getAndSet(metricsThread)?.interrupt()
            metricsThread.start()
        }
    }

    fun unregister(key: String) {
        val cleanKey = key.trim().lowercase(Locale.ROOT)
        val registry = existingRegistry() ?: return
        registry.remove(cleanKey)
        if (registry.isEmpty()) {
            existingFlag(SCHEDULED_PROPERTY)?.set(false)
            existingThreadRef(UPDATE_THREAD_PROPERTY)?.getAndSet(null)?.interrupt()
            existingFlag(METRICS_SCHEDULED_PROPERTY)?.set(false)
            existingThreadRef(METRICS_THREAD_PROPERTY)?.getAndSet(null)?.interrupt()
        }
    }

    private fun resolveActivePlugin(pluginRef: java.lang.ref.WeakReference<Plugin>): Plugin? {
        val direct = pluginRef.get()
        if (direct != null && direct.isEnabled) return direct
        return runCatching { Bukkit.getPluginManager().plugins.firstOrNull { it.isEnabled } }.getOrNull()
    }

    private fun runBatchCheck(
        pluginRef: java.lang.ref.WeakReference<Plugin>,
        registry: ConcurrentHashMap<String, String>
    ) {
        try {
            Thread.sleep(COLLECT_DELAY_MS)
        } catch (_: InterruptedException) {
            return
        }
        if (registry.isEmpty()) return

        val targets = snapshotRegistry(registry, updatesOnly = true)
        if (targets.isEmpty()) return

        val body = fetchUpdatesJson(targets.keys) ?: return
        val updates = parseUpdates(body, targets)
        if (updates.isEmpty()) return

        val active = resolveActivePlugin(pluginRef)
        if (active != null && active.isEnabled) {
            CyuScheduler.runTask(active, Runnable {
                printSummary(updates)
            })
        } else {
            printSummary(updates)
        }
    }

    private fun runMetricsLoop(
        pluginRef: java.lang.ref.WeakReference<Plugin>,
        pluginsRoot: File?,
        registry: ConcurrentHashMap<String, String>
    ) {
        val initialDelay = METRICS_INITIAL_MIN_DELAY_MS +
            ThreadLocalRandom.current().nextLong(METRICS_INITIAL_JITTER_MS)
        if (!sleepSilently(initialDelay)) return

        while (!registry.isEmpty()) {
            val active = resolveActivePlugin(pluginRef)
            if (active != null) sendMetricsHeartbeat(active, pluginsRoot, registry)
            if (!sleepSilently(METRICS_INTERVAL_MS)) return
        }
    }

    private fun sleepSilently(millis: Long): Boolean {
        return try {
            Thread.sleep(millis)
            true
        } catch (_: InterruptedException) {
            false
        }
    }

    private fun sendMetricsHeartbeat(
        plugin: Plugin,
        pluginsRoot: File?,
        registry: ConcurrentHashMap<String, String>
    ) {
        val config = loadOrInitMetricsConfig(pluginsRoot) ?: return
        if (!config.enabled || config.serverUuid.isEmpty()) return

        val targets = snapshotRegistry(registry, updatesOnly = false)
        if (targets.isEmpty()) return

        val playerCount = collectOnlinePlayers(plugin)
        val payload = JsonObject()
        payload.addProperty("serverUuid", config.serverUuid)
        payload.addProperty("playerCount", playerCount)
        payload.addProperty("mcVersion", detectMcVersion())
        payload.addProperty("coreType", detectCoreType())
        payload.addProperty("javaVersion", detectJavaMajorVersion())

        val pluginArray = JsonArray()
        for ((key, pair) in targets) {
            val obj = JsonObject()
            obj.addProperty("name", key)
            obj.addProperty("version", pair.second)
            pluginArray.add(obj)
        }
        payload.add("plugins", pluginArray)

        postJsonSilently(METRICS_ENDPOINT, gson.toJson(payload))
    }

    private fun loadOrInitMetricsConfig(pluginsRoot: File?): MetricsConfigState? {
        if (pluginsRoot == null) return null
        return try {
            val metricsDir = File(pluginsRoot, "CyuCloud")
            val metricsFile = File(metricsDir, "metrics.yml")
            synchronized(System.getProperties()) {
                if (!metricsFile.exists()) {
                    metricsDir.mkdirs()
                    val generatedUuid = UUID.randomUUID().toString()
                    val lines = listOf(
                        "# Cyu 生态插件匿名运行统计（所有 Cyu 插件共用此配置）",
                        "# 仅统计活跃服务器数、在线人数与版本核心分布，绝不采集 IP、玩家名或服主隐私",
                        "# 改为 false 即可停止所有 Cyu 插件的统计上报",
                        "enabled: true",
                        "server-uuid: $generatedUuid"
                    )
                    metricsFile.writeText(lines.joinToString("\n") + "\n", StandardCharsets.UTF_8)
                    return MetricsConfigState(true, generatedUuid)
                }
                val yaml = YamlConfiguration.loadConfiguration(metricsFile)
                val enabled = yaml.getBoolean("enabled", true)
                var uuid = yaml.getString("server-uuid")?.trim().orEmpty()
                if (uuid.length < 8) {
                    uuid = UUID.randomUUID().toString()
                    yaml.set("enabled", enabled)
                    yaml.set("server-uuid", uuid)
                    yaml.save(metricsFile)
                }
                MetricsConfigState(enabled, uuid)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun collectOnlinePlayers(plugin: Plugin): Int {
        if (!plugin.isEnabled) {
            return runCatching { Bukkit.getOnlinePlayers().size }.getOrDefault(0).coerceAtLeast(0)
        }
        val result = AtomicInteger(0)
        val latch = CountDownLatch(1)
        runCatching {
            CyuScheduler.runTask(plugin, Runnable {
                try {
                    if (plugin.isEnabled) {
                        result.set(Bukkit.getOnlinePlayers().size)
                    }
                } finally {
                    latch.countDown()
                }
            })
            latch.await(2, TimeUnit.SECONDS)
        }.onFailure { err ->
            if (err is InterruptedException) Thread.currentThread().interrupt()
        }
        return result.get().coerceAtLeast(0)
    }

    private fun detectMcVersion(): String {
        val candidates = listOf(
            runCatching {
                Bukkit::class.java.getMethod("getMinecraftVersion").invoke(null) as? String
            }.getOrNull(),
            runCatching { Bukkit.getBukkitVersion() }.getOrNull(),
            runCatching { Bukkit.getVersion() }.getOrNull()
        )
        for (raw in candidates) {
            val extracted = extractMcVersion(raw)
            if (extracted != null) return extracted
        }
        return "unknown"
    }

    private fun extractMcVersion(raw: String?): String? {
        val cleaned = raw?.trim().orEmpty()
        if (cleaned.isEmpty()) return null
        val parenMatcher = mcParenthesizedPattern.matcher(cleaned)
        if (parenMatcher.find()) {
            val inside = parenMatcher.group(1)
            val insideMatcher = mcVersionPattern.matcher(inside)
            if (insideMatcher.find()) return insideMatcher.group(1)
        }
        val verMatcher = mcVersionPattern.matcher(cleaned)
        if (verMatcher.find()) return verMatcher.group(1)
        val snapMatcher = mcSnapshotPattern.matcher(cleaned)
        if (snapMatcher.find()) return snapMatcher.group(1).lowercase(Locale.ROOT)
        return null
    }

    private fun detectCoreType(): String {
        val serverName = runCatching { Bukkit.getName().trim() }.getOrDefault("")
        val serverVersion = runCatching { Bukkit.getVersion().trim() }.getOrDefault("")
        val lower = "$serverName $serverVersion".lowercase(Locale.ROOT)
        return when {
            lower.contains("lightingluminol") || lower.contains("lighting-luminol") -> "LightingLuminol"
            lower.contains("luminol") -> "Luminol"
            lower.contains("lophine") -> "Lophine"
            lower.contains("canvas") -> "Canvas"
            lower.contains("folia") -> "Folia"
            lower.contains("leaves") -> "Leaves"
            leafCorePattern.matcher(lower).find() -> "Leaf"
            lower.contains("purpur") -> "Purpur"
            lower.contains("pufferfish") -> "Pufferfish"
            lower.contains("gale") -> "Gale"
            lower.contains("youer") -> "Youer"
            lower.contains("mohist") -> "Mohist"
            lower.contains("arclight") -> "Arclight"
            lower.contains("catserver") -> "CatServer"
            lower.contains("banner") -> "Banner"
            lower.contains("paper") -> "Paper"
            lower.contains("spigot") -> "Spigot"
            lower.contains("craftbukkit") -> "CraftBukkit"
            hasClass("io.papermc.paper.threadedregions.RegionizedServer") -> "Folia"
            hasClass("io.papermc.paper.configuration.Configuration") || hasClass("com.destroystokyo.paper.PaperConfig") -> "Paper"
            serverName.isNotEmpty() && serverName.length <= 24 -> serverName
            else -> "Bukkit"
        }
    }

    private fun hasClass(name: String): Boolean {
        return runCatching { Class.forName(name) }.isSuccess
    }

    private fun detectJavaMajorVersion(): String {
        val raw = System.getProperty("java.version")?.trim().orEmpty()
        if (raw.startsWith("1.")) {
            val parts = raw.split('.')
            return parts.getOrNull(1)?.takeWhile { it.isDigit() }.orEmpty().ifEmpty { "8" }
        }
        return raw.takeWhile { it.isDigit() }.ifEmpty { "unknown" }
    }

    private fun postJsonSilently(endpoint: String, body: String): Boolean {
        val conn = runCatching { URI.create(endpoint).toURL().openConnection() as? HttpURLConnection }
            .getOrNull() ?: return false
        return try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.useCaches = false
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            conn.setRequestProperty("User-Agent", "CyuNexuMetrics/1.0")
            val bytes = body.toByteArray(StandardCharsets.UTF_8)
            conn.outputStream.use { it.write(bytes) }
            runCatching { conn.responseCode in 200..299 }.getOrDefault(false)
        } catch (_: Exception) {
            false
        } finally {
            conn.disconnect()
        }
    }

    private fun snapshotRegistry(
        registry: ConcurrentHashMap<String, String>,
        updatesOnly: Boolean
    ): Map<String, Pair<String, String>> {
        val targets = linkedMapOf<String, Pair<String, String>>()
        for ((key, raw) in registry.entries) {
            val parts = raw.split('\n')
            if (parts.size < 2 || parts[0].isEmpty() || parts[1].isEmpty()) continue
            if (updatesOnly && parts.getOrNull(2) == "0") continue
            targets[key] = parts[0] to parts[1]
        }
        return targets
    }

    private fun fetchUpdatesJson(keys: Collection<String>): String? {
        val encoded = keys.take(30).joinToString(",") {
            URLEncoder.encode(it, StandardCharsets.UTF_8.name())
        }
        if (encoded.isEmpty()) return null
        val url = URI.create(UPDATES_ENDPOINT + encoded).toURL()
        val conn = (url.openConnection() as? HttpURLConnection) ?: return null
        return try {
            conn.requestMethod = "GET"
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.useCaches = false
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", "CyuNexuUpdateChecker/1.0")
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(4096)
                var total = 0
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_RESPONSE_BYTES) return null
                    out.write(buf, 0, read)
                }
                out.toString(StandardCharsets.UTF_8.name())
            }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun parseUpdates(
        body: String,
        targets: Map<String, Pair<String, String>>
    ): List<PendingPluginUpdate> {
        val root = runCatching { gson.fromJson(body, JsonObject::class.java) }.getOrNull() ?: return emptyList()
        val items = jsonObject(root, "items") ?: return emptyList()
        val result = mutableListOf<PendingPluginUpdate>()
        for ((key, infoPair) in targets) {
            val entry = jsonObject(items, key) ?: continue
            val latest = jsonString(entry, "latestVersion")
            val (displayName, currentVersion) = infoPair
            if (latest.isEmpty() || compareVersion(latest, currentVersion) <= 0) continue

            val url = jsonString(entry, "url").ifEmpty { "https://nexu.cyucloud.cn" }
            val highlights = readHighlights(jsonArray(entry, "highlights"))
            val totalChanges = jsonInt(entry, "totalChanges") ?: highlights.size
            result += PendingPluginUpdate(
                displayName = displayName,
                currentVersion = currentVersion,
                latestVersion = latest,
                highlights = highlights,
                totalChanges = max(totalChanges, highlights.size),
                url = url
            )
        }
        return result
    }

    private fun jsonObject(obj: JsonObject, key: String): JsonObject? {
        val el = obj.get(key) ?: return null
        return if (el.isJsonObject) el.asJsonObject else null
    }

    private fun jsonArray(obj: JsonObject, key: String): JsonArray? {
        val el = obj.get(key) ?: return null
        return if (el.isJsonArray) el.asJsonArray else null
    }

    private fun jsonString(obj: JsonObject, key: String): String {
        val el = obj.get(key) ?: return ""
        return if (el.isJsonPrimitive) el.asString.trim() else ""
    }

    private fun jsonInt(obj: JsonObject, key: String): Int? {
        val el = obj.get(key) ?: return null
        return if (el.isJsonPrimitive) runCatching { el.asInt }.getOrNull() else null
    }

    @Suppress("UNCHECKED_CAST")
    private fun sharedThreadRef(propertyKey: String): AtomicReference<Thread> {
        val props = System.getProperties()
        synchronized(props) {
            val existing = props[propertyKey]
            if (existing is AtomicReference<*>) {
                return existing as AtomicReference<Thread>
            }
            val created = AtomicReference<Thread>()
            props[propertyKey] = created
            return created
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun existingThreadRef(propertyKey: String): AtomicReference<Thread>? {
        val existing = System.getProperties()[propertyKey]
        return if (existing is AtomicReference<*>) existing as AtomicReference<Thread> else null
    }

    private fun readHighlights(array: JsonArray?): List<String> {
        if (array == null) return emptyList()
        val out = mutableListOf<String>()
        for (element in array) {
            if (out.size >= MAX_HIGHLIGHTS) break
            if (!element.isJsonPrimitive) continue
            val text = element.asString.trim()
            if (text.isEmpty()) continue
            out += if (text.length > MAX_HIGHLIGHT_CHARS) {
                text.substring(0, MAX_HIGHLIGHT_CHARS) + "..."
            } else {
                text
            }
        }
        return out
    }

    private fun printSummary(updates: List<PendingPluginUpdate>) {
        val console = Bukkit.getConsoleSender()
        console.sendMessage("")
        console.sendMessage("§8--------------------------------------------------")
        console.sendMessage("§b Cyu 生态更新提醒 §8| §f发现 §b${updates.size} §f个插件有新版本")
        console.sendMessage("§f")
        for (item in updates) {
            val line = "§7 ▸ §b${item.displayName} §f${item.currentVersion} §8-> §b${item.latestVersion} " +
                "§8| §7${item.url}"
            console.sendMessage(line)
            for (highlight in item.highlights) {
                console.sendMessage("§8   更新: §7$highlight")
            }
            if (item.totalChanges > item.highlights.size) {
                console.sendMessage("§8   ... 等共 ${item.totalChanges} 项更新")
            }
        }
        console.sendMessage("§f")
        console.sendMessage("§7 ▸ §f资源站 §bnexu.cyucloud.cn §8| §f官方交流群 §b331910315")
        console.sendMessage("§8--------------------------------------------------")
        console.sendMessage("")
    }

    internal fun compareVersion(latest: String, current: String): Int {
        val a = parseVersionParts(latest)
        val b = parseVersionParts(current)
        val len = max(a.size, b.size)
        for (i in 0 until len) {
            val left = a.getOrElse(i) { 0 }
            val right = b.getOrElse(i) { 0 }
            if (left != right) return left.compareTo(right)
        }
        return 0
    }

    private fun parseVersionParts(raw: String): List<Int> {
        return raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .split('.')
            .map { it.toIntOrNull() ?: 0 }
    }

    @Suppress("UNCHECKED_CAST")
    private fun sharedRegistry(): ConcurrentHashMap<String, String> {
        val props = System.getProperties()
        synchronized(props) {
            val existing = props[REGISTRY_PROPERTY] as? ConcurrentHashMap<String, String>
            if (existing != null) return existing
            val created = ConcurrentHashMap<String, String>()
            props[REGISTRY_PROPERTY] = created
            return created
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun existingRegistry(): ConcurrentHashMap<String, String>? {
        return System.getProperties()[REGISTRY_PROPERTY] as? ConcurrentHashMap<String, String>
    }

    private fun sharedFlag(propertyKey: String): AtomicBoolean {
        val props = System.getProperties()
        synchronized(props) {
            val existing = props[propertyKey] as? AtomicBoolean
            if (existing != null) return existing
            val created = AtomicBoolean(false)
            props[propertyKey] = created
            return created
        }
    }

    private fun existingFlag(propertyKey: String): AtomicBoolean? {
        return System.getProperties()[propertyKey] as? AtomicBoolean
    }
}

private data class MetricsConfigState(
    val enabled: Boolean,
    val serverUuid: String
)

private data class PendingPluginUpdate(
    val displayName: String,
    val currentVersion: String,
    val latestVersion: String,
    val highlights: List<String>,
    val totalChanges: Int,
    val url: String
)
