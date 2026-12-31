package com.music.spotui.ui.immersive.launch

/** Cold activity entry only: Android launchers have the category, updater Open can omit it. */
internal object EmeraldLaunchPolicy {
    private const val MAIN = "android.intent.action.MAIN"
    private const val LAUNCHER = "android.intent.category.LAUNCHER"

    fun isFreshEntry(
        action: String?,
        categories: Set<String>?,
        hasData: Boolean,
        savedWindow: Boolean,
        taskRoot: Boolean,
        logoEnabled: Boolean = true,
    ): Boolean = logoEnabled && !savedWindow && taskRoot && !hasData && action == MAIN &&
        (categories.isNullOrEmpty() || categories == setOf(LAUNCHER))

    /**
     * The artwork plays once per version: the first launch, and the first one after an update. Every
     * other launch goes from the system's splash straight to Home, with nothing laid over it.
     */
    fun isNewVersion(playedFor: Int, current: Int): Boolean = playedFor != current
}
