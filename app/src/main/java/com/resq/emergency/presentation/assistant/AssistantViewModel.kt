package com.resq.emergency.presentation.assistant

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.resq.emergency.ResQApplication
import com.resq.emergency.data.assistant.ChatRole
import com.resq.emergency.data.llm.LocalLlm
import com.resq.emergency.data.llm.ModelStatus
import com.resq.emergency.domain.assistant.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class UiMessage(val id: Long, val fromUser: Boolean, val text: String, val urgent: Boolean, val call112: Boolean)

const val MAX_INPUT_CHARS = 300
private const val AI_LABEL = "AI-generated (may be wrong)\n\n"

/** Talks only to [AssistantEngine]; swapping in the Part 11 engine must not change this class's callers. */
@OptIn(ExperimentalCoroutinesApi::class)
class AssistantViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as ResQApplication

    private val knowledge: KnowledgeBase? by lazy {
        runCatching {
            application.assets.open("assistant/knowledge.json").bufferedReader().use { KnowledgeBase.parse(it.readText()) }
        }.getOrNull()
    }
    val engine: AssistantEngine = RuleBasedAssistantEngine({ knowledge })

    private val owner = MutableStateFlow<String?>(null)
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    val messages: StateFlow<List<UiMessage>> = owner.flatMapLatest { id ->
        if (id == null) flowOf(emptyList()) else app.chat.observe(id)
    }.map { rows -> rows.map { UiMessage(it.id, it.role == ChatRole.USER, it.text, it.urgent, it.call112) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var job: Job? = null

    val status = LocalLlm.status
    private val _streaming = MutableStateFlow<String?>(null)
    val streaming = _streaming.asStateFlow()

    fun bind(userId: String) {
        if (owner.value != userId) cancel()
        owner.value = userId
        viewModelScope.launch { LocalLlm.load(app) }
    }

    /** [topic] set: a quick-topic tap. Otherwise [text] is the typed question. */
    fun send(text: String, topic: Topic? = null) {
        val id = owner.value ?: return
        val shown = (topic?.label ?: text.trim()).take(MAX_INPUT_CHARS)
        if (shown.isEmpty() || _busy.value) return
        val lastBad = messages.value.indexOfLast {
            !it.fromUser && it.text.contains("more details", ignoreCase = true)
        }
        val clean = if (lastBad >= 0) messages.value.drop(lastBad + 1) else messages.value
        val history = clean.filter { it.fromUser || it.text.startsWith(AI_LABEL) }.takeLast(4)
        _busy.value = true
        job = viewModelScope.launch {
            var partial = ""
            try {
                app.chat.add(id, ChatRole.USER, shown)
                LocalLlm.load(app)
                if (LocalLlm.status.value == ModelStatus.UNAVAILABLE) {
                    val found = (withContext(Dispatchers.Default) {
                        engine.respond(AssistantRequest(shown, topic, ShelterSource { savedShelters() }))
                    } as? AssistantResult.Success)?.answer
                    val fallback = found?.let { AnswerText.display(it) } ?: "No reviewed guidance. In danger, call 112."
                    app.chat.add(id, ChatRole.ASSISTANT, "EMERGENCY FALLBACK (not AI). ${LocalLlm.error}\n\n$fallback",
                        found?.urgent ?: true, true)
                    return@launch
                }
                var keep = history
                while (!LocalLlm.generate(prompt(keep, shown)) { partial = it; _streaming.value = it }) {
                    check(keep.isNotEmpty()) { "That question is too long for the model." }
                    keep = keep.drop(1)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                app.chat.add(id, ChatRole.ASSISTANT, "Error: ${e.message}. In danger, call 112.", true, true)
            } finally {
                withContext(NonCancellable) {
                    if (partial.isNotBlank()) app.chat.add(id, ChatRole.ASSISTANT, AI_LABEL + partial)
                }
                _streaming.value = null
                _busy.value = false
            }
        }
    }

    /** Qwen ChatML. Control markers are stripped from all inserted text. */
    private fun prompt(history: List<UiMessage>, question: String): String {
        fun turn(role: String, text: String) = "<|im_start|>$role\n${text.replace("<|", "").replace("|>", "")}<|im_end|>\n"
        val system = "Give immediate, practical safety or first-aid steps for what the user describes. " +
            "Reply in one plain-text paragraph of 3 to 4 short sentences with no bullet points and no greeting. " +
            "Do not invent live road, shelter, or rescue status, and tell the user to call 112 for emergencies."
        val example = turn("user", "Smoke is filling the hallway outside my apartment.") +
            turn(
                "assistant",
                "Stay inside if the hallway has thick smoke, close the door, and block gaps with wet towels or cloth. " +
                    "Keep low near the floor where the air is clearer and move to a window or balcony to signal for help. " +
                    "Do not use elevators or open a door that feels hot. " +
                    "Call 112 right away and share your exact floor and room.",
            )
        return turn("system", system) + example +
            history.joinToString("") { turn(if (it.fromUser) "user" else "assistant", it.text.removePrefix(AI_LABEL).take(400)) } +
            turn("user", question) + "<|im_start|>assistant\n"
    }

    fun cancel() { job?.cancel() }

    /** Cached shelters only, as saved by Part 8. Never a network call. */
    private suspend fun savedShelters(): ShelterSnapshot? = app.shelters.cached()?.let { c ->
        ShelterSnapshot(c.fetchedAt, c.items.map { ShelterLine(it.name, it.address, it.isOpen, it.isDemo) })
    }

    fun clearHistory() {
        val id = owner.value ?: return
        cancel()
        viewModelScope.launch { app.chat.clear(id) }
    }

    override fun onCleared() {
        job?.cancel()
    }
}
