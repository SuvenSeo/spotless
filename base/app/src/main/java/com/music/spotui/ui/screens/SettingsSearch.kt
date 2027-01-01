package com.music.spotui.ui.screens

import app.myspoti.engine.R
import com.music.spotui.ui.immersive.StudioLayout
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.navigation.transferRoute

/** One row Settings' search finds: its title, its description (0: none) and where it is ([place]). */
internal class SettingsEntry(
    val title: Int,
    val detail: Int,
    val place: String,
    val aliases: List<Int> = emptyList(),
    val group: String? = null,
    /** A page outside Settings that the row opens: a hit goes straight there. */
    val route: String? = null,
)

internal const val SettingsSearchGroupKey = "settings_search_group"

/**
 * What the search button of Settings looks through, in both looks: the rows of every page, by
 * their title and description in the app's language. A hit opens the page (Immersive: a
 * `SettingsPage` name) or the tab (Classic: its index, or `transitions` for that page) it is on.
 * Kept by hand with the pages: a row added to a page is added here too (SettingsSearchTest reads
 * the Immersive pages' source and fails on a row that is missing).
 */
internal object SettingsSearch {
    val immersive: List<SettingsEntry> = listOfNotNull(
        SettingsEntry(R.string.settings_sources_tab, 0, "Sources"),
        // Previous names lead to the one switch in Playback, not to the retired options page.
        SettingsEntry(R.string.settings_smooth_transitions_title, R.string.settings_smooth_transitions_detail, "Playback", listOf(
            R.string.settings_transitions_title, R.string.settings_crossfade_title, R.string.settings_automix_title,
        )),
        SettingsEntry(R.string.accounts_title, 0, "Accounts"),
        SettingsEntry(R.string.extensions_title, R.string.extensions_row_detail, "Sources"),
        SettingsEntry(R.string.sources_flac_name, R.string.sources_flac_detail, "Playback"),
        SettingsEntry(R.string.flac_only_title, R.string.flac_only_detail, "Playback"),
        SettingsEntry(R.string.strict_lossless_title, R.string.strict_lossless_detail, "Playback"),
        SettingsEntry(R.string.parallel_flac_title, R.string.parallel_flac_detail, "Playback"),
        SettingsEntry(R.string.settings_autoplay_title, R.string.settings_autoplay_detail, "Playback"),
        SettingsEntry(R.string.settings_release_notify, R.string.settings_release_notify_detail, "Playback"),
        SettingsEntry(R.string.myspoti_shuffle_title, R.string.myspoti_shuffle_detail, "Playback"),
        SettingsEntry(R.string.equalizer_title, R.string.equalizer_settings_detail, "Equalizer"),
        SettingsEntry(R.string.equalizer_compatible_output, R.string.equalizer_compatible_output_detail, "Equalizer", group = "compatible_output"),
        SettingsEntry(R.string.equalizer_speed, R.string.equalizer_speed_detail, "Equalizer", group = "speed"),
        SettingsEntry(R.string.settings_pitch_title, R.string.settings_pitch_info, "Equalizer", group = "speed"),
        SettingsEntry(R.string.equalizer_skip_silence, R.string.equalizer_skip_silence_detail, "Equalizer", group = "silences"),
        SettingsEntry(R.string.quality_max_title, R.string.quality_max_detail, "Playback", group = "quality"),
        SettingsEntry(R.string.quality_streaming_wifi_title, R.string.settings_network_override_search, "StreamingWifi"),
        SettingsEntry(R.string.quality_streaming_cell_title, R.string.settings_network_override_search, "StreamingCell"),
        SettingsEntry(R.string.history_title, R.string.history_detail, "History"),
        SettingsEntry(R.string.history_hub_title, R.string.history_hub_detail, "History", route = com.music.spotui.ui.navigation.YourHistoryRoute.route),
        SettingsEntry(R.string.history_quiet_title, R.string.history_quiet_detail, "History", route = com.music.spotui.ui.navigation.YourHistoryRoute.route),
        SettingsEntry(R.string.history_import_title, R.string.history_import_detail, "History", route = com.music.spotui.ui.navigation.YourHistoryRoute.route),
        SettingsEntry(R.string.history_trip_title, R.string.history_trip_detail, "History", route = com.music.spotui.ui.navigation.TripSoundtrackRoute.route),
        SettingsEntry(R.string.settings_keep_playing_title, R.string.settings_keep_playing_detail, "Playback"),
        SettingsEntry(R.string.settings_headset_skip_title, R.string.settings_headset_skip_detail, "Playback"),
        SettingsEntry(R.string.settings_connect_mirror_title, R.string.settings_connect_mirror_detail, "Playback"),
        SettingsEntry(R.string.settings_download_sync_title, R.string.settings_download_sync_detail, "Playback"),
        SettingsEntry(R.string.live_radio_settings_title, R.string.live_radio_settings_detail, "Playback"),
        SettingsEntry(R.string.hidden_songs_title, R.string.hidden_songs_detail, "Playback"),
        SettingsEntry(R.string.queue_ways_title, R.string.queue_ways_detail, "Playback"),
        SettingsEntry(R.string.ask_library_settings_title, R.string.ask_library_settings_detail, "Playback"),
        SettingsEntry(R.string.playlist_doctor_settings_title, R.string.playlist_doctor_settings_detail, "Playback"),
        SettingsEntry(R.string.home_arrange_title, R.string.home_arrange_settings_detail, "Playback"),
        SettingsEntry(R.string.mix_title, R.string.mix_intro, "Playback"),
        SettingsEntry(R.string.immersive_setting_spoken_intros, R.string.settings_dj_detail, "Playback"),
        SettingsEntry(R.string.lyrics_word_sync_title, 0, "Lyrics"),
        SettingsEntry(R.string.lyrics_extra_title, 0, "Lyrics"),
        SettingsEntry(R.string.settings_lyrics_keep_awake_title, R.string.settings_lyrics_keep_awake_detail, "Lyrics"),
        SettingsEntry(R.string.lyrics_romanization, R.string.settings_lyrics_romanization_detail, "Lyrics"),
        SettingsEntry(R.string.lyrics_translation_title, R.string.lyrics_translation_detail, "Lyrics"),
        SettingsEntry(R.string.downloads_source_row_title, 0, "Downloads", group = "source"),
        SettingsEntry(R.string.quality_download_title, R.string.quality_download_detail, "DownloadQuality"),
        SettingsEntry(R.string.settings_download_lyrics_title, R.string.settings_download_lyrics_detail, "Downloads"),
        SettingsEntry(R.string.settings_storage_clear_cache, 0, "Storage"),
        SettingsEntry(R.string.download_scan_action, R.string.download_scan_detail, "Storage", group = "download-check"),
        SettingsEntry(R.string.settings_item_remove_downloads_title, 0, "Storage"),
        SettingsEntry(R.string.energy_saver_title, R.string.energy_saver_summary, "Data"),
        SettingsEntry(R.string.data_saver_title, R.string.data_saver_summary, "Data"),
        SettingsEntry(R.string.background_playback_title, 0, "Data"),
        SettingsEntry(R.string.history_clear_title, 0, "Data", group = "content-and-history"),
        SettingsEntry(R.string.content_hide_explicit_title, 0, "Data", group = "content-and-history"),
        SettingsEntry(R.string.content_hide_ai_title, 0, "Data", group = "content-and-history"),
        SettingsEntry(R.string.content_hide_podcasts_title, 0, "Data", group = "content-and-history"),
        SettingsEntry(R.string.settings_backup_import, R.string.settings_backup_import_detail, "Data", group = "settings-backup"),
        SettingsEntry(R.string.settings_backup_export, R.string.settings_backup_detail, "Data", group = "settings-backup"),
        SettingsEntry(R.string.settings_look_title, 0, "Display"),
        SettingsEntry(R.string.settings_spotless_13_look_title, R.string.settings_spotless_13_look_detail, "Display"),
        if (StudioLayout.current.available) SettingsEntry(
            R.string.settings_studio_layout_title, R.string.settings_studio_layout_detail, "Display",
        ) else null,
        SettingsEntry(R.string.settings_appearance_title, R.string.settings_appearance_detail, "Display"),
        SettingsEntry(R.string.settings_dynamic_color_title, R.string.settings_dynamic_color_detail, "Display"),
        SettingsEntry(R.string.settings_font_title, R.string.settings_font_footer, "Font", listOf(R.string.settings_system_font_title)),
        SettingsEntry(R.string.settings_hide_home_bar_title, R.string.settings_hide_home_bar_detail, "Display",
            aliases = listOf(R.string.settings_hide_home_alias), group = "home-screen"),
        SettingsEntry(R.string.settings_transparency_title, R.string.settings_transparency_detail, "Display"),
        SettingsEntry(R.string.settings_adaptive_liquid_glass_title, R.string.settings_adaptive_liquid_glass_detail, "Display"),
        SettingsEntry(R.string.settings_haptics_title, R.string.settings_haptics_detail, "Display"),
        SettingsEntry(R.string.settings_fluid_motion_title, R.string.settings_fluid_motion_detail, "Display"),
        SettingsEntry(R.string.settings_launch_animation_title, R.string.settings_launch_animation_detail, "Display", group = "display"),
        SettingsEntry(R.string.settings_previous_home_layout_title, R.string.settings_previous_home_layout_detail, "Display"),
        // Individual styles lead to the layout picker.
        SettingsEntry(R.string.settings_home_layout_title, 0, "HomeLayout", listOf(
            R.string.settings_home_screen_section,
            R.string.settings_home_layout_current, R.string.settings_home_layout_aperture,
            R.string.settings_home_layout_record_desk, R.string.settings_home_layout_rewind,
            R.string.settings_home_layout_prism, R.string.settings_home_layout_listening_room,
            R.string.settings_home_layout_previous,
        )),
        SettingsEntry(R.string.home_header_title, 0, "HomeHeader", listOf(
            R.string.settings_home_screen_section, R.string.home_header_search, R.string.home_header_current,
            R.string.home_header_glass_rail, R.string.home_header_underline, R.string.home_header_single_row,
        )),
        SettingsEntry(R.string.settings_artist_liked_songs_title, R.string.settings_artist_liked_songs_detail, "Display"),
        SettingsEntry(R.string.settings_bubbly_motion_title, R.string.settings_bubbly_motion_detail, "Display"),
        SettingsEntry(R.string.settings_show_all_title, R.string.settings_show_all_detail, "Root"),
        SettingsEntry(R.string.settings_amoled_theme, R.string.settings_amoled_theme_subtitle, "Display"),
        SettingsEntry(R.string.settings_full_screen_title, R.string.settings_full_screen_detail, "Display"),
        SettingsEntry(R.string.settings_item_canvas_title, 0, "Display"),
        SettingsEntry(R.string.canvas_wifi_only, R.string.canvas_wifi_only_detail, "Display"),
        SettingsEntry(R.string.settings_music_video_title, R.string.settings_music_video_detail, "Display"),
        SettingsEntry(R.string.settings_song_pip_title, R.string.settings_song_pip_detail, "Display"),
        SettingsEntry(R.string.settings_hide_dj_title, R.string.settings_hide_dj_detail, "Display"),
        SettingsEntry(R.string.settings_player_lyrics_card_title, R.string.settings_player_lyrics_card_detail, "Display"),
        SettingsEntry(R.string.settings_player_source_title, R.string.settings_player_source_detail, "Display"),
        SettingsEntry(R.string.settings_player_buttons_title, R.string.settings_player_buttons_detail, "Display"),
        SettingsEntry(R.string.settings_player_capsule_title, R.string.settings_player_capsule_detail, "Display"),
        SettingsEntry(R.string.settings_player_modes_title, R.string.settings_player_modes_detail, "Display"),
        SettingsEntry(R.string.settings_player_volume_title, R.string.settings_player_volume_detail, "Display"),
        SettingsEntry(R.string.settings_rotation_title, 0, "Display"),
        SettingsEntry(R.string.settings_item_app_language_title, 0, "Display"),
        SettingsEntry(R.string.settings_auto_update_title, R.string.settings_auto_update_detail, "App"),
        SettingsEntry(R.string.restart_player_title, R.string.restart_player_detail, "App"),
        SettingsEntry(R.string.diagnostic_export_title, R.string.diagnostic_export_detail, "App"),
        SettingsEntry(R.string.settings_section_playback, 0, "Playback"),
        SettingsEntry(R.string.settings_section_downloads, 0, "Downloads"),
        SettingsEntry(R.string.settings_section_lyrics, 0, "Lyrics"),
        SettingsEntry(R.string.settings_section_display, 0, "Display"),
        SettingsEntry(R.string.settings_section_data, 0, "Data"),
        SettingsEntry(R.string.settings_section_storage, 0, "Storage"),
        SettingsEntry(R.string.settings_section_app, 0, "App"),
        SettingsEntry(R.string.supporter_accent, 0, "Display"),
        SettingsEntry(R.string.settings_looks_title, 0, "Display", listOf(
            R.string.look_spotless, R.string.look_gallery, R.string.look_studio, R.string.look_quiet,
        ), group = "looks"),
        SettingsEntry(R.string.settings_glass_strength_title, R.string.settings_glass_strength_detail, "Display"),
        SettingsEntry(R.string.settings_keep_tabs_title, R.string.settings_keep_tabs_detail, "Display"),
        SettingsEntry(R.string.settings_one_dock_title, R.string.settings_one_dock_detail, "Display"),
        SettingsEntry(R.string.settings_radio_tab_title, R.string.settings_radio_tab_detail, "Display"),
        SettingsEntry(R.string.settings_player_style_title, R.string.settings_player_style_detail, "Display"),
        SettingsEntry(R.string.settings_player_context_wash, R.string.settings_player_context_wash_detail, "Display"),
        SettingsEntry(R.string.settings_lyrics_genius_title, R.string.settings_lyrics_genius_detail, "Lyrics"),
        SettingsEntry(R.string.bit_perfect_title, R.string.bit_perfect_detail, "Playback"),
        SettingsEntry(R.string.sponsorblock_title, R.string.sponsorblock_detail, "Playback", group = "podcasts"),
        SettingsEntry(R.string.settings_smart_downloads_title, R.string.settings_smart_downloads_summary, "Playback",
            route = Routes.SmartDownloads.route),
        SettingsEntry(R.string.immersive_continue_title, R.string.handoff_settings_detail, "Playback", route = Routes.Handoff.route),
        SettingsEntry(R.string.party_title, R.string.party_settings_detail, "Playback", route = Routes.Party.route),
        SettingsEntry(R.string.outside_taste_title, R.string.outside_taste_detail, "Playback",
            route = com.music.spotui.ui.navigation.TasteMatchRoute.route),
        SettingsEntry(R.string.outside_actions_title, R.string.outside_actions_detail, "Playback",
            route = com.music.spotui.ui.navigation.QuickActionsRoute.route),
        SettingsEntry(R.string.outside_run_title, R.string.outside_run_detail, "Playback",
            route = com.music.spotui.ui.navigation.LiveRunRoute.route),
        if (android.os.Build.VERSION.SDK_INT >= 37) SettingsEntry(
            R.string.outside_continue_setting, R.string.outside_continue_setting_detail, "Playback", group = "outside",
        ) else null,
        SettingsEntry(R.string.transfer_title, 0, "Root", route = transferRoute("import")),
        if (app.myspoti.engine.BuildConfig.SPOTLESS_MARKETPLACE_ENABLED) SettingsEntry(
            R.string.curated_title, R.string.curated_marketplace_entry_detail, "Root", route = Routes.Marketplace.route,
        ) else null,
    )

    val classic: List<SettingsEntry> = listOf(
        SettingsEntry(R.string.settings_autoplay_title, R.string.settings_autoplay_detail, "0"),
        SettingsEntry(R.string.settings_release_notify, R.string.settings_release_notify_detail, "0"),
        SettingsEntry(R.string.myspoti_shuffle_title, R.string.myspoti_shuffle_detail, "0"),
        SettingsEntry(R.string.settings_keep_playing_title, R.string.settings_keep_playing_detail, "0"),
        SettingsEntry(R.string.settings_headset_skip_title, R.string.settings_headset_skip_detail, "0"),
        SettingsEntry(R.string.settings_connect_mirror_title, R.string.settings_connect_mirror_detail, "0"),
        SettingsEntry(R.string.settings_download_sync_title, R.string.settings_download_sync_detail, "0"),
        SettingsEntry(R.string.live_radio_settings_title, R.string.live_radio_settings_detail, "0"),
        SettingsEntry(R.string.energy_saver_title, R.string.energy_saver_summary, "0"),
        SettingsEntry(R.string.data_saver_title, R.string.data_saver_summary, "0"),
        SettingsEntry(R.string.background_playback_title, 0, "0"),
        SettingsEntry(R.string.lyrics_word_sync_title, 0, "2"),
        SettingsEntry(R.string.lyrics_extra_title, R.string.lyrics_extra_summary, "2"),
        SettingsEntry(R.string.settings_lyrics_keep_awake_title, R.string.settings_lyrics_keep_awake_detail, "2"),
        SettingsEntry(R.string.lyrics_romanization, R.string.settings_lyrics_romanization_detail, "2"),
        SettingsEntry(R.string.settings_download_lyrics_title, R.string.settings_download_lyrics_detail, "3"),
        SettingsEntry(R.string.settings_amoled_theme, R.string.settings_amoled_theme_subtitle, "4"),
        SettingsEntry(R.string.settings_item_canvas_title, 0, "4"),
        SettingsEntry(R.string.canvas_wifi_only, R.string.canvas_wifi_only_detail, "4"),
        SettingsEntry(R.string.settings_music_video_title, R.string.settings_music_video_detail, "4"),
        SettingsEntry(R.string.settings_player_lyrics_card_title, R.string.settings_player_lyrics_card_detail, "4"),
        SettingsEntry(R.string.settings_player_source_title, R.string.settings_player_source_detail, "4"),
        SettingsEntry(R.string.settings_player_buttons_title, R.string.settings_player_buttons_detail, "4"),
        SettingsEntry(R.string.settings_solid_nav_title, R.string.settings_solid_nav_detail, "4"),
        SettingsEntry(R.string.settings_bubbly_motion_title, R.string.settings_bubbly_motion_detail, "4"),
        SettingsEntry(R.string.ask_library_settings_title, R.string.ask_library_settings_detail, "0"),
        SettingsEntry(R.string.playlist_doctor_settings_title, R.string.playlist_doctor_settings_detail, "0"),
        SettingsEntry(R.string.settings_dj, R.string.settings_dj_detail, "0"),
        SettingsEntry(R.string.settings_radio_tab_title, R.string.settings_radio_tab_detail, "4"),
        SettingsEntry(R.string.settings_solid_surfaces_title, R.string.settings_solid_surfaces_detail, "4"),
        SettingsEntry(R.string.settings_song_pip_title, R.string.settings_song_pip_detail, "4"),
        SettingsEntry(R.string.settings_hide_dj_title, R.string.settings_hide_dj_detail, "4"),
        SettingsEntry(R.string.settings_dynamic_color_title, R.string.settings_dynamic_color_detail, "4"),
        SettingsEntry(R.string.settings_system_font_title, R.string.settings_system_font_detail, "4"),
        SettingsEntry(R.string.settings_backup_import, R.string.settings_backup_import_detail, "4"),
        SettingsEntry(R.string.settings_backup_export, R.string.settings_backup_detail, "4"),
        SettingsEntry(R.string.history_clear_title, 0, "4"),
        SettingsEntry(R.string.content_hide_explicit_title, 0, "4"),
        SettingsEntry(R.string.content_hide_ai_title, 0, "4"),
        SettingsEntry(R.string.content_hide_podcasts_title, 0, "4"),
        SettingsEntry(R.string.settings_auto_update_title, R.string.settings_auto_update_detail, "5"),
        SettingsEntry(R.string.settings_section_playback, 0, "0"),
        SettingsEntry(R.string.settings_sources_tab, 0, "1"),
        SettingsEntry(R.string.extensions_title, 0, "1"),
        SettingsEntry(R.string.sources_flac_name, R.string.sources_flac_detail, "0"),
        SettingsEntry(R.string.settings_section_lyrics, 0, "2"),
        SettingsEntry(R.string.settings_section_downloads, 0, "3"),
        SettingsEntry(R.string.settings_section_storage, 0, "3"),
        SettingsEntry(R.string.settings_tab_appearance, 0, "4"),
        SettingsEntry(R.string.settings_haptics_title, R.string.settings_haptics_detail, "4"),
        SettingsEntry(R.string.settings_launch_animation_title, R.string.settings_launch_animation_detail, "4"),
        SettingsEntry(R.string.settings_section_display, 0, "4"),
        SettingsEntry(R.string.settings_appearance_title, R.string.settings_appearance_detail, "4"),
        SettingsEntry(R.string.supporter_accent, 0, "4"),
        SettingsEntry(R.string.settings_look_title, 0, "4"),
        SettingsEntry(R.string.settings_rotation_title, 0, "4"),
        SettingsEntry(R.string.settings_item_app_language_title, 0, "4"),
        SettingsEntry(R.string.settings_tab_about, 0, "5"),
        SettingsEntry(R.string.settings_section_app, 0, "5"),
        SettingsEntry(R.string.accounts_title, 0, "6"),
        SettingsEntry(R.string.settings_transitions_title, 0, "transitions"),
        SettingsEntry(R.string.equalizer_title, 0, "Equalizer"),
        SettingsEntry(R.string.equalizer_compatible_output, R.string.equalizer_compatible_output_detail, "Equalizer", group = "compatible_output"),
        SettingsEntry(R.string.equalizer_speed, R.string.equalizer_speed_detail, "Equalizer", group = "speed"),
        SettingsEntry(R.string.settings_pitch_title, R.string.settings_pitch_info, "Equalizer", group = "speed"),
        SettingsEntry(R.string.equalizer_skip_silence, R.string.equalizer_skip_silence_detail, "Equalizer", group = "silences"),
        SettingsEntry(R.string.history_title, R.string.history_detail, "History"),
        SettingsEntry(R.string.settings_section_data, 0, "0"),
        SettingsEntry(R.string.settings_automix_segue, R.string.settings_automix_segue_detail, "transitions"),
        SettingsEntry(R.string.settings_automix_session, R.string.settings_automix_session_detail, "transitions"),
        SettingsEntry(R.string.settings_automix_album_order, R.string.settings_automix_album_order_detail, "transitions"),
        SettingsEntry(R.string.settings_automix_podcasts, R.string.settings_automix_podcasts_detail, "transitions"),
        SettingsEntry(R.string.settings_automix_harmonic, R.string.settings_automix_harmonic_detail, "transitions"),
        SettingsEntry(R.string.settings_automix_eq, R.string.settings_automix_eq_detail, "transitions"),
        SettingsEntry(R.string.settings_automix_show, R.string.settings_automix_show_detail, "transitions"),
        SettingsEntry(R.string.settings_automix_mobile_data, R.string.settings_automix_mobile_data_detail, "transitions"),
        SettingsEntry(R.string.settings_automix_cache, 0, "transitions"),
    )

    private val accents = Regex("\\p{Mn}+")
    private val spaces = Regex("\\s+")

    /** Lower case, without accents, so "lecture" finds "Lecture" and "ecran" finds "écran". */
    fun normalize(text: String): String =
        java.text.Normalizer.normalize(text.lowercase(), java.text.Normalizer.Form.NFD).replace(accents, "")

    /** Every word of [query] is in the title or the description. */
    fun matches(query: String, title: String, detail: String): Boolean {
        val normalized = normalize(query.trim())
        if (normalized.isBlank()) return false
        val text = normalize("$title $detail")
        return normalized.split(spaces).all { it in text }
    }

    /** Built once per language when search opens, not once per keystroke or row. */
    internal class Index(entries: List<SettingsEntry>, text: (Int) -> String) {
        private class Row(val entry: SettingsEntry, val title: String, val searchable: String) {
            val foldedTitle = normalize(title)
        }

        private val rows = entries.map { entry ->
            val title = text(entry.title)
            val full = buildString {
                append(title)
                if (entry.detail != 0) append(' ').append(text(entry.detail))
                entry.aliases.forEach { append(' ').append(text(it)) }
            }
            Row(entry, title, normalize(full))
        }

        fun find(query: String): List<SettingsEntry> {
            val q = normalize(query.trim())
            if (q.isBlank()) return emptyList()
            val words = q.split(spaces)
            // Stable title-first ordering and original localized-title deduplication.
            val titleHits = linkedMapOf<String, SettingsEntry>()
            val otherHits = linkedMapOf<String, SettingsEntry>()
            for (row in rows) {
                if (!words.all { it in row.searchable }) continue
                val target = if (q in row.foldedTitle) titleHits else otherHits
                target.putIfAbsent(row.title, row.entry)
            }
            return titleHits.values + otherHits.values
        }
    }

    fun search(entries: List<SettingsEntry>, query: String, text: (Int) -> String): List<SettingsEntry> =
        Index(entries, text).find(query)
}
