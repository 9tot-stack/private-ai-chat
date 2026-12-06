package com.privateai.chat.core

/** Fake model: answers by looking at the prompt. Records every prompt it was given. */
class FakeLlm(
    var checkAnswer: String = "NO",
    var answer: (String) -> String = { "Here is an answer." },
) : LlmEngine {
    override var isReady = true
    val prompts = mutableListOf<String>()
    val mainPrompts get() = prompts.filterNot { it.contains(Prompt.CHECK_SYSTEM) }

    override suspend fun generate(prompt: String, maxTokens: Int, temperature: Float, onPiece: (String) -> Boolean): String {
        prompts += prompt
        val out = if (prompt.contains(Prompt.CHECK_SYSTEM)) checkAnswer else answer(prompt)
        // Stream in small pieces like the real model.
        val sb = StringBuilder()
        for (chunk in out.chunked(3)) {
            sb.append(chunk)
            if (!onPiece(chunk)) break
        }
        return sb.toString()
    }

    override fun stop() {}
}

class FakeHttp(var response: Pair<Int, String> = 200 to BRAVE_JSON) : HttpGet {
    val calls = mutableListOf<Pair<String, Map<String, String>>>()
    override fun get(url: String, headers: Map<String, String>): Pair<Int, String> {
        calls += url to headers
        return response
    }

    companion object {
        const val BRAVE_JSON = """{"web":{"results":[
            {"title":"Bitcoin price","url":"https://example.com/btc","description":"BTC is <strong>trading</strong> at a price."},
            {"title":"Second","url":"https://example.org/2","description":"More info."}]}}"""
    }
}

class MutableClock(var time: Long = 1_700_000_000_000L) : Clock { override fun now() = time }
