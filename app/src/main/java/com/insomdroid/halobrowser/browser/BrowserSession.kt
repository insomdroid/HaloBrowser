package com.insomdroid.halobrowser.browser

data class BrowserSession(
    val id: String,
    var url: String,
    var title: String = "New tab",
    val incognito: Boolean = false
)
