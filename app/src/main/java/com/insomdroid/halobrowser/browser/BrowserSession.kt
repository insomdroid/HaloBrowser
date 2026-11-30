package com.insomdroid.halobrowser.browser

enum class BrowserSessionLifecycle {
    COLD,
    ACTIVE,
    BACKGROUND_WARM,
    SUSPENDED,
    CLOSED
}

data class BrowserSession(
    val id: String,
    var url: String,
    var title: String = "New tab",
    val incognito: Boolean = false,
    var lifecycle: BrowserSessionLifecycle = BrowserSessionLifecycle.COLD
)
