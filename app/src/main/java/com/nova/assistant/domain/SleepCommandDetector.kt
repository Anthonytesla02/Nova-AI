package com.nova.assistant.domain

/**
 * Pure Kotlin detector for voice-activated Sleep Mode commands (e.g., "Nova sleep", "Sleep Nova",
 * "Go to sleep Nova", "Stop listening Nova"). Carefully distinguishes intentional sleep commands
 * from everyday conversational mentions of the word "sleep".
 */
object SleepCommandDetector {

    const val DEFAULT_SLEEP_PHRASE = "Nova sleep"

    private val exactBuiltInCommands = setOf(
        "nova sleep",
        "sleep nova",
        "nova go to sleep",
        "go to sleep nova",
        "hey nova sleep",
        "hey nova go to sleep",
        "ok nova sleep",
        "okay nova sleep",
        "nova standby",
        "standby nova",
        "nova enter sleep mode",
        "enter sleep mode",
        "sleep mode",
        "nova sleep mode",
        "go to sleep",
        "stop listening nova",
        "nova stop listening",
        "goodnight nova",
        "good night nova",
        "nova goodnight",
        "nova good night",
        "deactivate nova",
        "nova deactivate",
        "bye nova",
        "goodbye nova"
    )

    private val sleepIntentRegexes = listOf(
        Regex("""^(?:hey\s+|ok(?:ay)?\s+|please\s+)?nova[\s,]+(?:please\s+)?(?:go\s+to\s+sleep|sleep(?:\s+now|\s+mode)?|stop\s+listening|stand\s*by|good\s*night|deactivate)$"""),
        Regex("""^(?:hey\s+|ok(?:ay)?\s+|please\s+)?(?:go\s+to\s+sleep|sleep(?:\s+now)?|stop\s+listening|stand\s*by|good\s*night|deactivate)[\s,]+nova$"""),
        Regex("""^(?:hey\s+|ok(?:ay)?\s+)?nova[\s,]+you\s+can\s+(?:go\s+to\s+sleep|sleep|stop\s+listening)(?:\s+now)?$"""),
        Regex("""^(?:put\s+yourself\s+to\s+sleep|go\s+into\s+sleep\s+mode|go\s+to\s+stand\s*by)(?:\s+nova)?$""")
    )

    fun normalize(raw: String?): String {
        return raw.orEmpty()
            .lowercase()
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    fun isSleepCommand(
        rawTranscript: String?,
        customSleepPhrase: String? = null
    ): Boolean {
        val clean = normalize(rawTranscript)
        if (clean.isEmpty()) return false

        // Reject long conversational sentences that happen to mention sleep
        val words = clean.split(' ')
        if (words.size > 9) return false

        val customClean = normalize(customSleepPhrase)
        if (customClean.isNotEmpty() &&
            (clean == customClean || clean == "hey $customClean" || clean == "please $customClean" || clean == "$customClean now")
        ) {
            return true
        }

        if (clean in exactBuiltInCommands) {
            return true
        }

        // Handle short trailing/leading polite wrappers like "alright nova sleep now" or "hey sleep nova"
        val strippedLead = clean
            .removePrefix("alright ")
            .removePrefix("all right ")
            .removePrefix("thanks ")
            .removePrefix("thank you ")
            .removePrefix("okay ")
            .removePrefix("ok ")
            .removePrefix("hey ")
            .removePrefix("please ")
            .removeSuffix(" please")
            .removeSuffix(" now")
            .trim()

        if (strippedLead in exactBuiltInCommands) {
            return true
        }

        return sleepIntentRegexes.any { it.matches(strippedLead) || it.matches(clean) }
    }
}
