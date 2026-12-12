import com.resq.emergency.data.offline.*
import java.io.IOException
import kotlin.coroutines.*

var failures = 0
var count = 0
fun check(name: String, ok: Boolean) { count++; if (!ok) { failures++; println("FAIL $name") } }
/** The fakes never suspend, so the block completes synchronously. */
fun <T> run(block: suspend () -> T): T {
    var r: Result<T>? = null
    block.startCoroutine(Continuation(EmptyCoroutineContext) { r = it })
    return r!!.getOrThrow()
}
class Http(val code: Int) : Exception()

fun main() {
    var sent = 0
    fun go(token: String?, account: String? = "a", id: String? = "srv1", fail: Exception? = null) = run {
        attempt(token, "a", { account }, { sent++; fail?.let { throw it }; id ?: "" },
            { it }, { (it as? Http)?.code })
    }
    check("delivered on ack", go("t").outcome == Outcome.RECEIVED)
    sent = 0
    check("no token pauses", go(null).outcome == Outcome.PAUSED && sent == 0)
    check("other account never sends", go("t", account = "b").outcome == Outcome.PAUSED && sent == 0)
    check("non-ResQ account answer retries", go("t", account = null).outcome == Outcome.RETRY_LATER && sent == 0)
    check("answer without id is not delivery", go("t", id = null).outcome == Outcome.RETRY_LATER)
    check("offline retries", go("t", fail = IOException()).outcome == Outcome.RETRY_LATER)
    check("garbled answer retries", go("t", fail = IllegalStateException()).outcome == Outcome.RETRY_LATER)
    check("401 pauses", go("t", fail = Http(401)).outcome == Outcome.PAUSED)
    for (c in listOf(408, 429, 500, 503)) check("retry $c", outcomeForHttp(c) == Outcome.RETRY_LATER)
    for (c in listOf(403, 409, 422)) check("permanent $c", outcomeForHttp(c) == Outcome.STOP)
    var header = ""
    run { attempt("tok", "a", { "a" }, { header = it; "x" }, { it }, { null }) }
    check("send uses the checked token", header == "Bearer tok")
    check("fresh", !isStale(1_000, 2_000, 5_000))
    check("old", isStale(1_000, 10_000, 5_000))
    check("clock moved back", isStale(10_000, 1_000, 5_000))
    check("never synced", isStale(0, 1, 5_000))
    check("partial keeps cache", !isCompleteDownload(100, 150))
    check("complete replaces", isCompleteDownload(150, 150) && isCompleteDownload(0, 0))
    check("expired", isExpired("2020-01-01T00:00:00Z", 1_700_000_000_000))
    check("unexpired", !isExpired("2099-01-01T00:00:00.123456Z", 1_700_000_000_000))
    check("no expiry", !isExpired(null, 1))
    println("$count checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
