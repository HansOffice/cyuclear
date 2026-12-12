package org.cyuCBMclean.cyuclear.config

import org.bukkit.configuration.file.YamlConfiguration
import org.cyuCBMclean.cyuclear.Cyuclear
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale

object LocaleResources {

    fun detectDefaultLanguage(): String {
        val override = System.getProperty("cyuclear.lang")?.trim()?.lowercase(Locale.ROOT)
        if (!override.isNullOrEmpty()) {
            return normalize(override)
        }
        val sysLang = Locale.getDefault().language.lowercase(Locale.ROOT)
        return if (sysLang == "zh") "zh_cn" else "en_us"
    }

    fun activeLanguage(): String {
        val configFile = File(Cyuclear.instance.dataFolder, "config.yml")
        if (!configFile.exists()) return detectDefaultLanguage()
        val raw = YamlConfiguration.loadConfiguration(configFile).getString("language")?.trim().orEmpty()
        if (raw.isEmpty() || raw.equals("auto", ignoreCase = true)) {
            return detectDefaultLanguage()
        }
        return normalize(raw)
    }

    fun resourcePathFor(relativePath: String, lang: String = activeLanguage()): String {
        val clean = relativePath.replace('\\', '/').trimStart('/')
        val normalizedLang = normalize(lang)
        if (normalizedLang != "zh_cn") {
            val localized = "i18n/$normalizedLang/$clean"
            if (Cyuclear.instance.getResource(localized) != null) {
                return localized
            }
        }
        return clean
    }

    fun openLocalizedResource(relativePath: String, lang: String = activeLanguage()): InputStream? {
        return Cyuclear.instance.getResource(resourcePathFor(relativePath, lang))
    }

    fun saveLocalizedResource(
        relativePath: String,
        targetFile: File,
        lang: String = activeLanguage(),
        overwrite: Boolean = false
    ): Boolean {
        if (!overwrite && targetFile.exists()) return false
        val stream = openLocalizedResource(relativePath, lang) ?: return false
        val parent = targetFile.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        val temp = File(parent ?: Cyuclear.instance.dataFolder, ".${targetFile.name}.tmp")
        stream.use { input ->
            Files.copy(input, temp.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        runCatching {
            Files.move(temp.toPath(), targetFile.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }.getOrElse {
            Files.move(temp.toPath(), targetFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        return true
    }

    fun normalize(raw: String): String = when (raw.trim().lowercase(Locale.ROOT)) {
        "en", "en-us", "en_us", "english", "us" -> "en_us"
        "zh", "zh-cn", "zh_cn", "chinese", "cn" -> "zh_cn"
        "auto" -> detectDefaultLanguage()
        else -> raw.trim().lowercase(Locale.ROOT)
    }
}
