package com.hadi.jarvis.companion.phone

import java.util.Locale

/**
 * Pure launcher-label alias resolver. Matches visible MAIN/LAUNCHER apps
 * without hardcoding package names. Multiple distinct packages matching one key
 * always produce [AppResolutionResult.Ambiguous].
 */
object LauncherAppMatcher {

    val ALIASES_BY_KEY: Map<String, Set<String>> = mapOf(
        "facebook" to setOf("facebook", "ফেসবুক"),
        "whatsapp" to setOf("whatsapp", "হোয়াটসঅ্যাপ", "হোয়াটস অ্যাপ"),
        "messenger" to setOf("messenger", "মেসেঞ্জার"),
        "youtube" to setOf("youtube", "ইউটিউব"),
        "camera" to setOf("camera", "ক্যামেরা"),
        "gallery" to setOf("gallery", "photos", "গ্যালারি", "ফটোস"),
    )

    fun resolve(
        appKey: String,
        candidates: List<LauncherAppCandidate>,
    ): AppResolutionResult {
        val normalizedKey = appKey.trim().lowercase(Locale.ROOT)
        val aliases = ALIASES_BY_KEY[normalizedKey] ?: return AppResolutionResult.NotFound(appKey)

        val matchedByPackage = linkedMapOf<String, LauncherAppCandidate>()
        for (candidate in candidates) {
            val normalizedLabel = candidate.label.trim().lowercase(Locale.ROOT)
            if (normalizedLabel in aliases && candidate.packageName.isNotBlank()) {
                matchedByPackage.putIfAbsent(candidate.packageName, candidate)
            }
        }

        val distinctMatches = matchedByPackage.values.toList()
        return when (distinctMatches.size) {
            0 -> AppResolutionResult.NotFound(appKey)
            1 -> AppResolutionResult.SingleMatch(distinctMatches.first())
            else -> AppResolutionResult.Ambiguous(
                appKey = appKey,
                matchingLabels = distinctMatches.map { it.label.trim() },
            )
        }
    }
}
