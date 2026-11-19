package com.tapread.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.tapread.TapReadApp
import com.tapread.AppLog
import androidx.compose.material3.Button
import android.content.Intent

@Composable
fun SettingsScreen() {
    val app = TapReadApp.get(LocalContext.current)
    val s by app.prefs.settings.collectAsState()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)

        Text("Speed ${"%.2f".format(s.speechRate)}×", style = MaterialTheme.typography.labelLarge)
        Slider(value = s.speechRate, valueRange = 0.5f..2.0f, steps = 14, onValueChange = { v -> app.prefs.update { it.copy(speechRate = v) } })

        ToggleRow("Start reading as soon as a cover is tapped or recognised", s.autoReadOnTap) { v -> app.prefs.update { it.copy(autoReadOnTap = v) } }
        ToggleRow("Open the camera scanner when the app launches", s.startOnScan) { v -> app.prefs.update { it.copy(startOnScan = v) } }
        ToggleRow("Hands-free: keep scanning and read as soon as a cover is recognised", s.autoScan) { v -> app.prefs.update { it.copy(autoScan = v) } }
        ToggleRow("Prefer cloud voices when a key is set (real regional accents)", s.preferCloudVoices) { v -> app.prefs.update { it.copy(preferCloudVoices = v) } }

        HorizontalDivider()
        Text("Cloud voice providers (optional)", style = MaterialTheme.typography.titleMedium)
        Text("Without keys, everything runs on the phone's own Google TTS voices (US/UK/AU/Indian English, Vietnamese, Mandarin, Cantonese, Japanese, Korean, Filipino, Malay). Keys unlock Singlish, Filipino English, Shanghainese, Sichuanese and other regional Mandarin, Guangzhou Cantonese, and Vietnamese Huế / Sài Gòn voices.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        Text("Azure Speech — en-SG, en-PH, wuu-CN (Shanghai), yue-CN, zh-CN regional dialects. Free tier: 500k chars/month.", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(s.azureKey, { v -> app.prefs.update { it.copy(azureKey = v) } }, label = { Text("Azure Speech key") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(s.azureRegion, { v -> app.prefs.update { it.copy(azureRegion = v) } }, label = { Text("Azure region (e.g. southeastasia, eastasia)") },
            singleLine = true, modifier = Modifier.fillMaxWidth())

        Text("FPT.AI — Vietnamese regional voices: Bắc (banmai, leminh), Huế (myan, giahuy), Nam (lannhi, linhsan, minhquang). fpt.ai/tts", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(s.fptKey, { v -> app.prefs.update { it.copy(fptKey = v) } }, label = { Text("FPT.AI API key") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())

        Text("Google Cloud Text-to-Speech — higher-quality Neural2/WaveNet versions of the on-device languages.", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(s.googleTtsKey, { v -> app.prefs.update { it.copy(googleTtsKey = v) } }, label = { Text("Google Cloud TTS API key") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())

        HorizontalDivider()
        Text("Diagnostics", style = MaterialTheme.typography.titleMedium)
        val log by AppLog.text.collectAsState()
        val ctx = LocalContext.current
        Button(onClick = {
            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, log), "Share log"))
        }) { Text("Share log") }
        Text(log.lines().takeLast(40).joinToString("\n"), style = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace))

        HorizontalDivider()
        Text("How “tap the cover” works", style = MaterialTheme.typography.titleMedium)
        Text("No NFC sticker needed: open TapRead (it starts on the scanner), hold the phone 20–30 cm above the front cover, and it reads the title and starts the book by itself. Scanning the ISBN barcode on the back works too.\n\nWith a sticker it becomes a literal tap:\n" +
             "1. Stick any cheap NFC sticker (NTAG213/215, a few thousand đồng each on Shopee) inside a book's cover.\n" +
             "2. In Library → ⋮ → “Link NFC tag on cover”, then hold the phone on the sticker.\n" +
             "3. From then on, tapping the phone on that cover — even with TapRead closed — opens the book and starts reading where you left off.\n\n" +
             "No sticker? Photograph the cover in Tap / Scan: the title/ISBN is recognised, matched against your shelf, and public-domain books are fetched from Project Gutenberg automatically.",
            style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ToggleRow(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(value, onChange)
    }
}
