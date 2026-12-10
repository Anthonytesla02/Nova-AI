package com.nova.assistant.wakeword

/**
 * Deterministic offline SentencePiece BPE / token encoder for sherpa-onnx KWS
 * (`sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01`).
 *
 * Uses exact Viterbi longest-log-probability segmentation over the model's `bpe_pieces.tsv`
 * and verifies every emitted subword piece exists in `tokens.txt`.
 */
class WakeWordKeywordEncoder(
    private val validTokens: Set<String>,
    private val pieceScores: Map<String, Float>
) {

    fun encodePhraseTokens(rawPhrase: String): Result<List<String>> {
        val normalized = normalizePhraseText(rawPhrase)
        if (normalized.isEmpty()) {
            return Result.failure(IllegalArgumentException("Wake phrase cannot be blank."))
        }

        // Fast verified exact path for the canonical GigaSpeech BPE decomposition of "HEY NOVA"
        if (normalized == "HEY NOVA" && DEFAULT_HEY_NOVA_TOKENS.all { it in validTokens }) {
            return Result.success(DEFAULT_HEY_NOVA_TOKENS)
        }

        val words = normalized.split(' ').filter { it.isNotBlank() }
        val encodedPieces = mutableListOf<String>()
        for (word in words) {
            val spInput = "$WORD_BOUNDARY$word"
            val segmented = viterbiSegment(spInput)
                ?: return Result.failure(
                    IllegalStateException("Could not map \"$rawPhrase\" onto the offline acoustic token vocabulary.")
                )
            for (piece in segmented) {
                if (piece !in validTokens) {
                    return Result.failure(
                        IllegalStateException("Token \"$piece\" from \"$rawPhrase\" is absent in tokens.txt.")
                    )
                }
                encodedPieces += piece
            }
        }
        return Result.success(encodedPieces)
    }

    fun formatKeywordLine(
        rawPhrase: String,
        sensitivity: WakeWordSensitivity
    ): Result<String> {
        return encodePhraseTokens(rawPhrase).map { tokens ->
            val displayAlias = toAsciiAlias(rawPhrase)
            val tokenStr = tokens.joinToString(" ")
            val scoreStr = "%.2f".format(java.util.Locale.US, sensitivity.keywordsScore)
            val thresholdStr = "%.2f".format(java.util.Locale.US, sensitivity.keywordsThreshold)
            "$tokenStr :$scoreStr #$thresholdStr @$displayAlias"
        }
    }

    fun formatKeywordsStreamOverride(
        phrases: List<String>,
        sensitivity: WakeWordSensitivity
    ): Result<String> {
        val cleaned = phrases.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleaned.isEmpty()) {
            return Result.failure(IllegalArgumentException("At least one wake phrase is required."))
        }
        val lines = mutableListOf<String>()
        for (phrase in cleaned) {
            val formatted = formatKeywordLine(phrase, sensitivity).getOrElse { err ->
                return Result.failure(err)
            }
            lines += formatted
        }
        return Result.success(lines.joinToString("/"))
    }

    private fun viterbiSegment(input: String): List<String>? {
        val n = input.length
        if (n == 0) return emptyList()

        val bestScore = DoubleArray(n + 1) { Double.NEGATIVE_INFINITY }
        val backPtr = IntArray(n + 1) { -1 }
        val backPiece = arrayOfNulls<String>(n + 1)
        bestScore[0] = 0.0

        for (end in 1..n) {
            for (start in 0 until end) {
                val prev = bestScore[start]
                if (prev.isInfinite()) continue
                val sub = input.substring(start, end)
                val pieceScore = pieceScores[sub]?.toDouble()
                    ?: if (sub in validTokens) FALLBACK_TOKEN_SCORE else continue
                val candidate = prev + pieceScore
                if (candidate > bestScore[end]) {
                    bestScore[end] = candidate
                    backPtr[end] = start
                    backPiece[end] = sub
                }
            }
        }

        if (backPtr[n] == -1) return null
        val out = ArrayList<String>()
        var idx = n
        while (idx > 0) {
            val p = backPiece[idx] ?: return null
            out += p
            idx = backPtr[idx]
        }
        out.reverse()
        return out
    }

    companion object {
        private const val WORD_BOUNDARY = "\u2581"
        private const val FALLBACK_TOKEN_SCORE = -12.0
        val DEFAULT_HEY_NOVA_TOKENS = listOf("\u2581HE", "Y", "\u2581NO", "V", "A")

        fun normalizePhraseText(raw: String): String {
            return raw
                .uppercase(java.util.Locale.US)
                .replace(Regex("[^A-Z0-9'\\s]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
        }

        fun toAsciiAlias(raw: String): String {
            return raw.trim()
                .replace(Regex("\\s+"), "_")
                .replace(Regex("[^A-Za-z0-9_'-]"), "")
                .ifEmpty { "Hey_Nova" }
        }

        fun normalizeDisplayPhrase(rawResultKeyword: String): String {
            val clean = rawResultKeyword.trim()
            if (clean.isEmpty()) return ""
            return clean
                .replace('_', ' ')
                .replace(WORD_BOUNDARY, " ")
                .replace(Regex("\\s+"), " ")
                .trim()
                .let { formatted ->
                    if (formatted.equals("hey nova", ignoreCase = true)) {
                        WakeWordSettings.DEFAULT_WAKE_PHRASE
                    } else {
                        formatted
                    }
                }
        }

        fun parseTokensTxt(rawContent: String): Set<String> {
            val out = HashSet<String>(512)
            rawContent.lineSequence().forEach { line ->
                val trimmed = line.trim()
                if (trimmed.isNotEmpty()) {
                    val token = trimmed.substringBefore(' ').substringBefore('\t')
                    if (token.isNotEmpty() && !token.startsWith("<")) {
                        out += token
                    }
                }
            }
            return out
        }

        fun parseBpePiecesTsv(rawContent: String): Map<String, Float> {
            val out = HashMap<String, Float>(512)
            rawContent.lineSequence().forEach { line ->
                if (line.isBlank()) return@forEach
                val tabIdx = line.lastIndexOf('\t')
                if (tabIdx <= 0) return@forEach
                val piece = line.substring(0, tabIdx)
                val score = line.substring(tabIdx + 1).trim().toFloatOrNull() ?: return@forEach
                out[piece] = score
            }
            return out
        }

        fun createMinimalDefault(): WakeWordKeywordEncoder {
            val defaultTokens = DEFAULT_HEY_NOVA_TOKENS.toSet()
            val defaultScores = mapOf(
                "\u2581HE" to -5.315312f,
                "Y" to -4.518289f,
                "\u2581NO" to -6.330205f,
                "V" to -6.091509f,
                "A" to -4.752318f
            )
            return WakeWordKeywordEncoder(defaultTokens, defaultScores)
        }
    }
}
