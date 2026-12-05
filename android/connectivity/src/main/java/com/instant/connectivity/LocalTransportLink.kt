package com.instant.connectivity

import kotlinx.coroutines.flow.Flow

/**
 * PRD backlog item 17: "Implement local transport adapter behind an interface; start with
 * controlled Wi-Fi Direct test path." Everything above this interface (pairing, protocol,
 * transfer engine) is transport-agnostic — it only needs to send/receive byte frames over
 * *some* direct local link. Swapping Wi-Fi Direct for LocalOnlyHotspot or a future transport
 * never touches core/*.
 */
interface LocalTransportLink {

    /** Connection strategy order per PRD §7 "Connection strategy": WFD -> Hotspot -> BLE-control-only. */
    val mode: TransportMode

    suspend fun connect(target: TransportTarget): TransportSession

    /** True if this transport is usable on the current device/OS version/OEM stack. */
    fun isSupported(): Boolean
}

enum class TransportMode { WIFI_DIRECT, LOCAL_HOTSPOT, BLE_CONTROL_ONLY }

data class TransportTarget(
    val deviceAddress: String,
    val connectionHints: Map<String, String> = emptyMap()
)

interface TransportSession {
    val events: Flow<TransportEvent>
    suspend fun send(frame: ByteArray)
    suspend fun close()
}

sealed class TransportEvent {
    data class FrameReceived(val bytes: ByteArray) : TransportEvent()
    object Connected : TransportEvent()
    data class Disconnected(val reason: String) : TransportEvent()
    data class Error(val throwable: Throwable) : TransportEvent()
}

/**
 * Tries transports in the PRD-mandated order and falls over to the next one on failure.
 * This is the only place that encodes "Wi-Fi Direct preferred, hotspot fallback, BLE last resort".
 */
class TransportNegotiator(private val transports: List<LocalTransportLink>) {

    suspend fun connectBestAvailable(target: TransportTarget): TransportSession {
        val ordered = transports
            .filter { it.isSupported() }
            .sortedBy {
                when (it.mode) {
                    TransportMode.WIFI_DIRECT -> 0
                    TransportMode.LOCAL_HOTSPOT -> 1
                    TransportMode.BLE_CONTROL_ONLY -> 2
                }
            }
        var lastError: Throwable? = null
        for (transport in ordered) {
            try {
                return transport.connect(target)
            } catch (t: Throwable) {
                lastError = t
            }
        }
        throw IllegalStateException("no transport succeeded", lastError)
    }
}
