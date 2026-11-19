package com.tapread.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import com.tapread.settings.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

/** Something ready to be voiced: either device speech or a downloaded audio clip. */
sealed class Prepared {
    data class Device(val text: String, val profile: VoiceProfile) : Prepared()
    data class Audio(val file: File, val provider: CloudProvider) : Prepared()
}

/**
 * Single entry point for making sound. Chooses cloud vs device per profile, falls back
 * to the device engine if the cloud fails, and exposes a stop() that halts either.
 */
class VoiceManager(private val context: Context, private val prefs: Prefs) {
    val device = DeviceTts(context)
    private val cloud = CloudTts()
    private val cacheDir = File(context.cacheDir, "tts").apply { mkdirs() }

    @Volatile private var player: MediaPlayer? = null
    @Volatile var lastCloudError: String? = null
        private set

    fun providerFor(profile: VoiceProfile): CloudProvider? = cloud.providerFor(profile, prefs.value)

    /** Synthesizes (cloud) or just packages (device) the text. Never throws. */
    suspend fun prepare(text: String, profile: VoiceProfile, rateMultiplier: Float): Prepared {
        val s = prefs.value
        val provider = cloud.providerFor(profile, s) ?: return Prepared.Device(text, profile)
        return try {
            val bytes = cloud.synthesize(text, profile, s, rateMultiplier)
                ?: return Prepared.Device(text, profile)
            val f = File(cacheDir, "c${System.nanoTime()}.mp3")
            withContext(Dispatchers.IO) { f.writeBytes(bytes) }
            lastCloudError = null
            Prepared.Audio(f, provider)
        } catch (e: Exception) {
            Log.w("TapRead", "cloud tts failed, using device voice", e)
            lastCloudError = e.message
            Prepared.Device(text, profile)
        }
    }

    /** Plays a prepared item and suspends until it ends. Returns false if it failed. */
    suspend fun play(p: Prepared, rateMultiplier: Float): Boolean = when (p) {
        is Prepared.Device -> device.speak(p.text, p.profile, rateMultiplier, prefs.value.deviceVoices[p.profile.id], prefs.value.voiceGender)
        is Prepared.Audio -> playFile(p.file).also { p.file.delete() }
    }

    suspend fun speak(text: String, profile: VoiceProfile, rateMultiplier: Float): Boolean =
        play(prepare(text, profile, rateMultiplier), rateMultiplier)

    fun stop() {
        device.stop()
        player?.let { mp ->
            player = null
            runCatching { mp.stop(); mp.release() }
        }
    }

    private suspend fun playFile(file: File): Boolean = suspendCancellableCoroutine { cont ->
        val mp = MediaPlayer()
        player = mp
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            mp.setDataSource(file.absolutePath)
            mp.setOnCompletionListener {
                if (player === mp) player = null
                runCatching { mp.release() }
                if (cont.isActive) cont.resume(true)
            }
            mp.setOnErrorListener { _, _, _ ->
                if (player === mp) player = null
                runCatching { mp.release() }
                if (cont.isActive) cont.resume(false)
                true
            }
            mp.prepare()
            mp.start()
        } catch (e: Exception) {
            if (player === mp) player = null
            runCatching { mp.release() }
            if (cont.isActive) cont.resume(false)
        }
        cont.invokeOnCancellation {
            if (player === mp) player = null
            runCatching { mp.stop(); mp.release() }
        }
    }

    fun clearCache() { cacheDir.listFiles()?.forEach { it.delete() } }
}
