package com.privateai.chat.core

/**
 * Every user-visible sentence the chat logic produces. English only.
 * The UI strings live in app/src/main/res/values/strings.xml.
 */
object Texts {
    /** What the app calls web search in the UI. Change in one place if the brand changes. */
    const val SEARCH_TARGET = "the web"

    const val GATE_UNKNOWN = "I don't know. My data is old. Do you want me to search $SEARCH_TARGET?"
    const val MODEL_UNKNOWN = "I don't know. Do you want me to search $SEARCH_TARGET?"
    const val OFFLINE_UNKNOWN = "I don't know, and I am set to stay offline."
    const val SEARCH_DECLINED = "OK, I will not search. I don't know the answer to that."
    const val LOCATION_UNKNOWN =
        "I don't know your location. Location is set to Never in Settings, so I can't find places near you."
    const val SHARE_LOCATION = "Share location for this search?"
    const val SEARCH_FAILED = "The search failed. Please check your internet connection and try again."
    const val SEARCH_NO_RESULTS = "I searched but found no results."
    const val OPENED_IN_BROWSER = "I opened this search in your browser."
    const val MODEL_NOT_READY = "The AI model is not ready yet. Please wait until it has finished loading."
    const val GENERATION_FAILED = "Something went wrong while writing the answer. Please try again."
    const val REMEMBER_THIS = "Remember this?"
    const val REMEMBERED = "Saved to memory."
    const val NOT_REMEMBERED = "Not saved."
    const val STOPPED = "(Stopped)"
}
