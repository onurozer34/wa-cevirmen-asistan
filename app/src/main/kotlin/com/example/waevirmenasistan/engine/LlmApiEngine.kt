package com.example.waevirmenasistan.engine

import com.example.waevirmenasistan.data.AiProvider
import com.example.waevirmenasistan.data.AppSettings
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.nio.charset.StandardCharsets

object LlmJsonParser {
    fun parseOutcome(raw: String, engineUsed: String): TranslationOutcome {
        val json = extractJsonObject(raw)
        val detected = json.optString("detectedLang", "en").trim().lowercase().ifEmpty { "en" }
        val langNameTr = json.optString("languageNameTr").trim().ifEmpty { LanguageMap.getNameTr(detected) }
        return TranslationOutcome(
            detectedLang = detected,
            languageNameTr = langNameTr,
            turkishTranslation = json.optString("turkishTranslation").trim(),
            replyInCustomerLanguage = json.optString("replyInCustomerLanguage").trim(),
            replyTurkishMeaning = json.optString("replyTurkishMeaning").trim(),
            engineUsed = engineUsed
        )
    }

    fun extractJsonObject(raw: String): JSONObject {
        val trimmed = raw.trim()
        return try {
            JSONObject(trimmed)
        } catch (_: Exception) {
            val start = trimmed.indexOf('{')
            val end = trimmed.lastIndexOf('}')
            if (start >= 0 && end > start) {
                JSONObject(trimmed.substring(start, end + 1))
            } else {
                throw IllegalStateException("AI yanıtı JSON formatında çözümlenemedi.")
            }
        }
    }
}

class LlmApiEngine {

    private companion object {
        const val MAX_PROMPT_WEBSITE_CHARS = 1_800
    }

    fun testConnection(settings: AppSettings): TranslationOutcome {
        val lightweightSettings = settings.copy(
            businessContext = "",
            websiteKnowledge = ""
        )
        return runTurn(
            settings = lightweightSettings,
            messageText = "Hello, are you available tomorrow afternoon?",
            customerName = "Test",
            chatContext = emptyList(),
            connectTimeoutMs = 10_000,
            readTimeoutMs = 18_000
        )
    }

    fun runTurn(
        settings: AppSettings,
        messageText: String,
        customerName: String,
        chatContext: List<ChatTurn>,
        instruction: String? = null,
        currentReplyForeign: String? = null,
        currentReplyTurkish: String? = null,
        targetLang: String? = null,
        directTranslateOnly: Boolean = false,
        connectTimeoutMs: Int = 12_000,
        readTimeoutMs: Int = 22_000
    ): TranslationOutcome {
        val key = settings.apiKey.trim()
        require(key.isNotEmpty()) { "API anahtarı bulunamadı." }

        val systemInstruction = buildSystemPrompt(settings, targetLang = targetLang, directTranslateOnly = directTranslateOnly)
        val userPrompt = buildUserPrompt(
            messageText = messageText,
            customerName = customerName,
            chatContext = chatContext,
            instruction = instruction,
            currentReplyForeign = currentReplyForeign,
            currentReplyTurkish = currentReplyTurkish,
            targetLang = targetLang,
            directTranslateOnly = directTranslateOnly
        )

        return if (settings.provider == AiProvider.GEMINI) {
            callGemini(settings, key, systemInstruction, userPrompt, connectTimeoutMs, readTimeoutMs)
        } else {
            callOpenAICompatible(settings, key, systemInstruction, userPrompt, connectTimeoutMs, readTimeoutMs)
        }
    }

    internal fun buildSystemPrompt(
        settings: AppSettings,
        targetLang: String? = null,
        directTranslateOnly: Boolean = false
    ): String {
        if (directTranslateOnly) {
            val langCode = targetLang?.trim().orEmpty().ifEmpty { "en" }
            val langName = LanguageMap.getNameTr(langCode)
            return buildString {
                appendLine("Sen hassas bir çok dilli çevirmensin.")
                appendLine("Görevin YALNIZCA kullanıcının verdiği cümleyi $langName ($langCode) diline doğal, akıcı ve sohbet mesajı olarak göndermeye hazır şekilde birebir çevirmektir.")
                appendLine("Kurallar:")
                appendLine("- Önceki mesajlarla, eski taslaklarla veya işletme metinleriyle ASLA birleştirme, cümle ekleme veya çıkarma yapma.")
                appendLine("- detectedLang alanına '$langCode', languageNameTr alanına '$langName' yaz.")
                appendLine("- replyInCustomerLanguage alanına YALNIZCA kullanıcının verdiği cümlenin $langName dilindeki doğrudan çevirisini yaz.")
                appendLine("- replyTurkishMeaning alanına bu çevirinin net Türkçe karşılığını, turkishTranslation alanına kullanıcının orijinal metnini yaz.")
                appendLine("- Sadece geçerli JSON döndür.")
            }
        }
        val bizLines = buildList {
            if (settings.businessName.isNotBlank()) add("İşletme Adı: ${settings.businessName.trim()}")
            if (settings.businessContext.isNotBlank()) add("İşletme/Hizmet Bilgileri: ${settings.businessContext.trim()}")
        }
        return buildString {
            appendLine("Sen sohbet uygulamaları üzerinden yabancı müşterilerle yazışan bir işletme sahibinin kıdemli çok dilli iletişim asistanısın.")
            appendLine("Görevlerin:")
            appendLine("1) Müşterinin yabancı dildeki mesajını doğal, eksiksiz Türkçeye çevirmek.")
            appendLine("2) Müşterinin konuştuğu DİLDE (detectedLang) gönderilmeye hazır, akıcı ve nazik bir yanıt yazmak.")
            appendLine("3) Yazdığın yanıtın birebir Türkçe anlamını (replyTurkishMeaning) kullanıcıya göstermek.")
            appendLine("Varsayılan ton: ${settings.tone.label}.")
            if (bizLines.isNotEmpty()) {
                bizLines.forEach { appendLine(it) }
            }
            if (settings.websiteKnowledge.isNotBlank()) {
                val compactKnowledge = trimForPrompt(settings.websiteKnowledge, MAX_PROMPT_WEBSITE_CHARS)
                appendLine()
                appendLine("Ek Web Özeti (${settings.websiteUrl.ifBlank { "Web" }}):")
                appendLine(compactKnowledge)
            }
            appendLine("Kurallar:")
            appendLine("- turkishTranslation alanında YALNIZCA 'SEÇİLEN MÜŞTERİ MESAJI' bölümündeki metni eksiksiz Türkçeye çevir; önceki sohbet geçmişindeki üst mesajları veya işletme sahibinin ('Ben') yazdıklarını ASLA çeviriye katma.")
            appendLine("- Seçilen müşteri mesajı birden fazla seçilmiş baloncuktan oluşuyorsa (satır satır listelenmişse), tüm seçilen baloncukları eksiksiz çevir ve hepsine tek bir tutarlı, akıcı cevap üret.")
            appendLine("- ÖZEL TERAS / ROOFTOP GİRİŞ ÜCRETİ: Tüm özel teras / rooftop giriş ücretleri (Roof Validehan, Roof Galata Terrace vb.) kişi başı 35€'dur. Web sitesi metninde eski 75€ ifadesi geçse bile daima 35€ olarak belirt.")
            appendLine("- Cevabı doğrudan müşterinin kendi dilinde yaz.")
            appendLine("- Verilmeyen fiyat/tarih/adres bilgisi uydurma; eksikse nazikçe sor veya kullanıcının talimatını uygula.")
            appendLine("- Sadece geçerli JSON döndür.")
        }
    }

    internal fun buildUserPrompt(
        messageText: String,
        customerName: String,
        chatContext: List<ChatTurn>,
        instruction: String?,
        currentReplyForeign: String?,
        currentReplyTurkish: String?,
        targetLang: String?,
        directTranslateOnly: Boolean = false
    ): String {
        if (directTranslateOnly) {
            val langCode = targetLang?.trim().orEmpty().ifEmpty { "en" }
            val langName = LanguageMap.getNameTr(langCode)
            return buildString {
                appendLine("Hedef Dil: $langName ($langCode)")
                appendLine("DOĞRUDAN ÇEVRİLECEK METİN (YALNIZCA BUNU ÇEVİR, BAŞKA BİR ŞEYLE BİRLEŞTİRME):")
                appendLine("\"\"\"${instruction.orEmpty().ifBlank { messageText }}\"\"\"")
            }
        }
        return buildString {
            if (customerName.isNotBlank()) appendLine("Müşteri Adı: $customerName")
            if (chatContext.isNotEmpty()) {
                appendLine("\nArka Plan Sohbet Akışı (SADECE bağlam için — BUNLARI ÇEVİRME):")
                chatContext.takeLast(4).forEach { turn ->
                    appendLine("- ${if (turn.senderMe) "Ben" else "Müşteri"}: ${turn.text}")
                }
            }
            appendLine("\nSEÇİLEN MÜŞTERİ MESAJI (YALNIZCA BUNU ÇEVİR VE YANITLA):\n\"\"\"$messageText\"\"\"")
            if (!instruction.isNullOrBlank()) {
                appendLine("\nHedef Dil: ${targetLang ?: "Müşteri mesajının dili"}")
                if (!currentReplyForeign.isNullOrBlank()) appendLine("Mevcut Taslak Cevap: \"\"\"$currentReplyForeign\"\"\"")
                if (!currentReplyTurkish.isNullOrBlank()) appendLine("Mevcut Taslağın Türkçe Anlamı: \"\"\"$currentReplyTurkish\"\"\"")
                appendLine("\nKULLANICININ DÜZENLEME / EKLEME TALİMATI:\n\"\"\"$instruction\"\"\"")
                appendLine("ÖNEMLİ: Mevcut taslak cevabın doğru ve beğenilen kısımlarını (selamlama, nezaket ve bağlam akışını) koru; kullanıcının yazdığı ek bilgiyi, düzeltmeyi veya cümleyi mevcut taslak ile DOĞAL ŞEKİLDE HARMANLAYIP tek akıcı bir cevap oluştur. Türkçe anlamını (replyTurkishMeaning) da güncelleyip kullanıcının onayına sun.")
            } else {
                appendLine("\nBu mesajı Türkçeye çevir ve müşteriye gönderilmeye hazır cevabı müşterinin dilinde oluştur.")
            }
        }
    }

    private class HttpStatusException(
        val statusCode: Int,
        message: String
    ) : IllegalStateException(message)

    private fun trimForPrompt(text: String, maxChars: Int): String {
        val cleaned = text.trim()
        if (cleaned.length <= maxChars) return cleaned
        val cut = cleaned.substring(0, maxChars)
        val lastBreak = cut.lastIndexOf('\n')
        return (if (lastBreak > maxChars / 2) cut.substring(0, lastBreak) else cut).trim()
    }

    private fun callGemini(
        settings: AppSettings,
        apiKey: String,
        systemInstruction: String,
        userPrompt: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int
    ): TranslationOutcome {
        val preferred = settings.model.ifBlank { AiProvider.GEMINI.defaultModel }.trim()
        val candidates = listOf(
            preferred,
            "gemini-3.5-flash-lite",
            "gemini-3.6-flash",
            "gemini-4-hydrogen"
        ).distinct()

        var lastError: Exception? = null
        var networkRetries = 0
        for ((idx, model) in candidates.withIndex()) {
            val attemptReadTimeoutMs = if (model.startsWith("gemini-4-", ignoreCase = true) && idx < candidates.lastIndex) {
                minOf(readTimeoutMs, 14_000)
            } else {
                readTimeoutMs
            }
            try {
                return callGeminiSingleModel(
                    model = model,
                    apiKey = apiKey,
                    systemInstruction = systemInstruction,
                    userPrompt = userPrompt,
                    connectTimeoutMs = connectTimeoutMs,
                    readTimeoutMs = attemptReadTimeoutMs
                )
            } catch (e: HttpStatusException) {
                lastError = e
                if (idx < candidates.lastIndex && shouldTryNextModel(e.statusCode, e.message.orEmpty())) {
                    runCatching { Thread.sleep(200L) }
                    continue
                }
                throw e
            } catch (e: SocketTimeoutException) {
                val wrapped = IllegalStateException(
                    "Zaman aşımı ($model): Sunucu zamanında yanıt vermedi (${e.message ?: "timeout"}). İnternet/VPN bağlantınızı kontrol edin.",
                    e
                )
                lastError = wrapped
                if (networkRetries < 2 && idx < candidates.lastIndex) {
                    networkRetries++
                    continue
                }
                throw wrapped
            } catch (e: IOException) {
                val wrapped = IllegalStateException(
                    "Bağlantı kesildi ($model): ${e.message ?: "Ağ hatası"}.",
                    e
                )
                lastError = wrapped
                if (networkRetries < 2 && idx < candidates.lastIndex) {
                    networkRetries++
                    continue
                }
                throw wrapped
            }
        }
        throw (lastError ?: IllegalStateException("Gemini API yanıt vermedi."))
    }

    internal fun thinkingLevelForModel(model: String): String? {
        val m = model.trim().lowercase()
        return when {
            m.startsWith("gemini-3.5-flash-lite") ||
                m.startsWith("gemini-3.6-flash") -> "MINIMAL"
            m.startsWith("gemini-4-") -> "LOW"
            else -> null
        }
    }

    internal fun shouldTryNextModel(statusCode: Int, message: String): Boolean {
        val msg = message.lowercase()
        val badKey = msg.contains("api key") || msg.contains("api_key") || msg.contains("permission denied")
        if (statusCode == 401 || statusCode == 403 || badKey) return false
        return statusCode in listOf(400, 404, 429, 500, 502, 503, 504)
    }

    private fun callGeminiSingleModel(
        model: String,
        apiKey: String,
        systemInstruction: String,
        userPrompt: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int
    ): TranslationOutcome {
        val encodedModel = URLEncoder.encode(model, "UTF-8")
        val url = URL("${AiProvider.GEMINI.baseUrl}/models/$encodedModel:generateContent")

        val schema = JSONObject().apply {
            put("type", "OBJECT")
            put("properties", JSONObject().apply {
                put("detectedLang", JSONObject().put("type", "STRING"))
                put("languageNameTr", JSONObject().put("type", "STRING"))
                put("turkishTranslation", JSONObject().put("type", "STRING"))
                put("replyInCustomerLanguage", JSONObject().put("type", "STRING"))
                put("replyTurkishMeaning", JSONObject().put("type", "STRING"))
            })
            put("required", JSONArray(listOf("detectedLang", "languageNameTr", "turkishTranslation", "replyInCustomerLanguage", "replyTurkishMeaning")))
        }

        val payload = JSONObject().apply {
            put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemInstruction))))
            put("contents", JSONArray().put(
                JSONObject().apply {
                    put("role", "user")
                    put("parts", JSONArray().put(JSONObject().put("text", userPrompt)))
                }
            ))
            put("generationConfig", JSONObject().apply {
                put("responseMimeType", "application/json")
                put("responseSchema", schema)
                thinkingLevelForModel(model)?.let { level ->
                    put("thinkingConfig", JSONObject().put("thinkingLevel", level))
                }
            })
        }

        val rawResponse = httpPost(
            url = url,
            jsonBody = payload.toString(),
            extraHeaders = mapOf("x-goog-api-key" to apiKey),
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs
        )
        val root = JSONObject(rawResponse)
        val parts = root.optJSONArray("candidates")
            ?.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts")
            ?: throw IllegalStateException("Gemini API boş yanıt döndürdü.")

        val rawText = buildString {
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                if (part.optBoolean("thought", false)) continue
                append(part.optString("text").orEmpty())
            }
        }.trim()

        return LlmJsonParser.parseOutcome(rawText, "Gemini ($model)")
    }

    private fun callOpenAICompatible(
        settings: AppSettings,
        apiKey: String,
        systemInstruction: String,
        userPrompt: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int
    ): TranslationOutcome {
        val base = if (settings.provider == AiProvider.CUSTOM) {
            settings.customBaseUrl.trim().trimEnd('/')
        } else {
            settings.provider.baseUrl
        }
        require(base.isNotEmpty()) { "Özel API için Base URL girilmemiş." }

        val model = settings.model.ifBlank { settings.provider.defaultModel }.trim()
        val url = URL("$base/chat/completions")
        val sysWithKeys = "$systemInstruction\nDöndüreceğin JSON anahtarları: detectedLang, languageNameTr, turkishTranslation, replyInCustomerLanguage, replyTurkishMeaning."

        val payload = JSONObject().apply {
            put("model", model)
            put("temperature", 0.35)
            put("response_format", JSONObject().put("type", "json_object"))
            put("messages", JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", sysWithKeys))
                put(JSONObject().put("role", "user").put("content", userPrompt))
            })
        }

        val rawResponse = try {
            httpPost(
                url = url,
                jsonBody = payload.toString(),
                extraHeaders = mapOf("Authorization" to "Bearer $apiKey"),
                connectTimeoutMs = connectTimeoutMs,
                readTimeoutMs = readTimeoutMs
            )
        } catch (e: SocketTimeoutException) {
            throw IllegalStateException(
                "Zaman aşımı ($model): Sunucu zamanında yanıt vermedi (${e.message ?: "timeout"}). İnternet/VPN bağlantınızı kontrol edin.",
                e
            )
        }
        val root = JSONObject(rawResponse)
        val rawText = root.optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optJSONObject("message")
            ?.optString("content")
            .orEmpty()
            .trim()
        if (rawText.isEmpty()) throw IllegalStateException("API boş yanıt döndürdü.")

        return LlmJsonParser.parseOutcome(rawText, "${settings.provider.label} ($model)")
    }

    private fun httpPost(
        url: URL,
        jsonBody: String,
        extraHeaders: Map<String, String>,
        connectTimeoutMs: Int = 20_000,
        readTimeoutMs: Int = 45_000
    ): String {
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Accept", "application/json")
            extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        return try {
            OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { it.write(jsonBody) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = if (stream != null) {
                BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).use { it.readText() }
            } else {
                ""
            }
            if (code !in 200..299) {
                val msg = try {
                    JSONObject(text).optJSONObject("error")?.optString("message").orEmpty().ifEmpty { text }
                } catch (_: Exception) {
                    text
                }
                throw HttpStatusException(code, "API HTTP $code: $msg")
            }
            text
        } catch (e: UnknownHostException) {
            throw IllegalStateException("Sunucuya ulaşılamadı (${url.host}). İnternet veya DNS bağlantınızı kontrol edin.", e)
        } finally {
            conn.disconnect()
        }
    }
}
