package com.instant.connectivity.wifidirect

import android.content.Context
import android.net.wifi.p2p.WifiP2pManager
import com.instant.connectivity.LocalTransportLink
import com.instant.connectivity.TransportMode
import com.instant.connectivity.TransportSession
import com.instant.connectivity.TransportTarget
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * PRD §7 connection strategy step 1: preferred transport when supported and permissions allow.
 *
 * NOTE ON SCOPE: this file is a structurally-complete adapter shell wired the way the real
 * implementation should be (WifiP2pManager channel, group negotiation, socket handoff to a
 * TLS-wrapped stream). The actual WifiP2pManager callback plumbing needs a real Android
 * device/emulator to exercise — it is intentionally left as TODOs with the exact Android APIs
 * named, rather than faked, so nothing here gives a false sense of test coverage. See
 * connectivity/README.md for the manual/instrumented test plan (PRD §10 "Testing strategy").
 */
class WifiDirectTransportLink @Inject constructor(
    private val context: Context,
    private val wifiP2pManager: WifiP2pManager?
) : LocalTransportLink {

    override val mode: TransportMode = TransportMode.WIFI_DIRECT

    override fun isSupported(): Boolean {
        val hasHardware = context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_WIFI_DIRECT)
        return wifiP2pManager != null && hasHardware
    }

    override suspend fun connect(target: TransportTarget): TransportSession {
        val manager = wifiP2pManager ?: throw IllegalStateException("Wi-Fi Direct unavailable")
        val channel = manager.initialize(context, context.mainLooper, null)

        // TODO(android-instrumented-test): WifiP2pConfig -> manager.connect(channel, config, actionListener),
        // then register a BroadcastReceiver for WIFI_P2P_CONNECTION_CHANGED_ACTION to obtain the
        // WifiP2pInfo (group owner address), then open a Socket/ServerSocket on that address and
        // wrap it with the TLS 1.3 framing from :core:protocol. This requires a physical Wi-Fi
        // Direct capable device pair per PRD "Device-lab matrix" — not reproducible in a
        // sandboxed CI container, which is why it is not asserted by the smoke tests in
        // core/smoketest.
        return connectAwaitingGroupNegotiation(manager, channel, target)
    }

    private suspend fun connectAwaitingGroupNegotiation(
        manager: WifiP2pManager,
        channel: WifiP2pManager.Channel,
        target: TransportTarget
    ): TransportSession = suspendCancellableCoroutine { cont ->
        // Placeholder completion path — real implementation resumes `cont` from the
        // WifiP2pManager.ActionListener + BroadcastReceiver pair described above.
        cont.resumeWithException(
            NotImplementedError(
                "Wi-Fi Direct group negotiation requires a real Android device; " +
                    "see connectivity/README.md for the instrumented test that exercises this path."
            )
        )
    }
}

/** Minimal in-memory session used by unit tests that don't need a real socket. */
class InMemoryTransportSession : TransportSession {
    private val flow = MutableSharedFlow<com.instant.connectivity.TransportEvent>(extraBufferCapacity = 64)
    override val events = flow
    override suspend fun send(frame: ByteArray) {
        flow.emit(com.instant.connectivity.TransportEvent.FrameReceived(frame))
    }
    override suspend fun close() {
        flow.emit(com.instant.connectivity.TransportEvent.Disconnected("closed"))
    }
}
