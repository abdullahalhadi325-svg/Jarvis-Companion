package com.hadi.jarvis.companion.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherAppMatcherTest {

    private val standardCandidates = listOf(
        LauncherAppCandidate("com.facebook.katana", "com.facebook.katana.LoginActivity", "Facebook"),
        LauncherAppCandidate("com.whatsapp", "com.whatsapp.Main", "WhatsApp"),
        LauncherAppCandidate("com.facebook.orca", "com.facebook.orca.StartScreenActivity", "Messenger"),
        LauncherAppCandidate("com.google.android.youtube", "com.google.android.youtube.HomeActivity", "YouTube"),
        LauncherAppCandidate("com.android.camera", "com.android.camera.CameraActivity", "Camera"),
        LauncherAppCandidate("com.android.gallery3d", "com.android.gallery3d.GalleryActivity", "Gallery"),
    )

    @Test
    fun `all six frozen keys resolve to matching single launcher candidate`() {
        val expectedPackages = mapOf(
            "facebook" to "com.facebook.katana",
            "whatsapp" to "com.whatsapp",
            "messenger" to "com.facebook.orca",
            "youtube" to "com.google.android.youtube",
            "camera" to "com.android.camera",
            "gallery" to "com.android.gallery3d",
        )
        for ((key, pkg) in expectedPackages) {
            val result = LauncherAppMatcher.resolve(key, standardCandidates)
            assertTrue("Expected SingleMatch for $key but got $result", result is AppResolutionResult.SingleMatch)
            assertEquals(pkg, (result as AppResolutionResult.SingleMatch).app.packageName)
        }
    }

    @Test
    fun `gallery key matches Photos alias`() {
        val candidates = listOf(
            LauncherAppCandidate("com.google.android.apps.photos", "Main", "Photos"),
        )
        val result = LauncherAppMatcher.resolve("gallery", candidates)
        assertTrue(result is AppResolutionResult.SingleMatch)
        assertEquals("com.google.android.apps.photos", (result as AppResolutionResult.SingleMatch).app.packageName)
    }

    @Test
    fun `matching is case-insensitive and trimmed`() {
        val candidates = listOf(
            LauncherAppCandidate("com.google.android.youtube", "Home", "  yOuTuBe  "),
        )
        val result = LauncherAppMatcher.resolve("  YouTube ", candidates)
        assertTrue(result is AppResolutionResult.SingleMatch)
        assertEquals("com.google.android.youtube", (result as AppResolutionResult.SingleMatch).app.packageName)
    }

    @Test
    fun `bengali script aliases are pinned for all six keys`() {
        val bengaliCandidates = listOf(
            LauncherAppCandidate("pkg.fb", "A", "ফেসবুক"),
            LauncherAppCandidate("pkg.wa", "A", "হোয়াটসঅ্যাপ"),
            LauncherAppCandidate("pkg.msg", "A", "মেসেঞ্জার"),
            LauncherAppCandidate("pkg.yt", "A", "ইউটিউব"),
            LauncherAppCandidate("pkg.cam", "A", "ক্যামেরা"),
            LauncherAppCandidate("pkg.gal", "A", "গ্যালারি"),
        )
        assertEquals("pkg.fb", (LauncherAppMatcher.resolve("facebook", bengaliCandidates) as AppResolutionResult.SingleMatch).app.packageName)
        assertEquals("pkg.wa", (LauncherAppMatcher.resolve("whatsapp", bengaliCandidates) as AppResolutionResult.SingleMatch).app.packageName)
        assertEquals("pkg.msg", (LauncherAppMatcher.resolve("messenger", bengaliCandidates) as AppResolutionResult.SingleMatch).app.packageName)
        assertEquals("pkg.yt", (LauncherAppMatcher.resolve("youtube", bengaliCandidates) as AppResolutionResult.SingleMatch).app.packageName)
        assertEquals("pkg.cam", (LauncherAppMatcher.resolve("camera", bengaliCandidates) as AppResolutionResult.SingleMatch).app.packageName)
        assertEquals("pkg.gal", (LauncherAppMatcher.resolve("gallery", bengaliCandidates) as AppResolutionResult.SingleMatch).app.packageName)

        val photosBn = listOf(LauncherAppCandidate("pkg.photos", "A", "ফটোস"))
        assertEquals("pkg.photos", (LauncherAppMatcher.resolve("gallery", photosBn) as AppResolutionResult.SingleMatch).app.packageName)
    }

    @Test
    fun `zero match returns NotFound`() {
        val result = LauncherAppMatcher.resolve("facebook", emptyList())
        assertTrue(result is AppResolutionResult.NotFound)
        assertEquals("facebook", (result as AppResolutionResult.NotFound).appKey)
    }

    @Test
    fun `unknown app key returns NotFound even when candidates exist`() {
        val result = LauncherAppMatcher.resolve("chrome", standardCandidates)
        assertTrue(result is AppResolutionResult.NotFound)
    }

    @Test
    fun `multiple distinct packages matching one key returns Ambiguous`() {
        val candidates = listOf(
            LauncherAppCandidate("com.android.gallery3d", "Main", "Gallery"),
            LauncherAppCandidate("com.google.android.apps.photos", "Main", "Photos"),
        )
        val result = LauncherAppMatcher.resolve("gallery", candidates)
        assertTrue(result is AppResolutionResult.Ambiguous)
        val ambiguous = result as AppResolutionResult.Ambiguous
        assertEquals(2, ambiguous.matchingLabels.size)
    }

    @Test
    fun `same package with multiple launcher activities deduplicates to SingleMatch`() {
        val candidates = listOf(
            LauncherAppCandidate("com.android.camera", "MainActivity", "Camera"),
            LauncherAppCandidate("com.android.camera", "VideoActivity", "Camera"),
        )
        val result = LauncherAppMatcher.resolve("camera", candidates)
        assertTrue(result is AppResolutionResult.SingleMatch)
        assertEquals("com.android.camera", (result as AppResolutionResult.SingleMatch).app.packageName)
    }
}
