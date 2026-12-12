import com.resq.emergency.domain.assistant.*
import kotlin.coroutines.*
import kotlin.coroutines.cancellation.CancellationException

var failures = 0
var count = 0
fun check(name: String, ok: Boolean) { count++; if (!ok) { failures++; println("FAIL $name") } }
/** Nothing here truly suspends, so the block completes synchronously. */
fun <T> run(block: suspend () -> T): T {
    var r: Result<T>? = null
    block.startCoroutine(Continuation(EmptyCoroutineContext) { r = it })
    return r!!.getOrThrow()
}

fun main(args: Array<String>) {
    val json = java.io.File(args[0]).readText()
    val kb = KnowledgeBase.parse(json)
    val engine = RuleBasedAssistantEngine({ kb }, clock = { 1_800_000_000_000L })
    fun ask(text: String, topic: Topic? = null, shelters: ShelterSource? = null): AssistantAnswer =
        (run { engine.respond(AssistantRequest(text, topic, shelters)) } as AssistantResult.Success).answer
    fun full(a: AssistantAnswer) = AnswerText.display(a) + " " + AnswerText.speechFromDisplay(AnswerText.display(a))

    // Knowledge base integrity
    check("9 usable entries", kb.usable.size == 9)
    check("cpr draft withheld", kb.withheld.map { it.id } == listOf("firstaid-cpr"))
    check("every usable entry has source and date", kb.usable.all { it.sourceIds.isNotEmpty() && it.reviewedOn.isNotBlank() && it.sourceIds.all { s -> kb.source(s) != null } })
    check("no usable step says it is safe to cross", kb.usable.flatMap { it.steps }.none { Regex("safe to cross|you can cross|cross the (flood|water)", RegexOption.IGNORE_CASE).containsMatchIn(it) })
    check("all quick topics covered", Topic.entries.all { t -> kb.usable.any { it.topic == t } })
    check("engine available", run { engine.availability() } == EngineAvailability.Available)
    check("engine label honest", engine.label == "Offline guidance" && OFFLINE_LABEL.contains("not AI-generated"))

    // Known questions
    val flood = ask("water is rising, can I cross the road?")
    check("flood guidance", flood.kind == AnswerKind.GUIDANCE && flood.title.startsWith("Flood") && flood.urgent)
    check("flood says do not enter floodwater", flood.steps.any { it.startsWith("Do not enter floodwater") })
    check("flood no guarantee line", AnswerText.display(flood).contains(NOT_A_GUARANTEE))
    check("flood cites NDMA with date", flood.sources.single().publisher.contains("National Disaster Management Authority") && flood.reviewedOn == "2026-12-12")
    check("plural/typo-free match", ask("Floods near my house").title.startsWith("Flood"))
    val trapped = ask("I am trapped under rubble")
    check("trapped calls 112", trapped.title == "Trapped person" && trapped.suggestCall112 && trapped.intro!!.startsWith("Call 112 now"))
    check("trapped never claims rescue", trapped.intro!!.contains("cannot confirm"))
    check("earthquake", ask("the ground is shaking, earthquake").title.startsWith("Earthquake"))
    check("power line", ask("a fallen power line is near me").title == "Electrical hazards")
    check("electric shock is first aid", ask("he got an electric shock").title == "First aid: electric shock")
    check("shock tells not to touch", ask("he got an electric shock").avoid.any { it.contains("touch") })
    check("bleeding", ask("heavy bleeding from his leg").title == "First aid: heavy bleeding")
    check("fire", ask("my clothes caught fire").title == "Fire and burns")
    val combo = ask("flood water and a fallen power line")
    check("two hazards combine", combo.title.contains("Flood") && combo.title.contains("Electrical"))
    check("deterministic", ask("flood") == ask("flood"))

    // Unknown, empty, draft
    val unknown = ask("how do I cook pasta")
    check("unknown is fallback without advice", unknown.kind == AnswerKind.FALLBACK && unknown.steps.isEmpty() && unknown.sources.isEmpty() && unknown.suggestCall112)
    check("unknown does not claim guidance label as AI", unknown.label == OFFLINE_LABEL)
    check("empty text fallback", ask("   ").kind == AnswerKind.FALLBACK)
    val cpr = ask("he is not breathing, do cpr")
    check("draft never shown", cpr.kind == AnswerKind.FALLBACK && cpr.steps.isEmpty() && cpr.urgent && cpr.suggestCall112 && !full(cpr).contains("DRAFT"))
    check("draft fallback says call 112", cpr.intro!!.contains("call 112"))

    // Quick topics
    check("flood topic shows urgent entry", ask("", Topic.FLOOD).title.startsWith("Flood: what to do"))
    check("first aid topic is a menu", ask("", Topic.FIRST_AID).kind == AnswerKind.MENU && ask("", Topic.FIRST_AID).intro!!.contains("electric shock"))
    for (t in listOf(Topic.TRAPPED, Topic.EARTHQUAKE, Topic.ELECTRICAL, Topic.EVACUATION)) check("topic $t", ask("", t).kind == AnswerKind.GUIDANCE)

    // Shelter data: only when needed, with timestamp and stale status
    val now = 1_800_000_000_000L
    val line = { n: String, demo: Boolean -> ShelterLine(n, "Road 1", true, demo) }
    var calls = 0
    val fresh = ShelterSource { calls++; ShelterSnapshot(now - 60_000, listOf(line("B School", false), line("A Hall", false), line("Demo", true), line("C", false), line("D", false))) }
    val evac = ask("where to go, evacuate", shelters = fresh)
    check("fresh shelters shown", evac.shelterNote.first().startsWith("Saved shelter list from") && !evac.shelterNote.first().contains("OUTDATED"))
    check("demo shelters excluded, max 3, sorted", evac.shelterNote.drop(2).map { it.substringBefore(',') } == listOf("A Hall", "B School", "C"))
    check("no capacity invented", evac.shelterNote.none { Regex("bed|capacity: \\d|space for", RegexOption.IGNORE_CASE).containsMatchIn(it.replace("cannot confirm capacity", "")) })
    check("source not called for earthquake", run { calls = 0; ask("earthquake", shelters = fresh); calls } == 0)
    check("earthquake has no shelter note", ask("earthquake", shelters = fresh).shelterNote.isEmpty())
    val old = ShelterSource { ShelterSnapshot(now - 10L * 24 * 3600 * 1000, listOf(line("A", false))) }
    check("stale flagged", ask("evacuate", shelters = old).shelterNote.first().contains("OUTDATED"))
    check("missing cache says so", ask("evacuate", shelters = ShelterSource { null }).shelterNote.single().startsWith("No saved shelter list"))
    check("no source says so", ask("evacuate").shelterNote.single().startsWith("No saved shelter list"))
    check("only demo shelters = none", ask("evacuate", shelters = ShelterSource { ShelterSnapshot(now, listOf(line("Demo", true))) }).shelterNote.single().startsWith("No saved shelter list"))
    check("broken cache read does not crash", ask("evacuate", shelters = ShelterSource { throw IllegalStateException("x") }).shelterNote.single().startsWith("No saved shelter list"))
    check("clock behind save time is stale", ask("evacuate", shelters = ShelterSource { ShelterSnapshot(now + 5_000_000, listOf(line("A", false))) }).shelterNote.first().contains("OUTDATED"))

    // Cancellation passes through
    var cancelled = false
    try { run { engine.respond(AssistantRequest("evacuate", null, ShelterSource { throw CancellationException("stop") })) } } catch (e: CancellationException) { cancelled = true }
    check("cancellation propagates", cancelled)

    // Errors and availability
    val broken = RuleBasedAssistantEngine({ null })
    check("unreadable kb fails clearly", (run { broken.respond(AssistantRequest("flood")) } as AssistantResult.Failure).error == AssistantError.KNOWLEDGE_UNREADABLE)
    check("unreadable kb unavailable", run { broken.availability() } is EngineAvailability.Unavailable)
    var bad = false
    try { KnowledgeBase.parse("{ not json") } catch (e: IllegalArgumentException) { bad = true }
    check("malformed json rejected", bad)
    val noSource = KnowledgeBase.parse("""{"version":1,"sources":[],"entries":[
      {"id":"a","topic":"FLOOD","title":"A","status":"reviewed","reviewedOn":"2026-01-01","steps":["x"],"sourceIds":["ghost"],"keywords":["flood"]},
      {"id":"b","topic":"FLOOD","title":"B","status":"reviewed","reviewedOn":"","steps":["x"],"sourceIds":[],"keywords":["flood"]}]}""")
    check("unknown source / missing date withheld", noSource.usable.isEmpty() && noSource.withheld.size == 2)
    check("nothing usable -> unavailable", run { RuleBasedAssistantEngine({ noSource }).availability() } is EngineAvailability.Unavailable)

    // Speech text
    val speech = AnswerText.speechFromDisplay(AnswerText.display(flood))
    check("speech has no urls or label", !speech.contains("http") && !speech.contains("Sources") && !speech.contains("AI-generated") && speech.contains("1. ") && !speech.contains("\n"))
    check("speech keeps the no-guarantee line", speech.contains(NOT_A_GUARANTEE))
    check("display lists sources", AnswerText.display(flood).contains("https://ddma.delhi.gov.in"))

    // Offline voice choice
    fun v(n: String, t: String, net: Boolean = false, inst: Boolean = true, q: Int = 300) = VoiceInfo(n, t, net, inst, q)
    check("no voices", pickOfflineVoice(emptyList()) == null)
    check("network-only voice refused", pickOfflineVoice(listOf(v("a", "en-IN", net = true))) == null)
    check("not-installed voice refused", pickOfflineVoice(listOf(v("a", "en-IN", inst = false))) == null)
    check("prefers en-IN", pickOfflineVoice(listOf(v("us", "en-US", q = 500), v("in", "en_IN")))!!.name == "in")
    check("falls back to other English", pickOfflineVoice(listOf(v("us", "en-US"), v("hi", "hi-IN")))!!.name == "us")
    check("non-English only refused", pickOfflineVoice(listOf(v("hi", "hi-IN"))) == null)
    check("quality tie-break", pickOfflineVoice(listOf(v("lo", "en-IN", q = 200), v("hi", "en-IN", q = 400)))!!.name == "hi")

    println("$count checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
