package com.tapread.voice

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

/** Wraps the phone's TextToSpeech engine in suspend calls. */
class DeviceTts(context: Context) {
    private val ready = CompletableDeferred<Boolean>()
    private val pending = ConcurrentHashMap<String, (Boolean) -> Unit>()
    private val counter = AtomicInteger()

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        com.tapread.AppLog.add("tts engine init status=$status")
        ready.complete(status == TextToSpeech.SUCCESS)
    }.also {
        it.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { pending.remove(utteranceId)?.invoke(true) }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { pending.remove(utteranceId)?.invoke(false) }
            override fun onError(utteranceId: String?, errorCode: Int) { pending.remove(utteranceId)?.invoke(false) }
            override fun onStop(utteranceId: String?, interrupted: Boolean) { pending.remove(utteranceId)?.invoke(false) }
        })
    }

    suspend fun isReady(): Boolean = ready.await()

    enum class Availability(val label: String) {
        INSTALLED("Installed on device"),
        MISSING_DATA("Voice data not downloaded"),
        UNSUPPORTED("Not supported by this TTS engine"),
        ENGINE_DOWN("TTS engine unavailable"),
    }

    suspend fun availability(profile: VoiceProfile): Availability {
        if (!isReady()) return Availability.ENGINE_DOWN
        return when (tts.isLanguageAvailable(Locale.forLanguageTag(profile.deviceLocale))) {
            TextToSpeech.LANG_AVAILABLE, TextToSpeech.LANG_COUNTRY_AVAILABLE,
            TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE -> Availability.INSTALLED
            TextToSpeech.LANG_MISSING_DATA -> Availability.MISSING_DATA
            else -> Availability.UNSUPPORTED
        }
    }

    /** Installed engine voices usable for [localeTag] (same language; same country preferred). */
    suspend fun voicesFor(localeTag: String): List<Voice> {
        if (!isReady()) return emptyList()
        val loc = Locale.forLanguageTag(localeTag)
        val all = runCatching { tts.voices }.getOrNull() ?: return emptyList()
        val sameLang = all.filter { it.locale.language.equals(loc.language, true) }
        val sameCountry = sameLang.filter { it.locale.country.equals(loc.country, true) }
        return (if (sameCountry.isNotEmpty()) sameCountry else sameLang)
            .sortedWith(compareBy({ it.isNetworkConnectionRequired }, { it.name }))
    }

    /**
     * Google's voice names ("vi-vn-x-vif-local", "en-us-x-tpd-network") don't say the
     * gender; this picks a different voice than the engine default for MALE profiles so
     * the two Vietnamese/Japanese/… profiles at least sound like two people. The user
     * can override per profile in the Voices tab, which is the reliable path.
     */
    private fun autoVoice(profile: VoiceProfile, locale: Locale, genderTags: Map<String, String>): Voice? {
        val all = runCatching { tts.voices }.getOrNull()
            ?.filter { it.locale.language.equals(locale.language, true) && it.locale.country.equals(locale.country, true) }
            ?.sortedWith(compareBy({ it.isNetworkConnectionRequired }, { it.name })) ?: return null
        val want = if (profile.gender == Gender.MALE) "M" else "F"
        // 1. A voice the user tagged with the wanted gender (offline ones first).
        all.firstOrNull { genderTags[it.name] == want }?.let { return it }
        // 2. Otherwise guess: female = engine default, male = some other offline voice.
        val offline = all.filter { !it.isNetworkConnectionRequired }
        if (offline.size < 2) return null
        val default = runCatching { tts.defaultVoice }.getOrNull()
        return when (profile.gender) {
            Gender.FEMALE -> null
            Gender.MALE -> offline.lastOrNull { it.name != default?.name && genderTags[it.name] != "F" }
        }
    }

    /** Speaks [text] and suspends until the engine finishes. Returns false on engine error. */
    suspend fun speak(text: String, profile: VoiceProfile, rateMultiplier: Float, voiceName: String? = null,
                      genderTags: Map<String, String> = emptyMap()): Boolean {
        if (!isReady()) return false
        val locale = Locale.forLanguageTag(profile.deviceLocale)
        val avail = tts.setLanguage(locale)
        if (avail == TextToSpeech.LANG_MISSING_DATA || avail == TextToSpeech.LANG_NOT_SUPPORTED) {
            // Fall back to the base language (e.g. "vi") so the book still gets read.
            tts.setLanguage(Locale(locale.language))
        }
        val chosen = voiceName?.let { n -> runCatching { tts.voices }.getOrNull()?.firstOrNull { it.name == n } }
            ?: autoVoice(profile, locale, genderTags)
        if (chosen != null) {
            tts.voice = chosen
            val tagged = genderTags[chosen.name]
            val genderKnown = voiceName != null || tagged != null
            // A voice of known gender needs no pitch trick; a guessed one keeps it as insurance.
            tts.setPitch(if (genderKnown && profile.fidelity != Fidelity.APPROX) 1f else profile.pitch)
        } else {
            tts.setPitch(profile.pitch)
        }
        tts.setSpeechRate(profile.rate * rateMultiplier)
        val id = "tapread-${counter.incrementAndGet()}"
        if (counter.get() <= 3) com.tapread.AppLog.add("tts ${profile.deviceLocale} avail=$avail voice=${chosen?.name ?: "default"} engine=${tts.defaultEngine}")
        return suspendCancellableCoroutine { cont ->
            pending[id] = { ok -> if (cont.isActive) cont.resume(ok) }
            val r = tts.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), id)
            if (r != TextToSpeech.SUCCESS) {
                pending.remove(id)
                if (cont.isActive) cont.resume(false)
            }
            cont.invokeOnCancellation {
                pending.remove(id)
                tts.stop()
            }
        }
    }

    fun stop() {
        tts.stop()
        pending.keys.toList().forEach { pending.remove(it)?.invoke(false) }
    }

    fun shutdown() = tts.shutdown()
}
