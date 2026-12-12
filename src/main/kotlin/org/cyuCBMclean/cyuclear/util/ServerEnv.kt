package org.cyuCBMclean.cyuclear.util

import org.cyuCBMclean.cyuclear.cluster.BuildInfo

object ServerEnv {

    val supportsHexColors: Boolean by lazy {
        val version = runCatching { BuildInfo.minecraftVersion }.getOrDefault("1.21")
        val parts = version
            .split('.')
            .mapNotNull { it.toIntOrNull() }

        val major = parts.getOrNull(0) ?: 1
        val minor = parts.getOrNull(1) ?: 0

        major > 1 || minor >= 16
    }
}
