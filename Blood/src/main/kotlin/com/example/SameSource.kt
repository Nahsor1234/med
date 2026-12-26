// Keeps the next episode on the source that was playing. Unofficial.
// CloudStream sorts sources by priority, so the matching link gets its own high-priority source name.
package com.example

import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.ui.player.source_priority.QualityDataHelper
import com.lagradost.cloudstream3.utils.ExtractorLink

const val SAME_SOURCE = "Blood: same source"

/** What stays the same between episodes. Numbers in names (episode, size) are ignored. */
data class SourceId(val provider: String, val source: String, val name: String, val quality: Int, val languages: Set<String>)

object SameSource {
    private val fileSize = Regex("\\d+(\\.\\d+)?\\s*(gb|mb)\\b")
    private val notLetters = Regex("[^\\p{L}]+")

    private class Seen(val show: String, val id: SourceId)

    // Kept only while the app runs
    private val offered = object : LinkedHashMap<String, Seen>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Seen>?) = size > 600
    }
    private val chosen = HashMap<String, SourceId>()

    fun id(provider: String, link: ExtractorLink, languages: Set<String>) = SourceId(
        provider, link.source,
        link.name.lowercase().replace(fileSize, "").replace(notLetters, " ").trim(),
        link.quality, languages
    )

    @Synchronized
    fun offer(url: String, show: String, id: SourceId) {
        offered[url] = Seen(show, id)
    }

    /** Called with the address the player is playing, so a manual switch counts too. */
    @Synchronized
    fun playing(url: String) {
        val seen = offered[url] ?: return
        if (chosen.put(seen.show, seen.id) != seen.id) BloodLog.add("PLAY source in use: ${seen.id.provider} ${seen.id.source}")
    }

    @Synchronized
    fun wanted(show: String): SourceId? = chosen[show]

    /**
     * The player finds a provider's video interceptor by the link's source name.
     * Renaming is only safe when that name has no such code.
     */
    fun canRename(link: ExtractorLink): Boolean = try {
        val api = APIHolder.getApiFromNameNull(link.source)
        api == null || api.javaClass.methods
            .filter { it.name == "getVideoInterceptor" || it.name == "extractorVerifierJob" }
            .all { it.declaringClass == MainAPI::class.java }
    } catch (e: Throwable) {
        false
    }

    /** Puts the special name above the others in every quality profile. */
    fun prioritise(): Boolean = try {
        for (profile in 1..7) QualityDataHelper.setSourcePriority(profile, SAME_SOURCE, 100)
        true
    } catch (e: Throwable) {
        BloodLog.add("Cannot set source priority: ${e.javaClass.simpleName}")
        false
    }
}
