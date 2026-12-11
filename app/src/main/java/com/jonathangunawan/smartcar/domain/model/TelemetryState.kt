package com.jonathangunawan.smartcar.domain.model

enum class SignalQuality(val label: String, val bars: Int) {
    NONE("Terputus", 0),
    WEAK("Lemah", 1),
    FAIR("Cukup", 2),
    GOOD("Baik", 3),
    EXCELLENT("Sangat Baik", 4);

    companion object {
        fun fromRssiDbm(rssiDbm: Int): SignalQuality = when {
            rssiDbm >= -55 -> EXCELLENT
            rssiDbm >= -67 -> GOOD
            rssiDbm >= -78 -> FAIR
            else -> WEAK
        }

        fun fromLatencyMs(latencyMs: Long): SignalQuality = when {
            latencyMs <= 45L -> EXCELLENT
            latencyMs <= 120L -> GOOD
            latencyMs <= 280L -> FAIR
            else -> WEAK
        }
    }
}

enum class WemosTransportMode(val shortLabel: String) {
    DISCONNECTED("Offline"),
    WEBSOCKET("WS"),
    HTTP("HTTP")
}

data class SignalStatus(
    val quality: SignalQuality = SignalQuality.NONE,
    val androidRssiDbm: Int? = null,
    val wemosRssiDbm: Int? = null,
    val latencyMs: Long? = null,
    val wifiMode: String = "--",
    val transportLabel: String = "Offline"
) {
    val primaryDbm: Int?
        get() = when {
            wemosRssiDbm != null && wemosRssiDbm < 0 -> wemosRssiDbm
            androidRssiDbm != null && androidRssiDbm < 0 -> androidRssiDbm
            else -> null
        }

    companion object {
        val DISCONNECTED = SignalStatus()

        fun evaluate(
            isConnected: Boolean,
            androidRssiDbm: Int?,
            wemosRssiDbm: Int?,
            latencyMs: Long?,
            wifiMode: String,
            transportLabel: String
        ): SignalStatus {
            val validWemosRssi = wemosRssiDbm?.takeIf { it < 0 }
            val validAndroidRssi = androidRssiDbm?.takeIf { it < 0 }
            val quality = when {
                !isConnected -> SignalQuality.NONE
                validWemosRssi != null && validAndroidRssi != null -> {
                    val bottleneck = minOf(validWemosRssi, validAndroidRssi)
                    SignalQuality.fromRssiDbm(bottleneck)
                }
                validWemosRssi != null -> SignalQuality.fromRssiDbm(validWemosRssi)
                validAndroidRssi != null -> SignalQuality.fromRssiDbm(validAndroidRssi)
                latencyMs != null -> SignalQuality.fromLatencyMs(latencyMs)
                else -> SignalQuality.FAIR
            }
            return SignalStatus(
                quality = quality,
                androidRssiDbm = validAndroidRssi,
                wemosRssiDbm = validWemosRssi,
                latencyMs = latencyMs,
                wifiMode = wifiMode,
                transportLabel = transportLabel
            )
        }
    }
}

data class TelemetryState(
    val isConnected: Boolean = false,
    val distanceCm: Int = 0,
    val robotMode: RobotMode = RobotMode.MANUAL,
    val lampOn: Boolean = false,
    val speed: Int = 220,
    val wemosIp: String = "",
    val wifiMode: String = "--",
    val freeHeapBytes: Long? = null,
    val transportMode: WemosTransportMode = WemosTransportMode.DISCONNECTED,
    val signal: SignalStatus = SignalStatus.DISCONNECTED,
    val lastError: String? = null
)
