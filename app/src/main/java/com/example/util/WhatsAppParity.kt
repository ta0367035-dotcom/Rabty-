package com.example.util
/** WhatsApp-parity helpers (honest: only what code really does). */
object WhatsAppParity {
    // WhatsApp status: photo/text ~5s, video up to 60s; status itself expires in 24h.
    fun statusViewerMillis(isVideo: Boolean, videoSeconds: Int = 0): Long =
        if (isVideo) (videoSeconds.coerceIn(1, 60) * 1000L) else 5_000L
    val wallpaperNames = listOf("Default", "Green", "Sand", "Sky", "Rose", "Dark")
    // Broadcast: one message sent individually to each selected chat (like WhatsApp broadcast list).
    fun broadcastTargets(selectedChatIds: List<String>): List<String> = selectedChatIds.distinct()
    fun viewOnceVisible(isViewOnce: Boolean, opened: Boolean): Boolean = !isViewOnce || !opened
}
