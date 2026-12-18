package com.hadi.jarvis.companion.ui

import com.hadi.jarvis.companion.controller.JarvisState
import com.hadi.jarvis.companion.orb.OrbVisualState
import org.junit.Assert.assertEquals
import org.junit.Test

class OrbStateMappingTest {

    @Test
    fun `maps every JarvisState cleanly to OrbVisualState`() {
        assertEquals(OrbVisualState.IDLE, mapJarvisStateToOrbVisualState(JarvisState.Idle))
        assertEquals(OrbVisualState.LISTENING, mapJarvisStateToOrbVisualState(JarvisState.Listening))
        assertEquals(OrbVisualState.THINKING, mapJarvisStateToOrbVisualState(JarvisState.Thinking))
        assertEquals(OrbVisualState.SPEAKING, mapJarvisStateToOrbVisualState(JarvisState.Speaking))
        assertEquals(OrbVisualState.WORKING, mapJarvisStateToOrbVisualState(JarvisState.Working))
        assertEquals(OrbVisualState.THINKING, mapJarvisStateToOrbVisualState(JarvisState.Confirming))
        assertEquals(OrbVisualState.ERROR, mapJarvisStateToOrbVisualState(JarvisState.Error("boom")))
    }
}
