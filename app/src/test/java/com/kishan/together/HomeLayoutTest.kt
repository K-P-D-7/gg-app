package com.kishan.together

import org.junit.Assert.*
import androidx.compose.ui.geometry.Rect
import org.junit.Test

class HomeLayoutTest {
    @Test fun movePreviewToFirst() {
        val next = moveAction(actionOrder, "preview", "chat")
        assertEquals("preview", next.first())
        assertEquals(actionOrder.toSet(), next.toSet())
        assertEquals(actionOrder.size, next.size)
    }
    @Test fun moveAcrossRows() {
        assertEquals(6, dropTarget(0, 3, 8, 0f, 2f))
        assertEquals(5, dropTarget(4, 3, 8, 1f, 0f))
        assertEquals(0, dropTarget(4, 3, 8, -5f, -5f))
        assertEquals(7, dropTarget(4, 3, 8, 5f, 50f))
    }
    @Test fun missingActionDoesNotCorruptOrder() {
        assertEquals(actionOrder, moveAction(actionOrder, "unknown", "chat"))
        assertEquals(actionOrder, moveAction(actionOrder, "chat", "chat"))
    }
    @Test fun allShortcutsRetainedAfterRepeatedMoves() {
        val moved = actionOrder.fold(actionOrder) { list, id -> moveAction(list, id, list.last()) }
        assertEquals(actionOrder.sorted(), moved.sorted())
        assertEquals(actionOrder.size, moved.size)
    }
    @Test fun restoredLayoutKeepsOldPreferencesAndAddsNewWidgets() {
        assertEquals(listOf("shortcuts", "partner", "rooms", "offline", "setup", "myStatus"),
            restoreOrder("shortcuts,partner,removed,shortcuts", homeWidgetOrder))
    }
    @Test fun movePartnerNameBelowPhoto() {
        val moved = moveAction(partnerWidgetOrder, "name", "lastSeen")
        assertEquals("name", moved[moved.indexOf("lastSeen") + 1])
        assertEquals(partnerWidgetOrder.toSet(), moved.toSet())
    }
    @Test fun dragBetweenDifferentlySizedWidgets() {
        val order = listOf("shortcuts", "partner", "setup")
        val bounds = mapOf("shortcuts" to Rect(0f, 0f, 300f, 80f),
            "partner" to Rect(0f, 92f, 300f, 640f), "setup" to Rect(0f, 652f, 300f, 712f))
        assertEquals("partner", widgetDropTarget(order, "shortcuts", bounds, 80f, 52f))
        assertEquals("partner", widgetDropTarget(order, "setup", bounds, -80f, 52f))
        assertEquals("setup", widgetDropTarget(order, "shortcuts", bounds, 800f, 52f))
        assertEquals("shortcuts", widgetDropTarget(order, "shortcuts", bounds, 0f, 52f))
    }
    @Test fun geometryIncludesRectangleAndBiggerSizes() {
        assertTrue(MAX_AVATAR_SIZE > 180f)
        assertTrue(ProfileShape.LANDSCAPE.widthScale > ProfileShape.LANDSCAPE.heightScale)
        assertTrue(ProfileShape.PORTRAIT.heightScale > ProfileShape.PORTRAIT.widthScale)
        assertEquals(1f, ProfileShape.CIRCLE.widthScale, 0f)
    }
}
