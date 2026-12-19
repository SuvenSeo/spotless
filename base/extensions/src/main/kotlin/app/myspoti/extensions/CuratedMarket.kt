package app.myspoti.extensions

/** A versioned presentation-only catalog bundled with the app. No mutable external resolution. */
object CuratedMarket {
    const val API = 1

    data class Palette(
        val id: String,
        val version: Int,
        val name: String,
        val author: String,
        val sourceCommit: String,
        val source: String,
        val light: Roles,
        val dark: Roles,
    ) {
        val key: String get() = "$id@$version"
        fun roles(lightMode: Boolean): Roles = if (lightMode) light else dark
        fun accent(lightMode: Boolean): Long = roles(lightMode).accent
    }

    data class Roles(val background: Long, val surface: Long, val accent: Long)

    val palettes: List<Palette> = listOf(
        Palette("spotless.palette.nord", 1, "Nord", "Sven Greb",
            "1cef71605416a222e57225b544540ce0fcec18d4", "https://github.com/nordtheme/nord",
            Roles(0xFFECEFF4, 0xFFE5E9F0, 0xFF4C566A), Roles(0xFF2E3440, 0xFF3B4252, 0xFF88C0D0)),
        Palette("spotless.palette.catppuccin", 1, "Catppuccin", "Catppuccin",
            "07d02aa110ef9eb7e7427afca5c73ba9cf7f8ebd", "https://github.com/catppuccin/palette",
            Roles(0xFFEFF1F5, 0xFFE6E9EF, 0xFF4C4F69), Roles(0xFF1E1E2E, 0xFF313244, 0xFFCBA6F7)),
        Palette("spotless.palette.rose-pine", 1, "Rosé Pine", "mvllow",
            "92af52b465ab6e47437aca223c9b8d3009a2023b", "https://github.com/rose-pine/rose-pine-palette",
            Roles(0xFFFAF4ED, 0xFFFFFAF3, 0xFF464261), Roles(0xFF191724, 0xFF1F1D2E, 0xFFEBBCBA)),
    )
    private val byKey = palettes.associateBy(Palette::key)
    fun resolve(key: String?): Palette? = byKey[key]
    data class Selection(val current: String? = null, val previous: String? = null, val canUndo: Boolean = false) {
        fun apply(palette: Palette): Selection {
            val approved = resolve(palette.key) ?: return this
            if (approved != palette || current == approved.key) return this
            return Selection(approved.key, resolve(current)?.key, true)
        }
        fun restore(): Selection = if (current != null) Selection(null, resolve(current)?.key, true) else this
        fun undo(): Selection = if (canUndo) Selection(resolve(previous)?.key) else this

        /** Removing an installed palette cannot leave a dangling active or one-shot Undo reference. */
        fun without(key: String): Selection = when (key) {
            current -> Selection()
            previous -> Selection(current)
            else -> this
        }
    }
}
