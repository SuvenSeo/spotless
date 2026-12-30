package com.music.spotui.data.preferences

import android.content.Context
import com.music.spotui.data.index.LibraryIndex
import com.music.spotui.data.entity.ArtistsModel
import com.music.spotui.data.entity.LibraryEntry
import org.json.JSONArray
import org.json.JSONObject

// The legacy unscoped cache has no reliable owner. Only use a confirmed profile.
private fun profileCache(context: Context, session: Long?) = session?.let {
    LibraryIndex.directory(it)?.let { dir ->
        context.getSharedPreferences("LibraryCache_${dir.name}", Context.MODE_PRIVATE)
    }
}

fun cacheLibraryEntries(context: Context, entries: List<LibraryEntry>, session: Long? = LibraryIndex.session) {
    val prefs = profileCache(context, session) ?: return
    val json = JSONArray().apply {
        entries.forEach { e ->
            put(JSONObject().apply {
                put("spotifyId", e.spotifyId)
                put("name", e.name)
                put("subtitle", e.subtitle)
                put("coverUri", e.coverUri)
                put("isPlaylist", e.isPlaylist)
                put("artists", e.artists)
                put("folderUri", e.folderUri)
                put("childCount", e.childCount)
                put("ownerUri", e.ownerUri)
            })
        }
    }.toString()
    prefs.edit().putString("entries", json).apply()
}

fun getCachedLibraryEntries(context: Context, session: Long? = LibraryIndex.session): List<LibraryEntry> = runCatching {
    val raw = profileCache(context, session)?.getString("entries", null) ?: return emptyList()
    val arr = JSONArray(raw)
    (0 until arr.length()).map { i ->
        arr.getJSONObject(i).let { o ->
            LibraryEntry(
                spotifyId = o.getString("spotifyId"),
                name = o.getString("name"),
                subtitle = o.getString("subtitle"),
                coverUri = o.getString("coverUri"),
                isPlaylist = o.getBoolean("isPlaylist"),
                artists = o.optString("artists", ""),
                folderUri = o.optString("folderUri", ""),
                childCount = o.optInt("childCount", 0),
                ownerUri = o.optString("ownerUri", ""),
            )
        }
    }
}.getOrDefault(emptyList()).takeIf { session != null && session == LibraryIndex.session }.orEmpty()

fun cacheFollowedArtists(context: Context, artists: List<ArtistsModel>, session: Long? = LibraryIndex.session) {
    val prefs = profileCache(context, session) ?: return
    val json = JSONArray().apply {
        artists.forEach { a ->
            put(JSONObject().apply {
                put("name", a.name)
                put("coverUri", a.coverUri)
                put("id", a.id)
            })
        }
    }.toString()
    prefs.edit().putString("followedArtists", json).apply()
}

fun getCachedFollowedArtists(context: Context, session: Long? = LibraryIndex.session): List<ArtistsModel> = runCatching {
    val raw = profileCache(context, session)?.getString("followedArtists", null) ?: return emptyList()
    val arr = JSONArray(raw)
    (0 until arr.length()).map { i ->
        arr.getJSONObject(i).let { o ->
            ArtistsModel(
                name = o.getString("name"),
                coverUri = o.getString("coverUri"),
                id = o.optString("id", ""),
            )
        }
    }
}.getOrDefault(emptyList()).takeIf { session != null && session == LibraryIndex.session }.orEmpty()
