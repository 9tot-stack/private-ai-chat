package com.privateai.chat.core

enum class SearchPermission { ALWAYS_ASK, AUTO_SEARCH, NEVER_SEARCH }

enum class LocationPermission { NEVER, ASK_EVERY_TIME, WHILE_USING_APP }

/** Where web searches go. */
enum class SearchSource { BROWSER, BRAVE_API }

data class AppSettings(
    val searchPermission: SearchPermission = SearchPermission.ALWAYS_ASK,
    val locationPermission: LocationPermission = LocationPermission.NEVER,
    val searchSource: SearchSource = SearchSource.BROWSER,
    val braveApiKey: String = "",
    val modelChoice: ModelChoice = ModelChoice.AUTO,
)
