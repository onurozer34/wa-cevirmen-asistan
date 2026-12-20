package com.example.waevirmenasistan.engine

import com.example.waevirmenasistan.data.AppSettings

class TranslationCoordinator(
    private val llmEngine: LlmApiEngine = LlmApiEngine()
) {
    fun translateAndReply(
        settings: AppSettings,
        messageText: String,
        customerName: String,
        chatContext: List<ChatTurn>,
        onSettingsRefreshed: ((AppSettings) -> Unit)? = null
    ): TranslationOutcome {
        require(settings.hasApiKey()) {
            "API anahtarı girilmemiş. Lütfen uygulamadan API anahtarınızı kaydedin."
        }
        return llmEngine.runTurn(
            settings = settings,
            messageText = messageText,
            customerName = customerName,
            chatContext = chatContext
        )
    }

    fun refineWithInstruction(
        settings: AppSettings,
        instruction: String,
        messageText: String,
        customerName: String,
        chatContext: List<ChatTurn>,
        targetLang: String,
        currentReplyForeign: String,
        currentReplyTurkish: String,
        onSettingsRefreshed: ((AppSettings) -> Unit)? = null
    ): TranslationOutcome {
        require(settings.hasApiKey()) {
            "API anahtarı girilmemiş. Lütfen uygulamadan API anahtarınızı kaydedin."
        }
        return llmEngine.runTurn(
            settings = settings,
            messageText = messageText,
            customerName = customerName,
            chatContext = chatContext,
            instruction = instruction,
            currentReplyForeign = currentReplyForeign,
            currentReplyTurkish = currentReplyTurkish,
            targetLang = targetLang
        )
    }

    fun translateOnlyCustomText(
        settings: AppSettings,
        textToTranslate: String,
        targetLang: String
    ): TranslationOutcome {
        require(settings.hasApiKey()) {
            "API anahtarı girilmemiş. Lütfen uygulamadan API anahtarınızı kaydedin."
        }
        return llmEngine.runTurn(
            settings = settings,
            messageText = textToTranslate,
            customerName = "",
            chatContext = emptyList(),
            instruction = textToTranslate,
            targetLang = targetLang,
            directTranslateOnly = true
        )
    }
}
