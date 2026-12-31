package com.music.spotui.extensions.opensources

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Stores user-added BitChord-compatible Addon and Module Index configurations plus the shared
 * track length tolerance used by open source resolution.
 */
object OpenSourceStore {
    private const val PREFS_NAME = "open_sources_prefs"
    private const val KEY_LIST = "configs_json"
    private const val KEY_TOLERANCE_SEC = "length_tolerance_sec"
    const val DEFAULT_TOLERANCE_SEC = 10

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private var prefs: SharedPreferences? = null

    private val _configs = MutableStateFlow<List<OpenSourceConfig>>(emptyList())
    val configs: StateFlow<List<OpenSourceConfig>> = _configs.asStateFlow()

    private val _toleranceSec = MutableStateFlow(DEFAULT_TOLERANCE_SEC)
    val toleranceSec: StateFlow<Int> = _toleranceSec.asStateFlow()

    fun init(context: Context) {
        val p = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = p
        val raw = p.getString(KEY_LIST, null)
        _configs.value = raw?.let {
            runCatching { json.decodeFromString(ListSerializer(OpenSourceConfig.serializer()), it) }.getOrDefault(emptyList())
        }.orEmpty()
        _toleranceSec.value = p.getInt(KEY_TOLERANCE_SEC, DEFAULT_TOLERANCE_SEC).coerceIn(2, 30)
    }

    fun hasEnabledSources(): Boolean = _configs.value.any { it.enabled && it.baseUrl.isNotBlank() && !it.requiresExternalAuth }

    fun enabledConfigs(): List<OpenSourceConfig> =
        _configs.value.filter { it.enabled && it.baseUrl.isNotBlank() && !it.requiresExternalAuth }

    fun addOrReplace(config: OpenSourceConfig) {
        val normalized = config.copy(baseUrl = config.baseUrl.trim().trimEnd('/'))
        val next = _configs.value.filterNot {
            it.id == normalized.id || it.baseUrl.equals(normalized.baseUrl, ignoreCase = true)
        } + normalized
        save(next)
    }

    fun setEnabled(id: String, enabled: Boolean) {
        save(_configs.value.map { if (it.id == id) it.copy(enabled = enabled) else it })
    }

    fun setQuality(id: String, quality: String) {
        save(_configs.value.map { if (it.id == id) it.copy(pickedQuality = quality) else it })
    }

    fun updatePolicy(
        id: String,
        allowDownloads: Boolean,
        checkValidLossless: Boolean,
        qualityOptions: List<OpenSourceQualityOption>,
        requiresExternalAuth: Boolean,
    ) {
        save(_configs.value.map {
            if (it.id == id) it.copy(
                allowDownloads = allowDownloads,
                checkValidLossless = checkValidLossless,
                qualityOptions = qualityOptions,
                requiresExternalAuth = requiresExternalAuth,
            ) else it
        })
    }

    fun remove(id: String) {
        save(_configs.value.filterNot { it.id == id })
    }

    fun setToleranceSec(seconds: Int) {
        val clamped = seconds.coerceIn(2, 30)
        _toleranceSec.value = clamped
        prefs?.edit()?.putInt(KEY_TOLERANCE_SEC, clamped)?.apply()
    }

    /** Clears all stored entries (used by unit tests). */
    internal fun resetForTest(list: List<OpenSourceConfig> = emptyList(), tolerance: Int = DEFAULT_TOLERANCE_SEC) {
        _configs.value = list
        _toleranceSec.value = tolerance.coerceIn(2, 30)
    }

    private fun save(next: List<OpenSourceConfig>) {
        _configs.value = next
        val encoded = json.encodeToString(ListSerializer(OpenSourceConfig.serializer()), next)
        prefs?.edit()?.putString(KEY_LIST, encoded)?.apply()
    }
}
