package com.instant.connectivity.ble

import android.content.Context
import com.instant.connectivity.LocalTransportLink
import com.instant.connectivity.TransportMode
import com.instant.connectivity.TransportSession
import com.instant.connectivity.TransportTarget
import javax.inject.Inject

/**
 * PRD §7 connection strategy step 3: BLE is only ever used to advertise/negotiate a short-lived
 * invitation or fallback details — "never as the bulk transfer channel except for a clearly
 * disclosed last-resort mode." Bulk payload always hands off to WFD/hotspot once negotiated.
 */
class BleControlTransportLink @Inject constructor(
    private val context: Context
) : LocalTransportLink {

    override val mode: TransportMode = TransportMode.BLE_CONTROL_ONLY

    override fun isSupported(): Boolean =
        context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_BLUETOOTH_LE)

    override suspend fun connect(target: TransportTarget): TransportSession {
        // TODO(android-instrumented-test): BluetoothLeAdvertiser / BluetoothLeScanner to
        // exchange the Invitation payload (core/protocol Invitation, serialized small enough
        // for a BLE GATT characteristic), then negotiate which bulk transport to hand off to.
        throw NotImplementedError("BLE control fallback requires a real device; see README.md")
    }
}
