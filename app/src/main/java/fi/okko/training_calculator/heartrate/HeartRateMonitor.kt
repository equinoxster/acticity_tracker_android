package fi.okko.training_calculator.heartrate

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

class HeartRateMonitor(private val context: Context) {
    private val serviceUuid: UUID = UUID.fromString("0000180D-0000-1000-8000-00805f9b34fb")
    private val measurementUuid: UUID = UUID.fromString("00002A37-0000-1000-8000-00805f9b34fb")
    private val cccdUuid: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    private val bluetoothManager: BluetoothManager? = context.getSystemService(BluetoothManager::class.java)
    private val adapter: BluetoothAdapter? get() = bluetoothManager?.adapter
    private val scanner: BluetoothLeScanner? get() = adapter?.bluetoothLeScanner

    private var gatt: BluetoothGatt? = null
    private var scanCallback: ScanCallback? = null
    private val discoveredDevicesByAddress = linkedMapOf<String, HeartRateDevice>()

    private val _state = MutableStateFlow(
        HeartRateMonitorState(
            isBluetoothAvailable = adapter != null,
            statusMessage = if (adapter == null) "Bluetooth not available." else null
        )
    )
    val state: StateFlow<HeartRateMonitorState> = _state.asStateFlow()

    fun connect() {
        startDeviceDiscovery()
    }

    /**
     * Silently attempts to connect to an already-paired HR sensor. Used automatically
     * when the user starts a workout/HIIT/run — no UI feedback unless connection succeeds,
     * and a no-op if already connected or no paired device is known.
     */
    fun connectPairedIfAvailable() {
        if (_state.value.isConnected || _state.value.isConnecting || _state.value.isScanning) return
        if (adapter == null) return
        if (!hasBluetoothPermissions()) return
        val pairedDevice = firstPairedHrDevice() ?: return
        connectToDevice(pairedDevice)
    }

    fun startDeviceDiscovery() {
        if (adapter == null) {
            _state.value = _state.value.copy(
                isBluetoothAvailable = false,
                isScanning = false,
                isConnecting = false,
                isConnected = false,
                statusMessage = "Bluetooth not available."
            )
            return
        }
        if (!hasBluetoothPermissions()) {
            _state.value = _state.value.copy(
                statusMessage = "Bluetooth permission is required.",
                isScanning = false,
                isConnecting = false
            )
            return
        }
        refreshPairedDevices()
        startScan()
    }

    fun connectToDevice(address: String) {
        if (adapter == null) {
            _state.value = _state.value.copy(statusMessage = "Bluetooth not available.")
            return
        }
        if (!hasBluetoothPermissions()) {
            _state.value = _state.value.copy(statusMessage = "Bluetooth permission is required.")
            return
        }
        val device = findDeviceByAddress(address) ?: run {
            _state.value = _state.value.copy(statusMessage = "Device not found.")
            return
        }
        disconnect()
        connectToDevice(device)
    }

    fun pairDevice(address: String) {
        if (adapter == null) {
            _state.value = _state.value.copy(statusMessage = "Bluetooth not available.")
            return
        }
        if (!hasBluetoothPermissions()) {
            _state.value = _state.value.copy(statusMessage = "Bluetooth permission is required.")
            return
        }
        val device = findDeviceByAddress(address) ?: run {
            _state.value = _state.value.copy(statusMessage = "Device not found.")
            return
        }
        val started = try {
            if (device.bondState == BluetoothDevice.BOND_BONDED) {
                refreshPairedDevices()
                _state.value = _state.value.copy(statusMessage = "Device already paired.")
                return
            }
            device.createBond()
        } catch (_: SecurityException) {
            _state.value = _state.value.copy(statusMessage = "Bluetooth permission denied.")
            return
        }
        if (!started) {
            _state.value = _state.value.copy(statusMessage = "Pairing could not be started.")
            return
        }
        refreshPairedDevices()
        _state.value = _state.value.copy(statusMessage = "Pairing request sent. Confirm it in the system dialog.")
    }

    fun disconnect() {
        stopScan()
        finishDisconnect("Heart-rate monitor disconnected.")
    }

    private fun startScan() {
        val leScanner = scanner
        if (leScanner == null) {
            _state.value = _state.value.copy(
                isScanning = false,
                statusMessage = "Bluetooth LE scanner unavailable."
            )
            return
        }
        stopScan()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                upsertDiscoveredDevice(result.device)
            }

            override fun onScanFailed(errorCode: Int) {
                stopScan()
                _state.value = _state.value.copy(
                    isScanning = false,
                    isConnecting = false,
                    statusMessage = "Heart-rate scan failed ($errorCode)."
                )
            }
        }
        scanCallback = callback
        _state.value = _state.value.copy(
            isScanning = true,
            isConnecting = false,
            statusMessage = "Scanning for heart-rate monitors…"
        )
        try {
            leScanner.startScan(
                listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(serviceUuid)).build()),
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),
                callback
            )
        } catch (_: SecurityException) {
            stopScan()
            _state.value = _state.value.copy(
                isScanning = false,
                statusMessage = "Bluetooth permission denied."
            )
        }
    }

    private fun stopScan() {
        val callback = scanCallback ?: return
        scanCallback = null
        try {
            scanner?.stopScan(callback)
        } catch (_: SecurityException) {
            _state.value = _state.value.copy(statusMessage = "Bluetooth permission denied.")
        }
    }

    private fun connectToDevice(device: BluetoothDevice) {
        stopScan()
        if (!hasBluetoothPermissions()) {
            _state.value = _state.value.copy(
                isScanning = false,
                isConnecting = false,
                statusMessage = "Bluetooth permission denied."
            )
            return
        }
        try {
            val name = device.name
            _state.value = _state.value.copy(
                isScanning = false,
                isConnecting = true,
                isConnected = false,
                currentHeartRateBpm = null,
                deviceAddress = device.address,
                deviceName = name ?: device.address,
                statusMessage = "Connecting to ${name ?: "monitor"}…"
            )
            gatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
            } else {
                device.connectGatt(context, false, gattCallback)
            }
        } catch (_: SecurityException) {
            _state.value = _state.value.copy(
                isScanning = false,
                isConnecting = false,
                statusMessage = "Bluetooth permission denied."
            )
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothGatt.STATE_CONNECTED) {
                _state.value = _state.value.copy(
                    isConnecting = true,
                    isConnected = false,
                    statusMessage = "Discovering heart-rate service…"
                )
                try {
                    gatt.discoverServices()
                } catch (_: SecurityException) {
                    finishDisconnect("Bluetooth permission denied.")
                }
                return
            }
            finishDisconnect("Heart-rate monitor disconnected.")
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            val service: BluetoothGattService? = gatt.getService(serviceUuid)
            val characteristic: BluetoothGattCharacteristic? = service?.getCharacteristic(measurementUuid)
            if (characteristic == null) {
                finishDisconnect("Heart-rate service not found.")
                return
            }
            try {
                gatt.setCharacteristicNotification(characteristic, true)
                val descriptor = characteristic.getDescriptor(cccdUuid)
                if (descriptor != null) {
                    descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    gatt.writeDescriptor(descriptor)
                }
                _state.value = _state.value.copy(
                    isConnecting = false,
                    isConnected = true,
                    statusMessage = "Heart-rate monitor connected."
                )
            } catch (_: SecurityException) {
                finishDisconnect("Bluetooth permission denied.")
            }
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (characteristic.uuid != measurementUuid) return
            val bytes = characteristic.value ?: return
            val bpm = parseHeartRate(bytes) ?: return
            _state.value = _state.value.copy(
                isConnected = true,
                isConnecting = false,
                isScanning = false,
                currentHeartRateBpm = bpm,
                statusMessage = "Heart-rate monitor connected."
            )
        }
    }

    private fun finishDisconnect(message: String) {
        val current = gatt
        gatt = null
        val status = try {
            current?.close()
            message
        } catch (_: SecurityException) {
            "Bluetooth permission denied."
        }
        _state.value = _state.value.copy(
            isScanning = false,
            isConnecting = false,
            isConnected = false,
            currentHeartRateBpm = null,
            deviceAddress = null,
            deviceName = null,
            statusMessage = status
        )
        refreshPairedDevices()
    }

    private fun parseHeartRate(data: ByteArray): Int? {
        if (data.isEmpty()) return null
        val flags = data[0].toInt()
        return if ((flags and 0x01) == 0) {
            data.getOrNull(1)?.toInt()?.and(0xFF)
        } else {
            if (data.size < 3) null else ((data[2].toInt() and 0xFF) shl 8) or (data[1].toInt() and 0xFF)
        }
    }

    private fun refreshPairedDevices() {
        if (adapter == null) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        adapter?.bondedDevices?.forEach { device ->
            upsertDiscoveredDevice(device)
        }
        publishDiscoveredDevices()
    }

    private fun upsertDiscoveredDevice(device: BluetoothDevice) {
        val name: String?
        val paired: Boolean
        try {
            name = device.name
            paired = device.bondState == BluetoothDevice.BOND_BONDED
        } catch (_: SecurityException) {
            stopScan()
            _state.value = _state.value.copy(
                isScanning = false,
                statusMessage = "Bluetooth permission denied."
            )
            return
        }
        val previous = discoveredDevicesByAddress[device.address]
        discoveredDevicesByAddress[device.address] = HeartRateDevice(
            address = device.address,
            name = if (!name.isNullOrBlank()) name else previous?.name,
            isPaired = paired
        )
        publishDiscoveredDevices()
    }

    private fun publishDiscoveredDevices() {
        val sorted = discoveredDevicesByAddress.values
            .sortedWith(
                compareByDescending<HeartRateDevice> { it.isPaired }
                    .thenBy { (it.name ?: "~").lowercase() }
                    .thenBy { it.address }
            )
        _state.value = _state.value.copy(discoveredDevices = sorted)
    }

    private fun findDeviceByAddress(address: String): BluetoothDevice? {
        if (address.isBlank()) return null
        return try {
            adapter?.getRemoteDevice(address)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    /**
     * Returns the best-matching paired HR sensor:
     * 1. Any device whose name contains "polar" or "h10" (case-insensitive) — Polar H10 always matches
     * 2. Any device whose cached Classic-BT UUID list includes the HR service (0x180D)
     *
     * getUuids() is unreliable for BLE-only devices until they have been connected at least once via
     * Classic BT SDP, so the name check is the primary heuristic.
     */
    private fun firstPairedHrDevice(): BluetoothDevice? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        val bonded = adapter?.bondedDevices ?: return null

        // Primary: match by device name (works reliably for Polar H10)
        val byName = bonded.firstOrNull { device ->
            val name = try { device.name?.lowercase() } catch (_: SecurityException) { null } ?: return@firstOrNull false
            name.contains("polar") || name.contains("h10") || name.contains("heart rate")
        }
        if (byName != null) return byName

        // Fallback: match by cached UUID (works when SDP cache is populated)
        return bonded.firstOrNull { device ->
            try {
                device.getUuids()?.any { parcel ->
                    parcel.uuid.toString().uppercase().startsWith("0000180D")
                } == true
            } catch (_: SecurityException) {
                false
            }
        }
    }

    private fun hasBluetoothPermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_SCAN
            ) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.BLUETOOTH_CONNECT
                ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        }
    }
}
