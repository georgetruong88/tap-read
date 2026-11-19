package com.tapread.voice

/**
 * How faithfully a profile can actually reproduce the requested accent.
 *
 *  NATIVE  - the phone's own TTS engine ships this exact locale; works offline.
 *  CLOUD   - only a cloud provider has a real voice for it; falls back to the nearest
 *            on-device locale when no API key is configured.
 *  APPROX  - no commercial TTS engine (device or cloud) has this dialect at all. The app
 *            uses the nearest voice with prosody (pitch / tempo) tweaks and says so.
 */
enum class Fidelity { NATIVE, CLOUD, APPROX }

enum class LanguageGroup(val label: String, val bookLangs: List<String>) {
    ENGLISH("English", listOf("en")),
    VIETNAMESE("Tiếng Việt", listOf("vi")),
    MANDARIN("普通话 · Mandarin", listOf("zh", "cmn")),
    CANTONESE("粵語 · Cantonese / Min", listOf("zh", "yue", "nan")),
    JAPANESE("日本語 · Japanese", listOf("ja")),
    KOREAN("한국어 · Korean", listOf("ko")),
    OTHER("Other", emptyList()),
}

enum class Gender { FEMALE, MALE }

data class VoiceProfile(
    val id: String,
    val name: String,
    val group: LanguageGroup,
    /** BCP-47 tag handed to the on-device TextToSpeech engine. */
    val deviceLocale: String,
    val fidelity: Fidelity,
    val gender: Gender = Gender.FEMALE,
    val note: String = "",
    val pitch: Float = 1.0f,
    val rate: Float = 1.0f,
    /** Azure Speech voice short name + its locale, e.g. "en-SG-LunaNeural". */
    val azureVoice: String? = null,
    val azureLang: String? = null,
    /** Google Cloud TTS voice name + language code. */
    val googleVoice: String? = null,
    val googleLang: String? = null,
    /** FPT.AI (Vietnamese) voice id. */
    val fptVoice: String? = null,
    /** Preview sentence in the target language. */
    val sample: String,
)

object VoiceProfiles {

    private const val EN_SAMPLE = "Chapter one. It was a bright cold day in April, and the clocks were striking thirteen."
    private const val VI_SAMPLE = "Chương một. Hôm nay trời nắng đẹp, tôi ngồi đọc sách bên hiên nhà."
    private const val ZH_SAMPLE = "第一章。话说天下大势，分久必合，合久必分。"
    private const val YUE_SAMPLE = "第一章。今日天氣好好，我坐喺度睇書。"
    private const val JA_SAMPLE = "第一章。吾輩は猫である。名前はまだ無い。"
    private const val KO_SAMPLE = "제1장. 오늘은 날씨가 좋아서 책을 읽기에 딱 좋은 날입니다."

    val all: List<VoiceProfile> = listOf(
        // ─── English ─────────────────────────────────────────────────────────
        VoiceProfile("en-us", "American (General)", LanguageGroup.ENGLISH, "en-US", Fidelity.NATIVE,
            azureVoice = "en-US-JennyNeural", azureLang = "en-US",
            googleVoice = "en-US-Neural2-F", googleLang = "en-US", sample = EN_SAMPLE),
        VoiceProfile("en-au", "Australian", LanguageGroup.ENGLISH, "en-AU", Fidelity.NATIVE,
            azureVoice = "en-AU-NatashaNeural", azureLang = "en-AU",
            googleVoice = "en-AU-Neural2-A", googleLang = "en-AU", sample = EN_SAMPLE),
        VoiceProfile("en-gb", "British (RP)", LanguageGroup.ENGLISH, "en-GB", Fidelity.NATIVE,
            azureVoice = "en-GB-SoniaNeural", azureLang = "en-GB",
            googleVoice = "en-GB-Neural2-A", googleLang = "en-GB", sample = EN_SAMPLE),
        VoiceProfile("en-in", "Indian English", LanguageGroup.ENGLISH, "en-IN", Fidelity.NATIVE,
            azureVoice = "en-IN-NeerjaNeural", azureLang = "en-IN",
            googleVoice = "en-IN-Neural2-A", googleLang = "en-IN", sample = EN_SAMPLE),
        VoiceProfile("en-sg", "Singlish (Singapore)", LanguageGroup.ENGLISH, "en-GB", Fidelity.CLOUD,
            note = "Real Singapore voice needs an Azure key (en-SG). Offline uses British with a quicker, flatter delivery.",
            rate = 1.08f, pitch = 1.02f,
            azureVoice = "en-SG-LunaNeural", azureLang = "en-SG", sample = EN_SAMPLE),
        VoiceProfile("en-my", "Manglish (Malaysian English)", LanguageGroup.ENGLISH, "en-GB", Fidelity.APPROX, gender = Gender.MALE,
            note = "No TTS vendor ships Malaysian English. Uses the Singapore voice on Azure (same Malay substrate), British offline.",
            rate = 1.06f, pitch = 1.0f,
            azureVoice = "en-SG-WayneNeural", azureLang = "en-SG", sample = EN_SAMPLE),
        VoiceProfile("en-ph", "Filipino English", LanguageGroup.ENGLISH, "en-US", Fidelity.CLOUD,
            note = "Real Philippine English needs an Azure key (en-PH). Offline uses American.",
            azureVoice = "en-PH-RosaNeural", azureLang = "en-PH", sample = EN_SAMPLE),
        VoiceProfile("fil-ph", "Tagalog / Filipino", LanguageGroup.ENGLISH, "fil-PH", Fidelity.NATIVE,
            note = "For books written in Filipino.",
            azureVoice = "fil-PH-BlessicaNeural", azureLang = "fil-PH",
            googleVoice = "fil-PH-Standard-A", googleLang = "fil-PH",
            sample = "Kabanata uno. Maganda ang panahon ngayon at masarap magbasa ng libro."),
        VoiceProfile("ms-my", "Bahasa Melayu", LanguageGroup.ENGLISH, "ms-MY", Fidelity.NATIVE,
            note = "For books written in Malay.",
            azureVoice = "ms-MY-YasminNeural", azureLang = "ms-MY",
            googleVoice = "ms-MY-Standard-A", googleLang = "ms-MY",
            sample = "Bab satu. Cuaca hari ini sangat cerah, sesuai untuk membaca buku."),

        // ─── Vietnamese ──────────────────────────────────────────────────────
        VoiceProfile("vi-bac", "Giọng Bắc (Hà Nội)", LanguageGroup.VIETNAMESE, "vi-VN", Fidelity.NATIVE,
            azureVoice = "vi-VN-HoaiMyNeural", azureLang = "vi-VN",
            googleVoice = "vi-VN-Neural2-A", googleLang = "vi-VN",
            fptVoice = "banmai", sample = VI_SAMPLE),
        VoiceProfile("vi-bac-nam", "Giọng Bắc (nam)", LanguageGroup.VIETNAMESE, "vi-VN", Fidelity.NATIVE, gender = Gender.MALE,
            pitch = 0.85f,
            azureVoice = "vi-VN-NamMinhNeural", azureLang = "vi-VN",
            googleVoice = "vi-VN-Neural2-D", googleLang = "vi-VN",
            fptVoice = "leminh", sample = VI_SAMPLE),
        VoiceProfile("vi-trung", "Giọng Trung (Huế)", LanguageGroup.VIETNAMESE, "vi-VN", Fidelity.CLOUD,
            note = "Real Huế voice needs an FPT.AI key (voice “myan”). Offline: Northern voice, slower and lower.",
            pitch = 0.94f, rate = 0.93f,
            fptVoice = "myan", sample = VI_SAMPLE),
        VoiceProfile("vi-trung-nam", "Giọng Trung (nam)", LanguageGroup.VIETNAMESE, "vi-VN", Fidelity.CLOUD, gender = Gender.MALE,
            note = "FPT.AI voice “giahuy”.",
            pitch = 0.82f, rate = 0.93f,
            fptVoice = "giahuy", sample = VI_SAMPLE),
        VoiceProfile("vi-nam", "Giọng Nam (Sài Gòn)", LanguageGroup.VIETNAMESE, "vi-VN", Fidelity.CLOUD,
            note = "Real Southern voice needs an FPT.AI key (voice “lannhi”). Offline: Northern voice, lighter and a touch faster.",
            pitch = 1.04f, rate = 1.03f,
            fptVoice = "lannhi", sample = VI_SAMPLE),
        VoiceProfile("vi-nam-nam", "Giọng Nam (nam)", LanguageGroup.VIETNAMESE, "vi-VN", Fidelity.CLOUD, gender = Gender.MALE,
            note = "FPT.AI voice “minhquang”.",
            pitch = 0.88f, rate = 1.02f,
            fptVoice = "minhquang", sample = VI_SAMPLE),
        VoiceProfile("vi-nghe", "Giọng Nghệ Tĩnh", LanguageGroup.VIETNAMESE, "vi-VN", Fidelity.APPROX,
            note = "No TTS engine has a Nghệ An / Hà Tĩnh voice. Uses the Huế voice (FPT) or Northern (offline), heavier and slower.",
            pitch = 0.9f, rate = 0.9f,
            fptVoice = "giahuy", sample = VI_SAMPLE),
        VoiceProfile("vi-quang", "Giọng Quảng Nam – Đà Nẵng", LanguageGroup.VIETNAMESE, "vi-VN", Fidelity.APPROX,
            note = "No TTS engine has a Quảng voice. Uses the Huế voice (FPT) or Northern (offline).",
            pitch = 0.97f, rate = 0.97f,
            fptVoice = "myan", sample = VI_SAMPLE),
        VoiceProfile("vi-mientay", "Giọng Miền Tây", LanguageGroup.VIETNAMESE, "vi-VN", Fidelity.APPROX,
            note = "No TTS engine has a Mekong-delta voice. Uses the Saigon voice (FPT) or Northern (offline), relaxed tempo.",
            pitch = 1.02f, rate = 0.96f,
            fptVoice = "linhsan", sample = VI_SAMPLE),

        // ─── Mandarin ────────────────────────────────────────────────────────
        VoiceProfile("zh-bj", "北京 · Beijing Putonghua", LanguageGroup.MANDARIN, "zh-CN", Fidelity.NATIVE,
            azureVoice = "zh-CN-XiaoxiaoNeural", azureLang = "zh-CN",
            googleVoice = "cmn-CN-Wavenet-A", googleLang = "cmn-CN", sample = ZH_SAMPLE),
        VoiceProfile("zh-bj-m", "北京 · Beijing (male)", LanguageGroup.MANDARIN, "zh-CN", Fidelity.NATIVE, gender = Gender.MALE,
            pitch = 0.85f,
            azureVoice = "zh-CN-YunxiNeural", azureLang = "zh-CN",
            googleVoice = "cmn-CN-Wavenet-B", googleLang = "cmn-CN", sample = ZH_SAMPLE),
        VoiceProfile("zh-sh", "上海话 · Shanghainese (Wu)", LanguageGroup.MANDARIN, "zh-CN", Fidelity.CLOUD,
            note = "Real Shanghainese needs an Azure key (wuu-CN). Offline: Putonghua.",
            azureVoice = "wuu-CN-XiaotongNeural", azureLang = "wuu-CN", sample = ZH_SAMPLE),
        VoiceProfile("zh-tw", "台灣 · Taiwan Mandarin", LanguageGroup.MANDARIN, "zh-TW", Fidelity.NATIVE,
            azureVoice = "zh-TW-HsiaoChenNeural", azureLang = "zh-TW",
            googleVoice = "cmn-TW-Wavenet-A", googleLang = "cmn-TW", sample = ZH_SAMPLE),
        VoiceProfile("zh-dongbei", "东北话 · Northeastern", LanguageGroup.MANDARIN, "zh-CN", Fidelity.CLOUD,
            note = "Azure zh-CN-liaoning voice. Offline: Putonghua.",
            azureVoice = "zh-CN-liaoning-XiaobeiNeural", azureLang = "zh-CN-liaoning", sample = ZH_SAMPLE),
        VoiceProfile("zh-sichuan", "四川话 · Sichuanese", LanguageGroup.MANDARIN, "zh-CN", Fidelity.CLOUD,
            note = "Azure zh-CN-sichuan voice. Offline: Putonghua.",
            azureVoice = "zh-CN-sichuan-YunxiNeural", azureLang = "zh-CN-sichuan", sample = ZH_SAMPLE),
        VoiceProfile("zh-henan", "河南话 · Henan", LanguageGroup.MANDARIN, "zh-CN", Fidelity.CLOUD,
            note = "Azure zh-CN-henan voice. Offline: Putonghua.",
            azureVoice = "zh-CN-henan-YundengNeural", azureLang = "zh-CN-henan", sample = ZH_SAMPLE),
        VoiceProfile("zh-shandong", "山东话 · Shandong", LanguageGroup.MANDARIN, "zh-CN", Fidelity.CLOUD,
            note = "Azure zh-CN-shandong voice. Offline: Putonghua.",
            azureVoice = "zh-CN-shandong-YunxiangNeural", azureLang = "zh-CN-shandong", sample = ZH_SAMPLE),
        VoiceProfile("zh-shaanxi", "陕西话 · Shaanxi", LanguageGroup.MANDARIN, "zh-CN", Fidelity.CLOUD,
            note = "Azure zh-CN-shaanxi voice. Offline: Putonghua.",
            azureVoice = "zh-CN-shaanxi-XiaoniNeural", azureLang = "zh-CN-shaanxi", sample = ZH_SAMPLE),

        // ─── Cantonese / Min ─────────────────────────────────────────────────
        VoiceProfile("yue-hk", "香港 · Hong Kong Cantonese", LanguageGroup.CANTONESE, "yue-HK", Fidelity.NATIVE,
            azureVoice = "zh-HK-HiuMaanNeural", azureLang = "zh-HK",
            googleVoice = "yue-HK-Standard-A", googleLang = "yue-HK", sample = YUE_SAMPLE),
        VoiceProfile("yue-hk-m", "香港 · Hong Kong (male)", LanguageGroup.CANTONESE, "yue-HK", Fidelity.NATIVE, gender = Gender.MALE,
            pitch = 0.85f,
            azureVoice = "zh-HK-WanLungNeural", azureLang = "zh-HK",
            googleVoice = "yue-HK-Standard-B", googleLang = "yue-HK", sample = YUE_SAMPLE),
        VoiceProfile("yue-gz", "廣州 · Guangzhou Cantonese", LanguageGroup.CANTONESE, "yue-HK", Fidelity.CLOUD,
            note = "Azure yue-CN voice. Offline: Hong Kong Cantonese.",
            azureVoice = "yue-CN-XiaoMinNeural", azureLang = "yue-CN", sample = YUE_SAMPLE),
        VoiceProfile("nan-hokkien", "福建話 · Hokkien / Min Nan", LanguageGroup.CANTONESE, "zh-TW", Fidelity.APPROX, gender = Gender.MALE,
            note = "No commercial TTS engine ships Hokkien. Reads with Taiwan Mandarin, the closest voice available.",
            rate = 0.97f,
            azureVoice = "zh-TW-YunJheNeural", azureLang = "zh-TW",
            googleVoice = "cmn-TW-Wavenet-B", googleLang = "cmn-TW", sample = ZH_SAMPLE),

        // ─── Japanese ────────────────────────────────────────────────────────
        VoiceProfile("ja-tokyo", "東京 · Tokyo (標準語)", LanguageGroup.JAPANESE, "ja-JP", Fidelity.NATIVE,
            azureVoice = "ja-JP-NanamiNeural", azureLang = "ja-JP",
            googleVoice = "ja-JP-Neural2-B", googleLang = "ja-JP", sample = JA_SAMPLE),
        VoiceProfile("ja-tokyo-m", "東京 · Tokyo (male)", LanguageGroup.JAPANESE, "ja-JP", Fidelity.NATIVE, gender = Gender.MALE,
            pitch = 0.85f,
            azureVoice = "ja-JP-KeitaNeural", azureLang = "ja-JP",
            googleVoice = "ja-JP-Neural2-C", googleLang = "ja-JP", sample = JA_SAMPLE),
        VoiceProfile("ja-okinawa", "沖縄 · Okinawa", LanguageGroup.JAPANESE, "ja-JP", Fidelity.APPROX,
            note = "No TTS engine has an Okinawan voice. Uses standard Japanese with a slower, warmer delivery.",
            pitch = 0.96f, rate = 0.9f,
            azureVoice = "ja-JP-NanamiNeural", azureLang = "ja-JP",
            googleVoice = "ja-JP-Neural2-B", googleLang = "ja-JP", sample = JA_SAMPLE),

        // ─── Korean ──────────────────────────────────────────────────────────
        VoiceProfile("ko-seoul", "서울 · Seoul (표준어)", LanguageGroup.KOREAN, "ko-KR", Fidelity.NATIVE,
            azureVoice = "ko-KR-SunHiNeural", azureLang = "ko-KR",
            googleVoice = "ko-KR-Neural2-A", googleLang = "ko-KR", sample = KO_SAMPLE),
        VoiceProfile("ko-seoul-m", "서울 · Seoul (male)", LanguageGroup.KOREAN, "ko-KR", Fidelity.NATIVE, gender = Gender.MALE,
            pitch = 0.85f,
            azureVoice = "ko-KR-InJoonNeural", azureLang = "ko-KR",
            googleVoice = "ko-KR-Neural2-C", googleLang = "ko-KR", sample = KO_SAMPLE),
        VoiceProfile("ko-busan", "부산 · Busan (경상도)", LanguageGroup.KOREAN, "ko-KR", Fidelity.APPROX, gender = Gender.MALE,
            note = "No TTS engine has a Gyeongsang voice. Uses Seoul Korean, quicker and lower-pitched.",
            pitch = 0.92f, rate = 1.06f,
            azureVoice = "ko-KR-InJoonNeural", azureLang = "ko-KR",
            googleVoice = "ko-KR-Neural2-C", googleLang = "ko-KR", sample = KO_SAMPLE),
        VoiceProfile("ko-pyongyang", "평양 · Pyongyang (문화어)", LanguageGroup.KOREAN, "ko-KR", Fidelity.APPROX,
            note = "No TTS engine has a North Korean voice. Uses Seoul Korean, slower and more clipped.",
            pitch = 0.9f, rate = 0.92f,
            azureVoice = "ko-KR-SunHiNeural", azureLang = "ko-KR",
            googleVoice = "ko-KR-Neural2-A", googleLang = "ko-KR", sample = KO_SAMPLE),
    )

    private val byId = all.associateBy { it.id }

    fun get(id: String?): VoiceProfile? = id?.let { byId[it] }

    /** Profiles that make sense for a book in [lang] (BCP-47 prefix). */
    fun forLanguage(lang: String): List<VoiceProfile> {
        val base = lang.substringBefore('-').lowercase()
        val groups = LanguageGroup.entries.filter { base in it.bookLangs }
        return if (groups.isEmpty()) all else all.filter { it.group in groups }
    }

    /** Built-in default when the user has not chosen one for the language. */
    fun defaultFor(lang: String): VoiceProfile {
        val base = lang.substringBefore('-').lowercase()
        return when (base) {
            "vi" -> byId["vi-bac"]!!
            "zh", "cmn" -> byId["zh-bj"]!!
            "yue" -> byId["yue-hk"]!!
            "nan" -> byId["nan-hokkien"]!!
            "ja" -> byId["ja-tokyo"]!!
            "ko" -> byId["ko-seoul"]!!
            "fil", "tl" -> byId["fil-ph"]!!
            "ms" -> byId["ms-my"]!!
            else -> byId["en-us"]!!
        }
    }
}
