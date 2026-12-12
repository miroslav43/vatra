package ro.vatra.tv

import ro.vatra.core.model.ItemOut
import ro.vatra.core.model.KidPolicy
import ro.vatra.core.model.TargetKind

/**
 * Cine hotărăște dacă un video pornește: ordinea din docs/plans/WP-K0-copii.md, aceeași ca pe server.
 * Fără rețea și fără Android: doar politica primită.
 */
object KidRules {

    private const val OPEN_TIER = 3

    /** Treapta 1 nu are căutare. */
    fun canSearch(policy: KidPolicy): Boolean = policy.tier > 1

    /**
     * 1. DENY pe video → nu. 2. ALLOW pe video → da. 3. DENY pe canal → nu. 4. ALLOW pe canal → da.
     * 5. Canal necunoscut, dar există canale blocate → nu (poate fi unul dintre ele).
     * 6. Altfel: treapta 3 → da, treptele 1–2 → nu. Limita de minute: [limitReached].
     */
    fun videoAllowed(policy: KidPolicy, videoId: String, channelId: String?): Boolean = when {
        videoId in policy.deniedVideos -> false
        policy.videos.any { it.target == videoId } -> true
        channelId != null && channelId in policy.deniedChannels -> false
        channelId != null && policy.channels.any { it.target == channelId } -> true
        channelId == null && policy.deniedChannels.isNotEmpty() -> false
        else -> policy.tier >= OPEN_TIER
    }

    /** Un canal se poate răsfoi când video-urile lui ar porni (regulile 3, 4 și 6). */
    fun channelAllowed(policy: KidPolicy, channelId: String): Boolean = when {
        channelId in policy.deniedChannels -> false
        policy.channels.any { it.target == channelId } -> true
        else -> policy.tier >= OPEN_TIER
    }

    fun allowed(policy: KidPolicy, item: ItemOut): Boolean = when (item.kind) {
        TargetKind.VIDEO -> videoAllowed(policy, item.target, item.channelId)
        TargetKind.CHANNEL -> channelAllowed(policy, item.target)
        TargetKind.SITE -> false   // televizorul nu deschide site-uri
        TargetKind.APP -> false    // aplicațiile sunt doar pe telefon
    }

    /** Peste limită nu pornește nimic, la nicio treaptă. */
    fun limitReached(policy: KidPolicy, usedSeconds: Int): Boolean =
        policy.dailyMinutes?.let { usedSeconds >= it * SECONDS_PER_MINUTE } ?: false

    /** Cu peste un minut sub limită: nu mai e doar rotunjirea minutelor de pe server. */
    fun clearlyUnderLimit(policy: KidPolicy, usedSeconds: Int): Boolean =
        policy.dailyMinutes?.let { usedSeconds < (it - 1) * SECONDS_PER_MINUTE } ?: true

    /** Minutele rămase azi, rotunjite în sus; null fără limită. */
    fun minutesLeft(policy: KidPolicy, usedSeconds: Int): Int? = policy.dailyMinutes?.let {
        val left = (it * SECONDS_PER_MINUTE - usedSeconds).coerceAtLeast(0)
        (left + SECONDS_PER_MINUTE - 1) / SECONDS_PER_MINUTE
    }

    private const val SECONDS_PER_MINUTE = 60
}
