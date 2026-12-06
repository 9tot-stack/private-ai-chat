package com.privateai.chat.core

enum class SearchPermission { ALWAYS_ASK, AUTO_SEARCH, NEVER_SEARCH }

enum class LocationPermission { NEVER, ASK_EVERY_TIME, WHILE_USING_APP }

/** Where web searches go. */
enum class SearchSource { BROWSER, BRAVE_API }

/** Search engine used by "Open in browser". Only the question is put in the link. */
enum class BrowserEngine(val displayName: String, val baseUrl: String) {
    GOOGLE("Google", "https://www.google.com/search?q="),
    BING("Bing", "https://www.bing.com/search?q="),
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q="),
    YAHOO("Yahoo", "https://search.yahoo.com/search?p="),
}

data class AppSettings(
    val searchPermission: SearchPermission = SearchPermission.ALWAYS_ASK,
    val locationPermission: LocationPermission = LocationPermission.NEVER,
    val searchSource: SearchSource = SearchSource.BROWSER,
    val braveApiKey: String = "",
    val browserEngine: BrowserEngine = BrowserEngine.GOOGLE,
    /** Answer "who is / what is" questions in the app from Wikipedia (free) before falling back. */
    val useWikipedia: Boolean = true,
    val modelChoice: ModelChoice = ModelChoice.AUTO,
)
