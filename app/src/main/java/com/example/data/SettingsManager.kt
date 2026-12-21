package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

data class CustomM3uSource(
    val id: String,
    val name: String,
    val url: String,
    val isEnabled: Boolean = true
)

data class ProgramReminder(
    val id: String,
    val channelId: String,
    val channelName: String,
    val title: String,
    val startTimeMs: Long,
    val endTimeMs: Long
)

enum class UiDesignStyle(val label: String, val shortDescription: String) {
    LIQUID_GLASS(
        label = "Liquid Glass UI",
        shortDescription = "Uzamsal akışkan buzlu cam yüzeyler ve ortam ışığı derinliği"
    ),
    TACTILE_INDUSTRIAL(
        label = "Tactile Skeuomorphism 2.0",
        shortDescription = "Teenage Engineering & Braun ilhamlı mat düğmeler ve döner kadranlar"
    );

    companion object {
        fun fromStored(raw: String?): UiDesignStyle =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: LIQUID_GLASS
    }
}

private val settingsDataStoreCache = ConcurrentHashMap<String, DataStore<Preferences>>()

val Context.dataStore: DataStore<Preferences>
    get() {
        val appCtx = applicationContext ?: this
        val targetFile = appCtx.preferencesDataStoreFile("iptv_settings")
        val key = try {
            targetFile.canonicalPath
        } catch (_: Exception) {
            targetFile.absolutePath
        }
        return settingsDataStoreCache[key] ?: synchronized(settingsDataStoreCache) {
            settingsDataStoreCache[key] ?: PreferenceDataStoreFactory.create(
                produceFile = { targetFile }
            ).also { settingsDataStoreCache[key] = it }
        }
    }

class SettingsManager(private val context: Context) {

    companion object {
        val LAST_CHANNEL_ID = stringPreferencesKey("last_channel_id")
        val PIN_HASH = stringPreferencesKey("pin_hash")
        val DATA_SAVER = booleanPreferencesKey("data_saver")
        val HIDE_DEAD_FEEDS = booleanPreferencesKey("hide_dead_feeds")
        val DARK_MODE = booleanPreferencesKey("dark_mode")
        val UI_DESIGN_STYLE = stringPreferencesKey("ui_design_style")
        val RECENT_CHANNEL_IDS = stringPreferencesKey("recent_channel_ids")
        val CUSTOM_CHANNEL_ORDER = stringPreferencesKey("custom_channel_order")
        val ASPECT_RATIO = intPreferencesKey("aspect_ratio")
        val SLEEP_TIMER = intPreferencesKey("sleep_timer")
        val ENABLE_INTERNATIONAL = booleanPreferencesKey("enable_international")
        val ENABLE_VOD = booleanPreferencesKey("enable_vod")
        val PREFERRED_COUNTRY = stringPreferencesKey("preferred_country")
        val PREFERRED_LANGUAGE = stringPreferencesKey("preferred_language")
        val AUTO_SYNC_ENABLED = booleanPreferencesKey("auto_sync_enabled")
        val LAST_CHANGES_TOKEN = stringPreferencesKey("last_changes_token")
        val LAST_SYNC_TIMESTAMP = longPreferencesKey("last_sync_timestamp")
        val CHANNEL_BROWSE_MODE = stringPreferencesKey("channel_browse_mode")
        val LAST_CATEGORY_TAB = stringPreferencesKey("last_category_tab")
        val LAST_WORLD_SUB_FILTER = stringPreferencesKey("last_world_sub_filter")
        val LAST_INTL_LANG_FILTER = stringPreferencesKey("last_intl_lang_filter")
        val LAST_INTL_QUALITY_FILTER = stringPreferencesKey("last_intl_quality_filter")
        val SYNC_INTERVAL_HOURS = intPreferencesKey("sync_interval_hours")
        val AUDIO_VOLUME_PERCENT = intPreferencesKey("audio_volume_percent")
        val AUDIO_PROFILE = stringPreferencesKey("audio_profile")
        val SCREEN_BRIGHTNESS_PERCENT = intPreferencesKey("screen_brightness_percent")
        val AUTO_PIP_ENABLED = booleanPreferencesKey("auto_pip_enabled")
        val AUTO_RESUME_FULLSCREEN = booleanPreferencesKey("auto_resume_fullscreen")
        val ZAPPING_DELAY_MS = intPreferencesKey("zapping_delay_ms")
        val HAPTIC_FEEDBACK_ENABLED = booleanPreferencesKey("haptic_feedback_enabled")
        val BUFFER_PROFILE = stringPreferencesKey("buffer_profile")
        val DNS_MODE = stringPreferencesKey("dns_mode")
        val CUSTOM_M3U_URL = stringPreferencesKey("custom_m3u_url")
        val CUSTOM_M3U_LIST = stringPreferencesKey("custom_m3u_list")
        val DISABLED_SOURCE_IDS = stringPreferencesKey("disabled_source_ids")
        val PROGRAM_REMINDERS = stringPreferencesKey("program_reminders")
    }

    val lastChannelId: Flow<String?> = context.dataStore.data.map { it[LAST_CHANNEL_ID] }
    val pinHash: Flow<String?> = context.dataStore.data.map { it[PIN_HASH] }
    val isDataSaverEnabled: Flow<Boolean> = context.dataStore.data.map { it[DATA_SAVER] ?: false }
    val isHideDeadFeedsEnabled: Flow<Boolean> = context.dataStore.data.map { it[HIDE_DEAD_FEEDS] ?: false }
    val isDarkMode: Flow<Boolean> = context.dataStore.data.map { it[DARK_MODE] ?: true }
    val uiDesignStyle: Flow<UiDesignStyle> = context.dataStore.data.map { UiDesignStyle.fromStored(it[UI_DESIGN_STYLE]) }
    val aspectRatio: Flow<Int> = context.dataStore.data.map { it[ASPECT_RATIO] ?: 0 }
    val sleepTimer: Flow<Int> = context.dataStore.data.map { it[SLEEP_TIMER] ?: 0 }
    val isInternationalEnabled: Flow<Boolean> = context.dataStore.data.map { it[ENABLE_INTERNATIONAL] ?: false }
    val isVodEnabled: Flow<Boolean> = context.dataStore.data.map { it[ENABLE_VOD] ?: true }
    val preferredCountry: Flow<String> = context.dataStore.data.map { it[PREFERRED_COUNTRY] ?: "ALL" }
    val preferredLanguage: Flow<String> = context.dataStore.data.map { it[PREFERRED_LANGUAGE] ?: "ALL" }
    val isAutoSyncEnabled: Flow<Boolean> = context.dataStore.data.map { it[AUTO_SYNC_ENABLED] ?: true }
    val lastChangesToken: Flow<String?> = context.dataStore.data.map { it[LAST_CHANGES_TOKEN] }
    val channelBrowseMode: Flow<String> = context.dataStore.data.map { it[CHANNEL_BROWSE_MODE] ?: "UYDU" }
    val lastCategoryTab: Flow<String?> = context.dataStore.data.map { it[LAST_CATEGORY_TAB] }
    val lastWorldSubFilter: Flow<String> = context.dataStore.data.map { it[LAST_WORLD_SUB_FILTER] ?: "Tümü" }
    val lastIntlLangFilter: Flow<String> = context.dataStore.data.map { it[LAST_INTL_LANG_FILTER] ?: "Tümü" }
    val lastIntlQualityFilter: Flow<String> = context.dataStore.data.map { it[LAST_INTL_QUALITY_FILTER] ?: "Tümü" }
    val syncIntervalHours: Flow<Int> = context.dataStore.data.map { (it[SYNC_INTERVAL_HOURS] ?: 12).coerceIn(6, 24) }
    val audioVolumePercent: Flow<Int> = context.dataStore.data.map { (it[AUDIO_VOLUME_PERCENT] ?: 100).coerceIn(0, 100) }
    val audioProfile: Flow<String> = context.dataStore.data.map { it[AUDIO_PROFILE] ?: "Standart" }
    val screenBrightnessPercent: Flow<Int> = context.dataStore.data.map { (it[SCREEN_BRIGHTNESS_PERCENT] ?: 0).coerceIn(0, 100) }
    val autoPipEnabled: Flow<Boolean> = context.dataStore.data.map { it[AUTO_PIP_ENABLED] ?: true }
    val autoResumeFullscreen: Flow<Boolean> = context.dataStore.data.map { it[AUTO_RESUME_FULLSCREEN] ?: true }
    val zappingDelayMs: Flow<Int> = context.dataStore.data.map { (it[ZAPPING_DELAY_MS] ?: 1800).coerceIn(800, 2400) }
    val hapticFeedbackEnabled: Flow<Boolean> = context.dataStore.data.map { it[HAPTIC_FEEDBACK_ENABLED] ?: true }
    val bufferProfile: Flow<String> = context.dataStore.data.map { it[BUFFER_PROFILE] ?: "Dengeli" }
    val dnsMode: Flow<String> = context.dataStore.data.map { it[DNS_MODE] ?: "auto" }
    val customM3uUrl: Flow<String> = context.dataStore.data.map { it[CUSTOM_M3U_URL] ?: "" }

    val customM3uSources: Flow<List<CustomM3uSource>> = context.dataStore.data.map { prefs ->
        val raw = prefs[CUSTOM_M3U_LIST] ?: ""
        if (raw.isBlank()) {
            emptyList()
        } else {
            try {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val id = obj.optString("id", "").trim()
                        val name = obj.optString("name", "").trim()
                        val url = obj.optString("url", "").trim()
                        if (id.isNotBlank() && url.isNotBlank()) {
                            add(
                                CustomM3uSource(
                                    id = id,
                                    name = name.ifBlank { "Özel Liste #${i + 1}" },
                                    url = url,
                                    isEnabled = obj.optBoolean("enabled", true)
                                )
                            )
                        }
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    val disabledSourceIds: Flow<Set<String>> = context.dataStore.data.map { prefs ->
        val raw = prefs[DISABLED_SOURCE_IDS] ?: ""
        if (raw.isBlank()) {
            emptySet()
        } else {
            try {
                val arr = JSONArray(raw)
                buildSet {
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i, "").trim()
                        if (s.isNotBlank()) add(s)
                    }
                }
            } catch (_: Exception) {
                emptySet()
            }
        }
    }

    val programReminders: Flow<List<ProgramReminder>> = context.dataStore.data.map { prefs ->
        val raw = prefs[PROGRAM_REMINDERS] ?: ""
        if (raw.isBlank()) {
            emptyList()
        } else {
            try {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val id = obj.optString("id", "").trim()
                        val channelId = obj.optString("channelId", "").trim()
                        val title = obj.optString("title", "").trim()
                        if (id.isNotBlank() && channelId.isNotBlank() && title.isNotBlank()) {
                            add(
                                ProgramReminder(
                                    id = id,
                                    channelId = channelId,
                                    channelName = obj.optString("channelName", channelId),
                                    title = title,
                                    startTimeMs = obj.optLong("startTimeMs", 0L),
                                    endTimeMs = obj.optLong("endTimeMs", 0L)
                                )
                            )
                        }
                    }
                }.sortedBy { it.startTimeMs }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    val customChannelOrder: Flow<List<String>> = context.dataStore.data.map { prefs ->
        val raw = prefs[CUSTOM_CHANNEL_ORDER] ?: ""
        if (raw.isBlank()) {
            emptyList()
        } else {
            try {
                val arr = JSONArray(raw)
                List(arr.length()) { idx -> arr.optString(idx) }.filter { it.isNotBlank() }
            } catch (_: Exception) {
                raw.split("|").filter { it.isNotBlank() }
            }
        }
    }

    val recentChannelIds: Flow<List<String>> = context.dataStore.data.map { prefs ->
        val raw = prefs[RECENT_CHANNEL_IDS] ?: ""
        if (raw.isBlank()) emptyList() else raw.split(",").filter { it.isNotBlank() }
    }

    suspend fun setLastChannelId(id: String) {
        context.dataStore.edit { it[LAST_CHANNEL_ID] = id }
    }

    suspend fun setCustomChannelOrder(orderedIds: List<String>) {
        context.dataStore.edit { prefs ->
            if (orderedIds.isEmpty()) {
                prefs.remove(CUSTOM_CHANNEL_ORDER)
            } else {
                val arr = JSONArray()
                orderedIds.distinct().forEach { arr.put(it) }
                prefs[CUSTOM_CHANNEL_ORDER] = arr.toString()
            }
        }
    }

    suspend fun addRecentChannelId(id: String) {
        context.dataStore.edit { prefs ->
            val raw = prefs[RECENT_CHANNEL_IDS] ?: ""
            val list = if (raw.isBlank()) mutableListOf() else raw.split(",").filter { it.isNotBlank() }.toMutableList()
            list.remove(id)
            list.add(0, id)
            if (list.size > 20) {
                while (list.size > 20) list.removeAt(list.size - 1)
            }
            prefs[RECENT_CHANNEL_IDS] = list.joinToString(",")
        }
    }

    suspend fun setPinHash(hash: String?) {
        context.dataStore.edit {
            if (hash == null) {
                it.remove(PIN_HASH)
            } else {
                it[PIN_HASH] = hash
            }
        }
    }

    suspend fun setDataSaver(enabled: Boolean) {
        context.dataStore.edit { it[DATA_SAVER] = enabled }
    }

    suspend fun setHideDeadFeeds(enabled: Boolean) {
        context.dataStore.edit { it[HIDE_DEAD_FEEDS] = enabled }
    }

    suspend fun setDarkMode(enabled: Boolean) {
        context.dataStore.edit { it[DARK_MODE] = enabled }
    }

    suspend fun setUiDesignStyle(style: UiDesignStyle) {
        context.dataStore.edit { it[UI_DESIGN_STYLE] = style.name }
    }

    suspend fun setAspectRatio(mode: Int) {
        context.dataStore.edit { it[ASPECT_RATIO] = mode }
    }

    suspend fun setSleepTimer(minutes: Int) {
        context.dataStore.edit { it[SLEEP_TIMER] = minutes }
    }

    suspend fun setInternationalEnabled(enabled: Boolean) {
        context.dataStore.edit { it[ENABLE_INTERNATIONAL] = enabled }
    }

    suspend fun setVodEnabled(enabled: Boolean) {
        context.dataStore.edit { it[ENABLE_VOD] = enabled }
    }

    suspend fun setPreferredCountry(country: String) {
        context.dataStore.edit { it[PREFERRED_COUNTRY] = country }
    }

    suspend fun setPreferredLanguage(language: String) {
        context.dataStore.edit { it[PREFERRED_LANGUAGE] = language }
    }

    suspend fun setAutoSyncEnabled(enabled: Boolean) {
        context.dataStore.edit { it[AUTO_SYNC_ENABLED] = enabled }
    }

    suspend fun setLastChangesToken(token: String) {
        context.dataStore.edit {
            it[LAST_CHANGES_TOKEN] = token
            it[LAST_SYNC_TIMESTAMP] = System.currentTimeMillis()
        }
    }

    suspend fun setChannelBrowseMode(mode: String) {
        context.dataStore.edit { it[CHANNEL_BROWSE_MODE] = mode }
    }

    suspend fun setLastCategoryTab(tabName: String) {
        context.dataStore.edit { it[LAST_CATEGORY_TAB] = tabName }
    }

    suspend fun setWorldFilters(subFilter: String, langFilter: String, qualityFilter: String) {
        context.dataStore.edit {
            it[LAST_WORLD_SUB_FILTER] = subFilter
            it[LAST_INTL_LANG_FILTER] = langFilter
            it[LAST_INTL_QUALITY_FILTER] = qualityFilter
        }
    }

    suspend fun setSyncIntervalHours(hours: Int) {
        val valid = hours.coerceIn(6, 24)
        context.dataStore.edit { it[SYNC_INTERVAL_HOURS] = valid }
    }

    suspend fun setAudioVolumePercent(percent: Int) {
        context.dataStore.edit { it[AUDIO_VOLUME_PERCENT] = percent.coerceIn(0, 100) }
    }

    suspend fun setAudioProfile(profile: String) {
        context.dataStore.edit { it[AUDIO_PROFILE] = profile }
    }

    suspend fun setScreenBrightnessPercent(percent: Int) {
        context.dataStore.edit { it[SCREEN_BRIGHTNESS_PERCENT] = percent.coerceIn(0, 100) }
    }

    suspend fun setAutoPipEnabled(enabled: Boolean) {
        context.dataStore.edit { it[AUTO_PIP_ENABLED] = enabled }
    }

    suspend fun setAutoResumeFullscreen(enabled: Boolean) {
        context.dataStore.edit { it[AUTO_RESUME_FULLSCREEN] = enabled }
    }

    suspend fun setZappingDelayMs(delayMs: Int) {
        context.dataStore.edit { it[ZAPPING_DELAY_MS] = delayMs.coerceIn(800, 2400) }
    }

    suspend fun setHapticFeedbackEnabled(enabled: Boolean) {
        context.dataStore.edit { it[HAPTIC_FEEDBACK_ENABLED] = enabled }
    }

    suspend fun setBufferProfile(profile: String) {
        context.dataStore.edit { it[BUFFER_PROFILE] = profile }
    }

    suspend fun setDnsMode(mode: String) {
        context.dataStore.edit { it[DNS_MODE] = mode }
    }

    suspend fun setCustomM3uUrl(url: String) {
        val clean = url.trim()
        context.dataStore.edit { prefs ->
            if (clean.isEmpty()) {
                prefs.remove(CUSTOM_M3U_URL)
            } else {
                prefs[CUSTOM_M3U_URL] = clean
            }
        }
    }

    suspend fun setCustomM3uSources(sources: List<CustomM3uSource>) {
        context.dataStore.edit { prefs ->
            if (sources.isEmpty()) {
                prefs.remove(CUSTOM_M3U_LIST)
            } else {
                val arr = JSONArray()
                sources.distinctBy { it.id }.forEach { src ->
                    arr.put(
                        JSONObject().apply {
                            put("id", src.id)
                            put("name", src.name)
                            put("url", src.url)
                            put("enabled", src.isEnabled)
                        }
                    )
                }
                prefs[CUSTOM_M3U_LIST] = arr.toString()
            }
        }
    }

    suspend fun setDisabledSourceIds(ids: Set<String>) {
        context.dataStore.edit { prefs ->
            if (ids.isEmpty()) {
                prefs.remove(DISABLED_SOURCE_IDS)
            } else {
                val arr = JSONArray()
                ids.sorted().forEach { arr.put(it) }
                prefs[DISABLED_SOURCE_IDS] = arr.toString()
            }
        }
    }

    suspend fun setProgramReminders(reminders: List<ProgramReminder>) {
        context.dataStore.edit { prefs ->
            if (reminders.isEmpty()) {
                prefs.remove(PROGRAM_REMINDERS)
            } else {
                val arr = JSONArray()
                reminders.distinctBy { it.id }.take(50).forEach { rem ->
                    arr.put(
                        JSONObject().apply {
                            put("id", rem.id)
                            put("channelId", rem.channelId)
                            put("channelName", rem.channelName)
                            put("title", rem.title)
                            put("startTimeMs", rem.startTimeMs)
                            put("endTimeMs", rem.endTimeMs)
                        }
                    )
                }
                prefs[PROGRAM_REMINDERS] = arr.toString()
            }
        }
    }

    suspend fun clearRecentChannelIds() {
        context.dataStore.edit { it.remove(RECENT_CHANNEL_IDS) }
    }

    suspend fun resetPreferencesToDefaults() {
        context.dataStore.edit { prefs ->
            prefs.remove(DATA_SAVER)
            prefs.remove(HIDE_DEAD_FEEDS)
            prefs.remove(DARK_MODE)
            prefs.remove(UI_DESIGN_STYLE)
            prefs.remove(ASPECT_RATIO)
            prefs.remove(SLEEP_TIMER)
            prefs.remove(ENABLE_INTERNATIONAL)
            prefs.remove(ENABLE_VOD)
            prefs.remove(AUTO_SYNC_ENABLED)
            prefs.remove(CHANNEL_BROWSE_MODE)
            prefs.remove(LAST_WORLD_SUB_FILTER)
            prefs.remove(LAST_INTL_LANG_FILTER)
            prefs.remove(LAST_INTL_QUALITY_FILTER)
            prefs.remove(SYNC_INTERVAL_HOURS)
            prefs.remove(AUDIO_VOLUME_PERCENT)
            prefs.remove(AUDIO_PROFILE)
            prefs.remove(SCREEN_BRIGHTNESS_PERCENT)
            prefs.remove(AUTO_PIP_ENABLED)
            prefs.remove(AUTO_RESUME_FULLSCREEN)
            prefs.remove(ZAPPING_DELAY_MS)
            prefs.remove(HAPTIC_FEEDBACK_ENABLED)
            prefs.remove(BUFFER_PROFILE)
            prefs.remove(DNS_MODE)
            prefs.remove(CUSTOM_CHANNEL_ORDER)
        }
    }
}
