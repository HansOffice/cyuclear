package org.cyuCBMclean.cyuclear.util

import org.bukkit.ChatColor
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Matcher
import java.util.regex.Pattern

object ColorUtils {

    private const val MAX_CACHE_SIZE = 1024
    private const val MAX_CACHE_LEN = 256
    private val HEX_UPPER = charArrayOf('0', '1', '2', '3', '4', '5', '6', '7', '8', '9', 'A', 'B', 'C', 'D', 'E', 'F')
    private val colorCache = ConcurrentHashMap<String, String>()
    private val boldTagRegex = Regex("(?i)</?bold>")
    private val hexPattern = Pattern.compile("&#([A-Fa-f0-9]{6})")
    private val gradientPattern = Pattern.compile(
        "<gradient:#([A-Fa-f0-9]{6}):#([A-Fa-f0-9]{6})>(.*?)</gradient>",
        Pattern.CASE_INSENSITIVE or Pattern.DOTALL
    )
    private val legacyPalette = listOf(
        0x000000 to ChatColor.BLACK, 0x0000AA to ChatColor.DARK_BLUE, 0x00AA00 to ChatColor.DARK_GREEN,
        0x00AAAA to ChatColor.DARK_AQUA, 0xAA0000 to ChatColor.DARK_RED, 0xAA00AA to ChatColor.DARK_PURPLE,
        0xFFAA00 to ChatColor.GOLD, 0xAAAAAA to ChatColor.GRAY, 0x555555 to ChatColor.DARK_GRAY,
        0x5555FF to ChatColor.BLUE, 0x55FF55 to ChatColor.GREEN, 0x55FFFF to ChatColor.AQUA,
        0xFF5555 to ChatColor.RED, 0xFF55FF to ChatColor.LIGHT_PURPLE, 0xFFFF55 to ChatColor.YELLOW,
        0xFFFFFF to ChatColor.WHITE
    )
    private val tagMap = mapOf(
        "black" to "&0", "dark_blue" to "&1", "dark_green" to "&2", "dark_aqua" to "&3",
        "dark_red" to "&4", "dark_purple" to "&5", "gold" to "&6", "gray" to "&7",
        "dark_gray" to "&8", "blue" to "&9", "green" to "&a", "aqua" to "&b",
        "red" to "&c", "light_purple" to "&d", "yellow" to "&e", "white" to "&f",
        "bold" to "&l", "italic" to "&o", "underlined" to "&n", "strikethrough" to "&m", "reset" to "&r"
    )

    @JvmStatic
    fun color(text: String): String {
        if (text.isEmpty()) return ""
        val hasAngle = text.indexOf('<') >= 0
        val hasAmp = text.indexOf('&') >= 0
        if (!hasAngle && !hasAmp) return text
        if (text.length <= MAX_CACHE_LEN) {
            colorCache[text]?.let { return it }
        }
        val rendered = renderUncached(text, hasAngle)
        if (text.length <= MAX_CACHE_LEN) {
            if (colorCache.size >= MAX_CACHE_SIZE) colorCache.clear()
            colorCache[text] = rendered
        }
        return rendered
    }

    private fun renderUncached(text: String, hasAngle: Boolean): String {
        var current = text
        if (hasAngle) {
            if (current.contains("<gradient:", ignoreCase = true)) {
                current = applyGradients(current)
            }
            if (current.indexOf('<') >= 0) {
                current = replaceMiniTags(current)
            }
        }
        val result = if (current.contains("&#")) {
            val matcher = hexPattern.matcher(current)
            val buffer = StringBuffer(current.length + 16)
            val useHex = ServerEnv.supportsHexColors
            while (matcher.find()) {
                val hex = matcher.group(1)
                val replacement = if (useHex) buildHexColor(hex) else nearestLegacyColor(hex)
                matcher.appendReplacement(buffer, Matcher.quoteReplacement(replacement))
            }
            matcher.appendTail(buffer)
            buffer.toString()
        } else {
            current
        }
        return ChatColor.translateAlternateColorCodes('&', result)
    }

    private fun replaceMiniTags(text: String): String {
        val len = text.length
        val out = StringBuilder(len)
        var i = 0
        while (i < len) {
            if (text[i] == '<') {
                val close = text.indexOf('>', i + 1)
                if (close > i + 1 && close - i <= 20) {
                    val token = text.substring(i + 1, close)
                    val closing = token[0] == '/'
                    val key = (if (closing) token.substring(1) else token).lowercase(Locale.ROOT)
                    val code = tagMap[key]
                    if (code != null) {
                        if (!closing) out.append(code)
                        i = close + 1
                        continue
                    }
                }
            }
            out.append(text[i])
            i++
        }
        return out.toString()
    }

    private fun applyGradients(text: String): String {
        val matcher = gradientPattern.matcher(text)
        val buffer = StringBuffer(text.length + 32)
        while (matcher.find()) {
            val inner = matcher.group(3)
            val bold = inner.contains("<bold>", ignoreCase = true) || inner.contains("&l") || inner.contains("§l")
            val plain = boldTagRegex.replace(inner, "").replace("&l", "").replace("§l", "")
            matcher.appendReplacement(buffer, Matcher.quoteReplacement(renderGradient(plain, matcher.group(1), matcher.group(2), bold)))
        }
        matcher.appendTail(buffer)
        return buffer.toString()
    }

    private fun renderGradient(text: String, startHex: String, endHex: String, bold: Boolean): String {
        if (text.isEmpty()) return ""
        val start = startHex.toInt(16)
        val end = endHex.toInt(16)
        val sr = start shr 16 and 0xFF
        val sg = start shr 8 and 0xFF
        val sb = start and 0xFF
        val er = end shr 16 and 0xFF
        val eg = end shr 8 and 0xFF
        val eb = end and 0xFF
        val n = text.length
        return buildString(n * (if (bold) 11 else 9)) {
            for (index in 0 until n) {
                val t = if (n == 1) 0.0 else index.toDouble() / (n - 1)
                val r = (sr + (er - sr) * t).toInt().coerceIn(0, 255)
                val g = (sg + (eg - sg) * t).toInt().coerceIn(0, 255)
                val b = (sb + (eb - sb) * t).toInt().coerceIn(0, 255)
                append("&#")
                append(HEX_UPPER[r ushr 4]); append(HEX_UPPER[r and 0xF])
                append(HEX_UPPER[g ushr 4]); append(HEX_UPPER[g and 0xF])
                append(HEX_UPPER[b ushr 4]); append(HEX_UPPER[b and 0xF])
                if (bold) append("&l")
                append(text[index])
            }
        }
    }

    private fun buildHexColor(hex: String): String {
        val out = CharArray(14)
        out[0] = ChatColor.COLOR_CHAR
        out[1] = 'x'
        for (i in 0 until 6) {
            out[2 + i * 2] = ChatColor.COLOR_CHAR
            out[3 + i * 2] = hex[i]
        }
        return String(out)
    }

    private fun nearestLegacyColor(hex: String): String {
        val rgb = hex.lowercase(Locale.ROOT).toIntOrNull(16) ?: return ChatColor.WHITE.toString()
        val red = rgb shr 16 and 0xFF
        val green = rgb shr 8 and 0xFF
        val blue = rgb and 0xFF
        var best = ChatColor.WHITE
        var bestDist = Int.MAX_VALUE
        for ((color, chat) in legacyPalette) {
            val dr = red - (color shr 16 and 0xFF)
            val dg = green - (color shr 8 and 0xFF)
            val db = blue - (color and 0xFF)
            val dist = dr * dr + dg * dg + db * db
            if (dist < bestDist) {
                bestDist = dist
                best = chat
            }
        }
        return best.toString()
    }
}
