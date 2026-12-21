package com.jonathangunawan.smartcar.di

import android.content.Context
import com.jonathangunawan.smartcar.data.local.AlertOutboxStore
import com.jonathangunawan.smartcar.data.local.DataStoreSettingsRepository
import com.jonathangunawan.smartcar.data.local.OfflineCommandProcessor
import com.jonathangunawan.smartcar.data.local.SettingsRepository
import com.jonathangunawan.smartcar.data.local.SqliteAlertOutboxStore
import com.jonathangunawan.smartcar.data.local.TfliteIntentClassifier
import com.jonathangunawan.smartcar.data.remote.DatadogLogsClient
import com.jonathangunawan.smartcar.data.remote.LlmRouterClient
import com.jonathangunawan.smartcar.data.remote.TwilioWhatsAppClient
import com.jonathangunawan.smartcar.data.remote.WemosApiClient
import com.jonathangunawan.smartcar.data.remote.WemosWebSocketClient
import com.jonathangunawan.smartcar.data.repository.AlertDeliveryCoordinator
import com.jonathangunawan.smartcar.data.repository.CommandInterpreter
import com.jonathangunawan.smartcar.data.repository.DatadogLogPipeline
import com.jonathangunawan.smartcar.data.repository.SmartCarRepository
import com.jonathangunawan.smartcar.platform.AlertOutboxWorker
import com.jonathangunawan.smartcar.platform.NetworkSignalMonitor
import com.jonathangunawan.smartcar.platform.VoiceFeedbackManager
import kotlinx.coroutines.flow.first
import okhttp3.OkHttpClient
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val networkSignalMonitor: NetworkSignalMonitor by lazy {
        NetworkSignalMonitor(appContext)
    }

    val settingsRepository: SettingsRepository by lazy {
        DataStoreSettingsRepository(appContext)
    }

    private val wifiSocketFactory: SocketFactory by lazy {
        WifiFallbackSocketFactory {
            networkSignalMonitor.snapshot.value.wifiNetworkWithoutInternet?.socketFactory
        }
    }

    private val wemosOkHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(2500, TimeUnit.MILLISECONDS)
            .readTimeout(2500, TimeUnit.MILLISECONDS)
            .writeTimeout(2500, TimeUnit.MILLISECONDS)
            .socketFactory(wifiSocketFactory)
            .build()
    }

    private val wemosWsOkHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(3000, TimeUnit.MILLISECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(10, TimeUnit.SECONDS)
            .socketFactory(wifiSocketFactory)
            .build()
    }

    val wemosApiClient: WemosApiClient by lazy {
        WemosApiClient(wemosOkHttpClient)
    }

    val wemosWebSocketClient: WemosWebSocketClient by lazy {
        WemosWebSocketClient(wemosWsOkHttpClient)
    }

    val llmRouterClient: LlmRouterClient by lazy {
        LlmRouterClient()
    }

    val tfliteIntentClassifier: TfliteIntentClassifier by lazy {
        TfliteIntentClassifier(appContext.assets)
    }

    val offlineCommandProcessor: OfflineCommandProcessor by lazy {
        OfflineCommandProcessor(tfliteIntentClassifier)
    }

    val datadogLogsClient: DatadogLogsClient by lazy {
        DatadogLogsClient()
    }

    val datadogLogPipeline: DatadogLogPipeline by lazy {
        DatadogLogPipeline(
            logsClient = datadogLogsClient,
            settingsProvider = { settingsRepository.settingsFlow.first() }
        )
    }

    val smartCarRepository: SmartCarRepository by lazy {
        SmartCarRepository(
            wemosApi = wemosApiClient,
            wemosWs = wemosWebSocketClient,
            onLog = datadogLogPipeline::log
        )
    }

    val commandInterpreter: CommandInterpreter by lazy {
        CommandInterpreter(llmRouterClient, offlineCommandProcessor)
    }

    val voiceFeedbackManager: VoiceFeedbackManager by lazy {
        VoiceFeedbackManager(appContext)
    }

    val twilioWhatsAppClient: TwilioWhatsAppClient by lazy {
        TwilioWhatsAppClient()
    }

    val alertOutboxStore: AlertOutboxStore by lazy {
        SqliteAlertOutboxStore(appContext)
    }

    val alertDeliveryCoordinator: AlertDeliveryCoordinator by lazy {
        AlertDeliveryCoordinator(
            outboxStore = alertOutboxStore,
            twilioClient = twilioWhatsAppClient,
            settingsProvider = { settingsRepository.settingsFlow.first() },
            scheduleBackgroundFlush = { delayMs, _ ->
                AlertOutboxWorker.scheduleFlush(appContext, delayMs = delayMs)
            },
            onEventLog = datadogLogPipeline::log
        )
    }
}

/**
 * Mengarahkan trafik lokal Wemos melalui socketFactory Wi-Fi ketika HP terhubung ke AP
 * Wemos (tanpa internet) sementara data seluler aktif untuk LLM online.
 */
private class WifiFallbackSocketFactory(
    private val wifiSocketFactoryProvider: () -> SocketFactory?
) : SocketFactory() {
    private val defaultFactory = getDefault()

    private fun delegate(): SocketFactory = wifiSocketFactoryProvider() ?: defaultFactory

    override fun createSocket(): Socket = delegate().createSocket()

    override fun createSocket(host: String?, port: Int): Socket =
        delegate().createSocket(host, port)

    override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket =
        delegate().createSocket(host, port, localHost, localPort)

    override fun createSocket(host: InetAddress?, port: Int): Socket =
        delegate().createSocket(host, port)

    override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int): Socket =
        delegate().createSocket(address, port, localAddress, localPort)
}
