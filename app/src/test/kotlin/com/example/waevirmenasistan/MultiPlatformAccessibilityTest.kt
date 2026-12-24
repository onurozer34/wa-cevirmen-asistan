package com.example.waevirmenasistan

import com.example.waevirmenasistan.accessibility.WhatsAppNodeHelper
import com.example.waevirmenasistan.accessibility.WhatsAppNodeHelper.ChatNode
import com.example.waevirmenasistan.accessibility.WhatsAppNodeHelper.NodeBounds
import com.example.waevirmenasistan.accessibility.WhatsAppTranslatorAccessibilityService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiPlatformAccessibilityTest {

    private val screenW = 1080
    private val screenH = 2220

    private class FakeChatNode(
        override val className: String = "android.view.View",
        override val viewId: String? = null,
        override val text: String? = null,
        override val contentDescription: String? = null,
        override val hintText: String? = null,
        override val isEditable: Boolean = false,
        override val isSelected: Boolean = false,
        override val isChecked: Boolean = false,
        override val bounds: NodeBounds = NodeBounds(0, 0, 1080, 2220),
        val children: MutableList<FakeChatNode> = mutableListOf()
    ) : ChatNode {
        override var parent: FakeChatNode? = null

        init {
            children.forEach { it.parent = this }
        }

        fun add(child: FakeChatNode): FakeChatNode {
            child.parent = this
            children.add(child)
            return child
        }

        override val childCount: Int get() = children.size

        override fun childAt(index: Int): ChatNode? = children.getOrNull(index)

        override fun findByViewId(id: String): List<ChatNode> {
            val out = mutableListOf<ChatNode>()
            fun dfs(n: FakeChatNode) {
                if (n.viewId == id) out.add(n)
                n.children.forEach { dfs(it) }
            }
            dfs(this)
            return out
        }
    }

    private fun rootScreen(vararg nodes: FakeChatNode): FakeChatNode {
        return FakeChatNode(
            className = "android.widget.FrameLayout",
            bounds = NodeBounds(0, 0, screenW, screenH),
            children = nodes.toMutableList()
        )
    }

    @Test
    fun `outgoing bounds keeps avatar-offset incoming bubbles as incoming`() {
        // WhatsApp standard
        assertFalse(WhatsAppNodeHelper.isOutgoingBounds(left = 45, right = 910, screenWidth = screenW))
        assertTrue(WhatsAppNodeHelper.isOutgoingBounds(left = 185, right = 1035, screenWidth = screenW))
        assertTrue(WhatsAppNodeHelper.isOutgoingBounds(left = 820, right = 1035, screenWidth = screenW))
        // Instagram / Messenger / Viber / LINE / WeChat avatar-offset incoming bubbles
        assertFalse(WhatsAppNodeHelper.isOutgoingBounds(left = 165, right = 890, screenWidth = screenW))
        assertFalse(WhatsAppNodeHelper.isOutgoingBounds(left = 155, right = 945, screenWidth = screenW))
        // Right-aligned outgoing bubble
        assertTrue(WhatsAppNodeHelper.isOutgoingBounds(left = 220, right = 1040, screenWidth = screenW))
        // Full-width Telegram cell falls back to text markers
        assertFalse(WhatsAppNodeHelper.isOutgoingBounds(left = 0, right = 1080, screenWidth = screenW))
    }

    @Test
    fun `1 whatsapp and business chat screen detect incoming and ignore outgoing`() {
        val incoming = FakeChatNode(
            className = "android.widget.TextView",
            viewId = "com.whatsapp:id/message_text",
            text = "Are you free on Friday morning?",
            bounds = NodeBounds(45, 900, 880, 1020)
        )
        val outgoing = FakeChatNode(
            className = "android.widget.TextView",
            viewId = "com.whatsapp:id/message_text",
            text = "Yes, we have availability at 08:00!",
            bounds = NodeBounds(210, 1080, 1035, 1180)
        )
        val compose = FakeChatNode(
            className = "android.widget.EditText",
            viewId = "com.whatsapp:id/entry",
            isEditable = true,
            bounds = NodeBounds(120, 2000, 880, 2120)
        )
        val root = rootScreen(incoming, outgoing, compose)

        assertTrue(WhatsAppNodeHelper.isInChatScreenNode(root, screenH, screenW, "com.whatsapp"))
        val inMsg = WhatsAppNodeHelper.extractTappedMessageNode(incoming, root, screenH, screenW, "com.whatsapp")
        assertNotNull(inMsg)
        assertEquals("Are you free on Friday morning?", inMsg!!.text)
        assertFalse(inMsg.isOutgoing)

        val outMsg = WhatsAppNodeHelper.extractTappedMessageNode(outgoing, root, screenH, screenW, "com.whatsapp")
        assertNotNull(outMsg)
        assertTrue(outMsg!!.isOutgoing)
    }

    @Test
    fun `2 telegram EditTextCaption and ChatMessageCell incoming outgoing and eventText fallback`() {
        val incomingCell = FakeChatNode(
            className = "org.telegram.ui.Cells.ChatMessageCell",
            text = "Hello, how much for a 1 hour shoot? 14:32",
            bounds = NodeBounds(0, 760, 1080, 900)
        )
        val outgoingCell = FakeChatNode(
            className = "org.telegram.ui.Cells.ChatMessageCell",
            text = "Sure, 100 EUR per hour 14:35 Okundu",
            bounds = NodeBounds(0, 930, 1080, 1060)
        )
        val blankCanvasCell = FakeChatNode(
            className = "org.telegram.ui.Cells.ChatMessageCell",
            bounds = NodeBounds(0, 1100, 1080, 1220)
        )
        val tgCompose = FakeChatNode(
            className = "org.telegram.ui.Components.EditTextCaption",
            hintText = "Mesaj",
            isEditable = true,
            bounds = NodeBounds(120, 2010, 880, 2120)
        )
        val root = rootScreen(incomingCell, outgoingCell, blankCanvasCell, tgCompose)

        assertTrue(WhatsAppNodeHelper.isInChatScreenNode(root, screenH, screenW, "org.telegram.messenger"))
        assertTrue(WhatsAppNodeHelper.isInChatScreenNode(root, screenH, screenW, "org.thunderdog.challegram"))

        val inMsg = WhatsAppNodeHelper.extractTappedMessageNode(incomingCell, root, screenH, screenW, "org.telegram.messenger")
        assertNotNull(inMsg)
        assertEquals("Hello, how much for a 1 hour shoot?", inMsg!!.text)
        assertFalse(inMsg.isOutgoing)

        val outMsg = WhatsAppNodeHelper.extractTappedMessageNode(outgoingCell, root, screenH, screenW, "org.telegram.messenger")
        assertNotNull(outMsg)
        assertEquals("Sure, 100 EUR per hour", outMsg!!.text)
        assertTrue(outMsg.isOutgoing)

        val evFallback = WhatsAppNodeHelper.extractTappedMessageNode(
            source = blankCanvasCell,
            root = root,
            screenHeight = screenH,
            screenWidth = screenW,
            packageName = "org.telegram.messenger",
            eventText = "Received message, Do you have red flying dress? 14:36"
        )
        assertNotNull(evFallback)
        assertEquals("Do you have red flying dress?", evFallback!!.text)
        assertFalse(evFallback.isOutgoing)

        val latest = WhatsAppNodeHelper.findLatestIncomingMessageNode(root, screenH, screenW, "org.telegram.messenger")
        assertNotNull(latest)
        assertEquals("Hello, how much for a 1 hour shoot?", latest!!.text)

        val ctx = WhatsAppNodeHelper.scrapeVisibleChatContextNode(root, screenH, screenW, 4, "org.telegram.messenger")
        assertEquals(2, ctx.size)
        assertFalse(ctx[0].senderMe)
        assertTrue(ctx[1].senderMe)
    }

    @Test
    fun `3 instagram dm detects avatar-offset incoming and rejects reels comment box`() {
        val incoming = FakeChatNode(
            className = "android.widget.TextView",
            viewId = "com.instagram.android:id/direct_text_message_text_view",
            text = "Hi! Can I book the rooftop flying dress package tomorrow?",
            bounds = NodeBounds(165, 880, 890, 1030)
        )
        val outgoing = FakeChatNode(
            className = "android.widget.TextView",
            viewId = "com.instagram.android:id/direct_text_message_text_view",
            text = "Of course! What time works best for you?",
            bounds = NodeBounds(220, 1080, 1040, 1190)
        )
        val igCompose = FakeChatNode(
            className = "android.widget.EditText",
            viewId = "com.instagram.android:id/row_thread_composer_edittext",
            hintText = "Mesaj yaz...",
            isEditable = true,
            bounds = NodeBounds(140, 2000, 920, 2110)
        )
        val dmRoot = rootScreen(incoming, outgoing, igCompose)

        assertTrue(WhatsAppNodeHelper.isInChatScreenNode(dmRoot, screenH, screenW, "com.instagram.android"))
        val inMsg = WhatsAppNodeHelper.extractTappedMessageNode(incoming, dmRoot, screenH, screenW, "com.instagram.android")
        assertNotNull(inMsg)
        assertFalse(inMsg!!.isOutgoing)
        assertEquals("Hi! Can I book the rooftop flying dress package tomorrow?", inMsg.text)

        val outMsg = WhatsAppNodeHelper.extractTappedMessageNode(outgoing, dmRoot, screenH, screenW, "com.instagram.android")
        assertNotNull(outMsg)
        assertTrue(outMsg!!.isOutgoing)

        // Generic bottom compose box when Instagram obfuscates IDs (even while typing)
        val obfuscatedCompose = FakeChatNode(
            className = "android.widget.EditText",
            text = "Hello",
            isEditable = true,
            bounds = NodeBounds(140, 2010, 920, 2120)
        )
        assertTrue(WhatsAppNodeHelper.isInChatScreenNode(rootScreen(obfuscatedCompose), screenH, screenW, "com.instagram.android"))

        // Negative guard: Instagram Reels / Comments box must NOT trigger
        val commentBox = FakeChatNode(
            className = "android.widget.EditText",
            hintText = "Yorum ekle...",
            isEditable = true,
            bounds = NodeBounds(120, 2000, 960, 2120)
        )
        assertFalse(WhatsAppNodeHelper.isInChatScreenNode(rootScreen(commentBox), screenH, screenW, "com.instagram.android"))
    }

    @Test
    fun `4 messenger detects avatar-offset incoming and outgoing`() {
        val incoming = FakeChatNode(
            className = "android.widget.TextView",
            viewId = "com.facebook.orca:id/message_text",
            text = "Where is your studio located?",
            bounds = NodeBounds(160, 920, 880, 1020)
        )
        val outgoing = FakeChatNode(
            className = "android.widget.TextView",
            viewId = "com.facebook.orca:id/message_text",
            text = "Near Galata Tower in Beyoglu!",
            bounds = NodeBounds(260, 1060, 1035, 1160)
        )
        val compose = FakeChatNode(
            className = "android.widget.EditText",
            viewId = "com.facebook.orca:id/composer_edit_text",
            isEditable = true,
            bounds = NodeBounds(130, 2000, 900, 2110)
        )
        val root = rootScreen(incoming, outgoing, compose)

        assertTrue(WhatsAppNodeHelper.isInChatScreenNode(root, screenH, screenW, "com.facebook.orca"))
        val inMsg = WhatsAppNodeHelper.extractTappedMessageNode(incoming, root, screenH, screenW, "com.facebook.orca")
        assertFalse(inMsg!!.isOutgoing)
        val outMsg = WhatsAppNodeHelper.extractTappedMessageNode(outgoing, root, screenH, screenW, "com.facebook.orca")
        assertTrue(outMsg!!.isOutgoing)
    }

    @Test
    fun `5 google and samsung sms messages detect compose and incoming tap`() {
        val gIncoming = FakeChatNode(
            className = "android.widget.TextView",
            viewId = "com.google.android.apps.messaging:id/message_text",
            text = "What time should we meet?",
            bounds = NodeBounds(60, 940, 860, 1040)
        )
        val gCompose = FakeChatNode(
            className = "android.widget.EditText",
            viewId = "com.google.android.apps.messaging:id/compose_message_text",
            isEditable = true,
            bounds = NodeBounds(120, 2000, 900, 2120)
        )
        val gRoot = rootScreen(gIncoming, gCompose)
        assertTrue(WhatsAppNodeHelper.isInChatScreenNode(gRoot, screenH, screenW, "com.google.android.apps.messaging"))
        assertFalse(WhatsAppNodeHelper.extractTappedMessageNode(gIncoming, gRoot, screenH, screenW, "com.google.android.apps.messaging")!!.isOutgoing)

        val sIncoming = FakeChatNode(
            className = "android.widget.TextView",
            viewId = "com.samsung.android.messaging:id/content_text_view",
            text = "Thanks for confirming!",
            bounds = NodeBounds(60, 940, 840, 1040)
        )
        val sCompose = FakeChatNode(
            className = "android.widget.EditText",
            viewId = "com.samsung.android.messaging:id/message_edit_text",
            isEditable = true,
            bounds = NodeBounds(120, 2000, 900, 2120)
        )
        val sRoot = rootScreen(sIncoming, sCompose)
        assertTrue(WhatsAppNodeHelper.isInChatScreenNode(sRoot, screenH, screenW, "com.samsung.android.messaging"))
        assertFalse(WhatsAppNodeHelper.extractTappedMessageNode(sIncoming, sRoot, screenH, screenW, "com.samsung.android.messaging")!!.isOutgoing)
    }

    @Test
    fun `6 tiktok dm works and rejects video comment box`() {
        val incoming = FakeChatNode(
            className = "android.widget.TextView",
            text = "Love your videos! Price for couple shoot?",
            bounds = NodeBounds(150, 920, 880, 1030)
        )
        val dmCompose = FakeChatNode(
            className = "android.widget.EditText",
            viewId = "com.zhiliaoapp.musically:id/msg_et",
            hintText = "Send a message...",
            isEditable = true,
            bounds = NodeBounds(120, 2000, 900, 2120)
        )
        val dmRoot = rootScreen(incoming, dmCompose)
        assertTrue(WhatsAppNodeHelper.isInChatScreenNode(dmRoot, screenH, screenW, "com.zhiliaoapp.musically"))
        assertFalse(WhatsAppNodeHelper.extractTappedMessageNode(incoming, dmRoot, screenH, screenW, "com.zhiliaoapp.musically")!!.isOutgoing)

        val videoComment = FakeChatNode(
            className = "android.widget.EditText",
            hintText = "Add comment...",
            isEditable = true,
            bounds = NodeBounds(120, 2000, 940, 2120)
        )
        assertFalse(WhatsAppNodeHelper.isInChatScreenNode(rootScreen(videoComment), screenH, screenW, "com.zhiliaoapp.musically"))
    }

    @Test
    fun `7 viber 8 line 9 wechat and 10 signal detect compose and incoming bubble`() {
        val platforms = listOf(
            Triple("com.viber.voip", "com.viber.voip:id/send_text", "com.viber.voip:id/message_text"),
            Triple("jp.naver.line.android", "jp.naver.line.android:id/chathistory_message_edit", "jp.naver.line.android:id/chathistory_row_message_text"),
            Triple("com.tencent.mm", "com.tencent.mm:id/obfuscated_input", "com.tencent.mm:id/obfuscated_msg"),
            Triple("org.thoughtcrime.securesms", "org.thoughtcrime.securesms:id/embedded_text_editor", "org.thoughtcrime.securesms:id/conversation_item_body")
        )
        for ((pkg, composeId, msgId) in platforms) {
            val incoming = FakeChatNode(
                className = "android.widget.TextView",
                viewId = msgId,
                text = "Can we schedule for sunset?",
                bounds = NodeBounds(160, 900, 880, 1020)
            )
            val compose = FakeChatNode(
                className = "android.widget.EditText",
                viewId = composeId,
                isEditable = true,
                bounds = NodeBounds(120, 2000, 900, 2120)
            )
            val root = rootScreen(incoming, compose)
            assertTrue("isInChatScreen failed for $pkg", WhatsAppNodeHelper.isInChatScreenNode(root, screenH, screenW, pkg))
            val tapped = WhatsAppNodeHelper.extractTappedMessageNode(incoming, root, screenH, screenW, pkg)
            assertNotNull("extractTappedMessage failed for $pkg", tapped)
            assertEquals("Can we schedule for sunset?", tapped!!.text)
            assertFalse("incoming falsely marked outgoing for $pkg", tapped.isOutgoing)
        }
    }

    @Test
    fun `telegram cell cleaner handles spaces and word boundaries accurately`() {
        assertEquals("Sure, 100 EUR" to true, WhatsAppNodeHelper.cleanTelegramCellText("Sure, 100 EUR 14:35 Okundu"))
        assertEquals("Are you ready tomorrow?" to false, WhatsAppNodeHelper.cleanTelegramCellText("Are you ready tomorrow? 14:32"))
        assertNull(WhatsAppNodeHelper.cleanTelegramCellText("14:35"))
    }

    @Test
    fun `single-activity content change throttle allows entering chat quickly`() {
        // Outside chat (chat list / feed): allow check every 250ms
        assertFalse(WhatsAppTranslatorAccessibilityService.shouldProcessContentChange(false, false, 1100L, 1000L))
        assertTrue(WhatsAppTranslatorAccessibilityService.shouldProcessContentChange(false, false, 1250L, 1000L))
        // Inside chat: throttle noisy updates to 700ms
        assertFalse(WhatsAppTranslatorAccessibilityService.shouldProcessContentChange(true, false, 1400L, 1000L))
        assertTrue(WhatsAppTranslatorAccessibilityService.shouldProcessContentChange(true, false, 1700L, 1000L))
        // Multi-select always passes
        assertTrue(WhatsAppTranslatorAccessibilityService.shouldProcessContentChange(true, true, 1010L, 1000L))
    }
}
