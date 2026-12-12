package com.resq.emergency.domain.assistant

/** Quick topics shown in the Assistant tab. */
enum class Topic(val label: String) {
    FLOOD("Floods"), TRAPPED("Trapped person"), EARTHQUAKE("Earthquake"),
    ELECTRICAL("Electrical hazards"), FIRST_AID("First aid"), EVACUATION("Evacuation"),
}

data class Source(val id: String, val title: String, val publisher: String, val url: String, val note: String)

data class Entry(
    val id: String,
    val topic: Topic,
    val title: String,
    val status: String,
    val reviewedOn: String,
    val urgent: Boolean,
    val callEmergency: Boolean,
    val usesShelterData: Boolean,
    val keywords: List<String>,
    val steps: List<String>,
    val avoid: List<String>,
    val sourceIds: List<String>,
)

class KnowledgeBase(val version: Int, val reviewNote: String, val sources: List<Source>, val all: List<Entry>) {
    private val sourceById = sources.associateBy { it.id }

    /**
     * Only reviewed entries that cite at least one known source and carry a review date may be shown
     * as guidance. Everything else (drafts, broken references) is withheld.
     */
    val usable: List<Entry> = all.filter { e ->
        e.status == "reviewed" && e.reviewedOn.isNotBlank() &&
            e.sourceIds.isNotEmpty() && e.sourceIds.all { it in sourceById } && e.steps.isNotEmpty()
    }
    val withheld: List<Entry> = all - usable.toSet()
    fun source(id: String): Source? = sourceById[id]

    companion object {
        /** Throws IllegalArgumentException when the file is malformed. Unknown topics drop the entry. */
        fun parse(json: String): KnowledgeBase {
            val root = MiniJson.parse(json) as? Map<*, *> ?: throw IllegalArgumentException("Root is not an object")
            fun Map<*, *>.s(k: String) = (this[k] as? String) ?: ""
            fun Map<*, *>.b(k: String) = this[k] as? Boolean ?: false
            fun Map<*, *>.l(k: String) = (this[k] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
            val sources = (root["sources"] as? List<*> ?: emptyList<Any>()).filterIsInstance<Map<*, *>>().map {
                Source(it.s("id"), it.s("title"), it.s("publisher"), it.s("url"), it.s("note"))
            }
            val entries = (root["entries"] as? List<*> ?: throw IllegalArgumentException("No entries"))
                .filterIsInstance<Map<*, *>>().mapNotNull { m ->
                    val topic = Topic.entries.firstOrNull { it.name == m.s("topic") } ?: return@mapNotNull null
                    Entry(m.s("id"), topic, m.s("title"), m.s("status"), m.s("reviewedOn"), m.b("urgent"),
                        m.b("callEmergency"), m.b("usesShelterData"), m.l("keywords"), m.l("steps"), m.l("avoid"), m.l("sourceIds"))
                }
            return KnowledgeBase((root["version"] as? Double)?.toInt() ?: 0, root.s("reviewNote"), sources, entries)
        }
    }
}
