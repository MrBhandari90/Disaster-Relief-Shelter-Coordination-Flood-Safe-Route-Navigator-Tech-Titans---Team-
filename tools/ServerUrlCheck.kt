import com.resq.emergency.data.ServerUrlValidator

var failures = 0
var count = 0
fun check(name: String, ok: Boolean) { count++; if (!ok) { failures++; println("FAIL $name") } }

fun main() {
    check("https normalized with trailing slash",
        ServerUrlValidator.normalize("https://example.trycloudflare.com", allowHttp = false).getOrNull() ==
            "https://example.trycloudflare.com/")
    check("http allowed in debug",
        ServerUrlValidator.normalize("http://192.168.0.208:8000", allowHttp = true).getOrNull() ==
            "http://192.168.0.208:8000/")
    check("http rejected in release",
        ServerUrlValidator.normalize("http://192.168.0.208:8000", allowHttp = false).isFailure)
    check("spaces rejected",
        ServerUrlValidator.normalize("https://bad host.com", allowHttp = true).isFailure)
    check("query rejected",
        ServerUrlValidator.normalize("https://example.com/?a=1", allowHttp = true).isFailure)
    check("missing scheme rejected",
        ServerUrlValidator.normalize("example.trycloudflare.com", allowHttp = true).isFailure)
    println("$count checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}

