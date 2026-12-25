package com.kishan.together

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatGesturesTest {
    @Test fun smallMovementDoesNotClaimTap() =
        assertEquals(ReplyGestureDirection.WAIT, replyGestureDirection(4f, 3f, 8f))
    @Test fun rightSwipeTriggersGesture() =
        assertEquals(ReplyGestureDirection.REPLY, replyGestureDirection(15f, 2f, 8f))
    @Test fun leftSwipeDoesNotReply() =
        assertEquals(ReplyGestureDirection.IGNORE, replyGestureDirection(-20f, 0f, 8f))
    @Test fun verticalScrollWinsOnDiagonal() {
        assertEquals(ReplyGestureDirection.IGNORE, replyGestureDirection(10f, 20f, 8f))
        assertEquals(ReplyGestureDirection.IGNORE, replyGestureDirection(14f, 14f, 8f))
        assertEquals(ReplyGestureDirection.IGNORE, replyGestureDirection(4f, -15f, 8f))
    }
}
