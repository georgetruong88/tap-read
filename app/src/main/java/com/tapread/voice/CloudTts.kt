package com.tapread.voice

import android.util.Base64
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.tapread.settings.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

enum class CloudProvider(val label: String) { AZURE("Azure Speech"), GOOGLE("Google Cloud TTS"), FPT("FPT.AI") }

/**
 * Cloud synthesis. Each call returns raw MP3 bytes. Providers are only used when the
 * user has pasted a key in Settings; everything else stays on-device.
 */
class CloudTts {
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()
    private val gson = Gson()

    /** Which provider (if any) can voice [profile] with the keys in [s]. */
    fun providerFor(profile: VoiceProfile, s: Settings): CloudProvider? {
        if (!s.preferCloudVoices) return null
        if (profile.fptVoice != null && s.fptKey.isNotBlank()) return CloudProvider.FPT
        if (profile.azureVoice != null && s.azureKey.isNotBlank()) return CloudProvider.AZURE
        if (profile.googleVoice != null && s.googleTtsKey.isNotBlank()) return CloudProvider.GOOGLE
        return null
    }

    suspend fun synthesize(text: String, profile: VoiceProfile, s: Settings, rateMultiplier: Float): ByteArray? =
        withContext(Dispatchers.IO) {
            when (providerFor(profile, s)) {
                CloudProvider.AZURE -> azure(text, profile, s, rateMultiplier)
                CloudProvider.GOOGLE -> google(text, profile, s, rateMultiplier)
                CloudProvider.FPT -> fpt(text, profile, s, rateMultiplier)
                null -> null
            }
        }

    private fun azure(text: String, p: VoiceProfile, s: Settings, rateMul: Float): ByteArray? {
        val ratePct = ((p.rate * rateMul - 1f) * 100).roundToInt()
        val pitchPct = ((p.pitch - 1f) * 100).roundToInt()
        val ssml = """<speak version="1.0" xmlns="http://www.w3.org/2001/10/synthesis" xml:lang="${p.azureLang}">
<voice name="${p.azureVoice}"><prosody rate="${sign(ratePct)}%" pitch="${sign(pitchPct)}%">${xml(text)}</prosody></voice></speak>"""
        val req = Request.Builder()
            .url("https://${s.azureRegion.trim()}.tts.speech.microsoft.com/cognitiveservices/v1")
            .header("Ocp-Apim-Subscription-Key", s.azureKey.trim())
            .header("X-Microsoft-OutputFormat", "audio-24khz-48kbitrate-mono-mp3")
            .header("User-Agent", "TapRead")
            .post(ssml.toRequestBody("application/ssml+xml".toMediaType()))
            .build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw CloudError("Azure ${r.code}: ${r.body?.string()?.take(200)}")
            return r.body?.bytes()
        }
    }

    private fun google(text: String, p: VoiceProfile, s: Settings, rateMul: Float): ByteArray? {
        val body = JsonObject().apply {
            add("input", JsonObject().apply { addProperty("text", text) })
            add("voice", JsonObject().apply {
                addProperty("languageCode", p.googleLang)
                addProperty("name", p.googleVoice)
            })
            add("audioConfig", JsonObject().apply {
                addProperty("audioEncoding", "MP3")
                addProperty("speakingRate", (p.rate * rateMul).coerceIn(0.25f, 4f))
                // Google pitch is in semitones (-20..20); map a 15% pitch change to ~2.5 st.
                addProperty("pitch", ((p.pitch - 1f) * 16f).coerceIn(-20f, 20f))
            })
        }
        val req = Request.Builder()
            .url("https://texttospeech.googleapis.com/v1/text:synthesize?key=${s.googleTtsKey.trim()}")
            .post(gson.toJson(body).toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(req).execute().use { r ->
            val str = r.body?.string() ?: return null
            if (!r.isSuccessful) throw CloudError("Google ${r.code}: ${str.take(200)}")
            val audio = gson.fromJson(str, JsonObject::class.java).get("audioContent")?.asString ?: return null
            return Base64.decode(audio, Base64.DEFAULT)
        }
    }

    /**
     * FPT.AI TTS v5: the request returns a JSON with an "async" URL that becomes a
     * downloadable MP3 a few hundred ms later.
     */
    private fun fpt(text: String, p: VoiceProfile, s: Settings, rateMul: Float): ByteArray? {
        val speed = ((p.rate * rateMul - 1f) * 6f).roundToInt().coerceIn(-3, 3)
        val req = Request.Builder()
            .url("https://api.fpt.ai/hmi/tts/v5")
            .header("api-key", s.fptKey.trim())
            .header("voice", p.fptVoice!!)
            .header("speed", speed.toString())
            .header("format", "mp3")
            .post(text.toRequestBody("text/plain; charset=utf-8".toMediaType()))
            .build()
        val asyncUrl = http.newCall(req).execute().use { r ->
            val str = r.body?.string() ?: return null
            if (!r.isSuccessful) throw CloudError("FPT ${r.code}: ${str.take(200)}")
            val j = gson.fromJson(str, JsonObject::class.java)
            if (j.get("error")?.asInt != 0) throw CloudError("FPT: ${j.get("message")?.asString}")
            j.get("async").asString
        }
        repeat(40) { attempt ->
            Thread.sleep(if (attempt == 0) 700 else 500)
            http.newCall(Request.Builder().url(asyncUrl).build()).execute().use { r ->
                if (r.isSuccessful) {
                    val bytes = r.body?.bytes() ?: return null
                    if (bytes.size > 1000) return bytes
                }
            }
        }
        throw CloudError("FPT: audio was not ready in time")
    }

    private fun sign(v: Int) = if (v >= 0) "+$v" else "$v"
    private fun xml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}

class CloudError(msg: String) : Exception(msg)
