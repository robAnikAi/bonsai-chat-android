package com.robanik.bonsaichat.data

/**
 * Каталог моделей Ternary Bonsai 2.5 / Bonsai 2 с Hugging Face (PrismML).
 * Все файлы — GGUF; PTQ1_0 и PQ2_0 требуют движок PrismML (он в APK), Q2_0 работает и там.
 */
data class ModelInfo(
    val id: String,
    val name: String,
    val params: String,
    val quant: String,
    val sizeLabel: String,
    val sizeBytes: Long,
    val repo: String,
    val fileName: String,
    val hasMtp: Boolean,
    val recommended: Boolean = false,
    val note: String = "",
) {
    val url: String get() = "https://huggingface.co/$repo/resolve/main/$fileName"
    val sizeGb: Double get() = sizeBytes / 1_000_000_000.0
}

object ModelCatalog {
    private const val REPO_27B = "prism-ml/Ternary-Bonsai-2.5-27B-GGUF"
    private const val REPO_9B = "prism-ml/Ternary-Bonsai-2-9B-gguf"
    private const val REPO_4B = "prism-ml/Ternary-Bonsai-2-4B-gguf"
    private const val REPO_2B = "prism-ml/Ternary-Bonsai-2-2B-gguf"

    private fun id(repo: String, fileName: String) = fileName.removeSuffix(".gguf")

    val all: List<ModelInfo> = listOf(
        // ---- 27B (Bonsai 2.5) ----
        ModelInfo(
            id = id(REPO_27B, "Ternary-Bonsai-2.5-27B-PTQ1_0-mtp.gguf"),
            name = "Bonsai 2.5 27B · PTQ1_0 + MTP",
            params = "27B", quant = "PTQ1_0", sizeLabel = "6.23 ГБ", sizeBytes = 6_230_000_000,
            repo = REPO_27B, fileName = "Ternary-Bonsai-2.5-27B-PTQ1_0-mtp.gguf", hasMtp = true,
            recommended = true, note = "Лучший выбор для 8 ГБ: самая маленькая упаковка + встроенный MTP draft head"
        ),
        ModelInfo(
            id = id(REPO_27B, "Ternary-Bonsai-2.5-27B-PTQ1_0.gguf"),
            name = "Bonsai 2.5 27B · PTQ1_0",
            params = "27B", quant = "PTQ1_0", sizeLabel = "5.99 ГБ", sizeBytes = 5_990_000_000,
            repo = REPO_27B, fileName = "Ternary-Bonsai-2.5-27B-PTQ1_0.gguf", hasMtp = false,
            note = "Самая маленькая упаковка 27B, без MTP"
        ),
        ModelInfo(
            id = id(REPO_27B, "Ternary-Bonsai-2.5-27B-PQ2_0-mtp.gguf"),
            name = "Bonsai 2.5 27B · PQ2_0 + MTP",
            params = "27B", quant = "PQ2_0", sizeLabel = "7.49 ГБ", sizeBytes = 7_490_000_000,
            repo = REPO_27B, fileName = "Ternary-Bonsai-2.5-27B-PQ2_0-mtp.gguf", hasMtp = true,
            note = "На 8 ГБ ОЗУ скорее всего не поместится"
        ),
        ModelInfo(
            id = id(REPO_27B, "Ternary-Bonsai-2.5-27B-PQ2_0.gguf"),
            name = "Bonsai 2.5 27B · PQ2_0",
            params = "27B", quant = "PQ2_0", sizeLabel = "7.25 ГБ", sizeBytes = 7_250_000_000,
            repo = REPO_27B, fileName = "Ternary-Bonsai-2.5-27B-PQ2_0.gguf", hasMtp = false,
            note = "На 8 ГБ ОЗУ скорее всего не поместится"
        ),
        ModelInfo(
            id = id(REPO_27B, "Ternary-Bonsai-2.5-27B-Q2_0-mtp.gguf"),
            name = "Bonsai 2.5 27B · Q2_0 + MTP",
            params = "27B", quant = "Q2_0", sizeLabel = "7.91 ГБ", sizeBytes = 7_910_000_000,
            repo = REPO_27B, fileName = "Ternary-Bonsai-2.5-27B-Q2_0-mtp.gguf", hasMtp = true,
            note = "На 8 ГБ ОЗУ не поместится"
        ),
        ModelInfo(
            id = id(REPO_27B, "Ternary-Bonsai-2.5-27B-Q2_0.gguf"),
            name = "Bonsai 2.5 27B · Q2_0",
            params = "27B", quant = "Q2_0", sizeLabel = "7.67 ГБ", sizeBytes = 7_670_000_000,
            repo = REPO_27B, fileName = "Ternary-Bonsai-2.5-27B-Q2_0.gguf", hasMtp = false,
            note = "На 8 ГБ ОЗУ не поместится"
        ),
        // ---- 9B ----
        ModelInfo(
            id = id(REPO_9B, "Ternary-Bonsai-2-9B-PTQ1_0.gguf"),
            name = "Bonsai 2 9B · PTQ1_0",
            params = "9B", quant = "PTQ1_0", sizeLabel = "2.00 ГБ", sizeBytes = 2_000_000_000,
            repo = REPO_9B, fileName = "Ternary-Bonsai-2-9B-PTQ1_0.gguf", hasMtp = false,
            note = "Самая маленькая упаковка 9B"
        ),
        ModelInfo(
            id = id(REPO_9B, "Ternary-Bonsai-2-9B-PQ2_0-MTP-Q8_0.gguf"),
            name = "Bonsai 2 9B · PQ2_0 + MTP",
            params = "9B", quant = "PQ2_0", sizeLabel = "2.68 ГБ", sizeBytes = 2_680_000_000,
            repo = REPO_9B, fileName = "Ternary-Bonsai-2-9B-PQ2_0-MTP-Q8_0.gguf", hasMtp = true,
            note = "Встроенный MTP draft head"
        ),
        ModelInfo(
            id = id(REPO_9B, "Ternary-Bonsai-2-9B-PQ2_0.gguf"),
            name = "Bonsai 2 9B · PQ2_0",
            params = "9B", quant = "PQ2_0", sizeLabel = "2.42 ГБ", sizeBytes = 2_420_000_000,
            repo = REPO_9B, fileName = "Ternary-Bonsai-2-9B-PQ2_0.gguf", hasMtp = false,
            recommended = true, note = "Быстрее PTQ1_0 (замеры на ПК), комфортно идёт на 8 ГБ"
        ),
        ModelInfo(
            id = id(REPO_9B, "Ternary-Bonsai-2-9B-Q2_0.gguf"),
            name = "Bonsai 2 9B · Q2_0",
            params = "9B", quant = "Q2_0", sizeLabel = "2.56 ГБ", sizeBytes = 2_560_000_000,
            repo = REPO_9B, fileName = "Ternary-Bonsai-2-9B-Q2_0.gguf", hasMtp = false
        ),
        // ---- 4B ----
        ModelInfo(
            id = id(REPO_4B, "Ternary-Bonsai-2-4B-PTQ1_0.gguf"),
            name = "Bonsai 2 4B · PTQ1_0",
            params = "4B", quant = "PTQ1_0", sizeLabel = "0.95 ГБ", sizeBytes = 950_000_000,
            repo = REPO_4B, fileName = "Ternary-Bonsai-2-4B-PTQ1_0.gguf", hasMtp = false,
            note = "Самая маленькая упаковка 4B"
        ),
        ModelInfo(
            id = id(REPO_4B, "Ternary-Bonsai-2-4B-PQ2_0-MTP-Q8_0.gguf"),
            name = "Bonsai 2 4B · PQ2_0 + MTP",
            params = "4B", quant = "PQ2_0", sizeLabel = "1.27 ГБ", sizeBytes = 1_270_000_000,
            repo = REPO_4B, fileName = "Ternary-Bonsai-2-4B-PQ2_0-MTP-Q8_0.gguf", hasMtp = true,
            recommended = true, note = "Самая быстрая на Snapdragon 695: PQ2_0 + MTP (+28% в замере на ПК)"
        ),
        ModelInfo(
            id = id(REPO_4B, "Ternary-Bonsai-2-4B-PQ2_0.gguf"),
            name = "Bonsai 2 4B · PQ2_0",
            params = "4B", quant = "PQ2_0", sizeLabel = "1.15 ГБ", sizeBytes = 1_150_000_000,
            repo = REPO_4B, fileName = "Ternary-Bonsai-2-4B-PQ2_0.gguf", hasMtp = false
        ),
        ModelInfo(
            id = id(REPO_4B, "Ternary-Bonsai-2-4B-Q2_0.gguf"),
            name = "Bonsai 2 4B · Q2_0",
            params = "4B", quant = "Q2_0", sizeLabel = "1.21 ГБ", sizeBytes = 1_210_000_000,
            repo = REPO_4B, fileName = "Ternary-Bonsai-2-4B-Q2_0.gguf", hasMtp = false
        ),
        // ---- 2B ----
        ModelInfo(
            id = id(REPO_2B, "Ternary-Bonsai-2-2B-PTQ1_0.gguf"),
            name = "Bonsai 2 2B · PTQ1_0",
            params = "2B", quant = "PTQ1_0", sizeLabel = "0.43 ГБ", sizeBytes = 430_000_000,
            repo = REPO_2B, fileName = "Ternary-Bonsai-2-2B-PTQ1_0.gguf", hasMtp = false,
            recommended = true, note = "Самая быстрая, для проверки движка"
        ),
        ModelInfo(
            id = id(REPO_2B, "Ternary-Bonsai-2-2B-PQ2_0.gguf"),
            name = "Bonsai 2 2B · PQ2_0",
            params = "2B", quant = "PQ2_0", sizeLabel = "0.52 ГБ", sizeBytes = 520_000_000,
            repo = REPO_2B, fileName = "Ternary-Bonsai-2-2B-PQ2_0.gguf", hasMtp = false
        ),
        ModelInfo(
            id = id(REPO_2B, "Ternary-Bonsai-2-2B-Q2_0.gguf"),
            name = "Bonsai 2 2B · Q2_0",
            params = "2B", quant = "Q2_0", sizeLabel = "0.55 ГБ", sizeBytes = 550_000_000,
            repo = REPO_2B, fileName = "Ternary-Bonsai-2-2B-Q2_0.gguf", hasMtp = false
        ),
    )

    fun byId(id: String): ModelInfo? = all.firstOrNull { it.id == id }

    /** Описание для импортированного вручную файла. */
    fun imported(fileName: String, sizeBytes: Long): ModelInfo {
        val base = fileName.removeSuffix(".gguf")
        val quant = listOf("PTQ1_0", "PQ2_0", "Q2_0", "Q8_0", "Q4_K_M", "Q4_0", "BF16", "F16")
            .firstOrNull { base.contains(it, ignoreCase = true) } ?: "GGUF"
        val params = Regex("(\\d+(?:\\.\\d+)?B)").find(base)?.groupValues?.get(1) ?: "?"
        val mtp = base.contains("mtp", ignoreCase = true)
        return ModelInfo(
            id = base.substringBeforeLast('.').ifEmpty { base },
            name = base,
            params = params,
            quant = quant,
            sizeLabel = formatBytes(sizeBytes),
            sizeBytes = sizeBytes,
            repo = "",
            fileName = fileName,
            hasMtp = mtp,
            note = "Импортированный файл"
        )
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0) return "0 МБ"
        val gb = bytes / 1_000_000_000.0
        return if (gb >= 1.0) String.format("%.2f ГБ", gb) else String.format("%.0f МБ", bytes / 1_000_000.0)
    }
}
