package org.cyuCBMclean.cyuclear.service

import org.bukkit.Location
import org.bukkit.entity.Entity
import org.bukkit.entity.ExperienceOrb
import org.cyuCBMclean.cyuclear.config.Settings

object XpOrbMergeService {

    fun mergeInChunk(entities: Array<Entity>): Int {
        if (!Settings.xpMergeEnabled || !Settings.xpMergeOnScan) return 0
        val minOrbs = Settings.xpMergeMinOrbs
        val maxVal = Settings.xpMergeMaxOrbValue
        if (maxVal <= 0) return 0
        var probeLoc: Location? = null
        var byBlock: HashMap<Long, ArrayList<ExperienceOrb>>? = null

        for (entity in entities) {
            if (!entity.isValid || entity !is ExperienceOrb) continue
            if (entity.experience >= maxVal) continue
            val loc = probeLoc?.also { entity.getLocation(it) } ?: entity.location.also { probeLoc = it }
            val key = packBlock(loc.blockX, loc.blockY, loc.blockZ)
            val map = byBlock ?: HashMap<Long, ArrayList<ExperienceOrb>>().also { byBlock = it }
            map.getOrPut(key) { ArrayList() }.add(entity)
        }

        val groups = byBlock ?: return 0
        var removed = 0
        for (group in groups.values) {
            if (group.size < minOrbs) continue
            var totalXp = 0L
            for (orb in group) {
                totalXp += orb.experience.coerceAtLeast(0).toLong()
            }
            var idx = 0
            while (totalXp > 0L && idx < group.size) {
                val assign = minOf(totalXp, maxVal.toLong()).toInt()
                group[idx].experience = assign
                totalXp -= assign.toLong()
                idx++
            }
            if (idx == 0) idx = 1
            for (i in idx until group.size) {
                val redundant = group[i]
                if (redundant.isValid) {
                    redundant.remove()
                    removed++
                }
            }
        }
        return removed
    }

    private fun packBlock(x: Int, y: Int, z: Int): Long {
        return ((x.toLong() and 0x3FFFFFFL) shl 38) or ((z.toLong() and 0x3FFFFFFL) shl 12) or (y.toLong() and 0xFFFL)
    }
}
