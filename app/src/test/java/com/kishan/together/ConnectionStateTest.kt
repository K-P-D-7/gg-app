package com.kishan.together

import org.junit.Assert.*
import org.junit.Test

class ConnectionStateTest {
    private val me = Person("me")
    private val partner = Person("partner", online = false)
    @Test fun offlineIsNotDeparture() {
        assertFalse(Room(users = mapOf(me.uid to me, partner.uid to partner)).partnerLeft(me.uid))
    }
    @Test fun firstTimeWaitingIsNotDeparture() {
        assertFalse(Room(users = mapOf(me.uid to me)).partnerLeft(me.uid))
    }
    @Test fun explicitlyLeftIsDeparture() {
        assertTrue(Room(users = mapOf(me.uid to me), departures = mapOf(partner.uid to 123L)).partnerLeft(me.uid))
    }
    @Test fun olderClientRemovalIsDeparture() {
        assertTrue(Room(users = mapOf(me.uid to me), partnerRemoved = true).partnerLeft(me.uid))
    }
    @Test fun rejoinedPartnerOverridesOldMarker() {
        assertFalse(Room(users = mapOf(me.uid to me, partner.uid to partner), departures = mapOf(partner.uid to 123L)).partnerLeft(me.uid))
    }
}
