package com.resq.emergency.domain.assistant

import com.resq.emergency.data.offline.SHELTER_STALE_MS
import com.resq.emergency.data.offline.isStale
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException

const val NOT_A_GUARANTEE =
    "This guidance cannot guarantee your safety. Follow official instructions and call 112 if you are in danger."

/** Deterministic keyword/topic retrieval over the bundled, reviewed knowledge base. No network, no model. */
class RuleBasedAssistantEngine(
    private val knowledge: () -> KnowledgeBase?,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : AssistantEngine {
    override val label = "Offline guidance"

    override suspend fun availability(): EngineAvailability {
        val kb = knowledge() ?: return EngineAvailability.Unavailable("The offline guidance file could not be read.")
        return if (kb.usable.isEmpty()) EngineAvailability.Unavailable("No reviewed guidance is bundled.")
        else EngineAvailability.Available
    }

    override suspend fun respond(request: AssistantRequest): AssistantResult {
        val kb = knowledge() ?: return AssistantResult.Failure(AssistantError.KNOWLEDGE_UNREADABLE, "The offline guidance file could not be read.")
        if (kb.usable.isEmpty()) return AssistantResult.Failure(AssistantError.ENGINE_UNAVAILABLE, "No reviewed guidance is bundled.")
        return try {
            AssistantResult.Success(answer(kb, request))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AssistantResult.Failure(AssistantError.FAILED, "Could not prepare guidance.")
        }
    }

    private suspend fun answer(kb: KnowledgeBase, request: AssistantRequest): AssistantAnswer {
        request.topic?.let { topic ->
            val entries = kb.usable.filter { it.topic == topic }
            val urgent = entries.filter { it.urgent }
            return when {
                entries.isEmpty() -> noGuidance()
                entries.size == 1 -> guidance(kb, entries, request)
                urgent.size == 1 -> guidance(kb, urgent, request)
                else -> menu(topic, urgent.ifEmpty { entries })
            }
        }
        val query = normalize(request.text)
        if (query.isBlank()) return AssistantAnswer(AnswerKind.FALLBACK, "Ask a question", intro = "Type a question or choose a topic. In danger, call 112.", suggestCall112 = true)

        fun score(e: Entry) = e.keywords.sumOf { k ->
            val nk = normalize(k)
            if (nk.isNotBlank() && " $query ".contains(" $nk ")) nk.split(' ').size else 0
        }
        val hits = kb.usable.withIndex().map { (i, e) -> Triple(e, score(e), i) }.filter { it.second > 0 }
            .sortedWith(compareByDescending<Triple<Entry, Int, Int>> { it.second }.thenByDescending { it.first.urgent }.thenBy { it.third })
        val draftBest = kb.withheld.filter { it.status == "draft" }.maxOfOrNull { score(it) } ?: 0
        if (hits.isEmpty() || draftBest > hits.first().second) {
            return if (draftBest > 0) withheldDraft() else noGuidance()
        }
        val top = hits.first()
        val chosen = mutableListOf(top.first)
        hits.getOrNull(1)?.let { if (it.second >= 2 && it.second * 10 >= top.second * 6 && it.first.topic != top.first.topic) chosen += it.first }
        return guidance(kb, chosen, request)
    }

    private suspend fun guidance(kb: KnowledgeBase, entries: List<Entry>, request: AssistantRequest): AssistantAnswer {
        val urgent = entries.any { it.urgent }
        val call = entries.any { it.callEmergency }
        val shelterNote = if (entries.any { it.usesShelterData }) shelterNote(request.shelters) else emptyList()
        return AssistantAnswer(
            kind = AnswerKind.GUIDANCE,
            title = entries.joinToString(" + ") { it.title },
            intro = if (call) "Call 112 now. This app cannot confirm that a call or rescue has happened." else null,
            steps = entries.flatMap { it.steps },
            avoid = entries.flatMap { it.avoid },
            urgent = urgent,
            suggestCall112 = call,
            shelterNote = shelterNote,
            sources = entries.flatMap { it.sourceIds }.distinct().mapNotNull { kb.source(it) }
                .map { SourceRef(it.title, it.publisher, it.url, it.note) },
            reviewedOn = entries.map { it.reviewedOn }.maxOrNull(),
        )
    }

    private fun menu(topic: Topic, entries: List<Entry>) = AssistantAnswer(
        kind = AnswerKind.MENU,
        title = topic.label,
        intro = "Tell me what happened, for example: " + entries.joinToString(", ") { it.title.substringAfter(": ").lowercase() } +
            ". If someone is unresponsive or not breathing, call 112 now and follow the operator's instructions.",
        suggestCall112 = true,
    )

    private fun noGuidance() = AssistantAnswer(
        kind = AnswerKind.FALLBACK,
        title = "No reviewed guidance for that",
        intro = "I only answer from reviewed offline guidance and I will not guess. Choose a topic above or rephrase, for example: flood, trapped, earthquake, electric shock, bleeding, fire, evacuation. If you are in danger, call 112.",
        suggestCall112 = true,
    )

    private fun withheldDraft() = AssistantAnswer(
        kind = AnswerKind.FALLBACK,
        title = "No reviewed steps for this yet",
        intro = "I do not have reviewed offline steps for this. If someone is in danger, call 112 now and follow the operator's instructions.",
        urgent = true,
        suggestCall112 = true,
    )

    private suspend fun shelterNote(source: ShelterSource?): List<String> {
        val snap = try { source?.snapshot() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        val real = snap?.shelters?.filter { !it.isDemo }.orEmpty()
        if (snap == null || real.isEmpty()) {
            return listOf("No saved shelter list on this phone. Ask local authorities or call 112 for the nearest shelter.")
        }
        val now = clock()
        val whenText = SimpleDateFormat("d MMM yyyy, HH:mm", Locale.ENGLISH).format(snap.savedAtMs)
        val stale = isStale(snap.savedAtMs, now, SHELTER_STALE_MS)
        return buildList {
            add("Saved shelter list from $whenText" + if (stale) " (OUTDATED)." else ".")
            add("Not sorted by distance. Open/closed status and space may have changed; ResQ cannot confirm capacity or that a shelter is reachable.")
            real.sortedBy { it.name }.take(3).forEach { add("${it.name}, ${it.address} (listed ${if (it.listedOpen) "open" else "closed"})") }
        }
    }

    private fun normalize(text: String): String =
        text.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim().split(' ').filter { it.isNotEmpty() }
            .joinToString(" ") { if (it.length > 3 && it.endsWith("s") && !it.endsWith("ss")) it.dropLast(1) else it }
}
