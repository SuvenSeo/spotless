package com.music.spotui.extensions

import app.myspoti.extensions.Outcome

/** Stable display categories; provider-controlled details are not shown as user-facing errors. */
enum class SourceFailure(val label: String) {
    NO_MATCH("no source found this recording"),
    STARTING("source still starting"),
    INACTIVE("source not active"),
    COOLDOWN("source is temporarily cooling down"),
    BUSY("source is busy with another lookup"),
    TIMEOUT("source did not respond in time"),
    TEMPORARY("source temporarily unreachable"),
    UNVERIFIED("source did not verify a playable stream"),
    SIGN_IN("source requires sign-in"),
    NO_FLAC("no FLAC was reported"),
    INVALID_RESPONSE("source returned an unusable response"),
    STREAM_FAILED("offered audio could not start");

    /** A completed negative is the only evidence-based handoff; session backup is separate consent. */
    val confirmsFlacUnavailable: Boolean get() = this == NO_MATCH || this == NO_FLAC

    companion object {
        fun from(outcome: Outcome): SourceFailure = fromKey(outcome.key, outcome.detail)

        fun fromKey(key: String, detail: String? = null): SourceFailure = when (key) {
            "not-found" -> NO_MATCH
            "quality-unavailable", "quality_unavailable" -> NO_FLAC
            "sign-in" -> SIGN_IN
            "rate-limited", "server-down" -> COOLDOWN
            "unverified" -> UNVERIFIED
            "network" -> when {
                detail?.startsWith("Unverified:", ignoreCase = true) == true -> UNVERIFIED
                detail?.contains("timeout", true) == true || detail?.contains("timed out", true) == true -> TIMEOUT
                else -> TEMPORARY
            }
            "skipped" -> when {
                detail?.startsWith("inactive:", true) == true -> INACTIVE
                detail?.startsWith("set aside:", true) == true -> COOLDOWN
                detail?.startsWith("busy:", true) == true -> BUSY
                else -> UNVERIFIED
            }
            else -> INVALID_RESPONSE
        }

        /** A genuine miss is safe to cache only when every considered source said so. */
        fun aggregate(failures: List<SourceFailure>): SourceFailure = when {
            failures.isEmpty() -> INACTIVE
            failures.all { it == NO_MATCH } -> NO_MATCH
            failures.all { it == NO_MATCH || it == NO_FLAC } -> NO_FLAC
            else -> listOf(SIGN_IN, COOLDOWN, TIMEOUT, TEMPORARY, BUSY, STARTING, UNVERIFIED, INVALID_RESPONSE, STREAM_FAILED, INACTIVE)
                .firstOrNull { it in failures } ?: TEMPORARY
        }
    }
}
