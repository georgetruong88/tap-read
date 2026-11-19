# TapRead — tap a book cover, hear the whole book

Android (Pixel 7 Pro, minSdk 26) reader that turns a physical book or comic into an audiobook:

* **Tap the phone on the cover** — an NFC sticker inside the cover (any NTAG213/215) launches TapRead and resumes the book. Blank stickers work too: the app remembers the tag's UID.
* **Or photograph the cover** — ML Kit reads the title (Latin / Chinese / Japanese / Korean / Devanagari) or the ISBN barcode, matches it against your shelf, and fetches public-domain books from Project Gutenberg automatically. Non-free books: attach the EPUB/PDF/TXT you own.
* **Reads the whole book** as a foreground media service: lock-screen controls, headset buttons, progress saved per sentence, resumes where you stopped.
* **Comics / manga / manhua / manhwa / Vietnamese comics** — import CBZ, CBR, PDF or page images (or photograph pages live). Speech bubbles are OCR'd per page and read in the correct order: left→right (Western, Vietnamese, manhua), right→left (manga), top→bottom (webtoon). Vertical Japanese text is re-ordered. Tap any bubble to read from there.

## Voices

Every accent requested is a *voice profile* with an honest fidelity label:

| Fidelity | Meaning |
|---|---|
| **Native · offline** | The phone's Google TTS ships this exact locale. |
| **Real voice via cloud** | Only a cloud vendor has it; add a key in Settings. Falls back to the nearest device voice otherwise. |
| **Approximation** | No commercial TTS engine has this dialect; nearest voice + pitch/tempo tweaks, labelled as such. |

| Language | Native (offline) | Cloud (key needed) | Approximation |
|---|---|---|---|
| English | US, Australian, British, Indian, Filipino (Tagalog), Malay | Singlish (Azure en-SG), Filipino English (Azure en-PH) | Manglish |
| Vietnamese | Giọng Bắc (nữ/nam) | Huế, Sài Gòn (FPT.AI myan/giahuy/lannhi/linhsan/minhquang) | Nghệ Tĩnh, Quảng Nam, Miền Tây |
| Mandarin | Beijing Putonghua, Taiwan | Shanghainese/Wu (Azure wuu-CN), Northeastern, Sichuan, Henan, Shandong, Shaanxi (Azure zh-CN-*) | — |
| Cantonese / Min | Hong Kong | Guangzhou (Azure yue-CN) | Hokkien / Min Nan (via Taiwan Mandarin) |
| Japanese | Tokyo | — | Okinawa |
| Korean | Seoul | — | Busan (Gyeongsang), Pyongyang (문화어) |

Cloud providers: **Azure Speech** (regional Chinese, SE-Asian English), **FPT.AI** (Vietnamese regional), **Google Cloud TTS** (higher-quality versions of the device languages). Keys go in Settings; nothing is required for offline use.

## Build

```bash
cd ~/Projects/tap-read
./gradlew :app:assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
```
JDK 17+ (works with the machine's JDK 25 via the `--add-opens` flags in gradle.properties), Android SDK 35.

## Install on the Pixel 7 Pro

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
# or serve it over Wi-Fi:
cp app/build/outputs/apk/debug/app-debug.apk ~/tapread.apk && (cd ~ && python3 -m http.server 8888)
# phone: http://<laptop-ip>:8888/tapread.apk
```

First run: allow Camera + Notifications. Settings → System → Languages → Text-to-speech → Google → install the voices you want offline (Vietnamese, Chinese, Cantonese, Japanese, Korean…).

## Layout

```
app/src/main/java/com/tapread/
  model/Book.kt            Book, Chunk, Cursor, ReadingOrder
  data/LibraryStore.kt     JSON shelf + cached texts/pages
  data/BookRepository.kt   import (EPUB/PDF/TXT/CBZ/CBR/images), Gutenberg fetch, cover matching
  book/TextExtractor.kt    EPUB spine walker, pdfbox text, Gutenberg header stripping
  book/Chunker.kt          sentence chunking (Latin + CJK), script-based language detection
  comic/ComicImporter.kt   pages → normalised JPEGs (zip/rar/pdf/images/camera)
  comic/ComicOcr.kt        ML Kit per page, bubble ordering LTR/RTL/vertical, tategaki handling
  scan/CoverAnalyzer.kt    barcode + 5-script OCR → title candidates
  lookup/BookLookup.kt     Open Library, Gutendex, Google Books
  voice/VoiceProfiles.kt   the accent catalog
  voice/DeviceTts.kt       Android TextToSpeech wrapper
  voice/CloudTts.kt        Azure / Google / FPT.AI REST synthesis
  voice/VoiceManager.kt    routing, prefetch, MediaPlayer
  playback/ReaderService.kt foreground service, MediaSession, notification, progress
  nfc/NfcTags.kt           NDEF read/write
  ui/…                     Compose screens: Library, Tap/Scan, Reader, Voices, Settings
```
