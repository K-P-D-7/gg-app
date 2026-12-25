package com.kishan.together

import org.junit.Assert.*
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
}
