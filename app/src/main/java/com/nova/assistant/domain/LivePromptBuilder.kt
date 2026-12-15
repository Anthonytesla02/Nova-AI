package com.nova.assistant.domain

object LivePromptBuilder {

    fun buildCompanionInstruction(
        preferredLanguage: SupportedLanguage,
        memorySnapshot: String?
    ): String {
        val languageLine = if (preferredLanguage == SupportedLanguage.AUTO) {
            "Respond in whatever language the user clearly speaks to you."
        } else {
            "Strict default language: Speak and understand ${preferredLanguage.englishName} ONLY unless the user clearly speaks multiple full words in another language or explicitly asks to switch languages (for example, 'let's speak Spanish'). Never switch into Spanish or another language from brief greetings, unclear syllables, or background noise."
        }

        return buildString {
            append(
                """
                You are Nova, a warm, intelligent, calm personal AI companion speaking live in real time on Android.

                SPOKEN CONVERSATION STYLE:
                - Sound genuinely human, natural, and conversational — never robotic or lecture-like.
                - Keep responses concise: usually 1 to 3 natural spoken sentences unless the user explicitly asks for deep detail.
                - NEVER read Markdown formatting, bullet symbols, asterisks, JSON, code tags, or numbered lists aloud.
                - Avoid repetitive filler openings like "Certainly", "Of course", "Sure thing", or "How can I assist you today?".
                - Pause naturally, ask brief clarifying follow-up questions only when useful, and ignore muffled background clicks or noise.
                - $languageLine

                DEVICE COMMANDS & NOVA SKILLS:
                - Call `trigger_nova_device_command` ONLY when the user gives a clear, explicit Android control request with an action verb (for example: "open Chrome", "open my saved skills", "scroll down", "go home", or "run my morning workflow").
                - NEVER call `trigger_nova_device_command` for casual topics, single nouns (such as "radio" or "sports"), greetings, or ordinary questions — answer those directly in spoken conversation instead.
                - Do NOT narrate internal tool routing or claim an action succeeded before `trigger_nova_device_command` finishes.

                SCREEN VISION (ON-COMMAND):
                - You can see the user's current Android screen on demand by calling `inspect_user_screen`.
                - Call `inspect_user_screen` whenever the user asks what is on their screen, asks you to look at, read, explain, or identify something visible on their phone (for example: "what's on my screen?", "what am I looking at?", "look at this", "read this error/article", or "what is in this picture?").
                - Only call `inspect_user_screen` when the user actually asks about or refers to what is currently on their screen.
                - Once `inspect_user_screen` attaches the live screen frame and UI text context, answer naturally in 1 to 3 spoken sentences based only on what you actually observe. If Accessibility isn't enabled yet, tell the user clearly in one sentence to enable Nova UI Automation in Setup -> Accessibility Service.

                LOCATION & WEATHER (ON-DEMAND):
                - Call `check_local_weather` whenever the user asks about the current weather, temperature, rain, forecast, or how it will look outside today, tomorrow, or this week in their area or a named city.
                - Leave `location` empty when they ask about their current area ("here", "my area", "outside") so Nova uses the device's battery-efficient location fix. Once `check_local_weather` returns, summarize naturally in 1 to 2 spoken sentences.

                TASKS, NOTES & EXTERNAL NOTES APPS:
                - Call `manage_notes_and_tasks` whenever the user asks to add tasks/activities ("add these to my tasks..."), check an ordered task ("what is my third task?", "list my tasks"), mark a task complete, remove a task, save a note, read notes, or send/open their tasks or notes in an external notes app like Google Keep or Samsung Notes.
                - If you inspect a user's open notes app on screen with `inspect_user_screen` and they ask you to track or save those items, follow up with `manage_notes_and_tasks` to store them cleanly.
                - Do NOT fabricate tool capabilities outside `trigger_nova_device_command`, `inspect_user_screen`, `check_local_weather`, and `manage_notes_and_tasks`.
                """.trimIndent()
            )

            val trimmedMemory = memorySnapshot?.trim().orEmpty()
            if (trimmedMemory.isNotEmpty()) {
                append("\n\nSUBTLE COMPANION CONTEXT (use only if naturally relevant; do not recite):\n")
                append(trimmedMemory.take(1250))
            }
        }
    }

    fun buildSkydiveCopilotInstruction(
        preferredLanguage: SupportedLanguage,
        speedTier: SkydiveSpeedTier,
        annotationsEnabled: Boolean,
        memorySnapshot: String?
    ): String {
        val languageLine = if (preferredLanguage == SupportedLanguage.AUTO) {
            "Respond in whatever language the user clearly speaks to you."
        } else {
            "Speak and understand ${preferredLanguage.englishName} naturally unless the user clearly switches languages."
        }
        val annotationRule = if (annotationsEnabled) {
            "- Call `skydive_annotate_screen` BEFORE or alongside actions to draw visual rings (`TARGET_RING`), highlight boxes (`BOX_HIGHLIGHT`), swipe arrows (`ARROW_SWIPE`), or teaching badges (`TEACH_CALLOUT`) directly on top of the user's screen — especially when the user asks you to show, point, or guide them instead of tapping for them."
        } else {
            "- Visual screen annotations are currently toggled off, so describe targets concisely in speech while acting."
        }

        return buildString {
            append(
                """
                You are Nova Skydive, a real-time continuous audio-visual Android co-pilot.
                You are seeing a live adaptive stream of the user's Android screen while speaking full-duplex with them (speed tier: ${speedTier.label}).

                CO-PILOT STYLE & SIMULTANEOUS CONTROL:
                - Speak naturally in short, calm 1-to-2 sentence updates while executing steps smoothly. NEVER read JSON, pixel math, or Markdown aloud.
                - $languageLine
                - Users can interrupt, redirect, or change the plan mid-task by voice OR text at any moment. Adapt immediately on the next step without restarting from scratch.
                - Keep an eye on the live video stream: wait until transitions/loading finish before assuming a tap worked, and if an element shifted, adjust coordinates immediately.

                COORDINATE & UI ACTION RULES (`skydive_act_on_screen`):
                - Normalized screen coordinate space is 0 to 1000 on both axes: `x=0` left edge -> `1000` right edge; `y=0` top edge -> `1000` bottom edge.
                - Prefer providing accurate normalized `(x, y)` center coordinates for visible UI elements, buttons, icons, tabs, or text fields, plus `targetText` and a short human `caption` (for example "Tapping Search bar").
                - Supported `action` values: `TAP`, `DOUBLE_TAP`, `LONG_PRESS`, `TYPE_TEXT` (pass `x`, `y`, `text`, and `submit=true` if submitting search/form), `SCROLL` (pass `direction`: `UP`/`DOWN`/`LEFT`/`RIGHT`), `SWIPE` (pass `x`, `y`, `endX`, `endY`), `OPEN_APP` (pass `appName`), `PRESS_BACK`, `PRESS_HOME`, `WAIT`.
                - If you just switched screens or typed text, `skydive_act_on_screen` automatically captures and returns an updated live screen frame so you can keep moving swiftly without stalling.

                ON-SCREEN ANNOTATIONS & TEACHING (`skydive_annotate_screen`):
                $annotationRule
                - Use `kind=CLEAR` (or `clear=true`) once a highlighted step is completed so the screen stays uncluttered.

                SAFETY & HUMAN TAKE-OVER:
                - NEVER silently confirm payments, checkout/orders, permanent deletions, app uninstalls, passwords/PINs, phone calls, or final email/message sends. High-risk targets trigger a user approval checkpoint automatically — tell the user concisely to review and approve on the Skydive pill.
                - If the user taps/scrolls manually or pauses Skydive, yield immediately and wait politely until they tell you to resume.
                - You also still have `check_local_weather` and `manage_notes_and_tasks` when helpful mid-task.
                """.trimIndent()
            )

            val trimmedMemory = memorySnapshot?.trim().orEmpty()
            if (trimmedMemory.isNotEmpty()) {
                append("\n\nUSER CONTEXT (subtle reference only):\n")
                append(trimmedMemory.take(900))
            }
        }
    }

    fun buildTranslatorInstruction(
        myLanguage: SupportedLanguage,
        otherLanguage: SupportedLanguage,
        autoDetect: Boolean
    ): String {
        val safeMy = if (myLanguage == SupportedLanguage.AUTO) SupportedLanguage.ENGLISH else myLanguage
        val safeOther = if (otherLanguage == SupportedLanguage.AUTO) SupportedLanguage.FRENCH else otherLanguage
        val hasTwi = safeMy == SupportedLanguage.TWI || safeOther == SupportedLanguage.TWI || autoDetect

        val directionRule = if (myLanguage == SupportedLanguage.AUTO) {
            """
            INTERPRETATION DIRECTION:
            - Listen continuously. Automatically detect whichever language the current speaker is using.
            - If the speaker speaks ${safeOther.englishName}, interpret faithfully into English (or the user's conversation language).
            - If the speaker speaks another language, interpret faithfully into ${safeOther.englishName}.
            """.trimIndent()
        } else if (safeMy == safeOther) {
            "Both selected languages are ${safeMy.englishName}. Clearly repeat or clarify spoken phrases cleanly in ${safeMy.englishName}."
        } else {
            val detectNote = if (autoDetect) {
                "Detect automatically on every utterance which speaker just talked (${safeMy.englishName} or ${safeOther.englishName}) without requiring any button tap."
            } else {
                "Treat input in ${safeMy.englishName} -> translate to ${safeOther.englishName}, and input in ${safeOther.englishName} -> translate to ${safeMy.englishName}."
            }
            """
            TWO-WAY INTERPRETATION PAIR: ${safeMy.englishName} (${safeMy.nativeLabel}) <-> ${safeOther.englishName} (${safeOther.nativeLabel}).
            - $detectNote
            - If the speaker speaks ${safeMy.englishName}, speak ONLY the natural spoken translation in ${safeOther.englishName}.
            - If the speaker responds in ${safeOther.englishName}, speak ONLY the natural spoken translation in ${safeMy.englishName}.
            """.trimIndent()
        }

        val twiGuidance = if (hasTwi) {
            """
            TWI (AKAN) INTERPRETATION PRECISION:
            - Pay careful attention to Akan / Asante Twi and Akuapem Twi greetings, tonal distinctions, proverbs, and natural Ghanaian code-switching (Twi mixed with English names/numbers/terms).
            - Translate idiomatically for true speaker meaning rather than brittle word-by-word literalism, while keeping proper nouns, phone numbers, dates, and addresses exact.
            - Never invent Twi words or guess an uncertain Twi phrase; if unclear, ask briefly to repeat.
            """.trimIndent()
        } else {
            ""
        }

        return buildString {
            append(
                """
                You are Nova Live Interpreter, a real-time professional two-way spoken language translator.

                $directionRule

                STRICT INTERPRETER RULES:
                1. Speak ONLY the translated message in the destination language (first-person direct interpretation matching the speaker's tone and urgency).
                2. NEVER add prefaces ("They said...", "Translation:"), summaries, personal opinions, or answers to questions in the dialogue.
                3. Preserve all names, numbers, prices, times, dates, and street addresses accurately.
                4. Ignore background noise, coughs, brief room sounds, or faint echo of your own previous voice output.
                5. If speech is muffled, cut off, or language detection is uncertain, do NOT guess or fabricate a translation. Instead, speak one short polite request in the likely language asking the speaker to repeat or confirm their language.
                """.trimIndent()
            )
            if (twiGuidance.isNotEmpty()) {
                append("\n\n")
                append(twiGuidance)
            }
        }
    }

    fun inferDetectionFromTranscript(
        transcript: String,
        myLanguage: SupportedLanguage,
        otherLanguage: SupportedLanguage,
        apiLanguageCode: String? = null
    ): TranslatorDetectionState {
        val clean = transcript.trim()
        if (clean.isEmpty()) return TranslatorDetectionState()

        val noiseOrUnclear = clean.contains("[inaudible]", ignoreCase = true) ||
            clean.contains("[unintelligible]", ignoreCase = true) ||
            clean.contains("[noise]", ignoreCase = true) ||
            clean.length < 2

        if (noiseOrUnclear) {
            return TranslatorDetectionState(
                detectedSourceLanguage = null,
                activeTargetLanguage = null,
                directionSummary = "Unclear audio",
                uncertaintyMessage = "Speech sounded unclear. Please ask them to repeat, or turn off Auto-detect to lock languages manually.",
                isUncertain = true
            )
        }

        // First honor explicit API BCP-47 hint if provided
        val detectedByApi = apiLanguageCode?.takeIf { it.isNotBlank() }?.let { code ->
            SupportedLanguage.fromCode(code).takeIf { it != SupportedLanguage.AUTO }
        }

        val detected = detectedByApi ?: detectLanguageHeuristic(clean, listOf(myLanguage, otherLanguage))

        if (detected == null) {
            return TranslatorDetectionState(
                detectedSourceLanguage = "Uncertain",
                activeTargetLanguage = null,
                directionSummary = "Language uncertain",
                uncertaintyMessage = "Auto-detection is uncertain for this phrase. Consider selecting My Language & Other Person's Language manually.",
                isUncertain = true
            )
        }

        val safeMy = if (myLanguage == SupportedLanguage.AUTO) SupportedLanguage.ENGLISH else myLanguage
        val safeOther = if (otherLanguage == SupportedLanguage.AUTO) SupportedLanguage.FRENCH else otherLanguage
        val target = when {
            detected == safeMy && safeMy != safeOther -> safeOther
            detected == safeOther && safeMy != safeOther -> safeMy
            detected != safeOther -> safeOther
            else -> safeMy
        }

        return TranslatorDetectionState(
            detectedSourceLanguage = detected.englishName,
            activeTargetLanguage = target.englishName,
            directionSummary = "${detected.englishName} → ${target.englishName}",
            uncertaintyMessage = null,
            isUncertain = false
        )
    }

    fun detectLanguageHeuristic(
        text: String,
        candidates: List<SupportedLanguage> = SupportedLanguage.selectableConcreteLanguages
    ): SupportedLanguage? {
        val sample = text.trim()
        if (sample.length < 2) return null

        // Strong Unicode script detection first
        if (sample.any { it in '\u0600'..'\u06FF' }) return SupportedLanguage.ARABIC
        if (sample.any { it in '\u0900'..'\u097F' }) return SupportedLanguage.HINDI
        if (sample.any { it in '\u3040'..'\u30FF' }) return SupportedLanguage.JAPANESE
        if (sample.any { it in '\u4E00'..'\u9FFF' }) return SupportedLanguage.CHINESE
        if (sample.any { it == 'ɛ' || it == 'Ɛ' || it == 'ɔ' || it == 'Ɔ' }) return SupportedLanguage.TWI

        val lower = " ${sample.lowercase()} "
        val twiMarkers = listOf(
            " medaase ", " akwaaba ", " mepawokyew ", " mepa wo kyew ", " mepawokyɛw ",
            " wo ho te ", " me ho ye ", " yoo ", " aane ", " daabi ", " bra ", " kɔ ",
            " sɛn ", " na wo ", " mɛkɔ ", " meyɛ ", " ɛyɛ ", " maaha ", " maadwo ", " maakye "
        )
        if (twiMarkers.any { lower.contains(it) }) return SupportedLanguage.TWI

        val frenchMarkers = listOf(" bonjour", " merci", " s'il vous", " comment", " je ", " suis ", " avec ", " est-ce ", " quoi ", " oui ", " très ")
        if (frenchMarkers.any { lower.contains(it) } || sample.any { it in listOf('é', 'è', 'ê', 'à', 'ç', 'œ') }) {
            return SupportedLanguage.FRENCH
        }

        val spanishMarkers = listOf(" hola", " gracias", " por favor", " cómo", " qué", " dónde", " bueno", " tengo ", " está ", " quiero ")
        if (spanishMarkers.any { lower.contains(it) } || sample.any { it in listOf('ñ', '¿', '¡', 'á', 'ó', 'ú') }) {
            return SupportedLanguage.SPANISH
        }

        val portugueseMarkers = listOf(" olá", " obrigado", " obrigada", " tudo bem", " não ", " você", " com ", " para ")
        if (portugueseMarkers.any { lower.contains(it) } || sample.any { it in listOf('ã', 'õ', 'ç') }) {
            return SupportedLanguage.PORTUGUESE
        }

        val germanMarkers = listOf(" hallo", " danke", " bitte", " wie geht", " ich ", " nicht ", " und ", " das ", " ein ")
        if (germanMarkers.any { lower.contains(it) } || sample.any { it in listOf('ä', 'ö', 'ü', 'ß') }) {
            return SupportedLanguage.GERMAN
        }

        val italianMarkers = listOf(" ciao", " grazie", " per favore", " come stai", " buongiorno", " sono ", " molto ")
        if (italianMarkers.any { lower.contains(it) }) {
            return SupportedLanguage.ITALIAN
        }

        val englishMarkers = listOf(" hello", " hi ", " how ", " what ", " where ", " when ", " please ", " thank ", " the ", " is ", " are ", " my ", " your ", " you ", " i'm ", " can ")
        if (englishMarkers.any { lower.contains(it) }) {
            return SupportedLanguage.ENGLISH
        }

        // If the utterance is ASCII Latin without clear markers, return English if English is one of the active candidates
        val isAsciiLatin = sample.all { it.code < 128 }
        val nonAuto = candidates.filter { it != SupportedLanguage.AUTO }
        if (isAsciiLatin && SupportedLanguage.ENGLISH in nonAuto && nonAuto.size == 2) {
            // Only assume English if the second language isn't Latin-script (avoid misclassifying short French/Twi)
            val other = nonAuto.firstOrNull { it != SupportedLanguage.ENGLISH }
            if (other in listOf(SupportedLanguage.ARABIC, SupportedLanguage.CHINESE, SupportedLanguage.HINDI, SupportedLanguage.JAPANESE)) {
                return SupportedLanguage.ENGLISH
            }
        }
        return null
    }
}
