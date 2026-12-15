package com.nova.assistant.domain

enum class LiveVoiceState {
    DISCONNECTED,
    CONNECTING,
    LISTENING,
    THINKING,
    SPEAKING,
    PAUSED,
    RECONNECTING,
    ERROR
}

enum class VoiceSessionMode {
    COMPANION,
    SKYDIVE_COPILOT,
    LIVE_TRANSLATOR
}

enum class LiveAudioOutputMode(val label: String, val description: String) {
    AUTO_SPEAKER(
        label = "Auto (Headset or Speaker + Echo Cancel)",
        description = "Uses Bluetooth or wired headset when connected; otherwise routes to speakerphone with hardware echo cancellation."
    ),
    HEADSET_PRIORITY(
        label = "Headset / Earpiece",
        description = "Routes privately through connected headphones or phone earpiece."
    ),
    MEDIA_SPEAKER(
        label = "Loudspeaker",
        description = "Always uses the device loudspeaker for group listening and translation."
    );

    companion object {
        fun fromRaw(raw: String?): LiveAudioOutputMode {
            return entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }
                ?: AUTO_SPEAKER
        }
    }
}

enum class GeminiVoicePreset(
    val voiceId: String,
    val displayName: String,
    val tagline: String
) {
    ZEPHYR("Zephyr", "Zephyr", "Calm, bright companion"),
    PUCK("Puck", "Puck", "Warm, relaxed & quick"),
    AOEDE("Aoede", "Aoede", "Clear, expressive & balanced"),
    KORE("Kore", "Kore", "Crisp, steady interpreter"),
    CHARON("Charon", "Charon", "Deep, grounded tone"),
    FENRIR("Fenrir", "Fenrir", "Vibrant, energetic cadence");

    companion object {
        fun fromId(raw: String?): GeminiVoicePreset {
            return entries.firstOrNull { it.voiceId.equals(raw?.trim(), ignoreCase = true) }
                ?: ZEPHYR
        }
    }
}

enum class SupportedLanguage(
    val code: String,
    val englishName: String,
    val nativeLabel: String,
    val experimentalSpeechNotice: String? = null
) {
    AUTO("auto", "Auto-detect", "Auto", null),
    ENGLISH("en", "English", "English", null),
    FRENCH("fr", "French", "Français", null),
    SPANISH("es", "Spanish", "Español", null),
    PORTUGUESE("pt", "Portuguese", "Português", null),
    GERMAN("de", "German", "Deutsch", null),
    ARABIC("ar", "Arabic", "العربية", null),
    CHINESE("zh", "Chinese (Mandarin)", "中文", null),
    HINDI("hi", "Hindi", "हिन्दी", null),
    JAPANESE("ja", "Japanese", "日本語", null),
    TWI(
        code = "ak",
        englishName = "Twi (Akan)",
        nativeLabel = "Twi / Akan",
        experimentalSpeechNotice = "Live speech quality in Twi may vary with background noise or dialect; switch off Auto-detect if detection fluctuates."
    ),
    ITALIAN("it", "Italian", "Italiano", null);

    companion object {
        val selectableConcreteLanguages: List<SupportedLanguage>
            get() = entries.filter { it != AUTO }

        fun fromCode(raw: String?): SupportedLanguage {
            val clean = raw?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull {
                it.code.equals(clean, ignoreCase = true) ||
                    it.englishName.equals(clean, ignoreCase = true) ||
                    (clean == "tw" && it == TWI) ||
                    (clean.startsWith("zh") && it == CHINESE) ||
                    (clean.startsWith("en") && it == ENGLISH) ||
                    (clean.startsWith("fr") && it == FRENCH) ||
                    (clean.startsWith("es") && it == SPANISH) ||
                    (clean.startsWith("pt") && it == PORTUGUESE) ||
                    (clean.startsWith("de") && it == GERMAN) ||
                    (clean.startsWith("ar") && it == ARABIC) ||
                    (clean.startsWith("hi") && it == HINDI) ||
                    (clean.startsWith("ja") && it == JAPANESE) ||
                    (clean.startsWith("ak") && it == TWI) ||
                    (clean.startsWith("it") && it == ITALIAN)
            } ?: ENGLISH
        }
    }
}

data class TranslatorDetectionState(
    val detectedSourceLanguage: String? = null,
    val activeTargetLanguage: String? = null,
    val directionSummary: String? = null,
    val uncertaintyMessage: String? = null,
    val isUncertain: Boolean = false
)

enum class VoiceTranscriptSpeaker {
    USER,
    NOVA,
    TRANSLATED,
    SYSTEM
}

data class VoiceTranscriptEntry(
    val id: String,
    val speaker: VoiceTranscriptSpeaker,
    val text: String,
    val detectedLanguage: String? = null,
    val targetLanguage: String? = null,
    val timestampMs: Long = System.currentTimeMillis(),
    val isFinal: Boolean = true
)
