package dev.santi.bed.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import bed.core.FrameSink
import dev.santi.bed.BedPrefs
import java.io.IOException
import java.util.UUID

private val NUS_SERVICE: UUID = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e")
private val NUS_WRITE: UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
private val NUS_NOTIFY: UUID = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")
private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
private const val NAME_PREFIX = "Smartbed"
private const val FIND_TIMEOUT_MS = 6_000L
private const val CONNECT_TIMEOUT_MS = 12_000L
private const val RETRY_MS = 3_000L
private const val RELEASE_DELAY_MS = 150L
// Android silently drops scans after 5 starts in 30 s; keep starts at least this far apart.
private const val MIN_SCAN_GAP_MS = 6_500L

fun hasBlePermissions(ctx: Context): Boolean =
    listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        .all { ctx.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

/**
 * The BLE link to the bed's control box. Every method must run on [handler]'s thread
 * (GATT callbacks are delivered there too), so there is no locking.
 * The box takes one connection at a time: we hold it only while the app is in the foreground.
 */
@SuppressLint("MissingPermission") // start() checks hasBlePermissions() before any scan/connect
class BleLink(
    private val ctx: Context,
    private val handler: Handler,
    private val prefs: BedPrefs,
    private val onState: (LinkState) -> Unit,
    private val onFound: (List<FoundBed>) -> Unit,
    private val onLinkLost: () -> Unit,
) : FrameSink {
    private val adapter: BluetoothAdapter? = ctx.getSystemService(BluetoothManager::class.java)?.adapter
    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var foreground = false
    private var scanning = false
    private var lastScanStart = -MIN_SCAN_GAP_MS
    private val found = linkedMapOf<String, FoundBed>()

    var isReady = false
        private set

    private val retry = Runnable { start() }
    private val findTimeout = Runnable { onFindTimeout() }
    private val connectTimeout = Runnable { onConnectFailed() }
    private val release = Runnable { closeGatt() }

    fun setForeground(value: Boolean) {
        foreground = value
        if (value) {
            handler.removeCallbacks(release)
            start()
        } else {
            handler.removeCallbacks(retry)
            handler.removeCallbacks(findTimeout)
            handler.removeCallbacks(connectTimeout)
            stopScan()
            // Give the STOP frame sent just before this a moment to leave, then free the box.
            handler.postDelayed(release, RELEASE_DELAY_MS)
            onState(LinkState.PAUSED)
        }
    }

    /** (Re)start whatever step is missing. Safe to call any time. */
    fun start() {
        handler.removeCallbacks(retry)
        if (!foreground) return
        val bt = adapter
        when {
            !hasBlePermissions(ctx) -> onState(LinkState.NEEDS_PERMISSION)
            bt == null || !bt.isEnabled -> onState(LinkState.BLUETOOTH_OFF)
            gatt != null -> onState(if (isReady) LinkState.CONNECTED else LinkState.CONNECTING)
            prefs.address == null -> scanForChoice()
            else -> scanForSaved(prefs.address!!)
        }
    }

    /** The user picked a bed from the scan list: it is advertising right now, so connect directly. */
    fun choose(address: String) {
        val bt = adapter ?: return
        stopScan()
        prefs.address = address
        if (foreground && gatt == null) connect(bt.getRemoteDevice(address)) else start()
    }

    fun forgetBed() {
        closeGatt()
        onLinkLost()
        prefs.address = null
        start()
    }

    fun onBluetoothOff() {
        val wasReady = isReady
        stopScan()
        closeGatt()
        if (wasReady) onLinkLost()
        onState(LinkState.BLUETOOTH_OFF)
    }

    fun shutdown() {
        foreground = false
        handler.removeCallbacksAndMessages(null)
        stopScan()
        closeGatt()
    }

    override fun send(frame: ByteArray) {
        val g = gatt
        val c = writeChar
        if (!isReady || g == null || c == null) throw IOException("not connected")
        repeat(6) {
            if (write(g, c, frame)) return
            Thread.sleep(15) // the stack's queue is briefly busy (e.g. STOP right before a new frame)
        }
        throw IOException("write failed")
    }

    @Suppress("DEPRECATION")
    private fun write(g: BluetoothGatt, c: BluetoothGattCharacteristic, frame: ByteArray): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(c, frame, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) ==
                BluetoothStatusCodes.SUCCESS
        } else {
            c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            c.value = frame
            g.writeCharacteristic(c)
        }

    // --- scanning -----------------------------------------------------------------------------

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            handler.post { onScanResult(result) }
        }

        override fun onScanFailed(errorCode: Int) {
            handler.post {
                scanning = false
                if (foreground) {
                    onState(LinkState.NOT_FOUND)
                    handler.postDelayed(retry, RETRY_MS)
                }
            }
        }
    }

    private fun scanForChoice() {
        found.clear()
        onFound(emptyList())
        onState(LinkState.CHOOSING)
        startScan(null) // name-prefix filters don't exist in ScanFilter; we filter in onScanResult
    }

    private fun scanForSaved(address: String) {
        onState(LinkState.SEARCHING)
        startScan(listOf(ScanFilter.Builder().setDeviceAddress(address).build()))
        handler.postDelayed(findTimeout, FIND_TIMEOUT_MS)
    }

    private fun startScan(filters: List<ScanFilter>?) {
        val scanner = adapter?.bluetoothLeScanner ?: return onFindTimeout()
        stopScan()
        val wait = lastScanStart + MIN_SCAN_GAP_MS - SystemClock.elapsedRealtime()
        if (wait > 0) {
            handler.removeCallbacks(findTimeout)
            handler.postDelayed(retry, wait)
            return
        }
        lastScanStart = SystemClock.elapsedRealtime()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(filters, settings, scanCallback)
        scanning = true
    }

    private fun stopScan() {
        if (!scanning) return
        scanning = false
        runCatching { adapter?.bluetoothLeScanner?.stopScan(scanCallback) }
    }

    private fun onScanResult(result: ScanResult) {
        if (!scanning || !foreground) return
        val address = result.device.address
        val saved = prefs.address
        if (saved != null) {
            if (address != saved) return
            handler.removeCallbacks(findTimeout)
            stopScan()
            connect(result.device)
            return
        }
        val name = result.scanRecord?.deviceName ?: return
        if (!name.startsWith(NAME_PREFIX) || address in found) return
        found[address] = FoundBed(name, address)
        onFound(found.values.toList())
    }

    private fun onFindTimeout() {
        stopScan()
        if (!foreground) return
        onState(LinkState.NOT_FOUND)
        handler.postDelayed(retry, RETRY_MS)
    }

    // --- connection ---------------------------------------------------------------------------

    private fun connect(device: BluetoothDevice) {
        onState(LinkState.CONNECTING)
        gatt = device.connectGatt(
            ctx, false, gattCallback, BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, handler,
        )
        handler.postDelayed(connectTimeout, CONNECT_TIMEOUT_MS)
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (g != gatt) return
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                g.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                onDisconnected()
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (g != gatt) return
            val service = g.getService(NUS_SERVICE)
            val char = service?.getCharacteristic(NUS_WRITE)
            if (status != BluetoothGatt.GATT_SUCCESS || char == null) return onConnectFailed()
            writeChar = char
            enableNotify(g, service.getCharacteristic(NUS_NOTIFY))
            handler.removeCallbacks(connectTimeout)
            isReady = true
            onState(LinkState.CONNECTED)
        }
    }

    /** The official app subscribes to 6e400003; we do the same and ignore what arrives. */
    @Suppress("DEPRECATION")
    private fun enableNotify(g: BluetoothGatt, notify: BluetoothGattCharacteristic?) {
        val desc = notify?.getDescriptor(CCCD) ?: return
        g.setCharacteristicNotification(notify, true)
        val value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(desc, value)
        } else {
            desc.value = value
            g.writeDescriptor(desc)
        }
    }

    private fun onDisconnected() {
        val wasReady = isReady
        closeGatt()
        if (wasReady) onLinkLost()
        if (!foreground) return
        onState(if (wasReady) LinkState.SEARCHING else LinkState.REFUSED)
        handler.postDelayed(retry, RETRY_MS)
    }

    private fun onConnectFailed() {
        closeGatt()
        if (!foreground) return
        onState(LinkState.REFUSED)
        handler.postDelayed(retry, RETRY_MS)
    }

    private fun closeGatt() {
        handler.removeCallbacks(connectTimeout)
        isReady = false
        writeChar = null
        gatt?.let {
            runCatching { it.disconnect() }
            runCatching { it.close() }
        }
        gatt = null
    }
}
