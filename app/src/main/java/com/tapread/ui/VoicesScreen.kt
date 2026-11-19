package com.tapread.ui

import android.content.Intent
import android.speech.tts.TextToSpeech
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.speech.tts.Voice
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tapread.TapReadApp
import com.tapread.voice.DeviceTts
import com.tapread.voice.Fidelity
import com.tapread.voice.LanguageGroup
import com.tapread.voice.VoiceProfiles
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun VoicesScreen(message: (String) -> Unit) {
    val ctx = LocalContext.current
    val app = TapReadApp.get(ctx)
    val settings by app.prefs.settings.collectAsState()
    val scope = rememberCoroutineScope()
    val avail = remember { mutableStateMapOf<String, DeviceTts.Availability>() }
    val deviceVoices = remember { mutableStateMapOf<String, List<Voice>>() }
    var previewJob: Job? = remember { null }
    val cloudConfigured = settings.azureKey.isNotBlank() || settings.fptKey.isNotBlank() || settings.googleTtsKey.isNotBlank()

    LaunchedEffect(Unit) {
        VoiceProfiles.all.forEach { p -> avail[p.id] = app.voices.device.availability(p) }
        VoiceProfiles.all.map { it.deviceLocale }.distinct().forEach { loc -> deviceVoices[loc] = app.voices.device.voicesFor(loc) }
    }

    fun preview(p: com.tapread.voice.VoiceProfile) {
        previewJob?.cancel(); app.voices.stop()
        previewJob = scope.launch { app.voices.speak(p.sample, p, settings.speechRate) }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("Voices & accents", style = MaterialTheme.typography.headlineSmall)
            Text("★ marks the default voice for each language. Native voices work offline; cloud voices need a key in Settings; approximations are honest best-efforts where no engine has that dialect.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!cloudConfigured) Card(Modifier.fillMaxWidth().padding(top = 8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                Text("No cloud key yet — regional voices (Huế, Sài Gòn, Singlish, Shanghainese, Sichuan, Guangzhou…) are currently read by the phone's standard voice for that language. Add an FPT.AI or Azure key in Settings to hear the real accents. Male/female: pick a “Phone voice” below for each profile.",
                    Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    runCatching { ctx.startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        .onFailure { message("Open Settings → System → Languages → Text-to-speech to download voices.") }
                }) { Text("Download voice data") }
                OutlinedButton(onClick = {
                    runCatching { ctx.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        .onFailure { message("TTS settings not available on this device") }
                }) { Text("TTS settings") }
            }
        }
        // Audition the engine's own voices and tag their gender; every profile of that language uses the tags.
        item {
            Text("Phone voices — tag ♀ / ♂", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("Google names its voices by code, not gender. Play each one and tag it; male profiles then use a ♂ voice, female profiles a ♀ voice, for that whole language.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val locales = VoiceProfiles.all.map { it.deviceLocale }.distinct().filter { (deviceVoices[it] ?: emptyList()).isNotEmpty() }
        locales.forEach { loc ->
            item { Text(loc, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge) }
            val vs = deviceVoices[loc] ?: emptyList()
            items(vs.size) { i ->
                val v = vs[i]
                val tag = settings.voiceGender[v.name]
                val sample = VoiceProfiles.all.first { it.deviceLocale == loc }
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = {
                        previewJob?.cancel(); app.voices.stop()
                        previewJob = scope.launch { app.voices.device.speak(sample.sample, sample.copy(pitch = 1f, rate = 1f), settings.speechRate, v.name) }
                    }) { Icon(Icons.Filled.PlayArrow, "Play") }
                    Text(shortVoiceName(v.name) + (if (v.isNetworkConnectionRequired) " (online)" else ""), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    androidx.compose.material3.FilterChip(tag == "F", { app.prefs.setVoiceGender(v.name, if (tag == "F") null else "F") }, label = { Text("♀ nữ") })
                    Spacer(Modifier.width(6.dp))
                    androidx.compose.material3.FilterChip(tag == "M", { app.prefs.setVoiceGender(v.name, if (tag == "M") null else "M") }, label = { Text("♂ nam") })
                }
            }
        }
        item { Text("Accent profiles", Modifier.padding(top = 20.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        LanguageGroup.entries.filter { g -> VoiceProfiles.all.any { it.group == g } }.forEach { group ->
            item { Text(group.label, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
            val profiles = VoiceProfiles.all.filter { it.group == group }
            items(profiles.size) { i ->
                val p = profiles[i]
                val langKey = group.bookLangs.firstOrNull() ?: "en"
                val isDefault = settings.defaultVoices[langKey] == p.id ||
                        (settings.defaultVoices[langKey] == null && VoiceProfiles.defaultFor(langKey).id == p.id)
                val provider = app.voices.providerFor(p)
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(p.name, fontWeight = FontWeight.SemiBold)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    FidelityChip(p.fidelity)
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        when {
                                            provider != null -> "via ${provider.label}"
                                            p.fidelity == Fidelity.CLOUD -> "no key → device fallback (${p.deviceLocale})"
                                            else -> avail[p.id]?.label ?: "checking…"
                                        },
                                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            IconButton(onClick = { preview(p) }) { Icon(Icons.Filled.PlayArrow, "Preview") }
                            IconButton(onClick = {
                                group.bookLangs.forEach { app.prefs.setDefaultVoice(it, p.id) }
                                message("${p.name} is now the default for ${group.label}")
                            }) { Icon(if (isDefault) Icons.Filled.Star else Icons.Outlined.StarOutline, "Default") }
                        }
                        if (p.note.isNotBlank()) Text(p.note, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        // Real engine voice for this profile (fixes male/female on device).
                        val choices = deviceVoices[p.deviceLocale] ?: emptyList()
                        if (choices.isNotEmpty() && (provider == null)) {
                            var open by remember { mutableStateOf(false) }
                            val chosen = settings.deviceVoices[p.id]
                            Box {
                                OutlinedButton(onClick = { open = true }, Modifier.padding(top = 6.dp)) {
                                    Text("Phone voice: " + (chosen?.let(::shortVoiceName) ?: "Auto (${if (p.gender == com.tapread.voice.Gender.MALE) "♂ tagged or guess" else "♀ tagged or default"})"),
                                        style = MaterialTheme.typography.labelMedium)
                                }
                                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                                    DropdownMenuItem(text = { Text("Auto") }, onClick = { open = false; app.prefs.setDeviceVoice(p.id, null); preview(p) })
                                    choices.forEach { v ->
                                        DropdownMenuItem(
                                            text = { Text(shortVoiceName(v.name) + (if (v.isNetworkConnectionRequired) "  (online)" else "") + (if (v.name == chosen) "  ✓" else "")) },
                                            onClick = { open = false; app.prefs.setDeviceVoice(p.id, v.name); preview(p) })
                                    }
                                }
                            }
                            Text("Tap each one and listen — the phone's engine has ${choices.size} voices for ${p.deviceLocale}; names don't say male/female.",
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (avail[p.id] == DeviceTts.Availability.MISSING_DATA)
                            Text("Tap “Download voice data” above to install ${p.deviceLocale} for offline use.",
                                Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

/** "vi-vn-x-vif-local" → "vif-local"; keeps other engines' names intact. */
private fun shortVoiceName(n: String): String = n.substringAfter("-x-", n)
