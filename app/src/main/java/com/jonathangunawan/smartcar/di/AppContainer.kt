package com.jonathangunawan.smartcar.di

import android.content.Context
import com.jonathangunawan.smartcar.data.local.DataStoreSettingsRepository
import com.jonathangunawan.smartcar.data.local.OfflineCommandProcessor
import com.jonathangunawan.smartcar.data.local.SettingsRepository
import com.jonathangunawan.smartcar.data.local.TfliteIntentClassifier
import com.jonathangunawan.smartcar.data.remote.LlmRouterClient
import com.jonathangunawan.smartcar.data.remote.WemosApiClient
import com.jonathangunawan.smartcar.data.remote.WemosWebSocketClient
import com.jonathangunawan.smartcar.data.repository.CommandInterpreter
import com.jonathangunawan.smartcar.data.repository.SmartCarRepository
import com.jonathangunawan.smartcar.platform.NetworkSignalMonitor
import com.jonathangunawan.smartcar.platform.VoiceFeedbackManager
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

    val smartCarRepository: SmartCarRepository by lazy {
        SmartCarRepository(wemosApiClient, wemosWebSocketClient)
    }

    val commandInterpreter: CommandInterpreter by lazy {
        CommandInterpreter(llmRouterClient, offlineCommandProcessor)
    }

    val voiceFeedbackManager: VoiceFeedbackManager by lazy {
        VoiceFeedbackManager(appContext)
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
