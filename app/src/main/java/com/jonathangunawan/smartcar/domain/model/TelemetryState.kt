package com.jonathangunawan.smartcar.domain.model

import androidx.compose.runtime.Immutable

enum class SignalQuality(val label: String, val bars: Int) {
    NONE("Terputus", 0),
    WEAK("Lemah", 1),
    FAIR("Cukup", 2),
    GOOD("Baik", 3),
    EXCELLENT("Sangat Baik", 4);

    companion object {
        fun fromRssiDbm(
            rssiDbm: Int,
            previous: SignalQuality = NONE
        ): SignalQuality {
            val goodToFairFloor = if (previous == GOOD) -70 else -67
            val fairToWeakFloor = if (previous == FAIR) -81 else -78
            val excellentFloor = if (previous == EXCELLENT) -58 else -55
            return when {
                rssiDbm >= excellentFloor -> EXCELLENT
                rssiDbm >= goodToFairFloor -> GOOD
                rssiDbm >= fairToWeakFloor -> FAIR
                else -> WEAK
            }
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

@Immutable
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
            wemosRssiDbm != null && androidRssiDbm != null -> minOf(wemosRssiDbm, androidRssiDbm)
            wemosRssiDbm != null -> wemosRssiDbm
            androidRssiDbm != null -> androidRssiDbm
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
            transportLabel: String,
            previousQuality: SignalQuality = SignalQuality.NONE
        ): SignalStatus {
            val validWemosRssi = wemosRssiDbm?.takeIf { it in -120..-1 }
            val validAndroidRssi = androidRssiDbm?.takeIf { it in -120..-1 }
            val effectiveDbm = when {
                validWemosRssi != null && validAndroidRssi != null -> minOf(validWemosRssi, validAndroidRssi)
                validWemosRssi != null -> validWemosRssi
                validAndroidRssi != null -> validAndroidRssi
                else -> null
            }
            val quality = when {
                !isConnected -> SignalQuality.NONE
                effectiveDbm != null -> SignalQuality.fromRssiDbm(effectiveDbm, previousQuality)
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

@Immutable
data class TelemetryState(
    val isConnected: Boolean = false,
    val distanceCm: Int = 0,
    val robotMode: RobotMode = RobotMode.MANUAL,
    val lampOn: Boolean = false,
    val autoDimOn: Boolean = false,
    val speed: Int = 220,
    val wemosIp: String = "",
    val wifiMode: String = "--",
    val freeHeapBytes: Long? = null,
    val transportMode: WemosTransportMode = WemosTransportMode.DISCONNECTED,
    val signal: SignalStatus = SignalStatus.DISCONNECTED,
    val lastError: String? = null
)
