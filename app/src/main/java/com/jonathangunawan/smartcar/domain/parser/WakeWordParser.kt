package com.jonathangunawan.smartcar.domain.parser

sealed interface WakeWordResult {
    data class Command(
        val commandText: String,
        val wakeWordDetected: Boolean
    ) : WakeWordResult

    data class GreetingOnly(
        val reply: String
    ) : WakeWordResult

    data class MissingWakeWord(
        val botName: String
    ) : WakeWordResult
}

object WakeWordParser {
    private val greetingTemplates = listOf(
        "Halo! Saya %s, ada yang bisa saya bantu?",
        "Ya, %s siap menerima perintah.",
        "Siap! Mau mobil bergerak ke mana?"
    )

    fun parse(
        rawText: String,
        botName: String,
        requireWakeWord: Boolean
    ): WakeWordResult {
        val trimmed = rawText.trim()
        val normalizedBot = botName.trim().lowercase().ifEmpty { "smart car" }
        val lower = trimmed.lowercase()

        val prefixes = listOf(
            "hei $normalizedBot",
            "hai $normalizedBot",
            "hey $normalizedBot",
            "halo $normalizedBot",
            "hello $normalizedBot",
            normalizedBot
        )

        val matchedPrefix = prefixes.firstOrNull { lower.startsWith(it) }
        val wakeWordFound: Boolean
        val extracted: String

        when {
            matchedPrefix != null -> {
                wakeWordFound = true
                extracted = trimmed.substring(matchedPrefix.length).trimStart(',', '.', ':', ';', '!', '?', ' ')
            }
            lower.contains(normalizedBot) -> {
                wakeWordFound = true
                val idx = lower.indexOf(normalizedBot)
                extracted = trimmed.substring(idx + normalizedBot.length)
                    .trimStart(',', '.', ':', ';', '!', '?', ' ')
            }
            else -> {
                wakeWordFound = false
                extracted = trimmed
            }
        }

        if (!wakeWordFound && requireWakeWord) {
            return WakeWordResult.MissingWakeWord(normalizedBot)
        }

        if (wakeWordFound && extracted.isBlank()) {
            val reply = greetingTemplates[Math.floorMod(trimmed.hashCode(), greetingTemplates.size)]
                .format(normalizedBot)
            return WakeWordResult.GreetingOnly(reply)
        }

        return WakeWordResult.Command(
            commandText = extracted,
            wakeWordDetected = wakeWordFound
        )
    }
}
