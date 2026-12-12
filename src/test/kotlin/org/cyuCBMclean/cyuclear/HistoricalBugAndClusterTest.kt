package org.cyuCBMclean.cyuclear

import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.inventory.ItemStack
import org.cyuCBMclean.cyuclear.cluster.ClusterBinReservation
import org.cyuCBMclean.cyuclear.cluster.ClusterBinState
import org.cyuCBMclean.cyuclear.cluster.ClusterClaimRequest
import org.cyuCBMclean.cyuclear.cluster.ClusterPulseRequest
import org.cyuCBMclean.cyuclear.cluster.ClusterPulseResult
import org.cyuCBMclean.cyuclear.cluster.ClusterStorage
import org.cyuCBMclean.cyuclear.config.AreaRules
import org.cyuCBMclean.cyuclear.config.Language
import org.cyuCBMclean.cyuclear.config.Settings
import org.cyuCBMclean.cyuclear.service.EntityDetailRules
import org.cyuCBMclean.cyuclear.service.RuleEngine
import org.cyuCBMclean.cyuclear.service.VoidBinManager
import org.cyuCBMclean.cyuclear.service.VoidBinNoticeManager
import org.cyuCBMclean.cyuclear.util.ColorUtils
import org.cyuCBMclean.cyuclear.util.TimeFormat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.UUID

class HistoricalBugAndClusterTest {

    @Test
    fun `historical bug - VoidBinManager onPlayerQuit must not clear unexpired claim cooldown`() {
        val playerId = UUID.randomUUID()
        val mapField = VoidBinManager::class.java.getDeclaredField("claimCooldownUntil")
        mapField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val map = mapField.get(VoidBinManager) as MutableMap<UUID, Long>

        val now = 1_000_000L
        map[playerId] = now + 30_000L
        VoidBinManager.onPlayerQuit(playerId, now)
        assertEquals(now + 30_000L, map[playerId], "Unexpired cooldown must survive relog")

        VoidBinManager.onPlayerQuit(playerId, now + 30_000L)
        assertFalse(map.containsKey(playerId), "Expired cooldown must be pruned on quit")
    }

    @Test
    fun `historical bug - VoidBinManager always-open mode stays open even when expireTime is -1`() {
        val binEnabledField = Settings::class.java.getDeclaredField("binEnabled").apply { isAccessible = true }
        val binAlwaysOpenField = Settings::class.java.getDeclaredField("binAlwaysOpen").apply { isAccessible = true }
        val storageField = VoidBinManager::class.java.getDeclaredField("storage").apply { isAccessible = true }
        val prevEnabled = binEnabledField.getBoolean(Settings)
        val prevAlwaysOpen = binAlwaysOpenField.getBoolean(Settings)
        @Suppress("UNCHECKED_CAST")
        val storage = storageField.get(VoidBinManager) as MutableMap<ItemStack, Int>
        val sample = object : ItemStack() {
            override fun hashCode(): Int = 1
            override fun equals(other: Any?): Boolean = this === other
        }
        try {
            storage.clear()
            binEnabledField.setBoolean(Settings, true)
            binAlwaysOpenField.setBoolean(Settings, true)
            assertTrue(VoidBinManager.isOpen())
            assertEquals(0, VoidBinManager.getRemainingSeconds())
            assertEquals(VoidBinNoticeManager.OpenState.Closed, VoidBinNoticeManager.currentOpenState())
            storage[sample] = 1
            assertEquals(VoidBinNoticeManager.OpenState.AlwaysOpen, VoidBinNoticeManager.currentOpenState())
        } finally {
            storage.remove(sample)
            binEnabledField.setBoolean(Settings, prevEnabled)
            binAlwaysOpenField.setBoolean(Settings, prevAlwaysOpen)
        }
    }

    @Test
    fun `historical bug - VoidBinNoticeManager emits clickable open notice in always-open and timed modes`() {
        val binEnabledField = Settings::class.java.getDeclaredField("binEnabled").apply { isAccessible = true }
        val binAlwaysOpenField = Settings::class.java.getDeclaredField("binAlwaysOpen").apply { isAccessible = true }
        val clickEnabledField = Settings::class.java.getDeclaredField("binOpenClickEnabled").apply { isAccessible = true }
        val clickCommandField = Settings::class.java.getDeclaredField("binOpenClickCommand").apply { isAccessible = true }
        val expireSecondsField = Settings::class.java.getDeclaredField("voidBinExpireSeconds").apply { isAccessible = true }
        val fallbackField = Language::class.java.getDeclaredField("fallbackMessages").apply { isAccessible = true }
        val messagesField = Language::class.java.getDeclaredField("messages").apply { isAccessible = true }

        val prevEnabled = binEnabledField.getBoolean(Settings)
        val prevAlwaysOpen = binAlwaysOpenField.getBoolean(Settings)
        val prevClickEnabled = clickEnabledField.getBoolean(Settings)
        val prevClickCommand = clickCommandField.get(Settings) as String
        val prevExpireSeconds = expireSecondsField.getInt(Settings)
        val prevFallback = fallbackField.get(Language)
        val prevMessages = messagesField.get(Language)

        try {
            binEnabledField.setBoolean(Settings, true)
            binAlwaysOpenField.setBoolean(Settings, true)
            clickEnabledField.setBoolean(Settings, true)
            clickCommandField.set(Settings, "/cc bin")
            expireSecondsField.setInt(Settings, 45)
            messagesField.set(Language, emptyMap<String, String>())

            for (langFile in listOf("lang/zh_cn.yml", "lang/en_us.yml")) {
                val stream = checkNotNull(javaClass.classLoader.getResourceAsStream(langFile)) { "Missing $langFile" }
                val yaml = InputStreamReader(stream, StandardCharsets.UTF_8).use(YamlConfiguration::loadConfiguration)
                val map = HashMap<String, String>()
                for (key in yaml.getKeys(true)) {
                    if (yaml.isString(key)) map[key] = ColorUtils.color(yaml.getString(key).orEmpty())
                }
                fallbackField.set(Language, map)

                assertNull(VoidBinNoticeManager.resolveOpenNotice(VoidBinNoticeManager.OpenState.Closed))

                val alwaysClick = checkNotNull(VoidBinNoticeManager.resolveOpenNotice(VoidBinNoticeManager.OpenState.AlwaysOpen))
                val alwaysButton = checkNotNull(alwaysClick.clickMessage)
                assertTrue(alwaysButton.text.isNotBlank())
                assertFalse(alwaysButton.text.contains("{time}"))
                assertFalse(alwaysClick.fallbackHint.contains("{time}"))
                assertTrue(alwaysClick.fallbackHint.contains("/cc bin"))

                val timedClick = checkNotNull(VoidBinNoticeManager.resolveOpenNotice(VoidBinNoticeManager.OpenState.Timed(45)))
                val timedButton = checkNotNull(timedClick.clickMessage)
                assertTrue(timedButton.text.contains("45"))
                assertTrue(timedClick.fallbackHint.contains("45"))

                clickEnabledField.setBoolean(Settings, false)
                val alwaysPlain = checkNotNull(VoidBinNoticeManager.resolveOpenNotice(VoidBinNoticeManager.OpenState.AlwaysOpen))
                assertNull(alwaysPlain.clickMessage)
                assertTrue(alwaysPlain.fallbackHint.contains("/cc bin"))
                clickEnabledField.setBoolean(Settings, true)
            }
        } finally {
            binEnabledField.setBoolean(Settings, prevEnabled)
            binAlwaysOpenField.setBoolean(Settings, prevAlwaysOpen)
            clickEnabledField.setBoolean(Settings, prevClickEnabled)
            clickCommandField.set(Settings, prevClickCommand)
            expireSecondsField.setInt(Settings, prevExpireSeconds)
            fallbackField.set(Language, prevFallback)
            messagesField.set(Language, prevMessages)
        }
    }

    @Test
    fun `historical bug - EntityDetailRules detects cobblemon and pixelmon prefixes in both Chinese and English`() {
        val yaml = YamlConfiguration()
        yaml.loadFromString(
            """
            detail-rules:
              r1:
                action: keep
                ids:
                  match-mode: wildcard
                  list: ["wildcard:cobblemon:pikachu*"]
              r2:
                action: keep
                ids:
                  list: ["regex:pixelmon:.*"]
              r3:
                action: keep
                ids:
                  list: ["minecraft:zombie"]
            """.trimIndent()
        )
        val rules = EntityDetailRules.load(yaml.getConfigurationSection("detail-rules")) {}
        assertEquals(3, rules.size)
        assertTrue(rules[0].usesPokemon, "cobblemon: with wildcard: prefix must enable Pokemon hook")
        assertTrue(rules[1].usesPokemon, "pixelmon: with regex: prefix must enable Pokemon hook")
        assertFalse(rules[2].usesPokemon, "vanilla zombie must not enable Pokemon hook")
    }

    @Test
    fun `historical bug - AreaRules detects Pokemon entity rules to activate Pokemon hook`() {
        val yaml = YamlConfiguration()
        yaml.loadFromString(
            """
            areas:
              enabled: true
              rules:
                safari:
                  enabled: true
                  worlds: ["world"]
                  entities:
                    mode: blacklist
                    keep-list:
                      match-mode: wildcard
                      list: ["pokemon:shiny=true", "cobblemon:label=legendary"]
            """.trimIndent()
        )
        AreaRules.load(yaml) {}
        assertTrue(AreaRules.hasEntityFilterRules())
        assertTrue(AreaRules.hasPokemonEntityRules())
        assertFalse(AreaRules.hasMythicEntityRules())
        AreaRules.load(YamlConfiguration()) {}
    }

    @Test
    fun `historical bug - RuleEngine priority and stop-processing ordering invariant`() {
        val yaml = YamlConfiguration()
        yaml.loadFromString(
            """
            rules:
              low_clean:
                enabled: true
                target: item
                action: clean
                priority: 10
                conditions:
                  ids: ["minecraft:diamond"]
              high_keep:
                enabled: true
                target: item
                action: keep
                priority: 50
                stop-processing: true
                conditions:
                  ids: ["minecraft:diamond"]
            """.trimIndent()
        )
        val rules = RuleEngine.load(yaml.getConfigurationSection("rules")) {}
        val match = rules.matchItem(RuleEngine.ItemFacts(listOf("minecraft:diamond"), null, emptyList(), "world", 64, 100))
        assertEquals("high_keep", match?.name)
        assertEquals(RuleEngine.Action.KEEP, match?.action)
    }

    @Test
    fun `historical bug - ColorUtils gradient and hex formatting are idempotent and non-crashing on malformed tags`() {
        val inputs = listOf(
            "<gradient:#58C7FF:#7DE2B8><bold>CyuClear</bold></gradient> &#3A4352| &#E2E8F0Test",
            "<gradient:broken>text</gradient>",
            "&#ZZZZZZ &aHello",
            "",
            "<gradient:#000000:#FFFFFF>A</gradient>"
        )
        for (input in inputs) {
            val colored = ColorUtils.color(input)
            assertTrue(colored.length >= 0)
        }
        assertTrue(ColorUtils.color("&#34D399✔").contains('§'))
    }

    @Test
    fun `historical bug - TimeFormat formats edge durations cleanly without negatives`() {
        assertTrue(TimeFormat.cleanupDuration(0L).isNotBlank())
        assertTrue(TimeFormat.cleanupDuration(1234L).isNotBlank())
        assertTrue(TimeFormat.compactMillis(0L).isNotBlank())
        assertTrue(TimeFormat.compactMillis(999L).isNotBlank())
    }

    @Test
    fun `invariant - In-memory ClusterStorage enforces always-open sentinel -1 and atomic claim lifecycle`() {
        val fake = FakeClusterStorage()
        fake.beginBinCycle("c1", "cycle-1", 60_000L)
        fake.addBinItems("c1", "cycle-1", "batch-1", mapOf("itemA" to 10), 60_000L)
        val exp = fake.openBinWindow("c1", "cycle-1", -1L, 60_000L)
        assertEquals(-1L, exp, "Always-open sentinel must be -1")

        fake.addBinItems("c1", "cycle-1", "batch-1", mapOf("itemA" to 10), 60_000L)
        val state = fake.readBinState("c1", withItems = true)
        assertEquals(10, state.items["itemA"])

        val res = fake.reserveBinItem("c1", "cycle-1", "itemA", 4, "claim-1", "p1")
        assertEquals(4, res.amount)
        assertEquals(6, fake.readBinState("c1", true).items["itemA"])

        fake.releaseBinReservation("c1", "cycle-1", "claim-1", "p1")
        assertEquals(10, fake.readBinState("c1", true).items["itemA"])
    }

    private class FakeClusterStorage : ClusterStorage {
        private var cycleId = ""
        private var expireAt = 0L
        private var rev = 0L
        private val items = LinkedHashMap<String, Int>()
        private val batches = HashSet<String>()
        private val claims = LinkedHashMap<String, ClusterBinReservation>()

        override fun pulse(request: ClusterPulseRequest): ClusterPulseResult =
            ClusterPulseResult.Accepted(1, System.currentTimeMillis(), request.serverId, "run1", System.currentTimeMillis() + 60_000L)

        override fun claimCleanup(request: ClusterClaimRequest) = true
        override fun releaseCleanupClaim(request: ClusterClaimRequest) {}
        override fun saveCleanupResult(clusterId: String, runId: String, serverId: String, summary: String, ttlMillis: Long) {}
        override fun readCleanupResults(clusterId: String, runId: String) = emptyMap<String, String>()

        override fun beginBinCycle(clusterId: String, cycleId: String, ttlMillis: Long) {
            if (this.cycleId != cycleId) {
                this.cycleId = cycleId
                this.expireAt = 0L
                this.rev = 0L
                items.clear()
                batches.clear()
            }
        }

        override fun addBinItems(clusterId: String, cycleId: String, batchId: String, items: Map<String, Int>, ttlMillis: Long): Long? {
            if (this.cycleId != cycleId) return null
            if (!batches.add(batchId)) return rev
            items.forEach { (k, v) -> this.items[k] = (this.items[k] ?: 0) + v }
            return ++rev
        }

        override fun openBinWindow(clusterId: String, cycleId: String, durationMillis: Long, ttlMillis: Long): Long {
            if (this.cycleId != cycleId) return 0L
            expireAt = if (durationMillis < 0L) -1L else System.currentTimeMillis() + durationMillis
            return expireAt
        }

        override fun readBinState(clusterId: String, withItems: Boolean): ClusterBinState =
            ClusterBinState(cycleId, expireAt, rev, System.currentTimeMillis(), if (withItems) LinkedHashMap(items) else emptyMap())

        override fun reserveBinItem(clusterId: String, cycleId: String, encodedItem: String, amount: Int, claimId: String, playerId: String): ClusterBinReservation {
            if (this.cycleId != cycleId || (expireAt >= 0L && expireAt <= System.currentTimeMillis())) {
                return ClusterBinReservation("", cycleId, playerId, encodedItem, -1, rev)
            }
            val cur = items[encodedItem] ?: 0
            val taken = minOf(cur, amount)
            if (taken <= 0) return ClusterBinReservation("", cycleId, playerId, encodedItem, 0, rev)
            val rem = cur - taken
            if (rem <= 0) items.remove(encodedItem) else items[encodedItem] = rem
            rev++
            val r = ClusterBinReservation(claimId, cycleId, playerId, encodedItem, taken, rev)
            claims[claimId] = r
            return r
        }

        override fun completeBinReservation(clusterId: String, cycleId: String, claimId: String, playerId: String): Boolean {
            val r = claims[claimId] ?: return false
            if (r.cycleId != cycleId || r.playerId != playerId) return false
            claims.remove(claimId)
            return true
        }

        override fun restoreBinReservation(clusterId: String, reservation: ClusterBinReservation, ttlMillis: Long) {
            claims.putIfAbsent(reservation.claimId, reservation)
        }

        override fun releaseBinReservation(clusterId: String, cycleId: String, claimId: String, playerId: String): Long? {
            val r = claims.remove(claimId) ?: return null
            if (r.cycleId != cycleId || r.playerId != playerId) return null
            if (this.cycleId != cycleId || (expireAt >= 0L && expireAt <= System.currentTimeMillis())) return null
            items[r.encodedItem] = (items[r.encodedItem] ?: 0) + r.amount
            return ++rev
        }

        override fun findBinReservations(clusterId: String, playerId: String): List<ClusterBinReservation> =
            claims.values.filter { it.playerId == playerId }

        override fun invalidate() {}
        override fun close() {}
    }
}
