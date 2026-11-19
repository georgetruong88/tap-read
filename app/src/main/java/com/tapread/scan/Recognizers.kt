package com.tapread.scan

import android.content.Context
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.tapread.AppLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex

/**
 * One shared set of ML Kit clients for the whole app (cover scan + page OCR), plus
 * the Google Play "optional module" download that the unbundled models need.
 */
object Recognizers {
    val latin: TextRecognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    val chinese: TextRecognizer by lazy { TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build()) }
    val japanese: TextRecognizer by lazy { TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build()) }
    val korean: TextRecognizer by lazy { TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build()) }
    val devanagari: TextRecognizer by lazy { TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build()) }
    val barcodes: BarcodeScanner by lazy {
        BarcodeScanning.getClient(BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A).build())
    }

    /** Only one recognition at a time — running several engines concurrently is what killed the app. */
    val gate = Mutex()

    /** "ready" / "downloading" / "failed: …" — shown in the scanner while models are fetched. */
    val moduleStatus = MutableStateFlow("checking")

    fun forLanguage(lang: String): TextRecognizer = when (lang.substringBefore('-')) {
        "ja" -> japanese
        "ko" -> korean
        "zh", "yue", "cmn", "nan" -> chinese
        "hi" -> devanagari
        else -> latin
    }

    /** Ask Google Play services to install the OCR/barcode modules (no-op once present). */
    fun ensureInstalled(context: Context) {
        val client = ModuleInstall.getClient(context)
        val apis = listOf(latin, chinese, japanese, korean, devanagari, barcodes)
        client.areModulesAvailable(*apis.toTypedArray())
            .addOnSuccessListener { r ->
                if (r.areModulesAvailable()) { moduleStatus.value = "ready"; AppLog.add("mlkit modules ready"); return@addOnSuccessListener }
                moduleStatus.value = "downloading"
                AppLog.add("mlkit modules missing → requesting download")
                val req = ModuleInstallRequest.newBuilder().apply { apis.forEach { addApi(it) } }.build()
                client.installModules(req)
                    .addOnSuccessListener { AppLog.add("mlkit module install requested (${if (it.areModulesAlreadyInstalled()) "already" else "pending"})") }
                    .addOnFailureListener { moduleStatus.value = "failed: ${it.message}"; AppLog.e("mlkit install", it) }
            }
            .addOnFailureListener { moduleStatus.value = "failed: ${it.message}"; AppLog.e("mlkit availability", it) }
    }

    /** Re-check quietly (after a download completes in the background). */
    fun recheck(context: Context) {
        ModuleInstall.getClient(context).areModulesAvailable(latin, chinese, japanese, korean, barcodes)
            .addOnSuccessListener { if (it.areModulesAvailable()) moduleStatus.value = "ready" }
    }
}
