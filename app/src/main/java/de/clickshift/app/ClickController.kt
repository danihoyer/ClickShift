package de.clickshift.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper

/**
 * Finds and connects to a Zwift Click (v2) over Bluetooth LE, performs the
 * "RideOn" handshake and reports button state changes.
 *
 * All GATT operations are serialized through a small queue because Android
 * allows only one outstanding operation per connection.
 */
@SuppressLint("MissingPermission") // permissions are checked by MainActivity before the service starts
class ClickController(
    private val context: Context,
    private val onButtons: (Set<ZwiftProtocol.Button>) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val prefs = context.getSharedPreferences("clickshift", Context.MODE_PRIVATE)
    private val adapter get() = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter

    private var gatt: BluetoothGatt? = null
    private var wanted: String? = prefs.getString("device", null)
    private var stopped = false
    private var scanning = false
    private val queue = ArrayDeque<() -> Boolean>()
    private var busy = false
    private var lastLoggedUnknown = 0L

    val savedAddress: String? get() = wanted

    fun start() {
        stopped = false
        startScan()
    }

    fun stop() {
        stopped = true
        stopScan()
        main.removeCallbacksAndMessages(null)
        gatt?.disconnect()
        gatt?.close()
        gatt = null
        Bridge.update { clickStatus = "Nicht verbunden"; clickName = null; battery = null }
    }

    /** Connects to the device chosen by the user and remembers it. */
    fun choose(address: String) {
        wanted = address
        prefs.edit().putString("device", address).apply()
        gatt?.disconnect()
        gatt?.close()
        gatt = null
        connect(address)
    }

    fun forget() {
        wanted = null
        prefs.edit().remove("device").apply()
        gatt?.disconnect()
        gatt?.close()
        gatt = null
        Bridge.update { clickStatus = "Nicht verbunden"; clickName = null; battery = null; devices.clear() }
        startScan()
    }

    // ---------------------------------------------------------------- scan

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) = handleScan(result)
        override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach { handleScan(it) }
        override fun onScanFailed(errorCode: Int) {
            Bridge.log("Bluetooth-Suche fehlgeschlagen (Code $errorCode)")
            scanning = false
            Bridge.update { scanning = false }
            main.postDelayed({ if (!stopped && gatt == null) startScan() }, 5000)
        }
    }

    fun startScan() {
        if (scanning || stopped) return
        val scanner = adapter?.bluetoothLeScanner
        if (scanner == null) {
            Bridge.log("Bluetooth ist aus – bitte einschalten")
            Bridge.update { clickStatus = "Bluetooth ist aus" }
            main.postDelayed({ startScan() }, 5000)
            return
        }
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(null, settings, scanCallback)
        scanning = true
        Bridge.update { scanning = true; if (gatt == null) clickStatus = "Suche Click …" }
        Bridge.log("Suche nach Zwift-Controllern … (Click-Taste kurz drücken, damit er aufwacht)")
        // Stop scanning after 60 s to save battery; restarted on demand or on disconnect.
        main.postDelayed({ if (scanning && gatt == null) { stopScan(); Bridge.log("Suche pausiert – 'Neu suchen' tippen") } }, 60_000)
    }

    fun stopScan() {
        if (!scanning) return
        try { adapter?.bluetoothLeScanner?.stopScan(scanCallback) } catch (_: Exception) {}
        scanning = false
        Bridge.update { scanning = false }
    }

    private fun handleScan(result: ScanResult) {
        val record = result.scanRecord ?: return
        val mfg = record.getManufacturerSpecificData(ZwiftProtocol.MANUFACTURER_ID)
        val name = record.deviceName ?: result.device.name ?: ""
        if (mfg == null && !name.contains("Zwift", ignoreCase = true)) return
        val type = mfg?.firstOrNull()?.toInt()?.and(0xFF)
        val address = result.device.address
        val isNew = !Bridge.devices.containsKey(address)
        Bridge.update {
            devices[address] = FoundDevice(address, name.ifEmpty { "Zwift-Gerät" }, type, result.rssi)
        }
        if (isNew) Bridge.log("Gefunden: ${name.ifEmpty { "?" }} – ${ZwiftProtocol.deviceTypeLabel(type)} [$address]")

        if (gatt != null) return
        val target = wanted
        if (target != null && target == address) {
            connect(address)
        } else if (target == null && type == ZwiftProtocol.DEVICE_CLICK_V2_RIGHT) {
            // No device chosen yet: automatically take the right Click v2 puck.
            Bridge.log("Rechter Click v2 gefunden – verbinde automatisch")
            choose(address)
        }
    }

    // ---------------------------------------------------------------- connect

    private fun connect(address: String) {
        if (stopped) return
        stopScan()
        val device: BluetoothDevice = adapter?.getRemoteDevice(address) ?: return
        Bridge.update { clickStatus = "Verbinde …"; clickName = Bridge.devices[address]?.name ?: address }
        Bridge.log("Verbinde mit $address …")
        queue.clear()
        busy = false
        gatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        } else {
            device.connectGatt(context, false, gattCallback)
        }
    }

    private fun scheduleReconnect() {
        if (stopped) return
        main.postDelayed({
            if (!stopped && gatt == null) {
                Bridge.update { devices.clear() }
                startScan()
            }
        }, 2000)
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            main.post {
                if (g != gatt) { g.close(); return@post }
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    Bridge.log("Verbunden – lese Dienste …")
                    Bridge.update { clickStatus = "Verbunden – Einrichtung …" }
                    g.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    Bridge.log("Click getrennt (Status $status)")
                    g.close()
                    gatt = null
                    Bridge.update { clickStatus = "Getrennt – suche erneut …"; battery = null }
                    onButtons(emptySet())
                    scheduleReconnect()
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            main.post { setup(g) }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            main.post { if (status != BluetoothGatt.GATT_SUCCESS) Bridge.log("Abo fehlgeschlagen (Status $status)"); next() }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            main.post { next() }
        }

        // Android 13+
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            val copy = value.copyOf()
            main.post { handleFrame(copy) }
        }

        // Android 12 and older
        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            val copy = c.value?.copyOf() ?: return
            main.post { handleFrame(copy) }
        }
    }

    private fun setup(g: BluetoothGatt) {
        val service = g.getService(ZwiftProtocol.SERVICE_UUID) ?: g.getService(ZwiftProtocol.RIDE_SERVICE_UUID)
        if (service == null) {
            val found = g.services.joinToString { it.uuid.toString().substring(0, 8) }
            Bridge.log("Zwift-Dienst nicht gefunden. Ist das der LINKE Click? Der ist ohne Zwift-Freischaltung gesperrt. Dienste: $found")
            Bridge.update { clickStatus = "Gesperrt / falsches Gerät" }
            return
        }
        val async = service.getCharacteristic(ZwiftProtocol.ASYNC_CHAR_UUID)
        val syncTx = service.getCharacteristic(ZwiftProtocol.SYNC_TX_CHAR_UUID)
        val syncRx = service.getCharacteristic(ZwiftProtocol.SYNC_RX_CHAR_UUID)
        if (async == null || syncTx == null || syncRx == null) {
            Bridge.log("Zwift-Merkmale fehlen – Firmware zu neu oder anderes Gerät?")
            Bridge.update { clickStatus = "Unbekanntes Gerät" }
            return
        }
        enqueue { subscribe(g, async, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) }
        enqueue { subscribe(g, syncTx, BluetoothGattDescriptor.ENABLE_INDICATION_VALUE) }
        enqueue {
            Bridge.log("Sende Handshake (RideOn)")
            write(g, syncRx, ZwiftProtocol.CLICK_V2_START)
        }
        enqueue {
            Bridge.update { clickStatus = "Bereit" }
            Bridge.log("Click bereit – Plus = hochschalten, B = runterschalten")
            false // nothing to wait for
        }
        next()
    }

    @Suppress("DEPRECATION")
    private fun subscribe(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray): Boolean {
        g.setCharacteristicNotification(c, true)
        val d = c.getDescriptor(ZwiftProtocol.CCCD_UUID) ?: return false
        return if (Build.VERSION.SDK_INT >= 33) {
            g.writeDescriptor(d, value) == BluetoothStatusCodes.SUCCESS
        } else {
            d.value = value
            g.writeDescriptor(d)
        }
    }

    @Suppress("DEPRECATION")
    private fun write(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray): Boolean {
        val type = if (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0)
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        return if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(c, value, type) == BluetoothStatusCodes.SUCCESS
        } else {
            c.writeType = type
            c.value = value
            g.writeCharacteristic(c)
        }
    }

    /** Each queued operation returns true if it started and a callback will follow. */
    private fun enqueue(op: () -> Boolean) { queue.addLast(op) }

    private var opId = 0

    private fun next() {
        busy = false
        while (queue.isNotEmpty()) {
            val op = queue.removeFirst()
            if (op()) {
                busy = true
                val id = ++opId
                // Safety net: some stacks never call back for write-without-response.
                main.postDelayed({ if (busy && opId == id) next() }, 1500)
                return
            }
        }
    }

    // ---------------------------------------------------------------- data

    private fun handleFrame(frame: ByteArray) {
        when (val msg = ZwiftProtocol.parse(frame)) {
            is ZwiftProtocol.Message.Buttons -> onButtons(msg.pressed)
            is ZwiftProtocol.Message.Battery -> {
                if (Bridge.battery != msg.percent) Bridge.update { battery = msg.percent }
            }
            ZwiftProtocol.Message.HandshakeReply -> Bridge.log("Handshake-Antwort erhalten: ${ZwiftProtocol.hex(frame)}")
            ZwiftProtocol.Message.Empty -> Unit
            is ZwiftProtocol.Message.Unknown -> {
                val now = System.currentTimeMillis()
                if (now - lastLoggedUnknown > 2000) {
                    lastLoggedUnknown = now
                    Bridge.log("Daten: ${ZwiftProtocol.hex(frame).take(120)}")
                }
            }
        }
    }
}
