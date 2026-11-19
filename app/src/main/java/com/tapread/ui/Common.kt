package com.tapread.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.tapread.voice.Fidelity

data class Lang(val code: String, val label: String)

val LANGUAGES = listOf(
    Lang("en", "English"),
    Lang("vi", "Tiếng Việt"),
    Lang("zh", "中文 · Mandarin"),
    Lang("yue", "粵語 · Cantonese"),
    Lang("ja", "日本語"),
    Lang("ko", "한국어"),
    Lang("fil", "Filipino"),
    Lang("ms", "Bahasa Melayu"),
    Lang("hi", "हिन्दी"),
)

fun langLabel(code: String) = LANGUAGES.firstOrNull { it.code == code.substringBefore('-') }?.label ?: code

@Composable
fun FidelityChip(f: Fidelity, modifier: Modifier = Modifier) {
    val (label, color) = when (f) {
        Fidelity.NATIVE -> "Native · offline" to Color(0xFF2E7D32)
        Fidelity.CLOUD -> "Real voice via cloud" to Color(0xFF1565C0)
        Fidelity.APPROX -> "Approximation" to Color(0xFFB26A00)
    }
    AssistChip(
        onClick = {}, modifier = modifier,
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        colors = AssistChipDefaults.assistChipColors(labelColor = color),
        border = AssistChipDefaults.assistChipBorder(enabled = true, borderColor = color.copy(alpha = 0.5f)),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LanguageDropdown(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, label: String = "Language") {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }, modifier = modifier) {
        OutlinedTextField(
            value = langLabel(value), onValueChange = {}, readOnly = true, label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.menuAnchor(),
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            LANGUAGES.forEach { l ->
                DropdownMenuItem(text = { Text(l.label) }, onClick = { onChange(l.code); open = false })
            }
        }
    }
}

@Composable
fun KeyValue(k: String, v: String) {
    Row(Modifier.padding(vertical = 2.dp)) {
        Text(k, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("  $v", style = MaterialTheme.typography.bodyMedium)
    }
}
