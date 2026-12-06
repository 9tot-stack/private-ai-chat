package com.privateai.chat.llm

import com.privateai.chat.core.LlmEngine
import com.privateai.chat.core.ModelSpec
import com.privateai.chat.core.PromptMessage
import com.privateai.chat.core.QwenFormat
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.util.concurrent.Executors

/**
 * Kotlin wrapper around llama.cpp (see app/src/main/cpp/llama_jni.cpp).
 * All native calls run on one dedicated thread; [stop] may be called from any thread.
 */
class LlamaCpp : LlmEngine, Closeable {

    /** Called from native code with complete UTF-8 text pieces. Return false to stop. */
    interface PieceCallback {
        fun onPiece(bytes: ByteArray): Boolean
    }

    private val dispatcher = Executors.newSingleThreadExecutor { r ->
        Thread(r, "llama").apply { priority = Thread.MAX_PRIORITY }
    }.asCoroutineDispatcher()

    @Volatile
    private var handle = 0L

    @Volatile
    var contextSize = 4096
        private set

    override val isReady: Boolean get() = handle != 0L

    @Volatile
    private var spec: ModelSpec? = null

    suspend fun load(path: String, model: ModelSpec, nThreads: Int = defaultThreads()): Boolean = withContext(dispatcher) {
        freeLocked()
        val h = nativeLoad(path, model.contextSize, nThreads)
        if (h != 0L) nativeSetSampling(h, model.topK, model.topP, model.presencePenalty)
        spec = model
        contextSize = model.contextSize
        handle = h
        h != 0L
    }

    /** Uses the chat template stored in the model file (Qwen, Gemma, ...). Falls back to Qwen's format. */
    override fun formatPrompt(messages: List<PromptMessage>): String {
        val h = handle
        if (h != 0L) {
            val roles = Array(messages.size) { messages[it].role.toByteArray(Charsets.UTF_8) }
            val texts = Array(messages.size) { messages[it].content.toByteArray(Charsets.UTF_8) }
            nativeFormat(h, roles, texts)?.let { return String(it, Charsets.UTF_8) }
        }
        return QwenFormat.fromMessages(messages)
    }

    override suspend fun generate(
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        onPiece: (String) -> Boolean,
    ): String = withContext(dispatcher) {
        val h = handle
        check(h != 0L) { "model not loaded" }
        val out = StringBuilder()
        val sink = onPiece
        val callback = object : PieceCallback {
            override fun onPiece(bytes: ByteArray): Boolean {
                val piece = String(bytes, Charsets.UTF_8)
                out.append(piece)
                return sink(piece)
            }
        }
        // 0 means "greedy" (used for short checks); otherwise use the model's recommended temperature.
        val temp = if (temperature <= 0f) 0f else (spec?.temperature ?: temperature)
        val n = nativeGenerate(h, prompt.toByteArray(Charsets.UTF_8), maxTokens, temp, callback)
        if (n < 0) throw IllegalStateException("generation failed ($n)")
        out.toString()
    }

    override fun stop() {
        val h = handle
        if (h != 0L) nativeStop(h)
    }

    suspend fun unload() = withContext(dispatcher) { freeLocked() }

    private fun freeLocked() {
        val h = handle
        handle = 0L
        if (h != 0L) nativeFree(h)
    }

    override fun close() {
        stop()
        dispatcher.executor.execute { freeLocked() }
        dispatcher.close()
    }

    companion object {
        init {
            System.loadLibrary("privateaichat")
            nativeInit()
        }

        /** Phones usually have 4 fast cores; using more threads than that slows things down. */
        fun defaultThreads(): Int = Runtime.getRuntime().availableProcessors().let { if (it >= 8) 4 else (it - 1).coerceIn(1, 4) }

        @JvmStatic private external fun nativeInit()
        @JvmStatic private external fun nativeLoad(path: String, nCtx: Int, nThreads: Int): Long
        @JvmStatic private external fun nativeGenerate(handle: Long, prompt: ByteArray, maxTokens: Int, temperature: Float, callback: PieceCallback): Int
        @JvmStatic private external fun nativeStop(handle: Long)
        @JvmStatic private external fun nativeSetSampling(handle: Long, topK: Int, topP: Float, presencePenalty: Float)
        @JvmStatic private external fun nativeFormat(handle: Long, roles: Array<ByteArray>, texts: Array<ByteArray>): ByteArray?
        @JvmStatic private external fun nativeFree(handle: Long)
    }
}
