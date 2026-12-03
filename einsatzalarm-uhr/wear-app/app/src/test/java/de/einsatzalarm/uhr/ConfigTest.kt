package de.einsatzalarm.uhr

import org.junit.Assert.assertEquals
import org.junit.Test

class ConfigTest {
    @Test
    fun topicMatchesRelay() {
        // Derselbe Testwert steht im Vermittlungsdienst (test_divera_relay.py).
        assertEquals("alarm_6ca13d52ca70c883e0f0bb101e425a89", Config.topicFor("abc123"))
        assertEquals(Config.topicFor("abc123"), Config.topicFor("  abc123\n"))
    }
}
