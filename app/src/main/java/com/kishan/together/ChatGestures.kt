package com.kishan.together

import kotlin.math.abs

internal enum class ReplyGestureDirection { WAIT, IGNORE, REPLY }

/** Lock to rightward motion only, with a bias toward vertical scrolling on diagonal drags. */
internal fun replyGestureDirection(dx: Float, dy: Float, slop: Float): ReplyGestureDirection {
    if (dx < -slop) return ReplyGestureDirection.IGNORE
    if (abs(dy) > slop && abs(dy) >= dx) return ReplyGestureDirection.IGNORE
    if (dx > slop && dx > abs(dy) * 1.12f) return ReplyGestureDirection.REPLY
    return ReplyGestureDirection.WAIT
}
