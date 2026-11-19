package com.tapread.nfc

import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable

object NfcTags {
    const val MIME = "application/vnd.tapread.book"

    fun uid(tag: Tag): String = tag.id.joinToString("") { "%02X".format(it) }

    /** Book id stored by this app on the tag, if any. */
    fun readBookId(tag: Tag): String? {
        val ndef = Ndef.get(tag) ?: return null
        val msg: NdefMessage = ndef.cachedNdefMessage ?: runCatching {
            ndef.connect(); ndef.ndefMessage.also { ndef.close() }
        }.getOrNull() ?: return null
        for (r in msg.records) {
            if (r.tnf == NdefRecord.TNF_MIME_MEDIA && String(r.type, Charsets.US_ASCII) == MIME) {
                return String(r.payload, Charsets.UTF_8)
            }
        }
        return null
    }

    /** Writes our MIME record (+ an Android Application Record so a tap launches TapRead). */
    fun writeBookId(tag: Tag, bookId: String, packageName: String): Result<Unit> = runCatching {
        val msg = NdefMessage(arrayOf(
            NdefRecord.createMime(MIME, bookId.toByteArray(Charsets.UTF_8)),
            NdefRecord.createApplicationRecord(packageName),
        ))
        Ndef.get(tag)?.let { ndef ->
            ndef.connect()
            try {
                check(ndef.isWritable) { "Tag is read-only" }
                check(ndef.maxSize >= msg.toByteArray().size) { "Tag too small (${ndef.maxSize} bytes)" }
                ndef.writeNdefMessage(msg)
            } finally { ndef.close() }
            return@runCatching
        }
        NdefFormatable.get(tag)?.let { f ->
            f.connect()
            try { f.format(msg) } finally { f.close() }
            return@runCatching
        }
        error("This tag does not support NDEF")
    }
}
