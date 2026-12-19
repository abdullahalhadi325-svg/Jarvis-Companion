package com.hadi.jarvis.companion.ui

import com.hadi.jarvis.companion.ui.theme.JarvisAppearanceState
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureHubAndNavigationTest {

    @Test
    fun bottomTabsExposeExactlyFivePrimaryDestinations() {
        assertEquals(5, BottomTab.entries.size)
        assertEquals(
            listOf("home", "console", "features", "models", "settings_hub"),
            BottomTab.entries.map { it.route },
        )
    }

    @Test
    fun featureCatalogContainsAllTwelveUniqueFeatures() {
        assertEquals(12, FeatureId.entries.size)
        assertEquals(12, FeatureHubCatalog.features.size)
        assertEquals(12, FeatureHubCatalog.features.map { it.id }.toSet().size)
        assertEquals(12, FeatureId.entries.map { it.route }.toSet().size)
    }

    @Test
    fun featureSearchAndCategoryFilteringWorks() {
        val prayerMatches = FeatureHubCatalog.filter("prayer")
        assertEquals(1, prayerMatches.size)
        assertEquals(FeatureId.PRAYER, prayerMatches.first().id)

        val guardMatches = FeatureHubCatalog.filter("", FeatureCategory.GUARD)
        assertTrue(guardMatches.map { it.id }.containsAll(
            listOf(FeatureId.NOTIFICATIONS, FeatureId.SCREEN_CONTROL, FeatureId.EMERGENCY),
        ))

        val emptyMatches = FeatureHubCatalog.filter("nonexistent-xyz-feature")
        assertTrue(emptyMatches.isEmpty())
    }

    @Test
    fun quickCommandsIncludeBanglaAndEnglish() {
        assertTrue(FeatureHubCatalog.quickCommands.size >= 4)
        assertTrue(FeatureHubCatalog.quickCommands.any { cmd -> cmd.any { it.code in 0x0980..0x09FF } })
        assertTrue(FeatureHubCatalog.quickCommands.any { cmd -> cmd.contains("focus", ignoreCase = true) })
    }

    @Test
    fun routerBadgeFormatterInfersExpectedTiers() {
        assertEquals(RouterBadge.L0, RouterBadgeFormatter.infer("l0_rule"))
        assertEquals(RouterBadge.SLM, RouterBadgeFormatter.infer("slm_qwen_0.6b"))
        assertEquals(RouterBadge.LOCAL_LLM, RouterBadgeFormatter.infer("local_llm_1.7b"))
        assertEquals(RouterBadge.ONLINE, RouterBadgeFormatter.infer("online_gemini"))
        assertEquals(RouterBadge.MUSE, RouterBadgeFormatter.infer("muse_oversight"))
    }

    @Test
    fun appearanceStateClampsBoundsAndHonorsSystemReducedMotion() {
        val clamped = JarvisAppearanceState(
            accentIntensity = 3.0f,
            glassOpacity = 0.05f,
            motionEnabled = true,
            reducedMotionBySystem = true,
        )
        assertEquals(1.2f, clamped.effectiveGoldAlpha, 0.001f)
        assertEquals(0.28f, clamped.effectiveGlassAlpha, 0.001f)
        assertFalse(clamped.effectiveMotion)

        val normal = JarvisAppearanceState(motionEnabled = true, reducedMotionBySystem = false)
        assertTrue(normal.effectiveMotion)
    }

    @Test
    fun manifestDeclaresExpectedBoundServicesAndReceiversWithoutBroadStorage() {
        val candidates = listOf(
            File("app/src/main/AndroidManifest.xml"),
            File("src/main/AndroidManifest.xml"),
        )
        val manifest = candidates.firstOrNull { it.exists() }
        assertTrue("AndroidManifest.xml must exist", manifest != null)
        val text = manifest!!.readText()
        assertTrue(text.contains(".notify.JarvisNotificationListenerService"))
        assertTrue(text.contains(".screen.JarvisAccessibilityService"))
        assertTrue(text.contains(".emergency.JarvisDeviceAdminReceiver"))
        assertTrue(text.contains(".speech.JarvisBootReceiver"))
        assertTrue(text.contains(".prayer.JarvisAlarmReceiver"))
        assertFalse("Must not request READ_EXTERNAL_STORAGE", text.contains("READ_EXTERNAL_STORAGE"))
        assertFalse("Must not request MANAGE_EXTERNAL_STORAGE", text.contains("MANAGE_EXTERNAL_STORAGE"))
    }

    @Test
    fun hubDefaultStateIncludesHonestLimits() {
        val defaults = JarvisHubState()
        assertFalse(defaults.paper.ocrInstalled)
        assertFalse(defaults.emergency.remoteControlAvailable)
        assertTrue(defaults.emergency.dangerLockedReason?.contains("jogging", ignoreCase = true) == true)
        assertTrue(defaults.settings.honestLimits.size >= 4)
    }
}
