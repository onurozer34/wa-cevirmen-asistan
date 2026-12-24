package com.example.waevirmenasistan.accessibility

import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import com.example.waevirmenasistan.engine.ChatTurn

object WhatsAppNodeHelper {

    private val TIMESTAMP_REGEX = Regex("^\\d{1,2}:\\d{2}(\\s?(AM|PM|ÖÖ|ÖS))?$", RegexOption.IGNORE_CASE)
    private val DATE_DIVIDER_REGEX = Regex("^(bugün|dün|today|yesterday|heute|gestern|\\d{1,2}\\s+[a-zçğıöşü]+\\s+\\d{4})$", RegexOption.IGNORE_CASE)
    private val SYSTEM_BANNER_REGEX = Regex("(uçtan uca şifrel|end-to-end encrypted|okunmamış mesaj|unread message)", RegexOption.IGNORE_CASE)
    private val SELECTION_COUNT_REGEX = Regex("^\\d{1,3}$")
    private val WHATSAPP_COPY_PREFIX_REGEX = Regex("^\\[\\d{1,2}[./-]\\d{1,2}(?:[./-]\\d{2,4})?\\s+\\d{1,2}:\\d{2}(?:\\s?(?:AM|PM|ÖÖ|ÖS))?]\\s+[^:\\n]{1,60}:\\s*", RegexOption.IGNORE_CASE)
    private val TELEGRAM_PREFIX_REGEX = Regex("^(?:gelen mesaj|gönderilen mesaj|received message|sent message|forwarded message|iletildi|mesaj)[,:\\s]+", RegexOption.IGNORE_CASE)
    private val TELEGRAM_TRAILING_META_REGEX = Regex("(?:[,\\s]+(?:\\d{1,2}:\\d{2}(?:\\s?(?:am|pm|öö|ös))?|okundu|iletildi|gönderildi|düzenlendi|görüldü|read|delivered|sent|edited|seen))+\\s*$", RegexOption.IGNORE_CASE)
    private val TELEGRAM_OUTGOING_REGEX = Regex("(?i)(?:^|[\\s,])(gönderilen mesaj|sent message|outgoing|gönderildi|okundu|iletildi|read|delivered|sent)(?:[\\s,.:;]|$)")

    private val TELEGRAM_PACKAGES = setOf(
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "org.thunderdog.challegram"
    )
    private val SOCIAL_FEED_PACKAGES = setOf(
        "com.instagram.android",
        "com.zhiliaoapp.musically",
        "com.ss.android.ugc.trill"
    )
    private val KNOWN_COMPOSE_IDS = listOf(
        "com.whatsapp:id/entry",
        "com.whatsapp.w4b:id/entry",
        "com.instagram.android:id/row_thread_composer_edittext",
        "com.instagram.android:id/direct_thread_composer_edittext",
        "com.instagram.android:id/composer_edit_text",
        "com.facebook.orca:id/composer_edit_text",
        "com.facebook.orca:id/text_input_view",
        "com.google.android.apps.messaging:id/compose_message_text",
        "com.samsung.android.messaging:id/message_edit_text",
        "org.thoughtcrime.securesms:id/embedded_text_editor",
        "com.viber.voip:id/send_text",
        "jp.naver.line.android:id/chathistory_message_edit",
        "com.zhiliaoapp.musically:id/msg_et",
        "com.ss.android.ugc.trill:id/msg_et",
        "com.zhiliaoapp.musically:id/im_input_edit_text"
    )
    private val PREFERRED_MESSAGE_IDS = listOf(
        "com.whatsapp:id/message_text",
        "com.whatsapp.w4b:id/message_text",
        "com.whatsapp:id/caption",
        "com.whatsapp.w4b:id/caption",
        "com.instagram.android:id/direct_text_message_text_view",
        "com.instagram.android:id/message_content",
        "com.facebook.orca:id/message_text",
        "com.google.android.apps.messaging:id/message_text",
        "com.samsung.android.messaging:id/content_text_view",
        "com.samsung.android.messaging:id/body_text_view",
        "org.thoughtcrime.securesms:id/conversation_item_body",
        "com.viber.voip:id/message_text",
        "jp.naver.line.android:id/chathistory_row_message_text"
    )
    private val NON_COMPOSE_REGEX = Regex("(?i)(?:^|[\\s_.:/-])(search|ara|arama|comment|comments|yorum|yorumlar|filter)(?:$|[\\s_.:/-])")
    private val SOCIAL_DM_HINT_KEYWORDS = listOf(
        "mesaj", "message", "yaz", "write", "send", "gönder",
        "dm", "chat", "yanıt", "reply", "type", "sohbet",
        "direct", "thread", "composer"
    )

    data class NodeBounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top

        fun toRect(): Rect = Rect(left, top, right, bottom)
    }

    internal interface ChatNode {
        val className: String
        val viewId: String?
        val text: String?
        val contentDescription: String?
        val hintText: String?
        val isEditable: Boolean
        val isSelected: Boolean
        val isChecked: Boolean
        val bounds: NodeBounds
        val parent: ChatNode?
        val childCount: Int
        fun childAt(index: Int): ChatNode?
        fun findByViewId(id: String): List<ChatNode>
    }

    private class AndroidChatNode(val raw: AccessibilityNodeInfo) : ChatNode {
        override val className: String
            get() = raw.className?.toString().orEmpty()

        override val viewId: String?
            get() = raw.viewIdResourceName

        override val text: String?
            get() = raw.text?.toString()

        override val contentDescription: String?
            get() = raw.contentDescription?.toString()

        override val hintText: String?
            get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                raw.hintText?.toString()
            } else {
                null
            }

        override val isEditable: Boolean
            get() = raw.isEditable

        override val isSelected: Boolean
            get() = raw.isSelected

        override val isChecked: Boolean
            get() = @Suppress("DEPRECATION") raw.isChecked

        override val bounds: NodeBounds by lazy {
            val r = Rect()
            raw.getBoundsInScreen(r)
            NodeBounds(r.left, r.top, r.right, r.bottom)
        }

        override val parent: ChatNode?
            get() = raw.parent?.let { AndroidChatNode(it) }

        override val childCount: Int
            get() = raw.childCount

        override fun childAt(index: Int): ChatNode? = raw.getChild(index)?.let { AndroidChatNode(it) }

        override fun findByViewId(id: String): List<ChatNode> =
            raw.findAccessibilityNodeInfosByViewId(id)?.map { AndroidChatNode(it) } ?: emptyList()
    }

    data class TappedMessage(
        val text: String,
        val bounds: Rect,
        val isOutgoing: Boolean = false
    )

    internal data class NodeTappedMessage(
        val text: String,
        val bounds: NodeBounds,
        val isOutgoing: Boolean = false
    ) {
        fun toTappedMessage(): TappedMessage = TappedMessage(text, bounds.toRect(), isOutgoing)
    }

    fun isTelegramPackage(pkg: String?): Boolean = pkg?.lowercase() in TELEGRAM_PACKAGES
    fun isSocialFeedPackage(pkg: String?): Boolean = pkg?.lowercase() in SOCIAL_FEED_PACKAGES
    fun isWhatsAppPackage(pkg: String?): Boolean = pkg.equals("com.whatsapp", true) || pkg.equals("com.whatsapp.w4b", true)

    fun cleanTelegramCellText(raw: String?): Pair<String, Boolean>? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.length < 2) return null
        val isOutgoing = TELEGRAM_OUTGOING_REGEX.containsMatchIn(trimmed)
        var body = TELEGRAM_PREFIX_REGEX.replace(trimmed, "").trim()
        body = TELEGRAM_TRAILING_META_REGEX.replace(body, "").trim()
        val cleaned = cleanMessageCandidate(body) ?: return null
        return cleaned to isOutgoing
    }

    fun findComposeInput(
        root: AccessibilityNodeInfo?,
        screenHeight: Int,
        screenWidth: Int,
        packageName: String? = null
    ): AccessibilityNodeInfo? {
        val node = findComposeInputNode(root?.let { AndroidChatNode(it) }, screenHeight, screenWidth, packageName)
        return (node as? AndroidChatNode)?.raw
    }

    internal fun findComposeInputNode(
        root: ChatNode?,
        screenHeight: Int,
        screenWidth: Int,
        packageName: String? = null
    ): ChatNode? {
        if (root == null) return null

        for (id in KNOWN_COMPOSE_IDS) {
            val found = root.findByViewId(id)
            if (found.isNotEmpty()) {
                return found.firstOrNull { it.isEditable } ?: found.firstOrNull()
            }
        }

        val isSocial = isSocialFeedPackage(packageName)
        val candidates = mutableListOf<ChatNode>()
        collectNodes(root, 1200) { node ->
            if (!node.isEditable) return@collectNodes
            val rect = node.bounds
            if (rect.bottom > (screenHeight * 0.45).toInt() &&
                rect.top > (screenHeight * 0.30).toInt() &&
                rect.width > (screenWidth * 0.22).toInt()
            ) {
                val viewId = node.viewId?.lowercase().orEmpty()
                val hint = node.hintText?.lowercase().orEmpty()
                val desc = node.contentDescription?.lowercase().orEmpty()
                val txt = node.text?.lowercase().orEmpty()
                val combinedMeta = "$viewId $hint $desc $txt"

                if (NON_COMPOSE_REGEX.containsMatchIn(combinedMeta)) {
                    return@collectNodes
                }
                if (isSocial) {
                    val hasDmHint = SOCIAL_DM_HINT_KEYWORDS.any { combinedMeta.contains(it) }
                    val atBottom = rect.bottom >= (screenHeight * 0.72).toInt()
                    if (!hasDmHint && !atBottom) {
                        return@collectNodes
                    }
                }
                candidates.add(node)
            }
        }
        return candidates.maxByOrNull { it.bounds.bottom }
    }

    fun isInChatScreen(
        root: AccessibilityNodeInfo?,
        screenHeight: Int,
        screenWidth: Int,
        packageName: String? = null
    ): Boolean = isInChatScreenNode(root?.let { AndroidChatNode(it) }, screenHeight, screenWidth, packageName)

    internal fun isInChatScreenNode(
        root: ChatNode?,
        screenHeight: Int,
        screenWidth: Int,
        packageName: String? = null
    ): Boolean {
        if (root == null) return false
        if (findComposeInputNode(root, screenHeight, screenWidth, packageName) != null) return true

        if (packageName == null || isWhatsAppPackage(packageName)) {
            val chatIndicators = listOf(
                "com.whatsapp:id/conversation_contact_name",
                "com.whatsapp.w4b:id/conversation_contact_name",
                "com.whatsapp:id/voice_note_btn",
                "com.whatsapp.w4b:id/voice_note_btn",
                "com.whatsapp:id/input_attach_button",
                "com.whatsapp.w4b:id/input_attach_button"
            )
            return chatIndicators.any { id ->
                root.findByViewId(id).isNotEmpty()
            }
        }
        return false
    }

    fun isSelectionModeActive(root: AccessibilityNodeInfo?, screenHeight: Int): Boolean {
        if (root == null) return false
        val actionModeIds = listOf(
            "com.whatsapp:id/action_mode_bar",
            "com.whatsapp.w4b:id/action_mode_bar",
            "com.whatsapp:id/menuitem_copy",
            "com.whatsapp.w4b:id/menuitem_copy",
            "com.whatsapp:id/menuitem_forward",
            "com.whatsapp.w4b:id/menuitem_forward",
            "com.whatsapp:id/menuitem_star",
            "com.whatsapp.w4b:id/menuitem_star",
            "com.whatsapp:id/menuitem_delete",
            "com.whatsapp.w4b:id/menuitem_delete"
        )
        if (actionModeIds.any { !root.findAccessibilityNodeInfosByViewId(it).isNullOrEmpty() }) {
            return true
        }

        val topLimit = (screenHeight * 0.14).toInt()
        var foundCountTitle = false
        collectNodes(AndroidChatNode(root), 180) { node ->
            if (!foundCountTitle && node.className.contains("TextView")) {
                val txt = node.text?.trim().orEmpty()
                if (SELECTION_COUNT_REGEX.matches(txt)) {
                    val rect = node.bounds
                    if (rect.top in 10..topLimit) {
                        foundCountTitle = true
                    }
                }
            }
        }
        return foundCountTitle
    }

    private fun getMessageAreaBounds(
        root: ChatNode?,
        screenHeight: Int,
        screenWidth: Int,
        packageName: String? = null
    ): Pair<Int, Int> {
        val headerBottom = (screenHeight * 0.10).toInt()
        val composeNode = findComposeInputNode(root, screenHeight, screenWidth, packageName)
        val composeTop = if (composeNode != null) {
            (composeNode.bounds.top - 8).coerceAtLeast((screenHeight * 0.30).toInt())
        } else {
            (screenHeight * 0.92).toInt()
        }
        return headerBottom to composeTop
    }

    fun extractCustomerName(root: AccessibilityNodeInfo?, screenHeight: Int): String =
        extractCustomerNameNode(root?.let { AndroidChatNode(it) }, screenHeight)

    internal fun extractCustomerNameNode(root: ChatNode?, screenHeight: Int): String {
        if (root == null) return ""
        val ids = listOf(
            "com.whatsapp:id/conversation_contact_name",
            "com.whatsapp.w4b:id/conversation_contact_name"
        )
        for (id in ids) {
            val txt = root.findByViewId(id).firstOrNull()?.text?.trim()
            if (!txt.isNullOrEmpty()) return txt
        }

        val topLimit = (screenHeight * 0.14).toInt()
        val headerTexts = mutableListOf<String>()
        collectNodes(root, 220) { node ->
            if (node.className.contains("TextView")) {
                val txt = node.text?.trim().orEmpty()
                if (txt.isNotEmpty() && !TIMESTAMP_REGEX.matches(txt) && !SELECTION_COUNT_REGEX.matches(txt)) {
                    val rect = node.bounds
                    if (rect.top in 20..topLimit && rect.height > 10) {
                        headerTexts.add(txt)
                    }
                }
            }
        }
        return headerTexts.firstOrNull().orEmpty()
    }

    fun extractTappedMessage(
        source: AccessibilityNodeInfo?,
        root: AccessibilityNodeInfo?,
        screenHeight: Int,
        screenWidth: Int,
        packageName: String? = null,
        eventText: String? = null
    ): TappedMessage? = extractTappedMessageNode(
        source = source?.let { AndroidChatNode(it) },
        root = root?.let { AndroidChatNode(it) },
        screenHeight = screenHeight,
        screenWidth = screenWidth,
        packageName = packageName,
        eventText = eventText
    )?.toTappedMessage()

    internal fun extractTappedMessageNode(
        source: ChatNode?,
        root: ChatNode?,
        screenHeight: Int,
        screenWidth: Int,
        packageName: String? = null,
        eventText: String? = null
    ): NodeTappedMessage? {
        if (source == null) return null

        val (minTop, maxBottom) = getMessageAreaBounds(root, screenHeight, screenWidth, packageName)
        val srcRect = source.bounds

        if (source.isEditable || source.viewId?.endsWith(":id/entry") == true) {
            return null
        }

        val isLargeContainer = srcRect.height > (screenHeight * 0.55).toInt() &&
            (source.className.contains("RecyclerView") || source.className.contains("ListView"))
        if (isLargeContainer) {
            return null
        }

        if (srcRect.bottom < minTop || srcRect.top > maxBottom) {
            return null
        }

        val isTg = isTelegramPackage(packageName)

        // 1. Direct TextView check (message_text, caption, or obfuscated TextView)
        if (source.className.contains("TextView") && !isNonMessageViewId(source.viewId)) {
            val rawCandidate = source.text?.takeIf { it.isNotBlank() }
                ?: source.contentDescription?.takeIf { it.isNotBlank() }
            val directText = cleanMessageCandidate(rawCandidate)
            if (directText != null) {
                val outgoing = isOutgoingNode(source, srcRect, screenWidth, screenHeight)
                return NodeTappedMessage(directText, srcRect, isOutgoing = outgoing)
            }
        }

        // 1b. Telegram custom ChatMessageCell check directly on source and its children
        if (isTg) {
            extractCustomCellMessage(source, minTop, maxBottom, screenWidth, screenHeight)?.let { return it }
            findCustomCellInside(source, minTop, maxBottom, screenWidth, screenHeight)?.let { return it }
        }

        // 2. Priority check for known message_text / caption view IDs inside tapped bubble
        findPreferredMessageNode(source, minTop, maxBottom, screenWidth, screenHeight)?.let { return it }

        // 3. Search child TextViews inside tapped bubble container
        findMessageTextInside(source, minTop, maxBottom, screenWidth, screenHeight)?.let { return it }

        // 4. Walk up up to 4 ancestors (covers tapping timestamp, status icon, padding, or nested span)
        var parent = source.parent
        var depth = 0
        while (parent != null && depth < 4) {
            val pClass = parent.className
            if (pClass.contains("RecyclerView") || pClass.contains("ListView")) break
            val pRect = parent.bounds
            if (pRect.height > (screenHeight * 0.55).toInt()) break

            if (isTg) {
                extractCustomCellMessage(parent, minTop, maxBottom, screenWidth, screenHeight)?.let { return it }
            }
            findPreferredMessageNode(parent, minTop, maxBottom, screenWidth, screenHeight)?.let { return it }
            findMessageTextInside(parent, minTop, maxBottom, screenWidth, screenHeight)?.let { return it }
            parent = parent.parent
            depth++
        }

        // 5. Generic custom-cell fallback (e.g. non-standard chat bubbles exposing text/contentDescription)
        var fallbackNode: ChatNode? = source
        var fbDepth = 0
        while (fallbackNode != null && fbDepth < 3) {
            val fbClass = fallbackNode.className
            if (fbClass.contains("RecyclerView") || fbClass.contains("ListView")) break
            val fbRect = fallbackNode.bounds
            if (fbRect.height > (screenHeight * 0.55).toInt()) break
            extractCustomCellMessage(fallbackNode, minTop, maxBottom, screenWidth, screenHeight)?.let { return it }
            fallbackNode = fallbackNode.parent
            fbDepth++
        }

        // 6. AccessibilityEvent.text fallback for custom Canvas cells (e.g. Telegram)
        if (!eventText.isNullOrBlank() && srcRect.height <= (screenHeight * 0.55).toInt()) {
            cleanTelegramCellText(eventText)?.let { (cleaned, markedOutgoing) ->
                val boundsOutgoing = srcRect.width > 0 &&
                    srcRect.width < (screenWidth * 0.90).toInt() &&
                    isOutgoingBounds(srcRect.left, srcRect.right, screenWidth)
                return NodeTappedMessage(cleaned, srcRect, isOutgoing = markedOutgoing || boundsOutgoing)
            }
        }

        return null
    }

    private fun extractCustomCellMessage(
        node: ChatNode,
        minTop: Int,
        maxBottom: Int,
        screenWidth: Int,
        screenHeight: Int
    ): NodeTappedMessage? {
        if (node.isEditable || isNonMessageViewId(node.viewId)) return null
        val cls = node.className
        if (cls.contains("RecyclerView") || cls.contains("ListView")) return null
        val r = node.bounds
        if (r.height > (screenHeight * 0.55).toInt() || r.bottom < minTop || r.top > maxBottom || r.height <= 6) {
            return null
        }
        val raw = node.text?.takeIf { it.isNotBlank() }
            ?: node.contentDescription?.takeIf { it.isNotBlank() }
            ?: return null
        val (cleaned, markedOutgoing) = cleanTelegramCellText(raw) ?: return null
        val boundsOutgoing = r.width < (screenWidth * 0.90).toInt() && isOutgoingBounds(r.left, r.right, screenWidth)
        return NodeTappedMessage(cleaned, r, isOutgoing = markedOutgoing || boundsOutgoing)
    }

    private fun findCustomCellInside(
        container: ChatNode,
        minTop: Int,
        maxBottom: Int,
        screenWidth: Int,
        screenHeight: Int
    ): NodeTappedMessage? {
        val list = mutableListOf<NodeTappedMessage>()
        collectNodes(container, 60) { node ->
            extractCustomCellMessage(node, minTop, maxBottom, screenWidth, screenHeight)?.let { list.add(it) }
        }
        return list.maxByOrNull { it.text.length }
    }

    fun extractSelectedIncomingMessages(
        root: AccessibilityNodeInfo?,
        screenHeight: Int,
        screenWidth: Int
    ): List<TappedMessage> {
        if (root == null) return emptyList()
        val rootNode = AndroidChatNode(root)
        val (minTop, maxBottom) = getMessageAreaBounds(rootNode, screenHeight, screenWidth)
        val selected = mutableListOf<NodeTappedMessage>()
        val seenKeys = HashSet<String>()

        collectNodes(rootNode, 1400) { node ->
            val cls = node.className
            if (cls.contains("RecyclerView") || cls.contains("ListView")) return@collectNodes
            if (node.isSelected || node.isChecked) {
                val r = node.bounds
                if (r.height <= (screenHeight * 0.55).toInt() && r.bottom >= minTop && r.top <= maxBottom) {
                    val msg = findPreferredMessageNode(node, minTop, maxBottom, screenWidth, screenHeight)
                        ?: findMessageTextInside(node, minTop, maxBottom, screenWidth, screenHeight)
                    if (msg != null && !msg.isOutgoing) {
                        val key = "${msg.bounds.top}:${msg.text}"
                        if (seenKeys.add(key)) {
                            selected.add(msg)
                        }
                    }
                }
            }
        }
        return selected.sortedBy { it.bounds.top }.map { it.toTappedMessage() }
    }

    private fun findPreferredMessageNode(
        container: ChatNode,
        minTop: Int,
        maxBottom: Int,
        screenWidth: Int,
        screenHeight: Int
    ): NodeTappedMessage? {
        for (id in PREFERRED_MESSAGE_IDS) {
            val hit = container.findByViewId(id).firstOrNull()
            val cleaned = cleanMessageCandidate(hit?.text)
            if (hit != null && cleaned != null) {
                val r = hit.bounds
                if (r.bottom >= minTop && r.top <= maxBottom) {
                    val outgoing = isOutgoingNode(hit, r, screenWidth, screenHeight)
                    return NodeTappedMessage(cleaned, r, isOutgoing = outgoing)
                }
            }
        }
        return null
    }

    fun isOutgoingBounds(left: Int, right: Int, screenWidth: Int): Boolean {
        if (screenWidth <= 0) return false
        val width = right - left
        if (width <= 0 || width >= (screenWidth * 0.90).toInt()) return false
        val leftMargin = left.coerceAtLeast(0)
        val rightMargin = (screenWidth - right).coerceAtLeast(0)
        val rightAnchored = right >= (screenWidth * 0.87).toInt()
        val clearlyRightShifted = leftMargin > rightMargin + (screenWidth * 0.07).toInt()
        return rightAnchored && clearlyRightShifted
    }

    private fun isOutgoingNode(
        node: ChatNode,
        textRect: NodeBounds,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        var cur: ChatNode? = node
        var depth = 0
        while (cur != null && depth < 4) {
            val cls = cur.className
            if (cls.contains("RecyclerView") || cls.contains("ListView")) break
            val curRect = cur.bounds
            if (curRect.height > (screenHeight * 0.55).toInt()) break

            val hasStatus = cur.findByViewId("com.whatsapp:id/status").isNotEmpty() ||
                cur.findByViewId("com.whatsapp.w4b:id/status").isNotEmpty()
            if (hasStatus) return true

            if (curRect.width > 0 && curRect.width < (screenWidth * 0.90).toInt()) {
                if (isOutgoingBounds(curRect.left, curRect.right, screenWidth)) return true
            }
            cur = cur.parent
            depth++
        }
        return isOutgoingBounds(textRect.left, textRect.right, screenWidth)
    }

    fun findVisibleIncomingMessages(
        root: AccessibilityNodeInfo?,
        screenHeight: Int,
        screenWidth: Int,
        limit: Int = 4,
        packageName: String? = null
    ): List<TappedMessage> = findVisibleIncomingMessagesNode(
        root = root?.let { AndroidChatNode(it) },
        screenHeight = screenHeight,
        screenWidth = screenWidth,
        limit = limit,
        packageName = packageName
    ).map { it.toTappedMessage() }

    internal fun findVisibleIncomingMessagesNode(
        root: ChatNode?,
        screenHeight: Int,
        screenWidth: Int,
        limit: Int = 4,
        packageName: String? = null
    ): List<NodeTappedMessage> {
        if (root == null) return emptyList()
        val (minTop, maxBottom) = getMessageAreaBounds(root, screenHeight, screenWidth, packageName)
        val isTg = isTelegramPackage(packageName)
        val seen = LinkedHashSet<String>()
        val incoming = mutableListOf<NodeTappedMessage>()

        collectNodes(root, 1200) { node ->
            val cls = node.className
            if (cls.contains("TextView") && !isNonMessageViewId(node.viewId)) {
                val cleaned = cleanMessageCandidate(node.text ?: node.contentDescription)
                if (cleaned != null) {
                    val rect = node.bounds
                    if (rect.bottom >= minTop && rect.top <= maxBottom && rect.height > 6) {
                        val isMe = isOutgoingNode(node, rect, screenWidth, screenHeight)
                        if (!isMe && seen.add(cleaned)) {
                            incoming.add(NodeTappedMessage(cleaned, rect, isOutgoing = false))
                        }
                    }
                }
            } else if (isTg) {
                extractCustomCellMessage(node, minTop, maxBottom, screenWidth, screenHeight)?.let { msg ->
                    if (!msg.isOutgoing && seen.add(msg.text)) {
                        incoming.add(msg)
                    }
                }
            }
        }
        return incoming.sortedBy { it.bounds.bottom }.takeLast(limit)
    }

    fun findLatestIncomingMessage(
        root: AccessibilityNodeInfo?,
        screenHeight: Int,
        screenWidth: Int,
        packageName: String? = null
    ): TappedMessage? = findVisibleIncomingMessages(
        root = root,
        screenHeight = screenHeight,
        screenWidth = screenWidth,
        limit = 1,
        packageName = packageName
    ).lastOrNull()

    internal fun findLatestIncomingMessageNode(
        root: ChatNode?,
        screenHeight: Int,
        screenWidth: Int,
        packageName: String? = null
    ): NodeTappedMessage? = findVisibleIncomingMessagesNode(
        root = root,
        screenHeight = screenHeight,
        screenWidth = screenWidth,
        limit = 1,
        packageName = packageName
    ).lastOrNull()

    fun formatSelectedMessages(messages: List<TappedMessage>): String {
        val clean = messages
            .filter { !it.isOutgoing && it.text.isNotBlank() }
            .sortedBy { it.bounds.top }
            .map { it.text.trim() }
            .distinct()
        return clean.joinToString("\n")
    }

    fun cleanWhatsAppCopiedText(raw: String): String {
        val lines = raw.lines()
        val cleaned = lines.mapNotNull { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return@mapNotNull null
            val stripped = WHATSAPP_COPY_PREFIX_REGEX.replace(trimmed, "").trim()
            stripped.takeIf { it.isNotEmpty() }
        }
        return cleaned.joinToString("\n").trim()
    }

    fun groupFloodAroundIndex(
        turns: List<Pair<Boolean, String>>,
        targetIndex: Int,
        fallback: String = ""
    ): String {
        if (targetIndex !in turns.indices) return fallback
        val (senderMe, targetText) = turns[targetIndex]
        if (senderMe) return targetText

        val group = ArrayDeque<String>()
        group.add(targetText)

        var i = targetIndex - 1
        while (i >= 0 && !turns[i].first && group.size < 8) {
            group.addFirst(turns[i].second)
            i--
        }

        var j = targetIndex + 1
        while (j < turns.size && !turns[j].first && group.size < 8) {
            group.addLast(turns[j].second)
            j++
        }

        return group.joinToString("\n")
    }

    fun scrapeVisibleChatContext(
        root: AccessibilityNodeInfo?,
        screenHeight: Int,
        screenWidth: Int,
        limit: Int = 6,
        packageName: String? = null
    ): List<ChatTurn> = scrapeVisibleChatContextNode(
        root = root?.let { AndroidChatNode(it) },
        screenHeight = screenHeight,
        screenWidth = screenWidth,
        limit = limit,
        packageName = packageName
    )

    internal fun scrapeVisibleChatContextNode(
        root: ChatNode?,
        screenHeight: Int,
        screenWidth: Int,
        limit: Int = 6,
        packageName: String? = null
    ): List<ChatTurn> {
        if (root == null) return emptyList()
        val (minTop, maxBottom) = getMessageAreaBounds(root, screenHeight, screenWidth, packageName)
        val isTg = isTelegramPackage(packageName)
        val items = mutableListOf<Pair<Int, ChatTurn>>()

        collectNodes(root, 1200) { node ->
            val cls = node.className
            if (cls.contains("TextView") && !isNonMessageViewId(node.viewId)) {
                val cleaned = cleanMessageCandidate(node.text ?: node.contentDescription)
                if (cleaned != null) {
                    val rect = node.bounds
                    if (rect.bottom >= minTop && rect.top <= maxBottom && rect.height > 6) {
                        val isMe = isOutgoingNode(node, rect, screenWidth, screenHeight)
                        items.add(rect.top to ChatTurn(senderMe = isMe, text = cleaned.take(500)))
                    }
                }
            } else if (isTg) {
                extractCustomCellMessage(node, minTop, maxBottom, screenWidth, screenHeight)?.let { msg ->
                    items.add(msg.bounds.top to ChatTurn(senderMe = msg.isOutgoing, text = msg.text.take(500)))
                }
            }
        }

        return items
            .sortedBy { it.first }
            .map { it.second }
            .distinct()
            .takeLast(limit)
    }

    fun insertReplyIntoWhatsAppInput(
        root: AccessibilityNodeInfo?,
        replyText: String,
        screenHeight: Int,
        screenWidth: Int,
        packageName: String? = null
    ): Boolean {
        val inputNode = findComposeInput(root, screenHeight, screenWidth, packageName) ?: return false
        inputNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, replyText)
        }
        return inputNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun findMessageTextInside(
        container: ChatNode,
        minTop: Int,
        maxBottom: Int,
        screenWidth: Int,
        screenHeight: Int
    ): NodeTappedMessage? {
        val list = mutableListOf<NodeTappedMessage>()
        collectNodes(container, 120) { node ->
            if (node.className.contains("TextView") && !isNonMessageViewId(node.viewId)) {
                val raw = node.text?.takeIf { it.isNotBlank() }
                    ?: node.contentDescription?.takeIf { it.isNotBlank() }
                val cleaned = cleanMessageCandidate(raw)
                if (cleaned != null) {
                    val r = node.bounds
                    if (r.bottom >= minTop && r.top <= maxBottom && r.height > 6) {
                        val outgoing = isOutgoingNode(node, r, screenWidth, screenHeight)
                        list.add(NodeTappedMessage(cleaned, r, isOutgoing = outgoing))
                    }
                }
            }
        }
        return list.maxByOrNull { it.text.length }
    }

    private fun isNonMessageViewId(viewId: String?): Boolean {
        if (viewId.isNullOrEmpty()) return false
        val id = viewId.lowercase()
        return id.endsWith(":id/date") ||
            id.endsWith(":id/status") ||
            id.endsWith(":id/timestamp") ||
            id.endsWith(":id/message_timestamp") ||
            id.endsWith(":id/quoted_title") ||
            id.endsWith(":id/quoted_name") ||
            id.endsWith(":id/quoted_text") ||
            id.endsWith(":id/quoted_message_holder") ||
            id.endsWith(":id/name_in_group_tv") ||
            id.endsWith(":id/conversation_contact_name") ||
            id.endsWith(":id/conversation_contact_status") ||
            id.endsWith(":id/action_bar_title") ||
            id.endsWith(":id/entry") ||
            id.endsWith(":id/row_thread_composer_edittext") ||
            id.endsWith(":id/direct_thread_composer_edittext") ||
            id.endsWith(":id/compose_message_text") ||
            id.endsWith(":id/message_edit_text") ||
            id.endsWith(":id/send_text")
    }

    private fun cleanMessageCandidate(raw: String?): String? {
        val t = raw?.trim().orEmpty()
        if (t.length < 2) return null
        if (TIMESTAMP_REGEX.matches(t)) return null
        if (DATE_DIVIDER_REGEX.matches(t)) return null
        if (SYSTEM_BANNER_REGEX.containsMatchIn(t)) return null
        return t
    }

    private fun collectNodes(root: ChatNode, maxNodes: Int, visitor: (ChatNode) -> Unit) {
        val queue = ArrayDeque<ChatNode>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < maxNodes) {
            val cur = queue.removeFirst()
            visited++
            visitor(cur)
            for (i in 0 until cur.childCount) {
                cur.childAt(i)?.let { queue.add(it) }
            }
        }
    }
}
