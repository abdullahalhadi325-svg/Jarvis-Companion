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

        // Warm gold family matching #F2B544 — no fire-red/pink literals
        assertTrue(frag.contains("vec3(0.95, 0.71, 0.27)"))
        assertTrue(frag.contains("vec3(1.00, 0.85, 0.63)"))
        assertTrue(frag.contains("vec3(1.00, 0.95, 0.84)"))
        assertFalse(frag.contains("outPink"))
        assertFalse(frag.contains("outRed"))
        assertFalse(frag.contains("vec3(0.95, 0.20, 0.14)"))
        assertFalse(frag.contains("vec3(1.00, 0.52, 0.46)"))
    }
}
