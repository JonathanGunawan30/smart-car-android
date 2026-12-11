package com.jonathangunawan.smartcar.data.repository

import com.jonathangunawan.smartcar.data.local.OfflineCommandProcessor
import com.jonathangunawan.smartcar.data.remote.LlmRouterClient
import com.jonathangunawan.smartcar.domain.model.ActiveAiSource
import com.jonathangunawan.smartcar.domain.model.AiEngineMode
import com.jonathangunawan.smartcar.domain.model.AppSettings
import com.jonathangunawan.smartcar.domain.model.CommandResolution
import com.jonathangunawan.smartcar.domain.parser.WakeWordParser
import com.jonathangunawan.smartcar.domain.parser.WakeWordResult
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class CommandInterpreter(
    private val llmClient: LlmRouterClient,
    private val offlineProcessor: OfflineCommandProcessor
) {
    suspend fun interpret(
        rawInput: String,
        engineMode: AiEngineMode,
        settings: AppSettings,
        isInternetAvailable: Boolean,
        onStatusProgress: (ActiveAiSource) -> Unit = {}
    ): CommandResolution {
        val wakeResult = WakeWordParser.parse(
            rawText = rawInput,
            botName = settings.botName,
            requireWakeWord = settings.requireWakeWord
        )

        val commandText = when (wakeResult) {
            is WakeWordResult.MissingWakeWord -> {
                return CommandResolution.IgnoredNoWakeWord(wakeResult.botName)
            }
            is WakeWordResult.GreetingOnly -> {
                val source = when (engineMode) {
                    AiEngineMode.AUTO -> ActiveAiSource.AUTO_LLM
                    AiEngineMode.LLM -> ActiveAiSource.LLM_ONLY
                    AiEngineMode.ML -> ActiveAiSource.ML_ONLY
                }
                return CommandResolution.Greeting(reply = wakeResult.reply, source = source)
            }
            is WakeWordResult.Command -> wakeResult.commandText
        }

        return when (engineMode) {
            AiEngineMode.ML -> {
                offlineProcessor.process(
                    commandText = commandText,
                    source = ActiveAiSource.ML_ONLY,
                    settings = settings
                )
            }

            AiEngineMode.LLM -> {
                if (!isInternetAvailable && isRemoteUrl(settings.routerUrl)) {
                    return CommandResolution.Failed(
                        errorMessage = "Tidak ada koneksi internet untuk mengakses LLM.",
                        voiceReply = "Koneksi internet tidak tersedia untuk mode LLM.",
                        source = ActiveAiSource.LLM_ONLY
                    )
                }
                val result = llmClient.query(commandText, settings)
                result.fold(
                    onSuccess = { plan ->
                        CommandResolution.Executed(
                            actions = plan.actions,
                            narratedSteps = plan.steps,
                            voiceReply = plan.voiceReply,
                            source = ActiveAiSource.LLM_ONLY
                        )
                    },
                    onFailure = { error ->
                        val reason = summarizeError(error)
                        CommandResolution.Failed(
                            errorMessage = reason,
                            voiceReply = "Gagal menghubungi LLM: $reason",
                            source = ActiveAiSource.LLM_ONLY
                        )
                    }
                )
            }

            AiEngineMode.AUTO -> {
                onStatusProgress(ActiveAiSource.AUTO_TRYING_LLM)
                val quickBlockReason = checkQuickLlmUnavailableReason(settings, isInternetAvailable)
                if (quickBlockReason != null) {
                    return offlineProcessor.process(
                        commandText = commandText,
                        source = ActiveAiSource.AUTO_ML_FALLBACK,
                        settings = settings,
                        fallbackReason = quickBlockReason
                    )
                }

                val result = llmClient.query(commandText, settings)
                result.fold(
                    onSuccess = { plan ->
                        CommandResolution.Executed(
                            actions = plan.actions,
                            narratedSteps = plan.steps,
                            voiceReply = plan.voiceReply,
                            source = ActiveAiSource.AUTO_LLM
                        )
                    },
                    onFailure = { error ->
                        offlineProcessor.process(
                            commandText = commandText,
                            source = ActiveAiSource.AUTO_ML_FALLBACK,
                            settings = settings,
                            fallbackReason = summarizeError(error)
                        )
                    }
                )
            }
        }
    }

    private fun checkQuickLlmUnavailableReason(
        settings: AppSettings,
        isInternetAvailable: Boolean
    ): String? {
        if (settings.routerUrl.isBlank()) return "URL router belum diatur"
        if (settings.routerModel.isBlank()) return "Model router belum diatur"
        if (!isInternetAvailable && isRemoteUrl(settings.routerUrl)) {
            return "Tidak ada koneksi internet"
        }
        return null
    }

    private fun isRemoteUrl(url: String): Boolean {
        val lower = url.trim().lowercase()
        val isLocal = lower.contains("192.168.") ||
            lower.contains("10.") ||
            lower.contains("127.0.0.1") ||
            lower.contains("localhost") ||
            lower.contains(".local")
        return !isLocal
    }

    private fun summarizeError(error: Throwable): String {
        return when (error) {
            is UnknownHostException -> "Host router tidak terjangkau"
            is SocketTimeoutException -> "Koneksi ke router timeout"
            else -> error.message?.takeIf { it.isNotBlank() } ?: "LLM tidak dapat dihubungi"
        }
    }
}
