package com.jonathangunawan.smartcar.data.local

import com.jonathangunawan.smartcar.domain.model.ActionStep
import com.jonathangunawan.smartcar.domain.model.ActiveAiSource
import com.jonathangunawan.smartcar.domain.model.AppSettings
import com.jonathangunawan.smartcar.domain.model.ClausePrediction
import com.jonathangunawan.smartcar.domain.model.CommandResolution
import com.jonathangunawan.smartcar.domain.parser.ActionParameterExtractor

class OfflineCommandProcessor(
    private val classifier: IntentClassifier
) {
    fun process(
        commandText: String,
        source: ActiveAiSource,
        settings: AppSettings = AppSettings(),
        fallbackReason: String? = null
    ): CommandResolution.Executed {
        val spans = classifier.predictSequence(commandText)
        val debugSteps = mutableListOf<ClausePrediction>()
        val narratedSteps = mutableListOf<ActionStep>()

        for (span in spans) {
            val action = ActionParameterExtractor.extract(span.intent, span.spanText, settings)
            debugSteps.add(
                ClausePrediction(
                    clause = span.spanText,
                    intent = span.intent,
                    confidence = span.confidence,
                    action = action
                )
            )
            if (action != null) {
                narratedSteps.add(ActionParameterExtractor.toNarratedStep(action, span.spanText))
            }
        }

        val actions = narratedSteps.map { it.action }
        val voiceReply = if (narratedSteps.isEmpty()) {
            ActionParameterExtractor.buildVoiceSummary(emptyList())
        } else {
            narratedSteps.joinToString(", lalu ") { it.spokenCue }
        }

        return CommandResolution.Executed(
            actions = actions,
            narratedSteps = narratedSteps,
            voiceReply = voiceReply,
            source = source,
            fallbackReason = fallbackReason,
            debugSteps = debugSteps
        )
    }
}
