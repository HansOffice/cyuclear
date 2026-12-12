package org.cyuCBMclean.cyuclear.config

import org.bukkit.configuration.file.YamlConfiguration
import org.cyuCBMclean.cyuclear.Cyuclear
import org.cyuCBMclean.cyuclear.util.ColorUtils
import java.io.File
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.Locale

object Language {

    data class ClickMessage(
        val text: String,
        val hover: String
    )

    @Volatile
    private var messages: Map<String, String> = emptyMap()
    @Volatile
    private var fallbackMessages: Map<String, String> = emptyMap()
    @Volatile
    private var prefixString = ""
    @Volatile
    private var config: YamlConfiguration? = null
    @Volatile
    var currentLanguageCode: String = "zh_cn"
        private set
    @Volatile
    var isEnglish: Boolean = false
        private set

    val prefix: String
        get() = prefixString

    fun load() {
        val plugin = Cyuclear.instance
        val dataFolder = plugin.dataFolder

        ensureResource("lang/zh_cn.yml")
        ensureResource("lang/en_us.yml")

        val configFile = File(dataFolder, "config.yml")
        var configuredLang = LocaleResources.detectDefaultLanguage()
        if (configFile.exists()) {
            val cfg = YamlConfiguration.loadConfiguration(configFile)
            configuredLang = cfg.getString("language", configuredLang)?.trim().orEmpty().ifBlank { configuredLang }
        }

        val resolvedCode = normalizeLanguage(configuredLang)
        currentLanguageCode = resolvedCode
        val nextFallback = buildFallback(resolvedCode)

        val activeFile = ensureResource("lang/$resolvedCode.yml")
        val loadedConfig = YamlConfiguration.loadConfiguration(activeFile)
        config = loadedConfig

        val rawPrefix = loadedConfig.getString("prefix") ?: nextFallback["prefix"] ?: "&8[&bCyuclear&8] &f"
        prefixString = ColorUtils.color(rawPrefix)

        val nextMessages = HashMap<String, String>()
        for (key in loadedConfig.getKeys(true)) {
            if (key == "prefix" || !loadedConfig.isString(key)) continue
            val rawStr = loadedConfig.getString(key) ?: continue
            nextMessages[key] = ColorUtils.color(rawStr)
        }
        fallbackMessages = nextFallback
        messages = nextMessages
        isEnglish = computeIsEnglish(resolvedCode, nextMessages, nextFallback)
    }

    fun setLanguage(langInput: String, saveToConfig: Boolean = true): Boolean {
        val rawTrimmed = langInput.trim().lowercase(Locale.ROOT)
        val normalized = resolveLanguageOrNull(langInput) ?: return false
        val valueToSave = if (rawTrimmed == "auto") "auto" else normalized
        currentLanguageCode = normalized

        if (saveToConfig) {
            val configFile = File(Cyuclear.instance.dataFolder, "config.yml")
            if (configFile.exists()) {
                try {
                    updateLanguageLinePreservingComments(configFile, valueToSave)
                } catch (ex: Exception) {
                    Cyuclear.instance.logger.warning("无法保存 language 到 config.yml: ${ex.message}")
                    return false
                }
            }
        }

        load()
        return true
    }

    private fun updateLanguageLinePreservingComments(file: File, value: String) {
        val original = file.readText(StandardCharsets.UTF_8)
        val hasBom = original.startsWith("\uFEFF")
        val cleanText = if (hasBom) original.substring(1) else original
        val newline = if (cleanText.contains("\r\n")) "\r\n" else "\n"
        val lines = cleanText.split(Regex("\r?\n")).toMutableList()
        if (lines.isNotEmpty() && lines.last().isEmpty()) lines.removeAt(lines.lastIndex)
        val keyRegex = Regex("^[\"']?language[\"']?\\s*:")
        var replaced = false
        for (i in lines.indices) {
            val line = lines[i]
            val trimmed = line.trimStart()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            if (keyRegex.containsMatchIn(line)) {
                val afterColon = line.substringAfter(':')
                val comment = afterColon.substringAfter('#', "").takeIf { '#' in afterColon }
                lines[i] = if (comment == null) {
                    "language: \"$value\""
                } else {
                    "language: \"$value\" #$comment"
                }
                replaced = true
                break
            }
        }
        if (!replaced) {
            lines.add("language: \"$value\"")
        }
        val prefixBom = if (hasBom) "\uFEFF" else ""
        ConfigFiles.atomicWrite(file, prefixBom + lines.joinToString(newline, postfix = newline))
    }

    private fun ensureResource(path: String): File {
        val file = File(Cyuclear.instance.dataFolder, path)
        if (!file.exists()) {
            val parent = file.parentFile
            if (parent != null && !parent.exists()) {
                parent.mkdirs()
            }
            if (Cyuclear.instance.getResource(path) != null) {
                Cyuclear.instance.saveResource(path, false)
            }
        }
        return file
    }

    private fun buildFallback(lang: String): Map<String, String> {
        val out = HashMap<String, String>()
        val resourcePath = "lang/$lang.yml"
        val stream = Cyuclear.instance.getResource(resourcePath) ?: Cyuclear.instance.getResource("lang/zh_cn.yml") ?: return out
        InputStreamReader(stream, StandardCharsets.UTF_8).use { reader ->
            val fallbackConfig = YamlConfiguration.loadConfiguration(reader)
            for (key in fallbackConfig.getKeys(true)) {
                if (!fallbackConfig.isString(key)) continue
                val rawStr = fallbackConfig.getString(key) ?: continue
                out[key] = ColorUtils.color(rawStr)
            }
        }
        return out
    }

    private val safeLanguageCodeRegex = Regex("^[a-z0-9_-]+$")

    private fun resolveLanguageOrNull(input: String): String? {
        val clean = input.trim().lowercase(Locale.ROOT)
        if (clean == "auto") {
            return LocaleResources.detectDefaultLanguage()
        }
        val standardized = when (clean) {
            "en", "en-us", "english", "us" -> "en_us"
            "zh", "zh-cn", "chinese", "cn" -> "zh_cn"
            else -> clean
        }
        if (!safeLanguageCodeRegex.matches(standardized)) return null
        val file = File(Cyuclear.instance.dataFolder, "lang/$standardized.yml")
        if (file.exists() || Cyuclear.instance.getResource("lang/$standardized.yml") != null) {
            return standardized
        }
        return null
    }

    private fun normalizeLanguage(input: String): String {
        return resolveLanguageOrNull(input) ?: "zh_cn"
    }

    fun has(key: String): Boolean {
        return messages.containsKey(key) || fallbackMessages.containsKey(key)
    }

    private fun computeIsEnglish(
        code: String,
        active: Map<String, String>,
        fallback: Map<String, String>
    ): Boolean {
        if (code.startsWith("en", ignoreCase = true)) return true
        val sample = active["reload-success"] ?: fallback["reload-success"] ?: return false
        return !sample.any { it in '\u4e00'..'\u9fa5' }
    }

    fun getInt(key: String, def: Int = 0): Int {
        return config?.getInt(key, def) ?: def
    }

    fun get(key: String, vararg placeholders: Pair<String, String>): String {
        var text = messages[key] ?: fallbackMessages[key] ?: return "§cMissing message: $key"

        for ((placeholder, replacement) in placeholders) {
            text = text.replace("{$placeholder}", replacement)
        }

        return prefixString + text
    }

    fun getRaw(key: String, vararg placeholders: Pair<String, String>): String {
        var text = messages[key] ?: fallbackMessages[key] ?: return "§cMissing message: $key"

        for ((placeholder, replacement) in placeholders) {
            text = text.replace("{$placeholder}", replacement)
        }

        return text
    }

    fun getClickMessage(path: String, vararg placeholders: Pair<String, String>): ClickMessage {
        val textRaw = messages["$path.text"]
            ?: config?.getString("$path.text")
            ?: fallbackMessages["$path.text"]
            ?: ""
        val hoverRaw = messages["$path.hover"]
            ?: config?.getString("$path.hover")
            ?: fallbackMessages["$path.hover"]
            ?: ""
        return ClickMessage(
            text = applyPlaceholders(ColorUtils.color(textRaw), placeholders),
            hover = applyPlaceholders(ColorUtils.color(hoverRaw), placeholders)
        )
    }

    private fun applyPlaceholders(text: String, placeholders: Array<out Pair<String, String>>): String {
        var result = text
        for ((placeholder, replacement) in placeholders) {
            result = result.replace("{$placeholder}", replacement)
        }
        return result
    }
}
