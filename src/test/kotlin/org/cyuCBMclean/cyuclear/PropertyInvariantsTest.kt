package org.cyuCBMclean.cyuclear

import org.bukkit.configuration.file.YamlConfiguration
import org.cyuCBMclean.cyuclear.config.ConfigTextEditor
import org.cyuCBMclean.cyuclear.config.Settings
import org.cyuCBMclean.cyuclear.menu.MenuClickGuard
import org.cyuCBMclean.cyuclear.service.CandidateChunkIndex
import org.cyuCBMclean.cyuclear.service.RuleEngine
import org.cyuCBMclean.cyuclear.util.IdMatcher
import org.cyuCBMclean.cyuclear.util.ItemText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path
import java.util.Random
import java.util.UUID
import kotlin.math.floor

class PropertyInvariantsTest {

    @Test
    fun `invariant 1 - ConfigTextEditor setList on empty bracket list always produces valid YAML`(@TempDir tempDir: Path) {
        val file = File(tempDir.toFile(), "rules.yml")
        val initial = """
            targets:
              items:
                keep-list:
                  match-mode: "exact" # mode comment
                  list: [] # empty initially
        """.trimIndent() + "\n"
        file.writeText(initial, Charsets.UTF_8)

        val cases = listOf(
            listOf("minecraft:diamond", "itemsadder:ruby_sword"),
            listOf("&#38BDF8Epic's Blade", "line1\nline2", "tag:#special"),
            emptyList(),
            listOf("minecraft:nether_star")
        )
        for (expected in cases) {
            ConfigTextEditor.setList(file, "targets.items.keep-list.list", expected)
            val parsed = YamlConfiguration()
            parsed.load(file)
            val actual = parsed.getStringList("targets.items.keep-list.list")
            val sanitizedExpected = expected.map { it.replace("\r", "").replace("\n", " ") }
            assertEquals(sanitizedExpected, actual)
        }

        val zeroIndentFile = File(tempDir.toFile(), "zero-indent.yml")
        zeroIndentFile.writeText("items:\n- 'minecraft:stone'\n- 'minecraft:dirt'\nnext: true\n", Charsets.UTF_8)
        ConfigTextEditor.setList(zeroIndentFile, "items", emptyList())
        val zeroParsed = YamlConfiguration().also { it.load(zeroIndentFile) }
        assertEquals(emptyList<String>(), zeroParsed.getStringList("items"))
        assertTrue(zeroParsed.getBoolean("next"))
    }

    @Test
    fun `invariant 1b - ConfigTextEditor inlineComment preserves hash inside quotes and strips trailing comment`() {
        assertEquals("# real comment", ConfigTextEditor.inlineComment(" \"&#38BDF8Hello\" # real comment"))
        assertNull(ConfigTextEditor.inlineComment(" \"&#38BDF8Hello\""))
        assertNull(ConfigTextEditor.inlineComment(" 'foo#bar'"))
        assertEquals("# trailing", ConfigTextEditor.inlineComment(" [] # trailing"))
    }

    @Test
    fun `invariant 2 - ItemText cacheKey distinguishes unnamed vs empty-named and preserves color distinctions`() {
        val unnamed = ItemText.cacheKey(null, emptyList(), hasCustomName = false)
        val emptyNamed = ItemText.cacheKey("", emptyList(), hasCustomName = true)
        val redNamed = ItemText.cacheKey("§cSword", emptyList(), hasCustomName = true)
        val greenNamed = ItemText.cacheKey("§aSword", emptyList(), hasCustomName = true)
        val withLore = ItemText.cacheKey(null, listOf("§7Soulbound"), hasCustomName = false)

        val allKeys = setOf(unnamed, emptyNamed, redNamed, greenNamed, withLore)
        assertEquals(5, allKeys.size)

        val rng = Random(42L)
        val seen = HashMap<String, Triple<Boolean, String?, List<String>>>()
        repeat(500) {
            val hasName = rng.nextBoolean()
            val name = if (!hasName) null else listOf("", "§c", "§aBlade", "Sword ${rng.nextInt(30)}").random()
            val lore = List(rng.nextInt(3)) { "L${rng.nextInt(15)}" }
            val triple = Triple(hasName, name, lore)
            val key = ItemText.cacheKey(name, lore, hasName)
            val existing = seen.putIfAbsent(key, triple)
            if (existing != null) {
                assertEquals(existing, triple, "cacheKey collision detected")
            }
        }
    }

    @Test
    fun `invariant 3 - RuleEngine TextMatcher never matches unnamed items even with wildcard or regex`() {
        val yaml = YamlConfiguration()
        yaml.loadFromString(
            """
            rules:
              wild_name:
                enabled: true
                target: item
                action: clean
                priority: 100
                conditions:
                  names:
                    match-mode: wildcard
                    color-mode: strip
                    list: ["*"]
              regex_name:
                enabled: true
                target: item
                action: clean
                priority: 90
                conditions:
                  names:
                    match-mode: regex
                    color-mode: strip
                    list: [".*"]
            """.trimIndent()
        )
        val rules = RuleEngine.load(yaml.getConfigurationSection("rules")) {}
        val unnamed = RuleEngine.ItemFacts(listOf("minecraft:diamond"), null, emptyList(), "world", 64, 100)
        val blankNamed = RuleEngine.ItemFacts(listOf("minecraft:diamond"), "", emptyList(), "world", 64, 100)
        val colorOnly = RuleEngine.ItemFacts(listOf("minecraft:diamond"), "§c§l", emptyList(), "world", 64, 100)
        val realNamed = RuleEngine.ItemFacts(listOf("minecraft:diamond"), "§cExcalibur", emptyList(), "world", 64, 100)

        assertNull(rules.matchItem(unnamed))
        assertNull(rules.matchItem(blankNamed))
        assertNull(rules.matchItem(colorOnly))
        assertNotNull(rules.matchItem(realNamed))
        assertEquals("wild_name", rules.matchItem(realNamed)?.name)
    }

    @Test
    fun `invariant 4 - CandidateChunkIndex packCoord and unpackX unpackZ form a bijection over Int x Int`() {
        val edges = intArrayOf(Int.MIN_VALUE, -1_000_000, -1, 0, 1, 1_000_000, Int.MAX_VALUE)
        for (x in edges) {
            for (z in edges) {
                val packed = CandidateChunkIndex.packCoord(x, z)
                assertEquals(x, CandidateChunkIndex.unpackX(packed))
                assertEquals(z, CandidateChunkIndex.unpackZ(packed))
            }
        }
        val rng = Random(2026L)
        repeat(10_000) {
            val x = rng.nextInt()
            val z = rng.nextInt()
            val packed = CandidateChunkIndex.packCoord(x, z)
            assertEquals(x, CandidateChunkIndex.unpackX(packed))
            assertEquals(z, CandidateChunkIndex.unpackZ(packed))
        }
    }

    @Test
    fun `invariant 5 - Floor coordinate conversion strictly satisfies blockX leq x lt blockX plus 1`() {
        val rng = Random(99L)
        repeat(5_000) {
            val x = (rng.nextDouble() - 0.5) * 20_000.0
            val bx = floor(x).toInt()
            assertTrue(bx <= x && x < bx + 1.0, "floor invariant failed for x=$x -> bx=$bx")
        }
        assertEquals(-1, floor(-0.1).toInt())
        assertEquals(-16, floor(-15.9).toInt())
    }

    @Test
    fun `invariant 6 - IdMatcher handles exact, wildcard, regex, and malformed regex safely`() {
        val warnings = ArrayList<String>()
        val matcher = IdMatcher.compile(
            Settings.MatchMode.EXACT,
            listOf("minecraft:diamond", "wildcard:itemsadder:*_sword", "regex:^mythic:boss_[0-9]+$", "regex:[unclosed"),
            "test.list"
        ) { warnings.add(it) }

        assertTrue(matcher.matches("MINECRAFT:DIAMOND"))
        assertTrue(matcher.matches("itemsadder:ruby_sword"))
        assertFalse(matcher.matches("itemsadder:ruby_axe"))
        assertTrue(matcher.matches("mythic:boss_42"))
        assertFalse(matcher.matches("mythic:boss_abc"))
        assertTrue(warnings.isNotEmpty(), "Malformed regex must emit warning instead of crashing")
    }

    @Test
    fun `invariant 7 - MenuClickGuard throttles rapid double clicks and clears on quit`() {
        MenuClickGuard.clear()
        val playerId = UUID.randomUUID()
        assertTrue(MenuClickGuard.allow(playerId))
        assertFalse(MenuClickGuard.allow(playerId))
        MenuClickGuard.onQuit(playerId)
        assertTrue(MenuClickGuard.allow(playerId))
        MenuClickGuard.clear()
    }

    @Test
    fun `invariant 8 - All packaged Chinese and English resources are 100 percent symmetric and free of jargon or periods`() {
        val resRoot = File("src/main/resources")
        val zhLang = YamlConfiguration.loadConfiguration(File(resRoot, "lang/zh_cn.yml"))
        val enLang = YamlConfiguration.loadConfiguration(File(resRoot, "lang/en_us.yml"))
        assertEquals(zhLang.getKeys(true), enLang.getKeys(true))

        val configFiles = listOf("config.yml", "rules.yml", "areas.yml", "storage.yml", "void-bin.yml", "sounds.yml")
        for (name in configFiles) {
            val zh = YamlConfiguration.loadConfiguration(File(resRoot, name))
            val en = YamlConfiguration.loadConfiguration(File(resRoot, "i18n/en_us/$name"))
            assertEquals(zh.getKeys(true), en.getKeys(true), "Key mismatch in $name")
        }

        val menusDir = File(resRoot, "menus")
        val enMenusDir = File(resRoot, "i18n/en_us/menus")
        val zhMenus = menusDir.listFiles { f -> f.extension == "yml" }?.map { it.name }?.sorted().orEmpty()
        val enMenus = enMenusDir.listFiles { f -> f.extension == "yml" }?.map { it.name }?.sorted().orEmpty()
        assertEquals(zhMenus, enMenus)
        for (menuName in zhMenus) {
            val zhMenu = YamlConfiguration.loadConfiguration(File(menusDir, menuName))
            val enMenu = YamlConfiguration.loadConfiguration(File(enMenusDir, menuName))
            assertEquals(zhMenu.getStringList("layout"), enMenu.getStringList("layout"), "Layout mismatch in $menuName")
            assertTrue(zhMenu.getStringList("layout").all { it.length == 9 }, "Non-9-char row in $menuName")
            assertNotEquals(0, zhMenu.getConfigurationSection("items")?.getKeys(false)?.size ?: 0)
        }

        val blacklist = listOf("引擎", "主控台", "总控台", "管理中心", "存储引擎", "汇总报表", "异步导出", "缓存初始化", "缓存数据", "异步刷新", "持久化", "协议", "诊断", "WAL", "区域调度")
        for (name in configFiles + listOf("lang/zh_cn.yml")) {
            val text = File(resRoot, name).readText(Charsets.UTF_8)
            for (term in blacklist) {
                assertFalse(text.contains(term), "Forbidden jargon '$term' found in $name")
            }
            assertFalse(text.contains('。'), "Mechanical period found in $name")
        }
    }
}
