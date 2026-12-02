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
import bed.core.BedChooser
import bed.core.FrameSink
import bed.core.ScanPacer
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
// With no saved bed, a lone "Smartbed…" seen for this long is chosen without asking.
private const val AUTO_PICK_MS = 4_000L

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
    private val onNotify: (ByteArray) -> Unit = {},
) : BedLink {
    private val adapter: BluetoothAdapter? = ctx.getSystemService(BluetoothManager::class.java)?.adapter
    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var foreground = false
    private var scanning = false
    private val pacer = ScanPacer(HandlerScheduler(handler), MIN_SCAN_GAP_MS)
    private val found = linkedMapOf<String, FoundBed>()

    override var isReady = false
        private set

    private val retry = Runnable { start() }
    private val connectTimeout = Runnable { onConnectFailed() }
    private val release = Runnable { closeGatt() }
    private val readyFallback = Runnable { if (gatt != null && writeChar != null && !isReady) markReady() }
    private val autoPick = Runnable { BedChooser.autoPick(found.keys.toList())?.let(::choose) }

    override fun setForeground(value: Boolean) {
        foreground = value
        if (value) {
            handler.removeCallbacks(release)
            start()
        } else {
            handler.removeCallbacks(retry)
            handler.removeCallbacks(connectTimeout)
            stopScan()
            // Give the STOP frame sent just before this a moment to leave, then free the box.
            handler.postDelayed(release, RELEASE_DELAY_MS)
            onState(LinkState.PAUSED)
        }
    }

    /** (Re)start whatever step is missing. Safe to call any time. */
    override fun start() {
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
    override fun choose(address: String) {
        val bt = adapter ?: return
        stopScan()
        prefs.address = address
        if (foreground && gatt == null) connect(bt.getRemoteDevice(address)) else start()
    }

    override fun forgetBed() {
        closeGatt()
        onLinkLost()
        prefs.address = null
        start()
    }

    override fun onBluetoothOff() {
        val wasReady = isReady
        stopScan()
        closeGatt()
        if (wasReady) onLinkLost()
        onState(LinkState.BLUETOOTH_OFF)
    }

    override fun shutdown() {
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
                pacer.cancel()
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
        // name-prefix filters don't exist in ScanFilter; we filter in onScanResult
        pacer.begin(timeoutMs = null, start = {
            startScan(null)
            handler.removeCallbacks(autoPick)
            handler.postDelayed(autoPick, AUTO_PICK_MS)
        })
    }

    private fun scanForSaved(address: String) {
        onState(LinkState.SEARCHING)
        val filters = listOf(ScanFilter.Builder().setDeviceAddress(address).build())
        pacer.begin(FIND_TIMEOUT_MS, start = { startScan(filters) }, onTimeout = ::onFindTimeout)
    }

    private fun startScan(filters: List<ScanFilter>?) {
        val scanner = adapter?.bluetoothLeScanner ?: return // Bluetooth just went off; the receiver handles it
        stopHardwareScan()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(filters, settings, scanCallback)
        scanning = true
    }

    /** Stops the running scan and drops any deferred one and its timeout. */
    private fun stopScan() {
        handler.removeCallbacks(autoPick)
        pacer.cancel()
        stopHardwareScan()
    }

    private fun stopHardwareScan() {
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
            // Report CONNECTED once the subscription write is done: one GATT operation at a time.
            if (enableNotify(g, service.getCharacteristic(NUS_NOTIFY))) {
                handler.postDelayed(readyFallback, 1_500) // in case the write is never acknowledged
            } else {
                markReady()
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (g == gatt && !isReady && descriptor.uuid == CCCD) markReady()
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            if (g == gatt && c.uuid == NUS_NOTIFY) onNotify(value.copyOf())
        }

        @Deprecated("Android 12 delivers notifications here")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && g == gatt && c.uuid == NUS_NOTIFY) {
                c.value?.let { onNotify(it.copyOf()) }
            }
        }
    }

    private fun markReady() {
        handler.removeCallbacks(readyFallback)
        handler.removeCallbacks(connectTimeout)
        isReady = true
        onState(LinkState.CONNECTED)
    }

    /** Subscribe to 6e400003 (status replies), like the official app. False if there's nothing to subscribe to. */
    @Suppress("DEPRECATION")
    private fun enableNotify(g: BluetoothGatt, notify: BluetoothGattCharacteristic?): Boolean {
        val desc = notify?.getDescriptor(CCCD) ?: return false
        g.setCharacteristicNotification(notify, true)
        val value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(desc, value) == BluetoothStatusCodes.SUCCESS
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
        handler.removeCallbacks(readyFallback)
        isReady = false
        writeChar = null
        gatt?.let {
            runCatching { it.disconnect() }
            runCatching { it.close() }
        }
        gatt = null
    }
}
