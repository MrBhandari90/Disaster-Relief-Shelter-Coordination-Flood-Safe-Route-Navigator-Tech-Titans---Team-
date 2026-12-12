package com.resq.emergency.domain.assistant

/** What the UI hands to an engine. Shelter data is fetched lazily, only if the answer needs it. */
data class AssistantRequest(val text: String, val topic: Topic? = null, val shelters: ShelterSource? = null)

fun interface ShelterSource { suspend fun snapshot(): ShelterSnapshot? }

/** Saved (cached) shelter data with its save time. Never live data. */
data class ShelterSnapshot(val savedAtMs: Long, val shelters: List<ShelterLine>)
data class ShelterLine(val name: String, val address: String, val listedOpen: Boolean, val isDemo: Boolean)

data class SourceRef(val title: String, val publisher: String, val url: String, val note: String)

enum class AnswerKind { GUIDANCE, MENU, FALLBACK }

/** A deterministic answer. [label] always states where it came from. */
data class AssistantAnswer(
    val kind: AnswerKind,
    val title: String,
    val intro: String? = null,
    val steps: List<String> = emptyList(),
    val avoid: List<String> = emptyList(),
    val urgent: Boolean = false,
    val suggestCall112: Boolean = false,
    val shelterNote: List<String> = emptyList(),
    val sources: List<SourceRef> = emptyList(),
    val reviewedOn: String? = null,
    val label: String = OFFLINE_LABEL,
)

const val OFFLINE_LABEL = "Offline guidance (fixed rules, not AI-generated)"

sealed interface EngineAvailability {
    data object Available : EngineAvailability
    data class Unavailable(val reason: String) : EngineAvailability
}

enum class AssistantError { ENGINE_UNAVAILABLE, KNOWLEDGE_UNREADABLE, FAILED }

sealed interface AssistantResult {
    data class Success(val answer: AssistantAnswer) : AssistantResult
    data class Failure(val error: AssistantError, val message: String) : AssistantResult
}

/**
 * The UI depends only on this. Part 11 adds an on-device LLM engine behind it.
 * Implementations must be cancellable: [respond] is a suspend function, so cancelling the caller's
 * coroutine must stop the work promptly (check for cancellation between steps).
 */
interface AssistantEngine {
    /** Short name for the status line, e.g. "Offline guidance". Must not claim AI if it is not AI. */
    val label: String
    suspend fun availability(): EngineAvailability
    suspend fun respond(request: AssistantRequest): AssistantResult
}
