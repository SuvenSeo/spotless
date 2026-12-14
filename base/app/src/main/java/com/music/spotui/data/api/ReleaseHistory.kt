/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.api

internal data class VersionNotes(val version: String, val notes: String)

internal data class ReleaseHistoryView(
    val since: String?,
    val sections: List<VersionNotes>,
)

internal object ReleaseHistory {
    internal const val BEGIN = "<!-- spotless-release-history-v1"
    internal const val END = "-->"
    private const val MAX_SECTIONS = 16
    private const val MAX_SECTION_LENGTH = 1800
    private const val MAX_HISTORY_LENGTH = 30_000
    private val numericVersion = Regex("[0-9]{1,5}\\.[0-9]{1,5}\\.[0-9]{1,5}")

    fun stable(version: String) = numericVersion.matches(version)

    /** The public release text remains compatible with older updaters. No additional network request. */
    fun payload(body: String): String = body.substringAfter(BEGIN + "\n", "")
        .substringBefore(END, "").trim().takeIf { it.length <= MAX_HISTORY_LENGTH }.orEmpty()

    private fun parse(raw: String): List<VersionNotes> {
        if (raw.length > MAX_HISTORY_LENGTH) return emptyList()
        val sections = mutableListOf<VersionNotes>()
        var version: String? = null
        val lines = mutableListOf<String>()
        fun flush() {
            val v = version ?: return
            val notes = lines.joinToString("\n").trim()
            if (notes.isNotEmpty() && notes.length <= MAX_SECTION_LENGTH) sections.add(VersionNotes(v, notes))
        }
        for (line in raw.lineSequence()) {
            if (line.startsWith("## ")) {
                flush()
                version = line.removePrefix("## ").trim().takeIf(::stable)
                lines.clear()
            } else if (version != null) lines.add(line)
        }
        flush()
        return sections.distinctBy { it.version }
            .sortedWith { a, b ->
                when {
                    UpdateChecker.isNewer(a.version, b.version) -> -1
                    UpdateChecker.isNewer(b.version, a.version) -> 1
                    else -> 0
                }
            }.take(MAX_SECTIONS)
    }

    /** Always use the exact target notes for the first section. Earlier sections are presentation only. */
    fun view(target: String, notes: String, previous: String?, raw: String): ReleaseHistoryView? {
        if (!stable(target) || notes.isBlank()) return null
        val cutoff = previous?.takeIf { stable(it) && UpdateChecker.isNewer(target, it) }
        val candidates = parse(raw)
        // Do not label a truncated or unknown window as a complete list of changes since that version.
        val knownCutoff = cutoff?.takeIf { v -> candidates.any { it.version == v } }
        val earlier = candidates.filter { item ->
            UpdateChecker.isNewer(target, item.version) &&
                (cutoff == null || UpdateChecker.isNewer(item.version, cutoff))
        }
        if (earlier.isEmpty()) return null
        return ReleaseHistoryView(knownCutoff, listOf(VersionNotes(target, notes)) + earlier)
    }
}
