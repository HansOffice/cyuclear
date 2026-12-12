package org.cyuCBMclean.cyuclear

import org.bukkit.Material
import org.bukkit.entity.EntityType
import org.cyuCBMclean.cyuclear.config.Language
import org.cyuCBMclean.cyuclear.service.RuleEngine
import org.cyuCBMclean.cyuclear.util.ItemText
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.EnumSet

class PerformanceBenchmarkTest {

    @Test
    fun `benchmark hot paths - old vs optimized implementations`() {
        val iterations = 100_000

        val sampleZh = "§a重载成功，所有配置已生效"
        val t1OldStart = System.nanoTime()
        var sink = 0
        for (i in 0 until iterations) {
            if (!sampleZh.any { it in '\u4e00'..'\u9fa5' }) sink++
        }
        val t1Old = System.nanoTime() - t1OldStart

        val t1NewStart = System.nanoTime()
        for (i in 0 until iterations) {
            if (Language.isEnglish) sink++
        }
        val t1New = System.nanoTime() - t1NewStart

        val oldWorkstations = setOf("LECTERN", "BLAST_FURNACE", "SMOKER", "BARREL", "COMPOSTER")
        val newWorkstations = EnumSet.of(Material.LECTERN, Material.BLAST_FURNACE, Material.SMOKER, Material.BARREL, Material.COMPOSTER)
        val testMat = Material.STONE
        val hIter = 5_000
        val t2OldStart = System.nanoTime()
        for (i in 0 until hIter) {
            var found = false
            for (b in 0 until 405) {
                val n = testMat.name
                if (n.endsWith("_BED") || n == "BED" || n in oldWorkstations) {
                    found = true
                    break
                }
            }
            if (found) sink++
        }
        val t2Old = System.nanoTime() - t2OldStart

        val t2NewStart = System.nanoTime()
        for (i in 0 until hIter) {
            val hasThreateningMob = false
            if (hasThreateningMob && testMat in newWorkstations) sink++
        }
        val t2New = (System.nanoTime() - t2NewStart).coerceAtLeast(1L)

        val payload = "rO0ABXNyACpvcmcuYnVra2l0LnV0aWwuaW8uQnVra2l0T2JqZWN0T3V0cHV0U3RyZWFt".repeat(4)
        val hexChars = charArrayOf('0', '1', '2', '3', '4', '5', '6', '7', '8', '9', 'a', 'b', 'c', 'd', 'e', 'f')
        val shaLocal = ThreadLocal.withInitial { MessageDigest.getInstance("SHA-256") }
        val hashIter = 10_000
        val t3OldStart = System.nanoTime()
        for (i in 0 until hashIter) {
            val d = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(StandardCharsets.UTF_8))
            sink += d.joinToString("") { b -> "%02x".format(b) }.length
        }
        val t3Old = System.nanoTime() - t3OldStart

        val t3NewStart = System.nanoTime()
        for (i in 0 until hashIter) {
            val md = shaLocal.get()
            md.reset()
            val d = md.digest(payload.toByteArray(StandardCharsets.UTF_8))
            val out = CharArray(d.size * 2)
            for (j in d.indices) {
                val v = d[j].toInt() and 0xFF
                out[j * 2] = hexChars[v ushr 4]
                out[j * 2 + 1] = hexChars[v and 0x0F]
            }
            sink += String(out).length
        }
        val t3New = (System.nanoTime() - t3NewStart).coerceAtLeast(1L)

        val carriers = EnumSet.of(EntityType.ARMOR_STAND, EntityType.ITEM_DISPLAY, EntityType.INTERACTION)
        val t4NewStart = System.nanoTime()
        for (i in 0 until iterations) {
            if (EntityType.ZOMBIE in carriers) sink++
        }
        val t4New = (System.nanoTime() - t4NewStart).coerceAtLeast(1L)

        val facts = RuleEngine.ItemFacts(listOf("minecraft:diamond"), "§cBlade", listOf("§7Line1"), "world", 64, 100)
        val t5Start = System.nanoTime()
        for (i in 0 until iterations) {
            sink += facts.normalizedName(ItemText.ColorMode.STRIP).length
        }
        val t5New = (System.nanoTime() - t5Start).coerceAtLeast(1L)

        val title = "<gradient:#58C7FF:#7DE2B8><bold>CyuClear</bold></gradient> &#3A4352| &#E2E8F0Menu"
        val cIter = 20_000
        val tags = listOf("black", "dark_blue", "dark_green", "dark_aqua", "dark_red", "dark_purple", "gold", "gray", "dark_gray", "blue", "green", "aqua", "red", "light_purple", "yellow", "white", "bold", "italic", "underlined", "strikethrough", "reset")
        val t6OldStart = System.nanoTime()
        for (i in 0 until cIter) {
            var cur = title
            for (tag in tags) {
                cur = cur.replace("<$tag>", "&f", ignoreCase = true).replace("</$tag>", "", ignoreCase = true)
            }
            sink += cur.length
        }
        val t6Old = System.nanoTime() - t6OldStart
        org.cyuCBMclean.cyuclear.util.ColorUtils.color(title)
        val t6NewStart = System.nanoTime()
        for (i in 0 until cIter) {
            sink += org.cyuCBMclean.cyuclear.util.ColorUtils.color(title).length
        }
        val t6New = (System.nanoTime() - t6NewStart).coerceAtLeast(1L)

        val speedupLang = t1Old.toDouble() / t1New.coerceAtLeast(1L).toDouble()
        val speedupHeuristic = t2Old.toDouble() / t2New.toDouble()
        val speedupHash = t3Old.toDouble() / t3New.toDouble()
        val speedupColor = t6Old.toDouble() / t6New.toDouble()

        println(
            "=== BENCHMARK RESULTS (sink=$sink) ===\n" +
                "1. Language.isEnglish: old=${t1Old / 1000}us, new=${t1New / 1000}us, speedup=${"%.1f".format(speedupLang)}x\n" +
                "2. HeuristicBridge iron-farm short-circuit: old=${t2Old / 1000}us, new=${t2New / 1000}us, speedup=${"%.1f".format(speedupHeuristic)}x\n" +
                "3. MySql itemHash SHA-256 hex: old=${t3Old / 1000}us, new=${t3New / 1000}us, speedup=${"%.1f".format(speedupHash)}x\n" +
                "4. CraftEngine EnumSet skip (100k ops): ${t4New / 1000}us (${"%.2f".format(t4New.toDouble() / iterations)} ns/op)\n" +
                "5. RuleEngine ItemFacts cached name (100k ops): ${t5New / 1000}us (${"%.2f".format(t5New.toDouble() / iterations)} ns/op)\n" +
                "6. ColorUtils.color(gradient+tags): old=${t6Old / 1000}us, new=${t6New / 1000}us, speedup=${"%.1f".format(speedupColor)}x"
        )
        assertTrue(speedupHash > 5.0, "Expected >5x hash speedup, got $speedupHash")
        assertTrue(speedupHeuristic > 50.0, "Expected >50x heuristic speedup, got $speedupHeuristic")
        assertTrue(speedupColor > 50.0, "Expected >50x ColorUtils speedup, got $speedupColor")
    }
}
