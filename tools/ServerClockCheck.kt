import com.resq.emergency.data.ServerClock

fun main() {
    var checks = 0
    fun expect(label: String, condition: Boolean) {
        checks++
        check(condition) { "FAILED: $label" }
    }

    val devNow = 1_797_122_910_000L // e.g. phone clock 5.5h ahead
    val serverNow = devNow - 19_800_000L // true UTC 5.5h earlier

    ServerClock.recordServerTime((devNow - 19_800_000L).toString(), "Sun, 13 Dec 2026 00:55:27 GMT", devNow)
    expect("X-ResQ-Server-Date takes precedence over edge Date", ServerClock.hasLargeSkew())

    // Simulate +5.5h offset explicitly for deterministic comparison
    ServerClock.setOffsetForTest(-19_800_000L, true)
    val skewedFix = devNow - 5_000L // captured 5s ago on skewed clock
    val normalizedSkewed = ServerClock.normalizeForServer(skewedFix, devNow)
    expect("skewed fix mapped to serverNow - 5s", normalizedSkewed == serverNow - 5_000L)

    // GPS satellite fix already in real server UTC
    val gpsFix = serverNow - 10_000L
    val normalizedGps = ServerClock.normalizeForServer(gpsFix, devNow)
    expect("real UTC GPS fix preserved", normalizedGps == gpsFix)

    println("ServerClockCheck: $checks checks, 0 failures")
}

