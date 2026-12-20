package com.example.waevirmenasistan.accessibility

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.example.waevirmenasistan.data.SettingsRepository
import com.example.waevirmenasistan.engine.TranslationCoordinator
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

class WhatsAppTranslatorAccessibilityService : AccessibilityService() {

    private lateinit var settingsRepo: SettingsRepository
    private lateinit var coordinator: TranslationCoordinator
    private lateinit var overlay: OverlayController
    private lateinit var clipboardManager: ClipboardManager
    private lateinit var keyguardManager: KeyguardManager

    private val executor = Executors.newFixedThreadPool(3)
    private val requestSeq = AtomicLong(0L)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var activeOriginalMessage: String = ""
    private var activeDetectedLang: String = "en"
    private var activeTurkishTranslation: String = ""
    private var activeForeignReply: String = ""
    private var activeReplyTurkish: String = ""

    private var isWhatsAppForeground = false
    private var lastClipboardText = ""
    private var isMultiSelectTracking = false
    private val selectedIncomingBubbles = mutableListOf<WhatsAppNodeHelper.TappedMessage>()

    private val screenWidth: Int
        get() = resources.displayMetrics.widthPixels

    private val screenHeight: Int
        get() = resources.displayMetrics.heightPixels

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                isWhatsAppForeground = false
                overlay.hideAllOverlays()
            }
        }
    }

    private val clipboardListener = ClipboardManager.OnPrimaryClipChangedListener {
        if (!settingsRepo.isAssistantActive()) {
            overlay.hideAllOverlays()
            return@OnPrimaryClipChangedListener
        }
        if (!isWhatsAppForeground) return@OnPrimaryClipChangedListener
        val waRoot = findWhatsAppRoot() ?: return@OnPrimaryClipChangedListener
        if (!WhatsAppNodeHelper.isInChatScreen(waRoot, screenHeight, screenWidth)) return@OnPrimaryClipChangedListener

        val clipText = runCatching {
            clipboardManager.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.trim().orEmpty()
        }.getOrDefault("")
        if (clipText.length < 2 || clipText == lastClipboardText) return@OnPrimaryClipChangedListener
        if (clipText == activeForeignReply || clipText == activeTurkishTranslation) return@OnPrimaryClipChangedListener
        lastClipboardText = clipText

        val selectedCombined = if (selectedIncomingBubbles.isNotEmpty()) {
            WhatsAppNodeHelper.formatSelectedMessages(selectedIncomingBubbles)
        } else {
            WhatsAppNodeHelper.cleanWhatsAppCopiedText(clipText)
        }
        val finalMsg = selectedCombined.ifBlank { clipText }
        clearSelectionTracking()

        val settings = settingsRepo.load()
        if (settings.instantClickTranslate || selectedCombined.contains('\n')) {
            overlay.hideFloatTranslateButton()
            handleTranslate(finalMsg, null)
        } else {
            overlay.showFloatTranslateButton(finalMsg, null)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        settingsRepo = SettingsRepository(this)
        coordinator = TranslationCoordinator()
        clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager

        overlay = OverlayController(
            context = this,
            onTranslateRequested = { msg, bounds -> handleTranslate(msg, bounds) },
            onInstructionSubmitted = { inst -> handleInstruction(inst) },
            onDirectTranslateSubmitted = { customText -> handleDirectTranslateOnly(customText) },
            onInsertReplyRequested = { reply -> writeReplyToWhatsApp(reply) },
            onOpenPanelRequested = { handleOpenTopPanel() },
            onSwitchToAppRequested = { handleSwitchToApp() },
            onStopAssistantRequested = { handleStopAssistant() }
        )

        runCatching {
            val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(screenOffReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(screenOffReceiver, filter)
            }
        }
        runCatching { clipboardManager.addPrimaryClipChangedListener(clipboardListener) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        val eventPkg = event.packageName?.toString().orEmpty()
        if (eventPkg == packageName || eventPkg.contains("inputmethod", ignoreCase = true)) {
            return
        }

        if (!settingsRepo.isAssistantActive()) {
            isWhatsAppForeground = false
            overlay.hideAllOverlays()
            return
        }

        val eventType = event.eventType
        // Avoid repeated cross-process Binder IPC traversals on noisy content-changed bursts when already active in chat
        if (eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            isWhatsAppForeground &&
            !isMultiSelectTracking
        ) {
            return
        }

        if (keyguardManager.isKeyguardLocked) {
            isWhatsAppForeground = false
            overlay.hideAllOverlays()
            return
        }

        val waRoot = findWhatsAppRoot()
        if (waRoot == null) {
            isWhatsAppForeground = false
            overlay.hideAllOverlays()
            return
        }

        isWhatsAppForeground = true

        val inChat = WhatsAppNodeHelper.isInChatScreen(waRoot, screenHeight, screenWidth)
        if (!inChat) {
            clearSelectionTracking()
            overlay.hideAllOverlays()
            return
        }

        val shouldCheckSelection = isMultiSelectTracking ||
            eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED ||
            eventType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
            eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        val selectionModeNow = if (shouldCheckSelection) {
            WhatsAppNodeHelper.isSelectionModeActive(waRoot, screenHeight)
        } else {
            false
        }
        if (!selectionModeNow && isMultiSelectTracking) {
            clearSelectionTracking()
            overlay.hideFloatTranslateButton()
        }

        if (!overlay.isTopPanelOpen) {
            overlay.showLauncherPill()
        }

        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                if (!isMultiSelectTracking) {
                    overlay.hideFloatTranslateButton()
                }
            }
            AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> {
                val tapped = WhatsAppNodeHelper.extractTappedMessage(event.source, waRoot, screenHeight, screenWidth)
                if (tapped != null && !tapped.isOutgoing) {
                    isMultiSelectTracking = true
                    selectedIncomingBubbles.clear()
                    selectedIncomingBubbles.add(tapped)
                    syncSelectedAndShowMultiButton(waRoot, anchorBounds = tapped.bounds)
                }
            }
            AccessibilityEvent.TYPE_VIEW_CLICKED,
            AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED -> {
                val tapped = WhatsAppNodeHelper.extractTappedMessage(event.source, waRoot, screenHeight, screenWidth)
                if (tapped != null) {
                    if (selectionModeNow || isMultiSelectTracking) {
                        if (!tapped.isOutgoing) {
                            isMultiSelectTracking = true
                            toggleSelectionBubble(tapped)
                            syncSelectedAndShowMultiButton(waRoot, anchorBounds = tapped.bounds)
                        }
                    } else if (!tapped.isOutgoing) {
                        val settings = settingsRepo.load()
                        if (settings.instantClickTranslate) {
                            overlay.hideFloatTranslateButton()
                            handleTranslate(tapped.text, tapped.bounds)
                        } else {
                            overlay.showFloatTranslateButton(tapped.text, tapped.bounds)
                        }
                    }
                } else if (selectionModeNow && isMultiSelectTracking) {
                    syncSelectedAndShowMultiButton(waRoot, anchorBounds = null)
                }
            }
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                if (selectionModeNow && isMultiSelectTracking) {
                    val onScreen = WhatsAppNodeHelper.extractSelectedIncomingMessages(waRoot, screenHeight, screenWidth)
                    if (onScreen.isNotEmpty() && onScreen.size != selectedIncomingBubbles.size) {
                        selectedIncomingBubbles.clear()
                        selectedIncomingBubbles.addAll(onScreen)
                        showMultiTranslateButton(anchorBounds = onScreen.lastOrNull()?.bounds)
                    }
                }
            }
        }
    }

    private fun findWhatsAppRoot(): AccessibilityNodeInfo? {
        val activeRoot = rootInActiveWindow
        val activeRootPkg = activeRoot?.packageName?.toString().orEmpty()
        val isAllowedActiveRoot =
            activeRootPkg == "com.whatsapp" ||
                activeRootPkg == "com.whatsapp.w4b" ||
                activeRootPkg == packageName ||
                activeRootPkg.contains("inputmethod", ignoreCase = true)

        if (activeRootPkg.isNotEmpty() && !isAllowedActiveRoot) {
            return null
        }

        val activeWindows = windows.orEmpty()
        val appWindows = activeWindows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }

        if (appWindows.isNotEmpty()) {
            val waWin = appWindows.firstOrNull { win ->
                val pkg = win.root?.packageName?.toString()
                pkg == "com.whatsapp" || pkg == "com.whatsapp.w4b"
            } ?: return null

            val otherActive = appWindows.any { win ->
                val pkg = win.root?.packageName?.toString()
                pkg != "com.whatsapp" && pkg != "com.whatsapp.w4b" && (win.isActive || win.isFocused)
            }
            if (otherActive) return null

            return waWin.root
        }

        return if (activeRootPkg == "com.whatsapp" || activeRootPkg == "com.whatsapp.w4b") activeRoot else null
    }

    private fun clearSelectionTracking() {
        isMultiSelectTracking = false
        selectedIncomingBubbles.clear()
    }

    private fun toggleSelectionBubble(tapped: WhatsAppNodeHelper.TappedMessage) {
        val existingIdx = selectedIncomingBubbles.indexOfFirst {
            it.text == tapped.text && kotlin.math.abs(it.bounds.top - tapped.bounds.top) < 30
        }
        if (existingIdx >= 0) {
            selectedIncomingBubbles.removeAt(existingIdx)
        } else {
            selectedIncomingBubbles.add(tapped)
        }
    }

    private fun syncSelectedAndShowMultiButton(waRoot: android.view.accessibility.AccessibilityNodeInfo, anchorBounds: android.graphics.Rect?) {
        val onScreenSelected = WhatsAppNodeHelper.extractSelectedIncomingMessages(waRoot, screenHeight, screenWidth)
        if (onScreenSelected.isNotEmpty()) {
            selectedIncomingBubbles.clear()
            selectedIncomingBubbles.addAll(onScreenSelected)
        }
        showMultiTranslateButton(anchorBounds ?: selectedIncomingBubbles.lastOrNull()?.bounds)
    }

    private fun showMultiTranslateButton(anchorBounds: android.graphics.Rect?) {
        val combined = WhatsAppNodeHelper.formatSelectedMessages(selectedIncomingBubbles)
        if (combined.isBlank()) {
            overlay.hideFloatTranslateButton()
            return
        }
        val count = selectedIncomingBubbles.size.coerceAtLeast(1)
        val label = if (count > 1) "Seçilenleri Çevir ($count)" else "Seçileni Çevir"
        overlay.showFloatTranslateButton(
            messageText = combined,
            targetBounds = anchorBounds,
            buttonLabel = label,
            autoHideMs = 0L
        )
    }

    private fun handleSwitchToApp() {
        clearSelectionTracking()
        val intent = Intent(this, com.example.waevirmenasistan.MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            )
        }
        runCatching { startActivity(intent) }
    }

    private fun handleStopAssistant() {
        settingsRepo.saveAssistantActive(false)
        clearSelectionTracking()
        isWhatsAppForeground = false
        overlay.hideAllOverlays()
    }

    private fun handleOpenTopPanel() {
        val waRoot = findWhatsAppRoot() ?: return
        if (selectedIncomingBubbles.isNotEmpty()) {
            val combined = WhatsAppNodeHelper.formatSelectedMessages(selectedIncomingBubbles)
            clearSelectionTracking()
            overlay.hideFloatTranslateButton()
            if (combined.isNotBlank()) {
                handleTranslate(combined, null)
                return
            }
        }
        val latest = WhatsAppNodeHelper.findLatestIncomingMessage(waRoot, screenHeight, screenWidth)
        if (latest != null && activeOriginalMessage.isBlank()) {
            handleTranslate(latest.text, latest.bounds)
        } else {
            overlay.openOrUpdateTopPanel()
        }
    }

    private fun handleTranslate(messageText: String, messageBounds: android.graphics.Rect? = null) {
        val settings = settingsRepo.load()
        val waRoot = findWhatsAppRoot()
        val customerName = WhatsAppNodeHelper.extractCustomerName(waRoot, screenHeight)
        val contextTurns = WhatsAppNodeHelper.scrapeVisibleChatContext(waRoot, screenHeight, screenWidth, limit = 4)
        val focusedMessage = messageText.trim()

        clearSelectionTracking()
        activeOriginalMessage = focusedMessage
        overlay.showLoading("Çevriliyor ve taslak hazırlanıyor...")

        val seq = requestSeq.incrementAndGet()
        executor.execute {
            try {
                val outcome = coordinator.translateAndReply(
                    settings = settings,
                    messageText = focusedMessage,
                    customerName = customerName,
                    chatContext = contextTurns,
                    onSettingsRefreshed = { updated -> settingsRepo.save(updated) }
                )
                mainHandler.post {
                    if (!isWhatsAppForeground || seq != requestSeq.get()) return@post
                    activeDetectedLang = outcome.detectedLang
                    activeTurkishTranslation = outcome.turkishTranslation
                    activeForeignReply = outcome.replyInCustomerLanguage
                    activeReplyTurkish = outcome.replyTurkishMeaning

                    overlay.showResult(
                        outcome = outcome,
                        statusMsg = null
                    )
                }
            } catch (e: Exception) {
                mainHandler.post {
                    if (!isWhatsAppForeground || seq != requestSeq.get()) return@post
                    overlay.updateStatus(
                        message = e.message ?: "API çevirisi sırasında hata oluştu.",
                        isError = true
                    )
                }
            }
        }
    }

    private fun handleInstruction(instruction: String) {
        val settings = settingsRepo.load()
        val waRoot = findWhatsAppRoot()
        if (activeOriginalMessage.isBlank()) {
            WhatsAppNodeHelper.findLatestIncomingMessage(waRoot, screenHeight, screenWidth)?.let {
                activeOriginalMessage = it.text
            }
        }
        val customerName = WhatsAppNodeHelper.extractCustomerName(waRoot, screenHeight)
        val contextTurns = WhatsAppNodeHelper.scrapeVisibleChatContext(waRoot, screenHeight, screenWidth)

        overlay.showLoading("Cümle harmanlanıp yeniden hazırlanıyor...")

        val seq = requestSeq.incrementAndGet()
        executor.execute {
            try {
                val outcome = coordinator.refineWithInstruction(
                    settings = settings,
                    instruction = instruction,
                    messageText = activeOriginalMessage.ifBlank { instruction },
                    customerName = customerName,
                    chatContext = contextTurns,
                    targetLang = activeDetectedLang,
                    currentReplyForeign = activeForeignReply,
                    currentReplyTurkish = activeReplyTurkish,
                    onSettingsRefreshed = { updated -> settingsRepo.save(updated) }
                )
                mainHandler.post {
                    if (!isWhatsAppForeground || seq != requestSeq.get()) return@post
                    activeDetectedLang = outcome.detectedLang
                    if (outcome.turkishTranslation.isNotBlank()) {
                        activeTurkishTranslation = outcome.turkishTranslation
                    }
                    activeForeignReply = outcome.replyInCustomerLanguage
                    activeReplyTurkish = outcome.replyTurkishMeaning

                    overlay.showResult(
                        outcome = outcome,
                        statusMsg = "Güncellendi — onaylamak için aşağı oka basın.",
                        clearInstructionInput = true
                    )
                }
            } catch (e: Exception) {
                mainHandler.post {
                    if (!isWhatsAppForeground || seq != requestSeq.get()) return@post
                    overlay.updateStatus(
                        message = e.message ?: "API talimat işlerken hata oluştu.",
                        isError = true
                    )
                }
            }
        }
    }

    private fun handleDirectTranslateOnly(customText: String) {
        val settings = settingsRepo.load()
        val targetLang = activeDetectedLang.ifBlank { "en" }

        overlay.showLoading("Yalnızca yazdığınız metin çevriliyor...")

        val seq = requestSeq.incrementAndGet()
        executor.execute {
            try {
                val rawOutcome = coordinator.translateOnlyCustomText(
                    settings = settings,
                    textToTranslate = customText,
                    targetLang = targetLang
                )
                mainHandler.post {
                    if (!isWhatsAppForeground || seq != requestSeq.get()) return@post
                    activeForeignReply = rawOutcome.replyInCustomerLanguage
                    activeReplyTurkish = rawOutcome.replyTurkishMeaning.ifBlank { customText }

                    val preservedLeft = activeTurkishTranslation.ifBlank {
                        "Doğrudan çeviri modu — yalnızca yazdığınız cümle çevrildi."
                    }
                    val displayOutcome = rawOutcome.copy(
                        detectedLang = targetLang,
                        turkishTranslation = preservedLeft,
                        replyTurkishMeaning = activeReplyTurkish
                    )
                    overlay.showResult(
                        outcome = displayOutcome,
                        statusMsg = "Sadece yazdığınız metin çevrildi — aktarmak için aşağı oka basın.",
                        clearInstructionInput = true
                    )
                }
            } catch (e: Exception) {
                mainHandler.post {
                    if (!isWhatsAppForeground || seq != requestSeq.get()) return@post
                    overlay.updateStatus(
                        message = e.message ?: "Doğrudan çeviri sırasında hata oluştu.",
                        isError = true
                    )
                }
            }
        }
    }

    private fun writeReplyToWhatsApp(replyText: String) {
        val ok = WhatsAppNodeHelper.insertReplyIntoWhatsAppInput(
            root = findWhatsAppRoot(),
            replyText = replyText,
            screenHeight = screenHeight,
            screenWidth = screenWidth
        )
        if (ok) {
            overlay.updateStatus("WhatsApp metin kutusuna aktarıldı.", isError = false)
        } else {
            overlay.updateStatus("WhatsApp metin kutusu bulunamadı.", isError = true)
        }
    }

    override fun onInterrupt() {
        isWhatsAppForeground = false
        overlay.hideAllOverlays()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) instance = null
        isWhatsAppForeground = false
        runCatching { unregisterReceiver(screenOffReceiver) }
        runCatching { clipboardManager.removePrimaryClipChangedListener(clipboardListener) }
        overlay.hideAllOverlays()
        executor.shutdownNow()
    }

    companion object {
        @Volatile
        private var instance: WhatsAppTranslatorAccessibilityService? = null

        fun isEnabled(context: Context): Boolean {
            if (instance != null) return true
            val expected = "${context.packageName}/${WhatsAppTranslatorAccessibilityService::class.java.name}"
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
        }

        fun syncActiveState(active: Boolean) {
            if (!active) {
                instance?.let { svc ->
                    svc.isWhatsAppForeground = false
                    svc.mainHandler.post { svc.overlay.hideAllOverlays() }
                }
            }
        }

        fun openAccessibilitySettings(context: Context) {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
        }
    }
}
