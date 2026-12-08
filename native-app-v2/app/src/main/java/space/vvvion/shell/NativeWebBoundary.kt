package space.vvvion.shell

import java.net.URI

/** The fallback browser is restricted to the selected HTTPS origin, including redirects. */
internal fun allowedWebGateDestination(origin: String, url: String): Boolean {
    if (origin != NativeApi.MAIN && origin != NativeApi.MIRROR) return false
    return runCatching {
        val target = URI(url)
        target.scheme.equals("https", ignoreCase = true) &&
            target.host.equals(URI(origin).host, ignoreCase = true) &&
            target.rawUserInfo == null && (target.port == -1 || target.port == 443)
    }.getOrDefault(false)
}

