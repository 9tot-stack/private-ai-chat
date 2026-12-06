package com.privateai.chat.core

/**
 * Supported models. All run with llama.cpp on the phone's CPU. The prompt format comes from the chat
 * template inside each model file, so Qwen and Gemma both get their correct format.
 */
enum class ModelSpec(
    val displayName: String,
    val fileName: String,
    val url: String,
    val approxBytes: Long,
    val contextSize: Int,
    /** Recommended sampling for chat with thinking off. */
    val temperature: Float,
    val topK: Int,
    val topP: Float,
    val presencePenalty: Float,
    val license: String,
) {
    /** Google Gemma 4 E2B: built for phones. Default for 6 GB RAM and up. */
    GEMMA4_E2B(
        displayName = "Gemma 4 E2B",
        fileName = "gemma-4-E2B-it-qat-UD-Q4_K_XL.gguf",
        url = "https://huggingface.co/unsloth/gemma-4-e2b-it-qat-GGUF/resolve/main/gemma-4-E2B-it-qat-UD-Q4_K_XL.gguf",
        approxBytes = 2_620_000_000L,
        contextSize = 4096,
        temperature = 1.0f, topK = 64, topP = 0.95f, presencePenalty = 0.0f,
        license = "Apache 2.0",
    ),

    /** Google Gemma 4 E4B: smarter, bigger. Optional "Smart" choice for phones with 8 GB RAM or more. */
    GEMMA4_E4B(
        displayName = "Gemma 4 E4B (Smart)",
        fileName = "gemma-4-E4B-it-qat-UD-Q4_K_XL.gguf",
        url = "https://huggingface.co/unsloth/gemma-4-e4b-it-qat-GGUF/resolve/main/gemma-4-E4B-it-qat-UD-Q4_K_XL.gguf",
        approxBytes = 4_220_000_000L,
        contextSize = 4096,
        temperature = 1.0f, topK = 64, topP = 0.95f, presencePenalty = 0.0f,
        license = "Apache 2.0",
    ),

    QWEN3_1_7B(
        displayName = "Qwen3 1.7B",
        fileName = "Qwen_Qwen3-1.7B-Q4_0.gguf",
        url = "https://huggingface.co/bartowski/Qwen_Qwen3-1.7B-GGUF/resolve/main/Qwen_Qwen3-1.7B-Q4_0.gguf",
        approxBytes = 1_230_000_000L,
        contextSize = 4096,
        temperature = 0.7f, topK = 20, topP = 0.8f, presencePenalty = 1.5f,
        license = "Apache 2.0",
    ),

    /** Fallback for phones with less than 6 GB RAM. */
    QWEN3_0_6B(
        displayName = "Qwen3 0.6B (Small)",
        fileName = "Qwen_Qwen3-0.6B-Q4_0.gguf",
        url = "https://huggingface.co/bartowski/Qwen_Qwen3-0.6B-GGUF/resolve/main/Qwen_Qwen3-0.6B-Q4_0.gguf",
        approxBytes = 470_000_000L,
        contextSize = 4096,
        temperature = 0.7f, topK = 20, topP = 0.8f, presencePenalty = 1.5f,
        license = "Apache 2.0",
    );

    /** A finished download must be at least this big (guards against an HTML error page saved as a model). */
    val minValidBytes: Long get() = approxBytes * 8 / 10

    /** RAM this model needs to run comfortably. */
    val recommendedRamBytes: Long get() = when (this) {
        GEMMA4_E4B -> 7L * GIB
        GEMMA4_E2B -> ModelCatalog.STANDARD_MODEL_MIN_RAM_BYTES
        QWEN3_1_7B -> 3L * GIB
        QWEN3_0_6B -> 0L
    }
}

private const val GIB = 1024L * 1024 * 1024

enum class ModelChoice(val spec: ModelSpec?) {
    AUTO(null),
    GEMMA4_E2B(ModelSpec.GEMMA4_E2B),
    GEMMA4_E4B(ModelSpec.GEMMA4_E4B),
    QWEN3_1_7B(ModelSpec.QWEN3_1_7B),
    QWEN3_0_6B(ModelSpec.QWEN3_0_6B),
}

object ModelCatalog {
    /** Phones sold as "6 GB" report a little less than 6 GiB of total RAM to apps. */
    const val STANDARD_MODEL_MIN_RAM_BYTES = 5L * GIB

    /** Automatic choice: Gemma 4 E2B on 6 GB phones and up, Qwen3 0.6B below. The Smart model is never automatic. */
    fun pick(totalRamBytes: Long, choice: ModelChoice = ModelChoice.AUTO): ModelSpec =
        choice.spec ?: if (totalRamBytes >= STANDARD_MODEL_MIN_RAM_BYTES) ModelSpec.GEMMA4_E2B else ModelSpec.QWEN3_0_6B
}
