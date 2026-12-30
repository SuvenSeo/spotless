package app.myspoti.extensions

/** Bounded, per-attempt lookup evidence. No provider response text, URLs, or credential values. */
object PlaybackTrace {
    private val event = Regex("""\[Lossless FLAC\] trace-v1 ([1-9][0-9]{0,11}) ([a-z_]{1,18}) ([0-9]{1,5}) ([a-z0-9+-]{1,400})""")
    private val providers = setOf("netease", "tidal", "qobuz", "qobuz_backup", "deezer", "qqmusic", "amazon", "jiosaavn", "youtube", "lookup")
    private val reasons = setOf(
        "descriptor", "empty-catalog", "unclassified", "provider-error", "catalog-no-verified-match",
        "match-title", "match-artist", "match-edition", "match-duration", "match-isrc", "match-metadata",
        "http-response", "other-http-response", "rate-limited", "http-timeout", "transport-error", "transport-timeout",
        "app-data-saver", "host-policy-refusal", "budget-exhausted", "expired-link", "media-probe-failed", "lossy-only", "unknown-format",
        "cooldown", "no-eligible-source", "short-circuited", "no-verified-stream",
        "http-401", "http-403", "endpoint-404", "endpoint-410",
    )
    private val upstream = Regex("upstream-5[0-9]{2}")
    private val addresses = Regex("""(?i)\b(?:https?|wss?)://[^\s"'<>]+""")

    data class Lane(val provider: String, val elapsedMs: Int, val reasons: List<String>)

    fun parse(line: String): Pair<Long, Lane>? {
        if (line.length > 464) return null
        val values = event.matchEntire(line)?.groupValues ?: return null
        val provider = values[2].takeIf { it in providers } ?: return null
        val flags = values[4].split('+').distinct()
        if (flags.size > 16 || flags.any { it !in reasons && !upstream.matches(it) }) return null
        return values[1].toLong() to Lane(provider, values[3].toInt(), flags)
    }

    private fun clean(raw: String?, limit: Int): String = raw.orEmpty()
        .replace(addresses, "[url]").map { if (it.isISOControl()) ' ' else it }.joinToString("").take(limit)

    internal fun summary(a: PlayAttempt): String = buildString {
        val stage = when {
            a.error != null -> "player error reported"
            a.detected != null -> "decoder format reported"
            a.open?.ok == false -> "stream open failed"
            a.open?.ok == true -> "stream opened; decoder not reported"
            a.chosen != null -> "descriptor offered; stream open not reported"
            a.fallback != null && a.asked.isEmpty() -> "routing stopped before lookup"
            a.asked.isNotEmpty() -> "lookup ended without a playable descriptor"
            else -> "no lookup result recorded (pending or interrupted)"
        }
        append("#${a.id} ${clean(a.title, 96)} | $stage")
        a.route?.let { append(" | ${clean(it, 90)}") }
        a.catalog?.let { append(" | ${clean(it, 125)}") }
        a.chosen?.let { append(" | source=${clean(it, 70)}") }
        a.announced?.let { append(" | declared=${clean(it, 85)}") }
        a.open?.let { append(" | open=${if (it.ok) "ok" else "failed"} ${it.ms}ms${it.httpStatus?.let { code -> " HTTP $code" }.orEmpty()}") }
        a.detected?.let { append(" | decoded=${clean(it, 95)}") }
        a.fallback?.let { append(" | next=${clean(it, 140)}") }
        a.error?.let { append(" | error=${clean(it.substringBefore(':'), 55)}") }
    }

    fun report(attempts: List<PlayAttempt>): List<Pair<String, String>> = buildList {
        val foreground = attempts.filterNot { it.ahead }
        add("attempts" to "${foreground.size} recent foreground; ${attempts.size - foreground.size} prefetch (kept separate)")
        foreground.take(12).forEach { a ->
            add("play attempt" to summary(a))
            if (a.asked.isNotEmpty()) add("extension" to a.asked.take(6).joinToString(" | ") {
                "${clean(it.extension, 65)}=${clean(it.outcome, 30)} ${it.ms}ms"
            })
            if (a.lanes.isNotEmpty()) {
                val flags = a.lanes.flatMap { it.reasons }.toSet()
                val hints = buildList {
                    if ("app-data-saver" in flags) add("data saver blocked a request")
                    if ("http-401" in flags || "http-403" in flags || "host-policy-refusal" in flags) add("request refused")
                    if ("rate-limited" in flags || "cooldown" in flags) add("rate limit or cooldown")
                    if (flags.any { it.startsWith("upstream-") || it.endsWith("-timeout") || it == "transport-error" }) add("connection or provider failure")
                    if ("empty-catalog" in flags || "catalog-no-verified-match" in flags) add("catalog did not verify the recording")
                    if ("media-probe-failed" in flags || "expired-link" in flags || "lossy-only" in flags) add("candidate did not verify as playable FLAC")
                }
                if (hints.isNotEmpty()) add("observed" to hints.joinToString("; "))
                add("provider" to a.lanes.joinToString(" | ") {
                    "${it.provider} ${it.elapsedMs}ms: ${it.reasons.joinToString("+")}"
                })
            } else if (a.asked.any { it.extension == "audio.lossless.flac" }) {
                add("provider" to "No per-provider trace received (earlier extension, timeout, or source not run).")
            }
        }
    }
}
