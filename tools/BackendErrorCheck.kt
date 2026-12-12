import com.resq.emergency.data.BackendErrorFormatter
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

fun main() {
    var checks = 0
    fun expect(label: String, condition: Boolean) {
        checks++
        check(condition) { "FAILED: $label" }
    }

    val cf530 = BackendErrorFormatter.formatHttpError(530, "error code: 1033")
    expect("530 tunnel offline", "Tunnel" in cf530 && "530" in cf530)

    val badGw = BackendErrorFormatter.formatHttpError(502)
    expect("502 gateway", "502" in badGw && "local backend" in badGw)

    val unauth = BackendErrorFormatter.formatHttpError(401)
    expect("401 auth", "Authentication" in unauth && "401" in unauth)

    val dns = BackendErrorFormatter.formatThrowable(RuntimeException("wrap", UnknownHostException("bad.host")))
    expect("DNS wrapped", "DNS" in dns)

    val ssl = BackendErrorFormatter.formatThrowable(SSLHandshakeException("cert mismatch"))
    expect("SSL handshake", "TLS" in ssl)

    val timeout = BackendErrorFormatter.formatThrowable(SocketTimeoutException("read timed out"))
    expect("Timeout", "timed out" in timeout)

    val refused = BackendErrorFormatter.formatThrowable(ConnectException("Connection refused"))
    expect("Connect refused", "Connection refused" in refused)

    println("BackendErrorCheck: $checks checks, 0 failures")
}

