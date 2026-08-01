package fi.okko.training_calculator.heartrate

data class HeartRateMonitorState(
    val isBluetoothAvailable: Boolean = true,
    val isScanning: Boolean = false,
    val isConnecting: Boolean = false,
    val isConnected: Boolean = false,
    val deviceAddress: String? = null,
    val deviceName: String? = null,
    val currentHeartRateBpm: Int? = null,
    val statusMessage: String? = null,
    val discoveredDevices: List<HeartRateDevice> = emptyList()
)
