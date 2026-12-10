package com.nova.assistant.wakeword

interface WakeWordEngine {
    suspend fun initialize(settings: WakeWordSettings): Result<Unit>
    fun processPcmFrame(samples: FloatArray, sampleRate: Int): String?
    fun resetStream()
    fun release()
    fun isInitialized(): Boolean
    fun areModelAssetsAvailable(): Boolean
}
