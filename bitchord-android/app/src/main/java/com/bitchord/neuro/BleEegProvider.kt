package com.bitchord.neuro

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Normalized 5-band cortical power reading from a BLE GATT EEG headband (e.g. Muse / OpenBCI /
 * NeuroSky GATT service). When [isConnected] is true and [signalQuality] >= 0.4, NeuroChord's
 * brainwave estimator automatically upgrades from *Acoustic Proxy Mode* to *Live EEG Closed-Loop Mode*.
 */
data class BleEegReading(
    val isConnected: Boolean = false,
    val deviceName: String? = null,
    val signalQuality: Float = 0f,
    val deltaPower: Float = 0f,
    val thetaPower: Float = 0f,
    val alphaPower: Float = 0f,
    val betaPower: Float = 0f,
    val gammaPower: Float = 0f,
    val timestampMs: Long = 0L,
)

interface BleEegProvider {
    val latestReading: StateFlow<BleEegReading>
    fun startScanAndConnect()
    fun disconnect()
}

/**
 * Default GATT-ready stub implementation. Returns disconnected state so the app operates
 * seamlessly in Acoustic Proxy Mode until a physical BLE EEG headband is paired.
 */
class StubBleEegProvider : BleEegProvider {
    private val _reading = MutableStateFlow(BleEegReading(isConnected = false))
    override val latestReading: StateFlow<BleEegReading> = _reading.asStateFlow()

    override fun startScanAndConnect() {
        // Ready for BluetoothGattCallback integration with standard EEG GATT UUIDs.
    }

    override fun disconnect() {
        _reading.value = BleEegReading(isConnected = false)
    }
}
