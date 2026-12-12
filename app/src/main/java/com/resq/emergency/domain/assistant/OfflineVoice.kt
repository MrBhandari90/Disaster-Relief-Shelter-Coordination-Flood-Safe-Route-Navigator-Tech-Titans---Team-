package com.resq.emergency.domain.assistant

/** A text-to-speech voice as reported by the Android engine, reduced to what the choice needs. */
data class VoiceInfo(val name: String, val languageTag: String, val needsNetwork: Boolean, val installed: Boolean, val quality: Int)

/**
 * Only an installed voice that does not need the network may be used.
 * Prefers an exact language tag match (en-IN), then any English voice, then higher quality.
 * Returns null when there is none; the caller then keeps text guidance and says so.
 */
fun pickOfflineVoice(voices: List<VoiceInfo>, preferredTags: List<String> = listOf("en-IN", "en")): VoiceInfo? {
    fun tag(v: VoiceInfo) = v.languageTag.replace('_', '-').lowercase()
    val usable = voices.filter { it.installed && !it.needsNetwork }
    for (want in preferredTags.map { it.lowercase() }) {
        val match = usable.filter { tag(it) == want || (!want.contains('-') && tag(it).substringBefore('-') == want) }
        if (match.isNotEmpty()) return match.sortedWith(compareByDescending<VoiceInfo> { it.quality }.thenBy { it.name }).first()
    }
    return null
}
