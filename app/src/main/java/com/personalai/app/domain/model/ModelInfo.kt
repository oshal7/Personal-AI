package com.personalai.app.domain.model

enum class ModelKind {
    /** GGUF, run by llama.cpp: chat, and organising recordings. */
    CHAT,

    /** Whisper, run by whisper.cpp: turns speech into text. */
    SPEECH,

    /** The part of a chat model that lets it look at images. Downloaded along with its model. */
    VISION,
}

/** Entry in the small, hardcoded registry of downloadable models. */
data class ModelInfo(
    val id: String,
    val displayName: String,
    val downloadUrl: String,
    val fileName: String,
    val approxSizeBytes: Long,
    val sha256: String,
    val kind: ModelKind = ModelKind.CHAT,
    /** What sets it apart from the others, in one line. */
    val description: String = "",
    val vision: ModelInfo? = null,
) {
    /** Everything to download to use this model fully. */
    val downloads: List<ModelInfo> get() = listOfNotNull(this, vision)
}

object ModelRegistry {
    val gemma4E2b = ModelInfo(
        id = "gemma-4-e2b-it-q4_0",
        displayName = "Gemma 4 E2B",
        description = "Recommended. Quick, understands photos, and good at finding tasks and times.",
        downloadUrl = "https://huggingface.co/ggml-org/gemma-4-E2B-it-GGUF/resolve/main/gemma-4-E2B-it-Q4_0.gguf",
        fileName = "gemma-4-e2b-it-q4_0.gguf",
        approxSizeBytes = 2_841_481_184L,
        sha256 = "8e30dff3ac4c8434c49a7036fa15564bdbb6044e42bf04550bf1a096ad7e6a52",
        vision = ModelInfo(
            id = "gemma-4-e2b-it-vision-q8_0",
            displayName = "Gemma 4 E2B photo support",
            downloadUrl = "https://huggingface.co/ggml-org/gemma-4-E2B-it-GGUF/resolve/main/mmproj-gemma-4-E2B-it-Q8_0.gguf",
            fileName = "gemma-4-e2b-it-vision-q8_0.gguf",
            approxSizeBytes = 557_368_096L,
            sha256 = "042cc2561806cd3b5cb5efb25cab76911e3100c43cc09d854904f921924b1429",
            kind = ModelKind.VISION,
        ),
    )

    val gemma4E4b = ModelInfo(
        id = "gemma-4-e4b-it-q4_0",
        displayName = "Gemma 4 E4B",
        description = "More careful, about half as fast. Understands photos. Needs 12 GB of memory.",
        downloadUrl = "https://huggingface.co/ggml-org/gemma-4-E4B-it-GGUF/resolve/main/gemma-4-E4B-it-Q4_0.gguf",
        fileName = "gemma-4-e4b-it-q4_0.gguf",
        approxSizeBytes = 4_590_807_392L,
        sha256 = "a555b900214b477d8880e7832e0b8925e139b0159640036b09fe472b6f2097f2",
        vision = ModelInfo(
            id = "gemma-4-e4b-it-vision-q8_0",
            displayName = "Gemma 4 E4B photo support",
            downloadUrl = "https://huggingface.co/ggml-org/gemma-4-E4B-it-GGUF/resolve/main/mmproj-gemma-4-E4B-it-Q8_0.gguf",
            fileName = "gemma-4-e4b-it-vision-q8_0.gguf",
            approxSizeBytes = 559_874_848L,
            sha256 = "9257f21a0f5358204b4a612cff83fad2e56412f4f607f0049331ce60c0cf9d34",
            kind = ModelKind.VISION,
        ),
    )

    val default = gemma4E2b

    /** What the app used before Gemma 4. Stays in use on phones that already have it. */
    val llama3b = ModelInfo(
        id = "llama-3.2-3b-instruct-q4_k_m",
        displayName = "Llama 3.2 3B Instruct (Q4_K_M)",
        downloadUrl = "https://huggingface.co/bartowski/Llama-3.2-3B-Instruct-GGUF/resolve/main/Llama-3.2-3B-Instruct-Q4_K_M.gguf",
        fileName = "llama-3.2-3b-instruct-q4_k_m.gguf",
        approxSizeBytes = 2_019_377_696L,
        sha256 = "6c1a2b41161032677be168d354123594c0e6e67d2b9227c84f296ad037c728ff",
    )

    val llama1b = ModelInfo(
        id = "llama-3.2-1b-instruct-q4_k_m",
        displayName = "Llama 3.2 1B Instruct (Q4_K_M) — smallest, fastest",
        downloadUrl = "https://huggingface.co/bartowski/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q4_K_M.gguf",
        fileName = "llama-3.2-1b-instruct-q4_k_m.gguf",
        approxSizeBytes = 807_694_464L,
        sha256 = "6f85a640a97cf2bf5b8e764087b1e83da0fdb51d7c9fab7d0fece9385611df83",
    )

    val qwen3b = ModelInfo(
        id = "qwen2.5-3b-instruct-q4_k_m",
        displayName = "Qwen2.5 3B Instruct (Q4_K_M)",
        downloadUrl = "https://huggingface.co/bartowski/Qwen2.5-3B-Instruct-GGUF/resolve/main/Qwen2.5-3B-Instruct-Q4_K_M.gguf",
        fileName = "qwen2.5-3b-instruct-q4_k_m.gguf",
        approxSizeBytes = 1_929_903_264L,
        sha256 = "9c9f56a391a3abbd5b89d0245bf6106081bcc3173119d4229235dd9d23253f94",
    )

    val phi35mini = ModelInfo(
        id = "phi-3.5-mini-instruct-q4_k_m",
        displayName = "Phi-3.5 Mini Instruct (Q4_K_M)",
        downloadUrl = "https://huggingface.co/bartowski/Phi-3.5-mini-instruct-GGUF/resolve/main/Phi-3.5-mini-instruct-Q4_K_M.gguf",
        fileName = "phi-3.5-mini-instruct-q4_k_m.gguf",
        approxSizeBytes = 2_393_232_672L,
        sha256 = "e4165e3a71af97f1b4820da61079826d8752a2088e313af0c7d346796c38eff5",
    )

    val gemma2b = ModelInfo(
        id = "gemma-2-2b-it-q4_k_m",
        displayName = "Gemma 2 2B IT (Q4_K_M)",
        downloadUrl = "https://huggingface.co/bartowski/gemma-2-2b-it-GGUF/resolve/main/gemma-2-2b-it-Q4_K_M.gguf",
        fileName = "gemma-2-2b-it-q4_k_m.gguf",
        approxSizeBytes = 1_708_582_752L,
        sha256 = "e0aee85060f168f0f2d8473d7ea41ce2f3230c1bc1374847505ea599288a7787",
    )

    val gemma3 = ModelInfo(
        id = "gemma-3-4b-it-q4_k_m",
        displayName = "Gemma 3 4B IT (Q4_K_M)",
        downloadUrl = "https://huggingface.co/bartowski/google_gemma-3-4b-it-GGUF/resolve/main/google_gemma-3-4b-it-Q4_K_M.gguf",
        fileName = "google_gemma-3-4b-it-q4_k_m.gguf",
        approxSizeBytes = 2_489_758_112L,
        sha256 = "4996030242583a40aa151ff93f49ed787ac8c25e4120c3ae4588b2e2a7d1ae94",
    )

    val whisperTurbo = ModelInfo(
        id = "whisper-large-v3-turbo-q5_0",
        displayName = "Whisper Large v3 Turbo",
        description = "Recommended. Most accurate, in every language on the list.",
        downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-large-v3-turbo-q5_0.bin",
        fileName = "ggml-large-v3-turbo-q5_0.bin",
        approxSizeBytes = 574_041_195L,
        sha256 = "394221709cd5ad1f40c46e6031ca61bce88931e6e088c188294c6d5a55ffa7e2",
        kind = ModelKind.SPEECH,
    )

    val whisperSmall = ModelInfo(
        id = "whisper-small-q5_1",
        displayName = "Whisper Small",
        description = "Faster and smaller, with many more mistakes outside English.",
        downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-small-q5_1.bin",
        fileName = "ggml-small-q5_1.bin",
        approxSizeBytes = 190_085_487L,
        sha256 = "ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb",
        kind = ModelKind.SPEECH,
    )

    val defaultSpeech = whisperTurbo

    val all = listOf(gemma4E2b, gemma4E4b, gemma3, llama3b, llama1b, qwen3b, phi35mini, gemma2b, whisperTurbo, whisperSmall)

    /** The ones worth downloading today. The rest are kept for phones that already have them. */
    val offered = listOf(gemma4E2b, gemma4E4b, whisperTurbo, whisperSmall)

    fun byId(id: String): ModelInfo = all.flatMap { it.downloads }.firstOrNull { it.id == id } ?: default
}
