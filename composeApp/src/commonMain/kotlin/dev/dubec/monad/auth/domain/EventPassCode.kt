package dev.dubec.monad.auth.domain

/**
 * The code inside an event QR (2026-12-09).
 *
 * The printed QR holds `https://monad.dubec.dev/p/<code>`. A visitor can also type the code. Both
 * normalise to the same lowercase code, by the rule the server applies (`App\Access\AccessPassCode`):
 * the last non-empty path segment of a URL, or the text itself, trimmed and lowercased, and then
 * only `[a-z0-9-]{8,64}` counts as a code. Anything else (a lab marker, a device sticker) is null,
 * so the join screen can say "this is not an event code" without a round trip.
 */
object EventPassCode {
    private val CODE = Regex("^[a-z0-9-]{8,64}$")

    fun parse(scanned: String): String? {
        var text = scanned.trim().lowercase()
        if (text.isEmpty()) return null
        if ("://" in text) {
            val afterScheme = text.substringAfter("://")
            val path = afterScheme.substringAfter('/', missingDelimiterValue = "")
                .substringBefore('?')
                .substringBefore('#')
            text = path.split('/').lastOrNull { it.isNotEmpty() } ?: ""
        }
        return if (CODE.matches(text)) text else null
    }
}
