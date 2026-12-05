package com.instant.connectivity.hotspot

import android.content.Context
import com.instant.connectivity.LocalTransportLink
import com.instant.connectivity.TransportMode
import com.instant.connectivity.TransportSession
import com.instant.connectivity.TransportTarget
import javax.inject.Inject

/**
 * PRD §7 connection strategy step 2: fallback when Wi-Fi Direct negotiation fails/unreliable.
 * Same "structurally real, behaviorally TODO" treatment as WifiDirectTransportLink — see that
 * file's header for why, and connectivity/README.md for the device-lab test plan.
 */
class LocalHotspotTransportLink @Inject constructor(
    private val context: Context
) : LocalTransportLink {

    override val mode: TransportMode = TransportMode.LOCAL_HOTSPOT

    override fun isSupported(): Boolean =
        android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O

    override suspend fun connect(target: TransportTarget): TransportSession {
        // TODO(android-instrumented-test): WifiManager.LocalOnlyHotspotCallback ->
        // startLocalOnlyHotspot, hand the SSID/passphrase to the QR invitation's connection
        // hints (never shown as raw text unless the platform forces it, per PRD §7 step 4),
        // then accept the receiver's socket connection on a ServerSocket.
        throw NotImplementedError("LocalOnlyHotspot fallback requires a real device; see README.md")
    }
}
