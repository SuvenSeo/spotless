package com.music.spotui.data.scrobble

import android.content.Context
import android.content.Intent
import app.myspoti.host.android.Logbook
import app.myspoti.host.android.MyspotiRuntime
import com.music.spotui.data.local.ListenHistory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant

/**
 * The listen history as a file: CSV for a spreadsheet, JSON for a script. It carries every play
 * kept on the phone (skips included) and whether it counted, so a listener can take their own
 * history elsewhere. Nothing is uploaded: the file is handed to the share sheet.
 */
object HistoryExport {
    enum class Format(val extension: String, val mime: String) { CSV("csv", "text/csv"), JSON("json", "application/json") }

    private val COLUMNS = listOf(
        "started_at", "ended_at", "title", "artist", "album", "track_uri", "context_uri",
        "source", "listened_ms", "duration_ms", "skipped", "counted",
    )

    fun csv(listens: List<ListenHistory.Listen>): String = buildString { writeCsv(listens, this) }

    /** Row by row: with Spotify's own history joined, the whole file is too large to build in memory first. */
    private fun writeCsv(listens: List<ListenHistory.Listen>, out: Appendable) {
        out.append(COLUMNS.joinToString(",")).append('\n')
        listens.forEach { l ->
            out.append(listOf(
                iso(l.startedAtMs),
                iso(l.endedAtMs),
                l.title,
                l.artist,
                l.album,
                l.key,
                l.context,
                l.source.name,
                l.playedMs.toString(),
                l.durationMs?.toString().orEmpty(),
                l.skipped?.toString().orEmpty(),
                l.counted.toString(),
            ).joinToString(",") { escape(it) }).append('\n')
        }
    }

    fun json(listens: List<ListenHistory.Listen>): String = buildString { writeJson(listens, this) }

    private fun writeJson(listens: List<ListenHistory.Listen>, out: Appendable) {
        out.append("{\"listens\": [")
        listens.forEachIndexed { i, l ->
            out.append(if (i == 0) "\n" else ",\n").append(JSONObject()
                .put("started_at", iso(l.startedAtMs))
                .put("ended_at", iso(l.endedAtMs))
                .put("title", l.title)
                .put("artist", l.artist)
                .put("artists", JSONArray(l.artists))
                .put("album", l.album)
                .put("track_uri", l.key)
                .put("context_uri", l.context)
                .put("source", l.source.name)
                .put("listened_ms", l.playedMs)
                .put("duration_ms", l.durationMs ?: JSONObject.NULL)
                .put("skipped", l.skipped ?: JSONObject.NULL)
                .put("counted", l.counted).toString())
        }
        out.append("\n]}\n")
    }

    /** Writes the history to the app's shared cache, away from the main thread, then opens the share sheet. */
    fun share(context: Context, format: Format) {
        MyspotiRuntime.scope.launch {
            val file = withContext(Dispatchers.IO) { runCatching { write(context, format) } }
                .onFailure { Logbook.log("history export failed: ${it.javaClass.simpleName}") }.getOrNull() ?: return@launch
            runCatching {
                val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = format.mime
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    private fun write(context: Context, format: Format): File {
        val listens = ListenHistory.everything()
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val file = File(dir, "spotless-history-${java.time.LocalDate.now()}.${format.extension}")
        file.bufferedWriter().use { if (format == Format.CSV) writeCsv(listens, it) else writeJson(listens, it) }
        return file
    }

    private fun iso(ms: Long): String = Instant.ofEpochMilli(ms).toString()

    private fun escape(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + value.replace("\"", "\"\"") + "\"" else value
}
