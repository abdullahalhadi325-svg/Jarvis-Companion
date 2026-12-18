package com.hadi.jarvis.companion.orb

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrbShaderGuardTest {

    @Test
    fun `fragment shader body preserves approved radii, uniforms, tonemap, and transparent output`() {
        val frag = OrbShader.FRAG_BODY
        assertTrue(frag.contains("0.600"))
        assertTrue(frag.contains("0.340"))
        assertTrue(frag.contains("uRes"))
        assertTrue(frag.contains("uTime"))
        assertTrue(frag.contains("uVoice"))
        assertTrue(frag.contains("uScale"))
        assertTrue(frag.contains("uOffset"))
        assertTrue(frag.contains("uAlpha"))
        assertTrue(frag.contains("uGlow"))
        assertTrue(frag.contains("uBeatAmp"))
        assertTrue(frag.contains("uBeatPhase"))
        assertTrue(frag.contains("1.55"))
        assertFalse(
            "Shader must NOT contain opaque final output vec4(col, 1.0)",
            frag.contains("vec4(col, 1.0)"),
        )

        val full = OrbShader.fragmentShaderFor(OrbTier.FULL)
        assertTrue(full.contains("#define ORB_OCTAVES 5"))
        assertTrue(full.contains("#define ORB_GRAIN2 1"))

        val light = OrbShader.fragmentShaderFor(OrbTier.LIGHT)
        assertTrue(light.contains("#define ORB_OCTAVES 3"))
        assertTrue(light.contains("#define ORB_GRAIN2 0"))
    }
}
