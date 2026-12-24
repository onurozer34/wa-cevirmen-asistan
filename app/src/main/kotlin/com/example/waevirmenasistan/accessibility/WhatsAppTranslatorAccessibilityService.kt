package com.example.waevirmenasistan.accessibility

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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

    private var isSupportedChatForeground = false
    private var isInsideChatScreen = false
    private var lastContentCheckMs = 0L
    private var activeAppPackage: String? = null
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
                isSupportedChatForeground = false
                isInsideChatScreen = false
                activeAppPackage = null
                overlay.hideAllOverlays()
            }
        }
    }

    private val clipboardListener = ClipboardManager.OnPrimaryClipChangedListener {
        if (!settingsRepo.isAssistantActive()) {
            overlay.hideAllOverlays()
            return@OnPrimaryClipChangedListener
        }
        if (!isSupportedChatForeground) return@OnPrimaryClipChangedListener
        val (pkg, chatRoot) = findSupportedAppRoot() ?: return@OnPrimaryClipChangedListener
        if (!WhatsAppNodeHelper.isInChatScreen(chatRoot, screenHeight, screenWidth, pkg)) return@OnPrimaryClipChangedListener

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
            isSupportedChatForeground = false
            isInsideChatScreen = false
            activeAppPackage = null
            overlay.hideAllOverlays()
            return
        }

        val eventType = event.eventType
        if (eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            val now = SystemClock.uptimeMillis()
            if (!shouldProcessContentChange(isInsideChatScreen, isMultiSelectTracking, now, lastContentCheckMs)) {
                return
            }
            lastContentCheckMs = now
        }

        if (keyguardManager.isKeyguardLocked) {
            isSupportedChatForeground = false
            isInsideChatScreen = false
            activeAppPackage = null
            overlay.hideAllOverlays()
            return
        }

        val found = findSupportedAppRoot()
        if (found == null) {
            isSupportedChatForeground = false
            isInsideChatScreen = false
            activeAppPackage = null
            overlay.hideAllOverlays()
            return
        }

        val (pkg, chatRoot) = found
        if (pkg != activeAppPackage) {
            activeOriginalMessage = ""
            clearSelectionTracking()
            overlay.hideFloatTranslateButton()
        }
        isSupportedChatForeground = true
        activeAppPackage = pkg

        val inChat = WhatsAppNodeHelper.isInChatScreen(chatRoot, screenHeight, screenWidth, pkg)
        if (!inChat) {
            isInsideChatScreen = false
            activeOriginalMessage = ""
            clearSelectionTracking()
            overlay.hideAllOverlays()
            return
        }
        isInsideChatScreen = true

        val shouldCheckSelection = isMultiSelectTracking ||
            eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED ||
            eventType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
            eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        val selectionModeNow = if (shouldCheckSelection) {
            WhatsAppNodeHelper.isSelectionModeActive(chatRoot, screenHeight)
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

        val eventText = event.text
            ?.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() } }
            ?.joinToString(" ")
            ?.takeIf { it.isNotBlank() }
            ?: event.contentDescription?.toString()?.trim()?.takeIf { it.isNotBlank() }

        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                if (!isMultiSelectTracking) {
                    overlay.hideFloatTranslateButton()
                }
            }
            AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> {
                val tapped = WhatsAppNodeHelper.extractTappedMessage(event.source, chatRoot, screenHeight, screenWidth, pkg, eventText)
                if (tapped != null && !tapped.isOutgoing) {
                    isMultiSelectTracking = true
                    selectedIncomingBubbles.clear()
                    selectedIncomingBubbles.add(tapped)
                    syncSelectedAndShowMultiButton(chatRoot, anchorBounds = tapped.bounds)
                }
            }
            AccessibilityEvent.TYPE_VIEW_CLICKED,
            AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED -> {
                val tapped = WhatsAppNodeHelper.extractTappedMessage(event.source, chatRoot, screenHeight, screenWidth, pkg, eventText)
                if (tapped != null) {
                    if (selectionModeNow || isMultiSelectTracking) {
                        if (!tapped.isOutgoing) {
                            isMultiSelectTracking = true
                            toggleSelectionBubble(tapped)
                            syncSelectedAndShowMultiButton(chatRoot, anchorBounds = tapped.bounds)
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
                    syncSelectedAndShowMultiButton(chatRoot, anchorBounds = null)
                }
            }
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                if (selectionModeNow && isMultiSelectTracking) {
                    val onScreen = WhatsAppNodeHelper.extractSelectedIncomingMessages(chatRoot, screenHeight, screenWidth)
                    if (onScreen.isNotEmpty() && onScreen.size != selectedIncomingBubbles.size) {
                        selectedIncomingBubbles.clear()
                        selectedIncomingBubbles.addAll(onScreen)
                        showMultiTranslateButton(anchorBounds = onScreen.lastOrNull()?.bounds)
                    }
                }
            }
        }
    }

    private fun findSupportedAppRoot(): Pair<String, AccessibilityNodeInfo>? {
        val activeRoot = rootInActiveWindow
        val activeRootPkg = activeRoot?.packageName?.toString().orEmpty()
        val isAllowedActiveRoot =
            settingsRepo.isPackageEnabled(activeRootPkg) ||
                activeRootPkg == packageName ||
                activeRootPkg.contains("inputmethod", ignoreCase = true)

        if (activeRootPkg.isNotEmpty() && !isAllowedActiveRoot) {
            return null
        }

        val activeWindows = windows.orEmpty()
        val appWindows = activeWindows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }

        if (appWindows.isNotEmpty()) {
            val enabledCandidates = appWindows.mapNotNull { win ->
                val winRoot = win.root ?: return@mapNotNull null
                val pkg = winRoot.packageName?.toString().orEmpty()
                if (!settingsRepo.isPackageEnabled(pkg)) return@mapNotNull null
                val bounds = Rect()
                win.getBoundsInScreen(bounds)
                val area = (bounds.width().coerceAtLeast(1).toLong()) * (bounds.height().coerceAtLeast(1).toLong())
                val hasChat = WhatsAppNodeHelper.isInChatScreen(winRoot, screenHeight, screenWidth, pkg)
                Triple(pkg, winRoot, (if (hasChat) 1L else 0L) to area)
            }

            if (enabledCandidates.isEmpty()) return null

            val otherFocused = appWindows.any { win ->
                val pkg = win.root?.packageName?.toString()
                !settingsRepo.isPackageEnabled(pkg) && (win.isActive || win.isFocused)
            }
            if (otherFocused) return null

            // Prefer the window that actually contains the chat compose box, then largest area
            // (prevents Telegram tap popups from stealing root from the main chat window)
            val best = enabledCandidates.maxWithOrNull(
                compareBy<Triple<String, AccessibilityNodeInfo, Pair<Long, Long>>> { it.third.first }
                    .thenBy { it.third.second }
            ) ?: return null
            return best.first to best.second
        }

        return if (activeRoot != null && settingsRepo.isPackageEnabled(activeRootPkg)) {
            activeRootPkg to activeRoot
        } else {
            null
        }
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
        isSupportedChatForeground = false
        isInsideChatScreen = false
        activeAppPackage = null
        overlay.hideAllOverlays()
    }

    private fun handleOpenTopPanel() {
        val (pkg, chatRoot) = findSupportedAppRoot() ?: return
        if (selectedIncomingBubbles.isNotEmpty()) {
            val combined = WhatsAppNodeHelper.formatSelectedMessages(selectedIncomingBubbles)
            clearSelectionTracking()
            overlay.hideFloatTranslateButton()
            if (combined.isNotBlank()) {
                handleTranslate(combined, null)
                return
            }
        }
        val latest = WhatsAppNodeHelper.findLatestIncomingMessage(chatRoot, screenHeight, screenWidth, pkg)
        if (latest != null && latest.text != activeOriginalMessage) {
            handleTranslate(latest.text, latest.bounds)
        } else {
            overlay.openOrUpdateTopPanel()
        }
    }

    private fun handleTranslate(messageText: String, messageBounds: android.graphics.Rect? = null) {
        val settings = settingsRepo.load()
        val found = findSupportedAppRoot()
        val pkg = found?.first ?: activeAppPackage
        val chatRoot = found?.second
        val customerName = WhatsAppNodeHelper.extractCustomerName(chatRoot, screenHeight)
        val contextTurns = WhatsAppNodeHelper.scrapeVisibleChatContext(chatRoot, screenHeight, screenWidth, limit = 4, packageName = pkg)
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
                    if (!isSupportedChatForeground || seq != requestSeq.get()) return@post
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
                    if (!isSupportedChatForeground || seq != requestSeq.get()) return@post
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
        val found = findSupportedAppRoot()
        val pkg = found?.first ?: activeAppPackage
        val chatRoot = found?.second
        if (activeOriginalMessage.isBlank()) {
            WhatsAppNodeHelper.findLatestIncomingMessage(chatRoot, screenHeight, screenWidth, pkg)?.let {
                activeOriginalMessage = it.text
            }
        }
        val customerName = WhatsAppNodeHelper.extractCustomerName(chatRoot, screenHeight)
        val contextTurns = WhatsAppNodeHelper.scrapeVisibleChatContext(chatRoot, screenHeight, screenWidth, packageName = pkg)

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
                    if (!isSupportedChatForeground || seq != requestSeq.get()) return@post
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
                    if (!isSupportedChatForeground || seq != requestSeq.get()) return@post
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
                    if (!isSupportedChatForeground || seq != requestSeq.get()) return@post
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
                    if (!isSupportedChatForeground || seq != requestSeq.get()) return@post
                    overlay.updateStatus(
                        message = e.message ?: "Doğrudan çeviri sırasında hata oluştu.",
                        isError = true
                    )
                }
            }
        }
    }

    private fun writeReplyToWhatsApp(replyText: String) {
        val found = findSupportedAppRoot()
        val pkg = found?.first ?: activeAppPackage
        val ok = WhatsAppNodeHelper.insertReplyIntoWhatsAppInput(
            root = found?.second,
            replyText = replyText,
            screenHeight = screenHeight,
            screenWidth = screenWidth,
            packageName = pkg
        )
        if (ok) {
            overlay.updateStatus("Mesaj kutusuna aktarıldı.", isError = false)
        } else {
            lastClipboardText = replyText
            runCatching {
                clipboardManager.setPrimaryClip(ClipData.newPlainText("Chat Translate", replyText))
            }
            overlay.updateStatus("Yanıt panoya kopyalandı — mesaj kutusuna yapıştırabilirsiniz.", isError = false)
        }
    }

    override fun onInterrupt() {
        isSupportedChatForeground = false
        isInsideChatScreen = false
        activeAppPackage = null
        overlay.hideAllOverlays()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) instance = null
        isSupportedChatForeground = false
        isInsideChatScreen = false
        activeAppPackage = null
        runCatching { unregisterReceiver(screenOffReceiver) }
        runCatching { clipboardManager.removePrimaryClipChangedListener(clipboardListener) }
        overlay.hideAllOverlays()
        executor.shutdownNow()
    }

    companion object {
        @Volatile
        private var instance: WhatsAppTranslatorAccessibilityService? = null

        internal fun shouldProcessContentChange(
            isInsideChat: Boolean,
            isMultiSelect: Boolean,
            nowMs: Long,
            lastCheckMs: Long
        ): Boolean {
            if (isMultiSelect) return true
            val minInterval = if (isInsideChat) 700L else 250L
            return (nowMs - lastCheckMs) >= minInterval
        }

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
                    svc.isSupportedChatForeground = false
                    svc.isInsideChatScreen = false
                    svc.activeAppPackage = null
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
