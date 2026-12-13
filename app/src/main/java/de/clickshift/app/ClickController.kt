package de.clickshift.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper

/**
 * Finds and connects to Zwift Click (v2) pucks over Bluetooth LE, performs the
 * "RideOn" handshake and reports the combined button state of all connected
 * pucks. One puck by default; both pucks in dual mode.
 *
 * All public methods must be called on the main thread.
 */
@SuppressLint("MissingPermission") // permissions are checked before the service starts
class ClickController(
    private val context: Context,
    private val onButtons: (Set<ZwiftProtocol.Button>) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val prefs = context.getSharedPreferences("clickshift", Context.MODE_PRIVATE)
    private val adapter get() = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter

    private val conns = LinkedHashMap<String, Conn>()
    private val wanted = LinkedHashSet<String>(loadWanted())
    private val locked = HashSet<String>()
    private val types = HashMap<String, Int?>()
    private val names = HashMap<String, String>()
    private var stopped = false
    private var scanning = false
    private var dual = AppSettings.dual(context)

    val savedAddresses: Set<String> get() = wanted

    private fun loadWanted(): Set<String> {
        prefs.getStringSet("devices", null)?.let { return it }
        prefs.getString("device", null)?.let { return setOf(it) }
        return emptySet()
    }

    private fun saveWanted() {
        prefs.edit().putStringSet("devices", HashSet(wanted)).remove("device").apply()
    }

    // ---------------------------------------------------------------- public

    fun start() {
        stopped = false
        publish()
        startScan()
    }

    fun stop() {
        stopped = true
        stopScan()
        main.removeCallbacksAndMessages(null)
        conns.values.forEach { it.close() }
        conns.clear()
        publishButtons()
        Bridge.update { controllers = emptyList() }
    }

    fun setDualMode(on: Boolean) {
        dual = on
        if (!on && wanted.size > 1) {
            // Keep the right puck if we know it, otherwise the first one.
            val keep = wanted.firstOrNull { types[it] == ZwiftProtocol.DEVICE_CLICK_V2_RIGHT } ?: wanted.first()
            wanted.filter { it != keep }.forEach { drop(it) }
            saveWanted()
        }
        Bridge.log(if (on) "Beide Controller: an" else "Beide Controller: aus")
        publish()
        startScan()
    }

    /** Selects or deselects a device from the list. */
    fun toggle(address: String) {
        if (address in wanted) {
            drop(address)
            Bridge.log("${label(address)} wird nicht mehr verwendet")
        } else {
            if (!dual) {
                wanted.toList().forEach { drop(it) }
            } else if (wanted.size >= 2) {
                drop(wanted.first())
            }
            wanted += address
            locked -= address
            connect(address)
        }
        saveWanted()
        publish()
    }

    fun forgetAll() {
        wanted.toList().forEach { drop(it) }
        locked.clear()
        saveWanted()
        Bridge.update { devices.clear() }
        publish()
        rescan()
    }

    fun rescan() {
        locked.clear()
        stopScan()
        Bridge.update { devices.clear() }
        startScan()
    }

    private fun drop(address: String) {
        wanted -= address
        conns.remove(address)?.close()
        publishButtons()
    }

    // ---------------------------------------------------------------- scan

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) = handleScan(result)
        override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach { handleScan(it) }
        override fun onScanFailed(errorCode: Int) {
            Bridge.log("Bluetooth-Suche fehlgeschlagen (Code $errorCode)")
            scanning = false
            publish()
            main.postDelayed({ startScan() }, 5000)
        }
    }

    private fun startScan() {
        if (scanning || stopped) return
        val scanner = adapter?.bluetoothLeScanner
        if (scanner == null) {
            Bridge.log("Bluetooth ist aus – bitte einschalten")
            main.postDelayed({ startScan() }, 5000)
            return
        }
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(null, settings, scanCallback)
        scanning = true
        publish()
        Bridge.log("Suche nach Zwift-Controllern … (Taste am Click drücken, damit er aufwacht)")
        main.postDelayed({
            if (scanning) {
                stopScan()
                Bridge.log("Suche pausiert – 'Neu suchen' tippen, falls etwas fehlt")
            }
        }, 60_000)
    }

    private fun stopScan() {
        if (!scanning) return
        try { adapter?.bluetoothLeScanner?.stopScan(scanCallback) } catch (_: Exception) {}
        scanning = false
        publish()
    }

    /** Stops scanning once everything we want is connected. */
    private fun maybeStopScan() {
        val enough = if (dual) wanted.size >= 2 else wanted.isNotEmpty()
        if (enough && wanted.all { conns[it]?.ready == true || it in locked }) stopScan()
    }

    private fun handleScan(result: ScanResult) {
        val record = result.scanRecord ?: return
        val mfg = record.getManufacturerSpecificData(ZwiftProtocol.MANUFACTURER_ID)
        val name = record.deviceName ?: result.device.name ?: ""
        if (mfg == null && !name.contains("Zwift", ignoreCase = true)) return
        val type = mfg?.firstOrNull()?.toInt()?.and(0xFF)
        val address = result.device.address
        types[address] = type
        names[address] = name.ifEmpty { "Zwift-Gerät" }
        val isNew = !Bridge.devices.containsKey(address)
        Bridge.update {
            devices[address] = FoundDevice(address, name.ifEmpty { "Zwift-Gerät" }, type, result.rssi)
        }
        if (isNew) Bridge.log("Gefunden: ${ZwiftProtocol.deviceTypeLabel(type)} [$address]")

        if (address in wanted) {
            if (conns[address] == null && address !in locked) connect(address)
            return
        }
        // Automatic choice when nothing has been chosen for that side yet.
        val hasRight = wanted.any { types[it] == ZwiftProtocol.DEVICE_CLICK_V2_RIGHT }
        val hasLeft = wanted.any { types[it] == ZwiftProtocol.DEVICE_CLICK_V2_LEFT }
        if (type == ZwiftProtocol.DEVICE_CLICK_V2_RIGHT && !hasRight && (dual || wanted.isEmpty())) {
            Bridge.log("Rechter Click gefunden – verbinde automatisch")
            toggle(address)
        } else if (dual && type == ZwiftProtocol.DEVICE_CLICK_V2_LEFT && !hasLeft) {
            Bridge.log("Linker Click gefunden – verbinde automatisch")
            toggle(address)
        }
    }

    // ---------------------------------------------------------------- connect

    private fun connect(address: String) {
        if (stopped || conns.containsKey(address)) return
        val device: BluetoothDevice = adapter?.getRemoteDevice(address) ?: return
        val conn = Conn(address)
        conns[address] = conn
        conn.status = "Verbinde …"
        Bridge.log("Verbinde mit ${label(address)} …")
        publish()
        conn.gatt = device.connectGatt(context, false, conn.callback, BluetoothDevice.TRANSPORT_LE)
    }

    private fun scheduleReconnect() {
        if (stopped) return
        main.postDelayed({
            if (!stopped && wanted.any { conns[it] == null && it !in locked }) {
                Bridge.update { devices.clear() }
                startScan()
            }
        }, 2000)
    }

    private fun label(address: String): String {
        val side = when (types[address]) {
            ZwiftProtocol.DEVICE_CLICK_V2_RIGHT -> "rechter Click"
            ZwiftProtocol.DEVICE_CLICK_V2_LEFT -> "linker Click"
            else -> names[address] ?: "Gerät"
        }
        return side
    }

    // ---------------------------------------------------------------- state

    private fun publish() {
        val list = wanted.map { address ->
            val conn = conns[address]
            ControllerInfo(
                address = address,
                name = label(address),
                deviceType = types[address],
                status = conn?.status ?: if (address in locked) "Gesperrt – braucht Zwift-Freischaltung" else "Suche …",
                ready = conn?.ready == true,
                battery = conn?.battery,
            )
        }
        val scan = scanning
        Bridge.update { controllers = list; scanning = scan }
    }

    private fun publishButtons() {
        onButtons(conns.values.flatMap { it.held }.toSet())
    }

    /** One BLE connection to one puck. */
    private inner class Conn(val address: String) {
        var gatt: BluetoothGatt? = null
        var status = ""
        var ready = false
        var battery: Int? = null
        var held: Set<ZwiftProtocol.Button> = emptySet()
        private val queue = ArrayDeque<() -> Boolean>()
        private var busy = false
        private var opId = 0
        private var lastLoggedUnknown = 0L

        fun close() {
            gatt?.disconnect()
            gatt?.close()
            gatt = null
            held = emptySet()
        }

        private fun alive() = conns[address] === this

        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                main.post {
                    if (!alive()) { g.close(); return@post }
                    if (newState == BluetoothProfile.STATE_CONNECTED) {
                        this@Conn.status = "Verbunden – Einrichtung …"
                        publish()
                        g.discoverServices()
                    } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                        Bridge.log("${label(address)} getrennt (Status $status)")
                        g.close()
                        conns.remove(address)
                        held = emptySet()
                        publishButtons()
                        publish()
                        scheduleReconnect()
                    }
                }
            }

            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                main.post { if (alive()) setup(g) }
            }

            override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
                main.post {
                    if (status != BluetoothGatt.GATT_SUCCESS) Bridge.log("Abo fehlgeschlagen (Status $status)")
                    next()
                }
            }

            override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
                main.post { next() }
            }

            // Android 13+
            override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
                val copy = value.copyOf()
                main.post { if (alive()) handleFrame(copy) }
            }

            // Android 12 and older
            @Deprecated("Deprecated in Java")
            override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
                @Suppress("DEPRECATION")
                val copy = c.value?.copyOf() ?: return
                main.post { if (alive()) handleFrame(copy) }
            }
        }

        private fun setup(g: BluetoothGatt) {
            val service = g.getService(ZwiftProtocol.SERVICE_UUID) ?: g.getService(ZwiftProtocol.RIDE_SERVICE_UUID)
            if (service == null) {
                Bridge.log("${label(address)}: Zwift-Dienst nicht gefunden – gesperrt? (Der linke Click braucht eine Freischaltung über die Zwift-App.)")
                locked += address
                conns.remove(address)
                close()
                publish()
                return
            }
            val async = service.getCharacteristic(ZwiftProtocol.ASYNC_CHAR_UUID)
            val syncTx = service.getCharacteristic(ZwiftProtocol.SYNC_TX_CHAR_UUID)
            val syncRx = service.getCharacteristic(ZwiftProtocol.SYNC_RX_CHAR_UUID)
            if (async == null || syncTx == null || syncRx == null) {
                Bridge.log("${label(address)}: Zwift-Merkmale fehlen – Firmware zu neu oder anderes Gerät?")
                status = "Unbekanntes Gerät"
                publish()
                return
            }
            enqueue { subscribe(g, async, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) }
            enqueue { subscribe(g, syncTx, BluetoothGattDescriptor.ENABLE_INDICATION_VALUE) }
            enqueue { write(g, syncRx, ZwiftProtocol.CLICK_V2_START) }
            enqueue {
                ready = true
                status = "Bereit"
                Bridge.log("${label(address)} bereit")
                publish()
                maybeStopScan()
                false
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

        private fun handleFrame(frame: ByteArray) {
            when (val msg = ZwiftProtocol.parse(frame)) {
                is ZwiftProtocol.Message.Buttons -> {
                    if (msg.pressed != held) {
                        held = msg.pressed
                        publishButtons()
                    }
                }
                is ZwiftProtocol.Message.Battery -> {
                    if (battery != msg.percent) {
                        battery = msg.percent
                        publish()
                    }
                }
                ZwiftProtocol.Message.HandshakeReply -> Bridge.log("${label(address)}: Handshake-Antwort erhalten")
                ZwiftProtocol.Message.Empty -> Unit
                is ZwiftProtocol.Message.Unknown -> {
                    val now = System.currentTimeMillis()
                    if (now - lastLoggedUnknown > 2000) {
                        lastLoggedUnknown = now
                        Bridge.log("${label(address)} Daten: ${ZwiftProtocol.hex(frame).take(120)}")
                    }
                }
            }
        }
    }
}
