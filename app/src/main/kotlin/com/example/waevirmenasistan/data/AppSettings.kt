package com.example.waevirmenasistan.data

import android.content.Context

enum class AiProvider(
    val id: String,
    val label: String,
    val defaultModel: String,
    val baseUrl: String,
    val models: List<Pair<String, String>>
) {
    GEMINI(
        id = "gemini",
        label = "Google Gemini API",
        defaultModel = "gemini-3.5-flash-lite",
        baseUrl = "https://generativelanguage.googleapis.com/v1beta",
        models = listOf(
            "gemini-3.5-flash-lite" to "Gemini 3.5 Flash-Lite (En Hızlı • 1-2 sn • Önerilen)",
            "gemini-3.6-flash" to "Gemini 3.6 Flash (Hızlı & Dengeli)",
            "gemini-4-hydrogen" to "Gemini 4 Hydrogen (Derin Düşünme • Daha Yavaş)",
            "gemini-4-neon" to "Gemini 4 Neon (Ücretli Plan)",
            "gemini-4-carbon" to "Gemini 4 Carbon (Ücretli Plan)"
        )
    ),
    OPENAI(
        id = "openai",
        label = "OpenAI",
        defaultModel = "gpt-4o-mini",
        baseUrl = "https://api.openai.com/v1",
        models = listOf(
            "gpt-4o-mini" to "GPT-4o Mini",
            "gpt-4.1-mini" to "GPT-4.1 Mini",
            "gpt-4o" to "GPT-4o"
        )
    ),
    GROQ(
        id = "groq",
        label = "Groq",
        defaultModel = "llama-3.3-70b-versatile",
        baseUrl = "https://api.groq.com/openai/v1",
        models = listOf(
            "llama-3.3-70b-versatile" to "Llama 3.3 70B",
            "llama-3.1-8b-instant" to "Llama 3.1 8B Instant"
        )
    ),
    OPENROUTER(
        id = "openrouter",
        label = "OpenRouter",
        defaultModel = "google/gemini-4-hydrogen",
        baseUrl = "https://openrouter.ai/api/v1",
        models = listOf(
            "google/gemini-4-hydrogen" to "Gemini 4 Hydrogen",
            "openai/gpt-4o-mini" to "GPT-4o Mini"
        )
    ),
    CUSTOM(
        id = "custom",
        label = "Özel OpenAI Uyumlu",
        defaultModel = "gpt-4o-mini",
        baseUrl = "",
        models = emptyList()
    );

    companion object {
        fun fromId(id: String?): AiProvider = entries.firstOrNull { it.id == id } ?: GEMINI
    }
}

enum class ReplyTone(val id: String, val label: String) {
    WARM_PROFESSIONAL("warm_professional", "Sıcak & Profesyonel"),
    FORMAL("formal", "Resmi & Kurumsal"),
    FRIENDLY("friendly", "Samimi & Doğal"),
    CONCISE("concise", "Kısa & Net");

    companion object {
        fun fromId(id: String?): ReplyTone = entries.firstOrNull { it.id == id } ?: WARM_PROFESSIONAL
    }
}

enum class SupportedChatApp(
    val id: String,
    val label: String,
    val packages: List<String>
) {
    WHATSAPP("whatsapp", "WhatsApp", listOf("com.whatsapp", "com.whatsapp.w4b")),
    TELEGRAM("telegram", "Telegram", listOf("org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram")),
    INSTAGRAM("instagram", "Instagram DM", listOf("com.instagram.android")),
    MESSENGER("messenger", "Messenger", listOf("com.facebook.orca", "com.facebook.mlite")),
    SMS("sms", "SMS / Mesajlar", listOf("com.google.android.apps.messaging", "com.samsung.android.messaging", "com.android.mms")),
    TIKTOK("tiktok", "TikTok DM", listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")),
    VIBER("viber", "Viber", listOf("com.viber.voip")),
    LINE("line", "LINE", listOf("jp.naver.line.android")),
    WECHAT("wechat", "WeChat", listOf("com.tencent.mm")),
    SIGNAL("signal", "Signal", listOf("org.thoughtcrime.securesms"));

    companion object {
        val ALL_IDS: Set<String> = entries.map { it.id }.toSet()

        fun fromPackage(packageName: String?): SupportedChatApp? {
            val pkg = packageName?.trim()?.lowercase().orEmpty()
            if (pkg.isEmpty()) return null
            return entries.firstOrNull { app ->
                app.packages.any { it.equals(pkg, ignoreCase = true) }
            }
        }

        fun fromId(id: String?): SupportedChatApp? =
            entries.firstOrNull { it.id == id }
    }
}

data class AppSettings(
    val provider: AiProvider = AiProvider.GEMINI,
    val apiKey: String = "",
    val model: String = "gemini-3.5-flash-lite",
    val customBaseUrl: String = "",
    val tone: ReplyTone = ReplyTone.WARM_PROFESSIONAL,
    val businessName: String = DEFAULT_BUSINESS_NAME,
    val businessContext: String = DEFAULT_BUSINESS_CONTEXT,
    val websiteUrl: String = DEFAULT_WEBSITE_URL,
    val websiteKnowledge: String = "",
    val websiteUpdatedAt: Long = 0L,
    val instantClickTranslate: Boolean = true,
    val assistantActive: Boolean = false,
    val enabledApps: Set<String> = SupportedChatApp.ALL_IDS
) {
    companion object {
        const val DEFAULT_BUSINESS_NAME = "Mor Media Works"
        const val DEFAULT_WEBSITE_URL = "https://www.istanbulphotoshoot.com/"
        val DEFAULT_BUSINESS_CONTEXT = """
            • Individual Photosession: 100€/saat (min. 1 saat çekim, 10 fotoğrafa kadar renk düzenleme, tüm ham kareler dahil).
            • Flying Dress Photo Shooting (En Popüler): 150€/saat (min. 1 saat, 10 fotoğrafa kadar renk düzenleme, tüm ham kareler + seçilen 1 mekânda ücretsiz uçuşan elbise ve elbise asistanı; Ortaköy, Roof Validehan, Roof Galata Terrace).
            • Love Story: 200€/saat (min. 1 saat, 20 fotoğrafa kadar renk düzenleme, tüm ham kareler dahil).
            • Full Day Photo Shoot: 500€/gün (min. 6 saat, 30 fotoğrafa kadar renk düzenleme, tüm ham kareler ve özel paket; özel mekân giriş ücretleri hariç).
            • Özel Teras / Rooftop Girişleri (kişi başı): Roof Validehan (30 dk) 35€, Roof Galata Terrace 35€ (tüm rooftop giriş ücretleri kişi başı 35€'dur). Açık alanlar (Ortaköy, Beşiktaş, Karaköy, Galata Kulesi/Köprüsü, İstiklal, Taksim, Eminönü, Sirkeci, Sultanahmet, Süleymaniye, Balat) ücretsizdir.
            • Teslimat & Çalışma: En iyi saatler gündoğumu (06:30-08:30) ve gün batımı (Golden Hour). Tüm orijinal fotoğraflar (150-300+ kare) çekim hemen sonrası telefona veya bulut bağlantısıyla aktarılır; seçilen retouch kareler birkaç gün içinde teslim edilir. Sürpriz evlilik teklifi ve video çekimleri WhatsApp üzerinden planlanır.
            • Stüdyo & İletişim: Bereketzade, Kart Çınar Sk. No:4/4, Beyoğlu/İstanbul | +90 532 382 17 34
        """.trimIndent()
    }

    fun hasApiKey(): Boolean = apiKey.trim().length > 6

    fun needsWebsiteSync(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (websiteUrl.isBlank()) return false
        if (websiteKnowledge.isBlank()) return true
        val twentyFourHoursMs = 24L * 60L * 60L * 1000L
        return (nowMs - websiteUpdatedAt) > twentyFourHoursMs
    }

    fun activeBadgeLabel(): String {
        return if (hasApiKey()) {
            provider.label.substringBefore(' ')
        } else {
            "API Yok"
        }
    }
}

class SettingsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("waai_prefs", Context.MODE_PRIVATE)

    fun load(): AppSettings {
        val provider = AiProvider.fromId(prefs.getString("provider", AiProvider.GEMINI.id))
        var storedContext = prefs.getString("businessContext", "")?.trim().orEmpty()
        var storedKnowledge = prefs.getString("websiteKnowledge", "") ?: ""

        val pricingMigrated = prefs.getBoolean("pricing_v211_rooftop_35_applied", false)
        if (!pricingMigrated) {
            if (storedContext.isNotEmpty()) {
                storedContext = normalizeRooftopPricing(storedContext)
            }
            if (storedKnowledge.isNotEmpty()) {
                storedKnowledge = normalizeRooftopPricing(storedKnowledge)
            }
            prefs.edit()
                .putString("businessContext", storedContext)
                .putString("websiteKnowledge", storedKnowledge)
                .putBoolean("pricing_v211_rooftop_35_applied", true)
                .apply()
        }

        val effectiveContext = if (storedContext.isNotEmpty()) storedContext else AppSettings.DEFAULT_BUSINESS_CONTEXT

        val migratedInstant = prefs.getBoolean("instant_v24_default_applied", false)
        val instantClick = if (!migratedInstant) {
            prefs.edit()
                .putBoolean("instantClickTranslate", true)
                .putBoolean("instant_v24_default_applied", true)
                .apply()
            true
        } else {
            prefs.getBoolean("instantClickTranslate", true)
        }

        var storedModel = prefs.getString("model", provider.defaultModel)?.trim().orEmpty()
        val migratedFastLite = prefs.getBoolean("model_v219_fast_lite_applied", false)
        if (!migratedFastLite) {
            if (provider == AiProvider.GEMINI && (storedModel.isEmpty() || storedModel == "gemini-4-hydrogen")) {
                storedModel = AiProvider.GEMINI.defaultModel
            }
            prefs.edit()
                .putString("model", storedModel.ifEmpty { provider.defaultModel })
                .putBoolean("model_v219_fast_lite_applied", true)
                .apply()
        }
        if (provider == AiProvider.GEMINI && provider.models.none { it.first == storedModel }) {
            storedModel = AiProvider.GEMINI.defaultModel
            prefs.edit()
                .putString("model", storedModel)
                .apply()
        }
        val effectiveModel = storedModel.ifEmpty { provider.defaultModel }

        return AppSettings(
            provider = provider,
            apiKey = prefs.getString("apiKey", "") ?: "",
            model = effectiveModel,
            customBaseUrl = prefs.getString("customBaseUrl", "") ?: "",
            tone = ReplyTone.fromId(prefs.getString("tone", ReplyTone.WARM_PROFESSIONAL.id)),
            businessName = AppSettings.DEFAULT_BUSINESS_NAME,
            businessContext = effectiveContext,
            websiteUrl = AppSettings.DEFAULT_WEBSITE_URL,
            websiteKnowledge = storedKnowledge,
            websiteUpdatedAt = prefs.getLong("websiteUpdatedAt", 0L),
            instantClickTranslate = instantClick,
            assistantActive = prefs.getBoolean("assistantActive", false),
            enabledApps = getEnabledApps()
        )
    }

    private fun normalizeRooftopPricing(input: String): String {
        return input
            .replace(Regex("(?i)(Roof\\s+Validehan[^\\n]{0,40}?)75\\s*(€|EUR|Euro)"), "$135€")
            .replace(Regex("(?i)(Galata[^\\n]{0,40}?)75\\s*(€|EUR|Euro)"), "$135€")
            .replace(Regex("(?i)((?:teras|rooftop|enterance|entrance)[^\\n]{0,60}?)75\\s*(€|EUR|Euro)"), "$135€")
            .replace("75€", "35€")
    }

    fun isAssistantActive(): Boolean = prefs.getBoolean("assistantActive", false)

    fun saveAssistantActive(active: Boolean) {
        prefs.edit()
            .putBoolean("assistantActive", active)
            .apply()
    }

    fun saveInstantClick(enabled: Boolean) {
        prefs.edit()
            .putBoolean("instantClickTranslate", enabled)
            .putBoolean("instant_v24_default_applied", true)
            .apply()
    }

    fun getEnabledApps(): Set<String> {
        if (!prefs.contains("enabledApps")) return SupportedChatApp.ALL_IDS
        val saved = prefs.getStringSet("enabledApps", SupportedChatApp.ALL_IDS)
        return saved?.filter { SupportedChatApp.fromId(it) != null }?.toSet() ?: emptySet()
    }

    fun saveEnabledApps(apps: Set<String>) {
        prefs.edit()
            .putStringSet("enabledApps", HashSet(apps))
            .apply()
    }

    fun isPackageEnabled(packageName: String?): Boolean {
        val app = SupportedChatApp.fromPackage(packageName) ?: return false
        return getEnabledApps().contains(app.id)
    }

    fun save(settings: AppSettings) {
        val finalContext = settings.businessContext.trim().ifEmpty { AppSettings.DEFAULT_BUSINESS_CONTEXT }
        prefs.edit()
            .putString("provider", settings.provider.id)
            .putString("apiKey", settings.apiKey.trim())
            .putString("model", settings.model.trim())
            .putString("customBaseUrl", settings.customBaseUrl.trim())
            .putString("tone", settings.tone.id)
            .putString("businessName", AppSettings.DEFAULT_BUSINESS_NAME)
            .putString("businessContext", finalContext)
            .putString("websiteUrl", AppSettings.DEFAULT_WEBSITE_URL)
            .putString("websiteKnowledge", settings.websiteKnowledge.trim())
            .putLong("websiteUpdatedAt", settings.websiteUpdatedAt)
            .putBoolean("instantClickTranslate", settings.instantClickTranslate)
            .putBoolean("instant_v24_default_applied", true)
            .putBoolean("model_v219_fast_lite_applied", true)
            .putBoolean("assistantActive", settings.assistantActive)
            .putStringSet("enabledApps", HashSet(settings.enabledApps))
            .apply()
    }
}
