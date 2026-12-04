package com.beamlocal.app.features.discovery

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import com.beamlocal.app.core.AppRegistry
import com.beamlocal.app.core.PeerDevice
import com.beamlocal.app.core.PermissionHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class BleDiscovery(private val trustStore: TrustStore) {
    companion object {
        private const val MANUF_ID_CHUNK0 = 0x4744 // "GD"
        private const val MANUF_ID_CHUNK1 = 0x4745 // "GE"
        private const val PROTO_VERSION: Byte = 0x01
        private const val MAX_CHUNK_DATA = 20 // 3-byte header + 20-byte data = 23B (safe in 31B legacy BLE packet)
        private const val MAX_TOTAL_DATA = MAX_CHUNK_DATA * 2
        private const val SEP: Char = '\u001F'
        private const val BLE_PEER_TIMEOUT_MS = 10_000L
    }

    private data class PartialAdv(
        var idKey: String = "",
        var chunk0: ByteArray? = null,
        var chunk1: ByteArray? = null,
        var updatedMs: Long = 0L
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var pruneJob: Job? = null

    private val _blePeers = MutableStateFlow<List<PeerDevice>>(emptyList())
    val blePeers: StateFlow<List<PeerDevice>> = _blePeers.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _isAdvertising = MutableStateFlow(false)
    val isAdvertising: StateFlow<Boolean> = _isAdvertising.asStateFlow()

    private val partials = ConcurrentHashMap<String, PartialAdv>()

    private var scanner: BluetoothLeScanner? = null
    private var advertiser: BluetoothLeAdvertiser? = null
    private var activeScanCallback: ScanCallback? = null
    private var activeAdvCallback: AdvertiseCallback? = null

    @SuppressLint("MissingPermission")
    @Synchronized
    fun startScanning(context: Context): Boolean {
        if (_isScanning.value) return true
        val app = context.applicationContext
        if (!PermissionHelper.hasBleScanPermissions(app) || !PermissionHelper.isBluetoothEnabled(app)) {
            return false
        }
        val bm = app.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return false
        val bleScanner = bm.adapter?.bluetoothLeScanner ?: return false

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                handleScanResult(result)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach { handleScanResult(it) }
            }

            override fun onScanFailed(errorCode: Int) {
                _isScanning.value = false
            }
        }

        return runCatching {
            bleScanner.startScan(emptyList(), settings, callback)
            scanner = bleScanner
            activeScanCallback = callback
            _isScanning.value = true
            startPruneLoop()
            true
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    @Synchronized
    fun stopScanning() {
        pruneJob?.cancel()
        pruneJob = null
        val cb = activeScanCallback
        val sc = scanner
        activeScanCallback = null
        scanner = null
        _isScanning.value = false
        if (cb != null && sc != null) {
            runCatching { sc.stopScan(cb) }
        }
        partials.clear()
        _blePeers.value = emptyList()
    }

    @SuppressLint("MissingPermission")
    @Synchronized
    fun startAdvertising(context: Context, ssid: String, passphrase: String): Boolean {
        stopAdvertising()
        val app = context.applicationContext
        if (!PermissionHelper.hasBleAdvertisePermissions(app) || !PermissionHelper.isBluetoothEnabled(app)) {
            return false
        }
        val bm = app.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return false
        val adv = bm.adapter?.bluetoothLeAdvertiser ?: return false

        val idBytes = shortIdBytes(trustStore.deviceId.value)
        val payload = encodeCredentials(ssid, passphrase, trustStore.deviceAlias.value)
        val c0Len = minOf(payload.size, MAX_CHUNK_DATA)
        val c0Data = payload.copyOfRange(0, c0Len)
        val c1Data = if (payload.size > MAX_CHUNK_DATA) {
            payload.copyOfRange(MAX_CHUNK_DATA, payload.size)
        } else {
            ByteArray(0)
        }

        val packet0 = ByteArray(3 + c0Data.size).apply {
            this[0] = PROTO_VERSION
            this[1] = idBytes[0]
            this[2] = idBytes[1]
            c0Data.copyInto(this, destinationOffset = 3)
        }
        val packet1 = ByteArray(3 + c1Data.size).apply {
            this[0] = PROTO_VERSION
            this[1] = idBytes[0]
            this[2] = idBytes[1]
            c1Data.copyInto(this, destinationOffset = 3)
        }

        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(false)
            .build()

        val advData = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addManufacturerData(MANUF_ID_CHUNK0, packet0)
            .build()

        val scanResp = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addManufacturerData(MANUF_ID_CHUNK1, packet1)
            .build()

        val callback = object : AdvertiseCallback() {
            override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
                _isAdvertising.value = true
            }

            override fun onStartFailure(errorCode: Int) {
                _isAdvertising.value = false
            }
        }

        return runCatching {
            adv.startAdvertising(settings, advData, scanResp, callback)
            advertiser = adv
            activeAdvCallback = callback
            _isAdvertising.value = true
            true
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    @Synchronized
    fun stopAdvertising() {
        val cb = activeAdvCallback
        val adv = advertiser
        activeAdvCallback = null
        advertiser = null
        _isAdvertising.value = false
        if (cb != null && adv != null) {
            runCatching { adv.stopAdvertising(cb) }
        }
    }

    private fun handleScanResult(result: ScanResult) {
        val record = result.scanRecord ?: return
        val m0 = record.getManufacturerSpecificData(MANUF_ID_CHUNK0)
        val m1 = record.getManufacturerSpecificData(MANUF_ID_CHUNK1)
        if (m0 == null && m1 == null) return

        val addr = result.device?.address ?: return
        val now = System.currentTimeMillis()
        val entry = partials.computeIfAbsent(addr) { PartialAdv() }

        synchronized(entry) {
            if (m0 != null && m0.size >= 3 && m0[0] == PROTO_VERSION) {
                val idHex = "%02x%02x".format(m0[1], m0[2])
                if (idHex == shortIdHex(trustStore.deviceId.value)) return
                if (entry.idKey != idHex) {
                    entry.idKey = idHex
                    entry.chunk1 = null
                }
                entry.chunk0 = m0.copyOfRange(3, m0.size)
                entry.updatedMs = now
            }
            if (m1 != null && m1.size >= 3 && m1[0] == PROTO_VERSION) {
                val idHex = "%02x%02x".format(m1[1], m1[2])
                if (idHex == shortIdHex(trustStore.deviceId.value)) return
                if (entry.idKey == idHex || entry.idKey.isEmpty()) {
                    entry.idKey = idHex
                    entry.chunk1 = m1.copyOfRange(3, m1.size)
                    entry.updatedMs = now
                }
            }

            val c0 = entry.chunk0 ?: return
            val c1 = entry.chunk1 ?: return
            val fullBytes = ByteArray(c0.size + c1.size).apply {
                c0.copyInto(this, 0)
                c1.copyInto(this, c0.size)
            }
            val decoded = String(fullBytes, Charsets.UTF_8)
            val parts = decoded.split(SEP)
            if (parts.size < 2) return
            val ssid = parts[0].trim()
            val pass = parts[1].trim()
            val alias = parts.getOrNull(2)?.trim().orEmpty().ifEmpty { ssid }
            if (ssid.isEmpty() || pass.length < 8) return

            val blePeerId = "direct_${entry.idKey}"
            val peer = PeerDevice(
                deviceId = blePeerId,
                alias = alias,
                ip = "",
                port = AppRegistry.SERVER_PORT,
                lastSeenMs = now,
                isTrusted = false,
                isReady = true,
                isDirectHotspot = true,
                directSsid = ssid,
                directPass = pass
            )

            val next = (_blePeers.value.filterNot { it.deviceId == blePeerId || it.directSsid == ssid } + peer)
                .filter { now - it.lastSeenMs <= BLE_PEER_TIMEOUT_MS }
            _blePeers.value = next
        }
    }

    private fun startPruneLoop() {
        pruneJob?.cancel()
        pruneJob = scope.launch {
            while (isActive && _isScanning.value) {
                delay(2500L)
                val now = System.currentTimeMillis()
                partials.entries.removeIf { now - it.value.updatedMs > BLE_PEER_TIMEOUT_MS }
                val kept = _blePeers.value.filter { now - it.lastSeenMs <= BLE_PEER_TIMEOUT_MS }
                if (kept.size != _blePeers.value.size) {
                    _blePeers.value = kept
                }
            }
        }
    }

    private fun encodeCredentials(ssid: String, pass: String, alias: String): ByteArray {
        val cleanSsid = ssid.replace(SEP, ' ').trim()
        val cleanPass = pass.replace(SEP, ' ').trim()
        val cleanAlias = alias.replace(SEP, ' ').trim()
        val prefixBytes = "$cleanSsid$SEP$cleanPass$SEP".toByteArray(Charsets.UTF_8)
        if (prefixBytes.size >= MAX_TOTAL_DATA) {
            return "$cleanSsid$SEP$cleanPass".toByteArray(Charsets.UTF_8).take(MAX_TOTAL_DATA).toByteArray()
        }
        val remaining = MAX_TOTAL_DATA - prefixBytes.size
        val aliasBytes = trimUtf8(cleanAlias, remaining)
        return prefixBytes + aliasBytes
    }

    private fun trimUtf8(text: String, maxBytes: Int): ByteArray {
        if (maxBytes <= 0) return ByteArray(0)
        val full = text.toByteArray(Charsets.UTF_8)
        if (full.size <= maxBytes) return full
        var len = text.length
        while (len > 0) {
            val candidate = text.substring(0, len).toByteArray(Charsets.UTF_8)
            if (candidate.size <= maxBytes) return candidate
            len--
        }
        return ByteArray(0)
    }

    private fun shortIdBytes(deviceId: String): ByteArray {
        val clean = deviceId.replace("-", "").lowercase()
        if (clean.length >= 4) {
            val parsed = runCatching {
                byteArrayOf(
                    clean.substring(0, 2).toInt(16).toByte(),
                    clean.substring(2, 4).toInt(16).toByte()
                )
            }.getOrNull()
            if (parsed != null) return parsed
        }
        val h = deviceId.hashCode()
        return byteArrayOf(((h shr 8) and 0xFF).toByte(), (h and 0xFF).toByte())
    }

    private fun shortIdHex(deviceId: String): String {
        val b = shortIdBytes(deviceId)
        return "%02x%02x".format(b[0], b[1])
    }
}