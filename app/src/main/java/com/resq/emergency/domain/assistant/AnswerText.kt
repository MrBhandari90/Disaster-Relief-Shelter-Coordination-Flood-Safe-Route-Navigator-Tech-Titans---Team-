package com.resq.emergency.domain.assistant

/** Plain-text renderings of an answer: one for the screen/history, one for the voice. */
object AnswerText {
    fun display(a: AssistantAnswer): String = buildString {
        append(a.title)
        a.intro?.let { append("\n\n").append(it) }
        if (a.steps.isNotEmpty()) {
            append("\n\nDo:")
            a.steps.forEachIndexed { i, s -> append("\n${i + 1}. ").append(s) }
        }
        if (a.avoid.isNotEmpty()) {
            append("\n\nAvoid:")
            a.avoid.forEach { append("\n- ").append(it) }
        }
        if (a.shelterNote.isNotEmpty()) {
            append("\n\nShelters:")
            a.shelterNote.forEach { append("\n- ").append(it) }
        }
        if (a.kind == AnswerKind.GUIDANCE) append("\n\n").append(NOT_A_GUARANTEE)
        if (a.sources.isNotEmpty()) {
            append("\n\nSources" + (a.reviewedOn?.let { " (reviewed $it)" } ?: "") + ":")
            a.sources.forEach { append("\n- ${it.title}, ${it.publisher}. ${it.url}") }
        }
        append("\n\n").append(a.label)
    }

    /**
     * Speech for a stored or live display text: drops the source list (URLs) and the label,
     * and joins lines so the voice reads one flowing passage.
     */
    fun speechFromDisplay(display: String): String {
        var s = display
        for (marker in listOf("\n\nSources", "\n\n$OFFLINE_LABEL")) {
            val i = s.indexOf(marker)
            if (i >= 0) s = s.substring(0, i)
        }
        return s.replace(Regex("\\s*\\n\\s*"), " ").trim()
    }
}
