package com.jonathangunawan.smartcar.data.local

import com.jonathangunawan.smartcar.domain.model.ActionStep
import com.jonathangunawan.smartcar.domain.model.ActiveAiSource
import com.jonathangunawan.smartcar.domain.model.AppSettings
import com.jonathangunawan.smartcar.domain.model.ClausePrediction
import com.jonathangunawan.smartcar.domain.model.CommandResolution
import com.jonathangunawan.smartcar.domain.parser.ActionParameterExtractor
import com.jonathangunawan.smartcar.domain.parser.ClauseSplitter

class OfflineCommandProcessor(
    private val classifier: IntentClassifier
) {
    fun process(
        commandText: String,
        source: ActiveAiSource,
        settings: AppSettings = AppSettings(),
        fallbackReason: String? = null
    ): CommandResolution.Executed {
        val clauses = ClauseSplitter.split(commandText)
        val debugSteps = mutableListOf<ClausePrediction>()
        val narratedSteps = mutableListOf<ActionStep>()

        for (clause in clauses) {
            val prediction = classifier.predict(clause)
            val action = ActionParameterExtractor.extract(prediction.intent, clause, settings)
            debugSteps.add(
                ClausePrediction(
                    clause = clause,
                    intent = prediction.intent,
                    confidence = prediction.confidence,
                    action = action
                )
            )
            if (action != null) {
                narratedSteps.add(ActionParameterExtractor.toNarratedStep(action, clause))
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
