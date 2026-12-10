package com.nova.assistant.wakeword

import android.content.Context
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Real offline keyword-spotting engine powered by sherpa-onnx v2.0.4 (`KeywordSpotter`)
 * using the quantized English Zipformer GigaSpeech 3.3M model (`kws/` assets).
 *
 * Uses a single native thread (`numThreads = 1`) and 16 kHz PCM float normalization for
 * low standby CPU and battery impact.
 */
class SherpaOnnxWakeWordEngine(
    private val context: Context
) : WakeWordEngine {

    private val engineLock = Any()
    private var spotter: KeywordSpotter? = null
    private var stream: OnlineStream? = null
    private var initializedSettings: WakeWordSettings? = null

    override fun areModelAssetsAvailable(): Boolean {
        val assetFiles = runCatching { context.assets.list(ASSET_DIR)?.toSet() ?: emptySet() }
            .getOrDefault(emptySet())
        return REQUIRED_ASSETS.all { it in assetFiles }
    }

    override fun isInitialized(): Boolean {
        synchronized(engineLock) {
            return spotter != null && stream != null
        }
    }

    override suspend fun initialize(settings: WakeWordSettings): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (!areModelAssetsAvailable()) {
                throw IllegalStateException(
                    "Offline wake-word model files are missing from assets/$ASSET_DIR. Rebuild with network access or check Codemagic asset fetch."
                )
            }

            synchronized(engineLock) {
                releaseInternalLocked()

                val modelConfig = OnlineModelConfig(
                    transducer = OnlineTransducerModelConfig(
                        encoder = "$ASSET_DIR/$ENCODER_FILE",
                        decoder = "$ASSET_DIR/$DECODER_FILE",
                        joiner = "$ASSET_DIR/$JOINER_FILE"
                    ),
                    tokens = "$ASSET_DIR/$TOKENS_FILE",
                    numThreads = 1,
                    debug = false,
                    provider = "cpu",
                    modelType = "zipformer2"
                )

                val kwsConfig = KeywordSpotterConfig(
                    featConfig = FeatureConfig(
                        sampleRate = WakeWordAudioProcessor.SAMPLE_RATE_HZ,
                        featureDim = 80,
                        dither = 0.0f
                    ),
                    modelConfig = modelConfig,
                    maxActivePaths = 4,
                    keywordsFile = "$ASSET_DIR/$KEYWORDS_FILE",
                    keywordsScore = settings.sensitivity.keywordsScore,
                    keywordsThreshold = settings.sensitivity.keywordsThreshold,
                    numTrailingBlanks = 2
                )

                val createdSpotter = KeywordSpotter(
                    assetManager = context.assets,
                    config = kwsConfig
                )

                // Warm up and validate the ONNX encoder/decoder/joiner pipeline on a throwaway stream
                // before opening live microphone hardware.
                val warmupStream = createdSpotter.createStream()
                try {
                    val silentChunk = FloatArray(WakeWordAudioProcessor.SAMPLE_RATE_HZ / 2) // 0.5s > T=45 frames
                    warmupStream.acceptWaveform(silentChunk, WakeWordAudioProcessor.SAMPLE_RATE_HZ)
                    while (createdSpotter.isReady(warmupStream)) {
                        createdSpotter.decode(warmupStream)
                    }
                    createdSpotter.getResult(warmupStream)
                } finally {
                    runCatching { warmupStream.release() }
                }

                val customPhrase = settings.wakePhrase.trim()
                val createdStream = if (customPhrase.equals(WakeWordSettings.DEFAULT_WAKE_PHRASE, ignoreCase = true) ||
                    customPhrase.isEmpty()
                ) {
                    createdSpotter.createStream()
                } else {
                    val encoder = loadAssetKeywordEncoder()
                    val encodedOverride = encoder.formatKeywordLine(customPhrase, settings.sensitivity)
                        .getOrElse { "" }
                    if (encodedOverride.isNotEmpty()) {
                        createdSpotter.createStream(encodedOverride)
                    } else {
                        createdSpotter.createStream()
                    }
                }

                spotter = createdSpotter
                stream = createdStream
                initializedSettings = settings
            }
        }
    }

    override fun processPcmFrame(samples: FloatArray, sampleRate: Int): String? {
        synchronized(engineLock) {
            val activeSpotter = spotter ?: return null
            val activeStream = stream ?: return null
            activeStream.acceptWaveform(samples, sampleRate)
            while (activeSpotter.isReady(activeStream)) {
                activeSpotter.decode(activeStream)
            }
            val result = activeSpotter.getResult(activeStream)
            val rawKeyword = result.keyword
            if (rawKeyword.isNotBlank()) {
                activeSpotter.reset(activeStream)
                return WakeWordKeywordEncoder.normalizeDisplayPhrase(rawKeyword)
            }
            return null
        }
    }

    override fun resetStream() {
        synchronized(engineLock) {
            val activeSpotter = spotter ?: return
            val activeStream = stream ?: return
            runCatching { activeSpotter.reset(activeStream) }
        }
    }

    override fun release() {
        synchronized(engineLock) {
            releaseInternalLocked()
        }
    }

    private fun releaseInternalLocked() {
        runCatching { stream?.release() }
        stream = null
        runCatching { spotter?.release() }
        spotter = null
        initializedSettings = null
    }

    private fun loadAssetKeywordEncoder(): WakeWordKeywordEncoder {
        return runCatching {
            val tokensRaw = context.assets.open("$ASSET_DIR/$TOKENS_FILE").bufferedReader().use { it.readText() }
            val piecesRaw = context.assets.open("$ASSET_DIR/$BPE_PIECES_FILE").bufferedReader().use { it.readText() }
            WakeWordKeywordEncoder(
                validTokens = WakeWordKeywordEncoder.parseTokensTxt(tokensRaw),
                pieceScores = WakeWordKeywordEncoder.parseBpePiecesTsv(piecesRaw)
            )
        }.getOrElse {
            WakeWordKeywordEncoder.createMinimalDefault()
        }
    }

    companion object {
        const val ASSET_DIR = "kws"
        const val ENCODER_FILE = "encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx"
        const val DECODER_FILE = "decoder-epoch-12-avg-2-chunk-16-left-64.onnx"
        const val JOINER_FILE = "joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx"
        const val TOKENS_FILE = "tokens.txt"
        const val KEYWORDS_FILE = "keywords.txt"
        const val BPE_PIECES_FILE = "bpe_pieces.tsv"

        val REQUIRED_ASSETS = listOf(
            ENCODER_FILE,
            DECODER_FILE,
            JOINER_FILE,
            TOKENS_FILE,
            KEYWORDS_FILE
        )
    }
}
