package com.music.spotui.ui.look

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import com.music.spotui.data.preferences.Look
import com.music.spotui.data.preferences.LookPref

/** The look the screens below are drawn in; see [Look]. */
val LocalLook = compositionLocalOf { Look.CLASSIC }

/** Hands the chosen look ([LookPref.look]) to everything inside. */
@Composable
fun ProvideLook(content: @Composable () -> Unit) {
    val reduced = rememberReduceMotion()
    CompositionLocalProvider(LocalLook provides LookPref.look, LocalReduceMotion provides reduced, content = content)
}

/**
 * Body text, captions, buttons: the font picked in Settings > Display > App font, Inter by
 * default. Its "Text" cut (opsz 14) at these sizes, its "Display" cut for titles
 * ([ImmersiveDisplay]), as that face does. See ui/theme/Fonts.kt for every choice.
 */
val ImmersiveSans: FontFamily
    get() = com.music.spotui.ui.theme.families(com.music.spotui.data.preferences.AppFontPref.current(Look.IMMERSIVE)).text

/** Titles, the player's title and the lyrics (20sp and up). */
val ImmersiveDisplay: FontFamily
    get() = com.music.spotui.ui.theme.families(com.music.spotui.data.preferences.AppFontPref.current(Look.IMMERSIVE)).display

/**
 * The phone's "Remove animations" setting, read once at the root (see App) for both looks.
 * Null where nothing provides it: [rememberReduceMotion] then reads the setting itself.
 */
val LocalReduceMotion = compositionLocalOf<Boolean?> { null }

/**
 * True when the phone asks for no animation ("Remove animations": the animator duration
 * scale is 0). Live across system setting changes and while returning from the background.
 */
@Composable
fun rememberReduceMotion(): Boolean = LocalReduceMotion.current ?: rememberReduceMotionSetting()

@Composable
private fun rememberReduceMotionSetting(): Boolean {
    val resolver = LocalContext.current.contentResolver
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    fun read() = runCatching {
        Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }.getOrDefault(false)
    val value = remember(resolver) { mutableStateOf(read()) }
    DisposableEffect(resolver, owner) {
        val observer = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { value.value = read() }
        }
        val lifecycle = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) value.value = read()
        }
        val registered = runCatching {
            resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        }.isSuccess
        owner.lifecycle.addObserver(lifecycle)
        onDispose {
            owner.lifecycle.removeObserver(lifecycle)
            if (registered) runCatching { resolver.unregisterContentObserver(observer) }
        }
    }
    return value.value
}
