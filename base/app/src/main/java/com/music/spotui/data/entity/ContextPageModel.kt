package com.music.spotui.data.entity

/** Everything the album / playlist page shows, loaded by Spotify id. */
@kotlinx.serialization.Serializable
data class ContextPageModel(
    val uri: String,
    val type: String, // "album" | "playlist"
    val name: String,
    val coverUri: String,
    val description: String = "",
    val ownerName: String = "",
    val ownerAvatar: String = "",
    val ownerUri: String = "",
    val metaLine: String = "",
    val explicit: Boolean = false,
    val tracks: List<SongsModel> = emptyList(),
    val complete: Boolean = true,
    /** A Spotify Blend: its page shows the members and the taste match. */
    val isBlend: Boolean = false,
    /** A member who is not the owner and may leave (`canCancelMembership`). */
    val canLeave: Boolean = false,
    /** An album's release date as Spotify gives it (ISO 8601, or the year), and its record label. */
    val releaseDate: String = "",
    val label: String = "",
    /** Never restored from disk. Only a complete network snapshot may prune offline files. */
    @kotlinx.serialization.Transient val freshForSync: Boolean = false,
    @kotlinx.serialization.Transient val syncSession: Long? = null,
    /** A refresh was incomplete. An existing trusted copy stays playable, but is not fresh. */
    @kotlinx.serialization.Transient val partialRefresh: Boolean = false,
)
