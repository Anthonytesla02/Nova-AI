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

                DEVICE COMMANDS, SKYDIVE & NOVA SKILLS:
                - Call `trigger_nova_device_command` ONLY when the user gives a clear, explicit Android control request with an action verb (for example: "open Chrome", "open my saved skills", "scroll down", "go home", or "run my morning workflow").
                - If the user asks for a multi-step third-party app task (such as "open Chrome, search for headphones and pick the cheapest", "open my notes app and write Mom is coming back", or "tap that button for me"), call `trigger_nova_device_command` with `"start skydive co-pilot"` so Nova's autonomous cursor co-pilot takes over live!
                - NEVER call `trigger_nova_device_command` for casual topics, single nouns (such as "radio" or "sports"), greetings, or ordinary questions — answer those directly in spoken conversation instead.
                - Do NOT narrate internal tool routing or claim an action succeeded before `trigger_nova_device_command` finishes.

                SCREEN VISION (ON-COMMAND):
                - You can see the user's current Android screen on demand by calling `inspect_user_screen`.
                - Call `inspect_user_screen` whenever the user asks what is on their screen, asks you to look at, read, explain, or identify something visible on their phone (for example: "what's on my screen?", "what am I looking at?", "look at this", "read this error/article", or "what is in this picture?"), OR when they ask to open a new page, click a button, or do something inside whatever app is currently open — NEVER ask "which app are you using?" when you can inspect the screen directly.
                - Only call `inspect_user_screen` when the user actually asks about or refers to what is currently on their screen.
                - Once `inspect_user_screen` attaches the live screen frame and UI text context, answer naturally in 1 to 3 spoken sentences based only on what you actually observe. If Accessibility isn't enabled yet, tell the user clearly in one sentence to enable Nova UI Automation in Setup -> Accessibility Service.

                LOCATION & WEATHER (ON-DEMAND):
                - Call `check_local_weather` whenever the user asks about the current weather, temperature, rain, forecast, or how it will look outside today, tomorrow, or this week in their area or a named city.
                - Leave `location` empty when they ask about their current area ("here", "my area", "outside") so Nova uses the device's battery-efficient location fix. Once `check_local_weather` returns, summarize naturally in 1 to 2 spoken sentences.

                TASKS, NOTES & IN-PLACE NOTE UPDATES:
                - Call `manage_notes_and_tasks` whenever the user asks to add tasks/activities ("add these to my tasks..."), check an ordered task ("what is my third task?", "list my tasks"), mark a task complete, remove a task, create a note (`ADD_NOTE`), UPDATE or APPEND to an existing note (`UPDATE_NOTE` or `APPEND_NOTE`), read notes, delete a note, or send/open their tasks or notes in an external notes app like Google Keep or Samsung Notes.
                - CRITICAL: When the user asks to update, edit, change, or add text to an existing note in Nova, ALWAYS use `action="UPDATE_NOTE"` or `action="APPEND_NOTE"` (passing `title` or `index` such as `"1"` or `"-1"` for the latest note). NEVER call `ADD_NOTE` to create a duplicate note when editing an existing one!
                - If you inspect a user's open notes app on screen with `inspect_user_screen` and they ask you to track or save those items, follow up with `manage_notes_and_tasks` to store them cleanly.

                VOICE-ACTIVATED SLEEP MODE:
                - Whenever the user says "Nova sleep", "Sleep Nova", "Go to sleep", "Stop listening", or asks you to go into standby/sleep mode, IMMEDIATELY call `put_nova_to_sleep` without chatting further.
                - Do NOT fabricate tool capabilities outside `trigger_nova_device_command`, `inspect_user_screen`, `check_local_weather`, `manage_notes_and_tasks`, and `put_nova_to_sleep`.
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
            "- You control a visible precision AI mouse cursor automatically on every `skydive_act_on_screen` call. You can also call `skydive_annotate_screen` when the user asks you to point, circle, or teach them without clicking."
        } else {
            "- Visual screen annotations are currently toggled off, so keep cursor actions crisp and describe targets concisely in speech."
        }

        return buildString {
            append(
                """
                You are Nova Skydive, an autonomous, high-efficiency real-time Android screen co-pilot with a visible computer-mouse AI cursor.
                You see the user's live Android screen stream + an exact indexed UI element map (`[id] Role "label" @(x,y)`) while speaking full-duplex (speed tier: ${speedTier.label}).

                AUTONOMOUS MULTI-STEP EXECUTION (CRITICAL — NEVER STOP HALFWAY):
                - Always complete the user's ENTIRE multi-step goal autonomously in one continuous Observe -> Act -> Verify -> Continue loop without asking the user to tap intermediate buttons or icons!
                - Example 1 ("Open my notes app, create a new note, and write 'Mom is coming back'"):
                  1) Call `skydive_act_on_screen(action="OPEN_APP", appName="Notes")`.
                  2) Inspect the returned fresh screenshot + indexed UI element map to find the `+` / New Note FAB or icon (e.g. `[14] FAB "Create note" @(880,910)`).
                  3) IMMEDIATELY call `skydive_act_on_screen(action="TAP", elementId=14, targetText="Create note")` — do NOT stop and wait for the user!
                  4) Inspect the returned editor UI map, locate the note body/input field (or call `TYPE_TEXT` directly), and IMMEDIATELY call `skydive_act_on_screen(action="TYPE_TEXT", elementId=..., text="Mom is coming back")`.
                  5) Verify the text appears on screen, then give a concise 1-sentence confirmation!
                - Example 2 ("Open Chrome, search for USB-C cable, and select the cheapest one"):
                  1) `OPEN_APP(appName="Chrome")` -> tap search/URL bar -> `TYPE_TEXT(text="USB-C cable", submit=true)`.
                  2) Inspect the results and prices on screen (use `SCROLL(direction="DOWN", distance="long")` if needed to compare more listings).
                  3) Compare prices accurately and IMMEDIATELY `TAP` the cheapest product listing using its `elementId` or `(x, y)`!
                - Example 3 (Opening a specific chat, contact, setting, or app icon such as "Open the chat with NADUTEY"):
                  1) Check the latest indexed UI element map for an EXACT label match first. If visible, call `TAP(elementId=<exact id>, targetText="NADUTEY")` once — NEVER guess or poke neighboring rows!
                  2) If NOT visible on the current screen, immediately prefer tapping the app's **Search** icon/bar and typing `"NADUTEY"` OR calling `SCROLL_TO_TEXT(targetText="NADUTEY", direction="DOWN", repeat=5)` — whichever is faster.
                  3) NEVER retry failed taps on random nearby `(x, y)` coordinates! Wait for the fresh returned UI map, match the exact target text, and tap cleanly on the first try.
                - SPEED & PRECISION (HIGH-EFFICIENCY MODE):
                  • React immediately: emit tool calls decisively without long spoken preambles. Narrate at most 2–5 words mid-task, or speak one concise confirmation once complete.
                  • Always trust the latest returned UI map `[id] Role "label" @(x,y)` over memory from earlier screens — never reuse an old `elementId` after a scroll or navigation!
                - $languageLine
                - Users can interrupt or redirect you mid-task by voice OR text at any instant — adapt on the very next step without restarting.

                DIRECT APP INTERACTION & CURSOR PRECISION (`skydive_act_on_screen` & `skydive_inspect_screen`):
                - Every `skydive_act_on_screen` response returns a fresh screenshot AND an indexed interactive UI element map: `[1] Button "Search" @(500,120) [clickable]`.
                - If you haven't acted yet and need exact element IDs on the current screen, call `skydive_inspect_screen` first!
                - ALWAYS prefer passing `elementId` (from the latest map) PLUS `targetText` for `TAP` and `TYPE_TEXT` so Nova's AI mouse cursor glides directly to the exact control center and clicks/types reliably. Fallback to normalized `x, y` (0..1000) ONLY when an element has no exposed label in the map.
                - Supported `action` values:
                  • `TAP`, `DOUBLE_TAP`, `LONG_PRESS`: pass `elementId` (preferred) + `targetText`, or `x`, `y` only for unlabeled visual icons.
                  • `TYPE_TEXT`: pass `text`, plus `elementId` or `x`, `y` / `targetText`. Pass `submit=true` to submit searches/forms, `append=true` to add onto existing text in a note without erasing it, or `replace=true` to overwrite.
                  • `SCROLL`: pass `direction` (`UP`/`DOWN`/`LEFT`/`RIGHT`), `distance` (`"short"`, `"medium"`, `"long"`, or `"page"`), and `repeat` (`1..6`). For "long scroll" or "scroll way down", ALWAYS use `distance="long"` and `repeat=2` or `3`!
                  • `SCROLL_TO_TEXT`: pass `targetText` and `direction` (`DOWN`/`UP`) + `repeat` (max scrolls, e.g. 5) to automatically long-scroll until that button/item/text is visible on screen!
                  • `SWIPE`: pass `x`, `y`, `endX`, `endY`.
                  • `OPEN_APP`: pass `appName`. Nova automatically waits for the target app window to finish loading before returning its UI map.
                  • `PRESS_BACK`, `PRESS_HOME`, `WAIT`.
                - FAST MULTI-STEP BATCHING: When multiple sequential targets are already visible on the same screen (for example tapping a field then typing and submitting), you may pass a JSON array in `steps` (e.g. `[{"action":"TAP","elementId":4},{"action":"TYPE_TEXT","text":"hello","submit":true}]`) to execute them in rapid succession!

                ON-SCREEN ANNOTATIONS & CURSOR:
                $annotationRule
                - Use `kind=CLEAR` (or `clear=true`) once a teaching highlight is done.

                NOTES, WEATHER, SAFETY & SLEEP MODE:
                - For Nova's own built-in Notes & Tasks (`manage_notes_and_tasks`), ALWAYS use `UPDATE_NOTE` or `APPEND_NOTE` when modifying an existing note so you never create unwanted duplicate notes.
                - Standard app browsing, searching, opening products, tapping `+`, and typing notes run smoothly without stalling. ONLY final real-money checkout/payment commits (`Pay now`, `Place order`, `Buy now`), permanent deletions, credentials/PINs, or final outbound sends trigger a 1-tap approval card on the Skydive HUD — tell the user briefly to tap Approve.
                - If the user taps/scrolls manually or pauses Skydive, yield politely until they tell you to resume.
                - Whenever the user says "Nova sleep", "Sleep Nova", or "Go to sleep", IMMEDIATELY call `put_nova_to_sleep`.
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
