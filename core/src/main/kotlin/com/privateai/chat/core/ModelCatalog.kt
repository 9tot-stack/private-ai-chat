package com.privateai.chat.core

/** The two supported models. Q4_0 is used because llama.cpp repacks it for fast ARM CPU inference. */
enum class ModelSpec(
    val displayName: String,
    val fileName: String,
    val url: String,
    val approxBytes: Long,
    val contextSize: Int,
) {
    QWEN3_1_7B(
        displayName = "Qwen3 1.7B (Standard)",
        fileName = "Qwen_Qwen3-1.7B-Q4_0.gguf",
        url = "https://huggingface.co/bartowski/Qwen_Qwen3-1.7B-GGUF/resolve/main/Qwen_Qwen3-1.7B-Q4_0.gguf",
        approxBytes = 1_230_000_000L,
        contextSize = 4096,
    ),
    QWEN3_0_6B(
        displayName = "Qwen3 0.6B (Small)",
        fileName = "Qwen_Qwen3-0.6B-Q4_0.gguf",
        url = "https://huggingface.co/bartowski/Qwen_Qwen3-0.6B-GGUF/resolve/main/Qwen_Qwen3-0.6B-Q4_0.gguf",
        approxBytes = 470_000_000L,
        contextSize = 4096,
    );

    /** A finished download must be at least this big (guards against an HTML error page saved as a model). */
    val minValidBytes: Long get() = approxBytes * 8 / 10
}

enum class ModelChoice { AUTO, STANDARD, SMALL }

object ModelCatalog {
    /** Phones sold as "6 GB" report a little less than 6 GiB of total RAM to apps. */
    const val STANDARD_MODEL_MIN_RAM_BYTES = 5L * 1024 * 1024 * 1024

    fun pick(totalRamBytes: Long, choice: ModelChoice = ModelChoice.AUTO): ModelSpec = when (choice) {
        ModelChoice.STANDARD -> ModelSpec.QWEN3_1_7B
        ModelChoice.SMALL -> ModelSpec.QWEN3_0_6B
        ModelChoice.AUTO ->
            if (totalRamBytes >= STANDARD_MODEL_MIN_RAM_BYTES) ModelSpec.QWEN3_1_7B else ModelSpec.QWEN3_0_6B
    }
}
