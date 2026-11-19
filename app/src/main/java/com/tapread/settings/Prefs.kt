package com.tapread.settings

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class Settings(
    val speechRate: Float = 1.0f,
    val autoReadOnTap: Boolean = true,
    /** Open the camera scanner immediately on launch (no NFC sticker needed). */
    val startOnScan: Boolean = true,
    /** Keep analysing camera frames and start reading as soon as a cover is recognised. */
    val autoScan: Boolean = true,
    val preferCloudVoices: Boolean = true,
    val azureKey: String = "",
    val azureRegion: String = "southeastasia",
    val googleTtsKey: String = "",
    val fptKey: String = "",
    /** language code -> voice profile id */
    val defaultVoices: Map<String, String> = emptyMap(),
    /** voice profile id -> android.speech.tts.Voice name chosen by the user */
    val deviceVoices: Map<String, String> = emptyMap(),
    /** engine voice name -> "M" / "F", tagged by the user after listening */
    val voiceGender: Map<String, String> = emptyMap(),
)

class Prefs(context: Context) {
    private val sp: SharedPreferences = context.getSharedPreferences("tapread", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<Settings> = _settings
    val value: Settings get() = _settings.value

    fun update(f: (Settings) -> Settings) {
        val s = f(_settings.value)
        sp.edit()
            .putFloat("rate", s.speechRate)
            .putBoolean("autoRead", s.autoReadOnTap)
            .putBoolean("startOnScan", s.startOnScan)
            .putBoolean("autoScan", s.autoScan)
            .putBoolean("preferCloud", s.preferCloudVoices)
            .putString("azureKey", s.azureKey)
            .putString("azureRegion", s.azureRegion)
            .putString("googleKey", s.googleTtsKey)
            .putString("fptKey", s.fptKey)
            .putString("defaultVoices", s.defaultVoices.entries.joinToString(";") { "${it.key}=${it.value}" })
            .putString("deviceVoices", s.deviceVoices.entries.joinToString(";") { "${it.key}=${it.value}" })
            .putString("voiceGender", s.voiceGender.entries.joinToString(";") { "${it.key}=${it.value}" })
            .apply()
        _settings.value = s
    }

    fun setDefaultVoice(language: String, profileId: String) =
        update { it.copy(defaultVoices = it.defaultVoices + (language to profileId)) }

    fun setVoiceGender(voiceName: String, g: String?) =
        update { it.copy(voiceGender = if (g == null) it.voiceGender - voiceName else it.voiceGender + (voiceName to g)) }

    fun setDeviceVoice(profileId: String, voiceName: String?) =
        update { it.copy(deviceVoices = if (voiceName == null) it.deviceVoices - profileId else it.deviceVoices + (profileId to voiceName)) }

    private fun read(): Settings = Settings(
        speechRate = sp.getFloat("rate", 1.0f),
        autoReadOnTap = sp.getBoolean("autoRead", true),
        startOnScan = sp.getBoolean("startOnScan", true),
        autoScan = sp.getBoolean("autoScan", true),
        preferCloudVoices = sp.getBoolean("preferCloud", true),
        azureKey = sp.getString("azureKey", "") ?: "",
        azureRegion = sp.getString("azureRegion", "southeastasia") ?: "southeastasia",
        googleTtsKey = sp.getString("googleKey", "") ?: "",
        fptKey = sp.getString("fptKey", "") ?: "",
        defaultVoices = parseMap(sp.getString("defaultVoices", "")),
        deviceVoices = parseMap(sp.getString("deviceVoices", "")),
        voiceGender = parseMap(sp.getString("voiceGender", "")),
    )

    private fun parseMap(raw: String?): Map<String, String> =
        (raw ?: "").split(";").filter { it.contains("=") }.associate { it.substringBefore("=") to it.substringAfter("=") }
}
