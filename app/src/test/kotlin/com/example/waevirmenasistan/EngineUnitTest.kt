package com.example.waevirmenasistan

import com.example.waevirmenasistan.accessibility.WhatsAppNodeHelper
import com.example.waevirmenasistan.data.AiProvider
import com.example.waevirmenasistan.data.AppSettings
import com.example.waevirmenasistan.engine.LanguageMap
import com.example.waevirmenasistan.engine.LlmJsonParser
import com.example.waevirmenasistan.engine.TranslationCoordinator
import com.example.waevirmenasistan.engine.WebsiteKnowledgeFetcher
import com.example.waevirmenasistan.update.GitHubUpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineUnitTest {

    @Test
    fun `language map resolves Turkish names`() {
        assertEquals("Almanca", LanguageMap.getNameTr("de"))
        assertEquals("İngilizce", LanguageMap.getNameTr("en-US"))
        assertEquals("Arapça", LanguageMap.getNameTr("ar"))
    }

    @Test
    fun `llm json parser extracts markdown wrapped json`() {
        val raw = """
            ```json
            {
              "detectedLang": "de",
              "languageNameTr": "Almanca",
              "turkishTranslation": "Cumartesi müsait misiniz?",
              "replyInCustomerLanguage": "Ja, am Samstag sind wir um 15:00 Uhr frei.",
              "replyTurkishMeaning": "Evet, Cumartesi saat 15:00'te müsaitiz."
            }
            ```
        """.trimIndent()
        val parsed = LlmJsonParser.parseOutcome(raw, "Gemini (gemini-4-hydrogen)")
        assertEquals("de", parsed.detectedLang)
        assertEquals("Almanca", parsed.languageNameTr)
        assertTrue(parsed.replyInCustomerLanguage.contains("15:00"))
    }

    @Test
    fun `app settings validates api key presence`() {
        val noKey = AppSettings(provider = AiProvider.GEMINI, apiKey = "")
        assertFalse(noKey.hasApiKey())
        assertEquals("API Yok", noKey.activeBadgeLabel())

        val withKey = AppSettings(provider = AiProvider.GEMINI, apiKey = "AIzaSyTestKey123")
        assertTrue(withKey.hasApiKey())
        assertEquals("Google", withKey.activeBadgeLabel())
        assertEquals("gemini-3.5-flash-lite", AiProvider.GEMINI.defaultModel)
        assertEquals("gemini-3.5-flash-lite", withKey.model)
        assertTrue(AiProvider.GEMINI.models.any { it.first == "gemini-4-hydrogen" })
        assertEquals("Mor Media Works", withKey.businessName)
        assertEquals("https://www.istanbulphotoshoot.com/", withKey.websiteUrl)
        assertTrue(withKey.instantClickTranslate)
        assertFalse(withKey.assistantActive)
        assertTrue(withKey.businessContext.contains("100€"))
        assertTrue(withKey.businessContext.contains("150€"))
        assertTrue(withKey.businessContext.contains("200€"))
        assertTrue(withKey.businessContext.contains("500€"))
    }

    @Test
    fun `coordinator strictly requires api key without free fallback`() {
        val coordinator = TranslationCoordinator()
        val settings = AppSettings(apiKey = "")
        val ex = assertThrows(IllegalArgumentException::class.java) {
            coordinator.translateAndReply(
                settings = settings,
                messageText = "Hello",
                customerName = "John",
                chatContext = emptyList()
            )
        }
        assertTrue(ex.message!!.contains("API anahtarı"))
    }

    @Test
    fun `website knowledge fetcher extracts clean pricing text from html`() {
        val html = """
            <html><body>
            <nav>Home Pricing Contact</nav>
            <main>
              <h1>Pricing List</h1>
              <p>Flying Dress Photo Shooting &euro;150 per hour</p>
              <script>console.log('ignore');</script>
            </main>
            <footer>Copyright</footer>
            </body></html>
        """.trimIndent()
        val text = WebsiteKnowledgeFetcher.extractCleanText(html)
        assertTrue(text.contains("Pricing List"))
        assertTrue(text.contains("€150 per hour"))
        assertFalse(text.contains("console.log"))
    }

    @Test
    fun `website knowledge fetcher discovers internal pricing and faq urls`() {
        val html = """
            <a href="/pricing/">Pricing</a>
            <a href="/tr/pricing/">TR Pricing</a>
            <a href="/booking/">Booking</a>
            <a href="https://external.com/pricing/">External</a>
        """.trimIndent()
        val urls = WebsiteKnowledgeFetcher.extractInternalInfoUrls("https://www.istanbulphotoshoot.com/", html)
        assertEquals(listOf(
            "https://www.istanbulphotoshoot.com/pricing/",
            "https://www.istanbulphotoshoot.com/booking/"
        ), urls)
    }

    @Test
    fun `flood grouping merges unbroken customer burst and stops at own reply`() {
        val turns = listOf(
            false to "Old question",
            true to "Sure, how can I help?",
            false to "Hi",
            false to "We are 2 people",
            false to "How much for flying dress?"
        )
        val grouped = WhatsAppNodeHelper.groupFloodAroundIndex(turns, targetIndex = 3)
        assertEquals("Hi\nWe are 2 people\nHow much for flying dress?", grouped)
    }

    @Test
    fun `github update checker parses release json and compares versions`() {
        val apiJson = """
            {
              "tag_name": "v2.3",
              "body": "versionCode: 14\nYeni ozellikler",
              "assets": [
                {
                  "name": "WA-Cevirmen-Asistan.apk",
                  "browser_download_url": "https://github.com/onurozer34/wa-cevirmen-asistan/releases/download/v2.3/WA-Cevirmen-Asistan.apk"
                }
              ]
            }
        """.trimIndent()
        val parsed = GitHubUpdateChecker.parseReleaseApiJson(apiJson)!!
        assertEquals("2.3", parsed.versionName)
        assertEquals(14, parsed.versionCode)
        assertTrue(GitHubUpdateChecker.compareSemanticVersions("2.3", "2.2") > 0)
        assertEquals(0, GitHubUpdateChecker.compareSemanticVersions("v2.2", "2.2"))

        val otaManifest = """
            {
              "versionCode": 15,
              "versionName": "2.4",
              "downloadUrl": "https://wa-cevirmen-ota.mor-media-drive-sync-bridge.workers.dev/WA-Cevirmen-Asistan.apk",
              "notes": "Cloudflare OTA build"
            }
        """.trimIndent()
        val parsedManifest = GitHubUpdateChecker.parseVersionJson(otaManifest)!!
        assertEquals("2.4", parsedManifest.versionName)
        assertEquals(15, parsedManifest.versionCode)
        assertTrue(parsedManifest.downloadUrl == "https://wa-cevirmen-ota.mor-media-drive-sync-bridge.workers.dev/WA-Cevirmen-Asistan.apk")
    }

    @Test
    fun `outgoing bubble detector distinguishes long outgoing bubbles from customer bubbles`() {
        val screenW = 1080
        // Customer bubble anchored to left (~4% to ~84%)
        assertFalse(WhatsAppNodeHelper.isOutgoingBounds(left = 45, right = 910, screenWidth = screenW))
        // Short customer bubble
        assertFalse(WhatsAppNodeHelper.isOutgoingBounds(left = 45, right = 260, screenWidth = screenW))
        // Long green own bubble anchored to right (~17% to ~96%)
        assertTrue(WhatsAppNodeHelper.isOutgoingBounds(left = 185, right = 1035, screenWidth = screenW))
        // Short own bubble
        assertTrue(WhatsAppNodeHelper.isOutgoingBounds(left = 820, right = 1035, screenWidth = screenW))
    }

    @Test
    fun `multi-selection formatting filters outgoing messages and cleans copied timestamps`() {
        val msgs = listOf(
            WhatsAppNodeHelper.TappedMessage("First customer question", android.graphics.Rect(), isOutgoing = false),
            WhatsAppNodeHelper.TappedMessage("My own reply", android.graphics.Rect(), isOutgoing = true),
            WhatsAppNodeHelper.TappedMessage("Second customer question", android.graphics.Rect(), isOutgoing = false)
        )
        assertEquals("First customer question\nSecond customer question", WhatsAppNodeHelper.formatSelectedMessages(msgs))

        val copied = """
            [27.11 20:44] +33 6 95 30 22 86: Hello, can we book?
            [27.11 20:45] +33 6 95 30 22 86: Which colors are available?
        """.trimIndent()
        assertEquals("Hello, can we book?\nWhich colors are available?", WhatsAppNodeHelper.cleanWhatsAppCopiedText(copied))
    }

    @Test
    fun `rooftop pricing sanitization updates 75 euro to 35 euro`() {
        val rawSite = """
            Photo shoot on the most beautiful terrace Roof Validehan of Istanbul! 30 min Enterance Fee 75€ Per Person.
            Galata Roof enterance fee 75€
        """.trimIndent()
        val sanitized = WebsiteKnowledgeFetcher.sanitizeSiteKnowledge(rawSite)
        assertFalse(sanitized.contains("75€"))
        assertTrue(sanitized.contains("35€"))

        val defaults = AppSettings()
        assertTrue(defaults.businessContext.contains("35€"))
        assertFalse(defaults.businessContext.contains("75€"))
    }

    @Test
    fun `direct translate only prompt isolates custom text without blending draft or context`() {
        val engine = com.example.waevirmenasistan.engine.LlmApiEngine()
        val settings = AppSettings(apiKey = "AIzaSyTestKey123")
        val sys = engine.buildSystemPrompt(settings, targetLang = "fr", directTranslateOnly = true)
        val usr = engine.buildUserPrompt(
            messageText = "Old customer msg",
            customerName = "Claire",
            chatContext = listOf(com.example.waevirmenasistan.engine.ChatTurn(false, "Context msg")),
            instruction = "Saat 17:00 uygundur, sizi bekliyoruz.",
            currentReplyForeign = "Previous draft reply",
            currentReplyTurkish = "Önceki taslak",
            targetLang = "fr",
            directTranslateOnly = true
        )
        assertTrue(sys.contains("Fransızca"))
        assertTrue(usr.contains("Saat 17:00 uygundur, sizi bekliyoruz."))
        assertFalse(usr.contains("Previous draft reply"))
        assertFalse(usr.contains("Context msg"))
    }

    @Test
    fun `gemini fallback retries other models but stops on bad api key`() {
        val engine = com.example.waevirmenasistan.engine.LlmApiEngine()
        assertTrue(engine.shouldTryNextModel(400, "Unsupported parameter: temperature"))
        assertTrue(engine.shouldTryNextModel(404, "model not found"))
        assertTrue(engine.shouldTryNextModel(503, "overloaded"))
        assertFalse(engine.shouldTryNextModel(400, "API key not valid. Please pass a valid API key."))
        assertFalse(engine.shouldTryNextModel(403, "permission denied"))
        assertFalse(engine.shouldTryNextModel(401, "unauthorized"))
    }

    @Test
    fun `gemini thinking level picks minimal for flash and low for gemini 4`() {
        val engine = com.example.waevirmenasistan.engine.LlmApiEngine()
        assertEquals("MINIMAL", engine.thinkingLevelForModel("gemini-3.5-flash-lite"))
        assertEquals("MINIMAL", engine.thinkingLevelForModel("gemini-3.6-flash"))
        assertEquals("LOW", engine.thinkingLevelForModel("gemini-4-hydrogen"))
        assertEquals("LOW", engine.thinkingLevelForModel("gemini-4-neon"))
        assertEquals("LOW", engine.thinkingLevelForModel("gemini-4-carbon"))
        assertEquals(null, engine.thinkingLevelForModel("gemini-2.5-flash"))
    }

    @Test
    fun `system prompt caps large website knowledge for low latency`() {
        val engine = com.example.waevirmenasistan.engine.LlmApiEngine()
        val hugeKnowledge = (1..400).joinToString("\n") { "Package row $it pricing details and info for tourists." }
        val settings = AppSettings(
            apiKey = "AIzaSyTestKey123",
            websiteKnowledge = hugeKnowledge
        )
        val prompt = engine.buildSystemPrompt(settings)
        assertTrue(prompt.length < 4_500)
    }

    @Test
    fun `ota url validator enforces https and trusted release hosts`() {
        val cfUrl = GitHubUpdateChecker.validateTrustedOtaUrl(
            "https://wa-cevirmen-ota.mor-media-drive-sync-bridge.workers.dev/WA-Cevirmen-Asistan.apk"
        )
        assertEquals("https", cfUrl.protocol)
        val ghAssetUrl = GitHubUpdateChecker.validateTrustedOtaUrl(
            "https://objects.githubusercontent.com/github-production-release-asset/123/app.apk"
        )
        assertEquals("objects.githubusercontent.com", ghAssetUrl.host)

        assertThrows(SecurityException::class.java) {
            GitHubUpdateChecker.validateTrustedOtaUrl("http://wa-cevirmen-ota.mor-media-drive-sync-bridge.workers.dev/app.apk")
        }
        assertThrows(SecurityException::class.java) {
            GitHubUpdateChecker.validateTrustedOtaUrl("https://evil.example.com/WA-Cevirmen-Asistan.apk")
        }
    }

    @Test
    fun `supported chat apps map all 10 messaging platforms and default enabled`() {
        val apps = com.example.waevirmenasistan.data.SupportedChatApp.entries
        assertEquals(10, apps.size)
        val defaults = AppSettings()
        assertEquals(10, defaults.enabledApps.size)

        assertEquals(com.example.waevirmenasistan.data.SupportedChatApp.WHATSAPP, com.example.waevirmenasistan.data.SupportedChatApp.fromPackage("com.whatsapp"))
        assertEquals(com.example.waevirmenasistan.data.SupportedChatApp.WHATSAPP, com.example.waevirmenasistan.data.SupportedChatApp.fromPackage("com.whatsapp.w4b"))
        assertEquals(com.example.waevirmenasistan.data.SupportedChatApp.TELEGRAM, com.example.waevirmenasistan.data.SupportedChatApp.fromPackage("org.telegram.messenger"))
        assertEquals(com.example.waevirmenasistan.data.SupportedChatApp.TELEGRAM, com.example.waevirmenasistan.data.SupportedChatApp.fromPackage("org.thunderdog.challegram"))
        assertEquals(com.example.waevirmenasistan.data.SupportedChatApp.INSTAGRAM, com.example.waevirmenasistan.data.SupportedChatApp.fromPackage("com.instagram.android"))
        assertEquals(com.example.waevirmenasistan.data.SupportedChatApp.MESSENGER, com.example.waevirmenasistan.data.SupportedChatApp.fromPackage("com.facebook.orca"))
        assertEquals(com.example.waevirmenasistan.data.SupportedChatApp.SMS, com.example.waevirmenasistan.data.SupportedChatApp.fromPackage("com.google.android.apps.messaging"))
        assertEquals(com.example.waevirmenasistan.data.SupportedChatApp.SMS, com.example.waevirmenasistan.data.SupportedChatApp.fromPackage("com.samsung.android.messaging"))
        assertEquals(com.example.waevirmenasistan.data.SupportedChatApp.TIKTOK, com.example.waevirmenasistan.data.SupportedChatApp.fromPackage("com.zhiliaoapp.musically"))
        assertEquals(com.example.waevirmenasistan.data.SupportedChatApp.VIBER, com.example.waevirmenasistan.data.SupportedChatApp.fromPackage("com.viber.voip"))
        assertEquals(com.example.waevirmenasistan.data.SupportedChatApp.LINE, com.example.waevirmenasistan.data.SupportedChatApp.fromPackage("jp.naver.line.android"))
        assertEquals(com.example.waevirmenasistan.data.SupportedChatApp.WECHAT, com.example.waevirmenasistan.data.SupportedChatApp.fromPackage("com.tencent.mm"))
        assertEquals(com.example.waevirmenasistan.data.SupportedChatApp.SIGNAL, com.example.waevirmenasistan.data.SupportedChatApp.fromPackage("org.thoughtcrime.securesms"))
        assertEquals(null, com.example.waevirmenasistan.data.SupportedChatApp.fromPackage("com.android.chrome"))
    }

    @Test
    fun `telegram cell text cleaner parses incoming and outgoing accessibility descriptions`() {
        val incoming = WhatsAppNodeHelper.cleanTelegramCellText("Received message, Hello how much?, 14:32")
        assertEquals("Hello how much?" to false, incoming)

        val outgoing = WhatsAppNodeHelper.cleanTelegramCellText("Gönderilen mesaj, 150 Euro saatlik 14:35 Okundu")
        assertEquals("150 Euro saatlik" to true, outgoing)
    }
}
