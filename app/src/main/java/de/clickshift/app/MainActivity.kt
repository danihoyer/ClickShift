package de.clickshift.app

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Build
import android.os.Bundle
import android.text.Html
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.net.Inet4Address

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var startStop: Button
    private lateinit var deviceList: LinearLayout
    private lateinit var log: TextView

    private val listener = { render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        status = findViewById(R.id.status)
        startStop = findViewById(R.id.startStop)
        deviceList = findViewById(R.id.deviceList)
        log = findViewById(R.id.log)

        findViewById<TextView>(R.id.help).text = Html.fromHtml(HELP, Html.FROM_HTML_MODE_COMPACT)

        startStop.setOnClickListener {
            if (Bridge.serviceRunning) BridgeService.stop(this) else startWithPermissions()
        }
        findViewById<Button>(R.id.testUp).setOnClickListener { testShift(1) }
        findViewById<Button>(R.id.testDown).setOnClickListener { testShift(-1) }
        findViewById<Button>(R.id.rescan).setOnClickListener {
            val click = Bridge.click
            if (click == null) toast("Erst 'Starten' tippen") else { click.stopScan(); click.startScan() }
        }
        findViewById<Button>(R.id.forget).setOnClickListener {
            Bridge.click?.forget() ?: toast("Erst 'Starten' tippen")
        }
    }

    override fun onStart() {
        super.onStart()
        Bridge.addListener(listener)
        render()
    }

    override fun onStop() {
        Bridge.removeListener(listener)
        super.onStop()
    }

    private fun testShift(direction: Int) {
        val link = Bridge.link
        if (link == null) {
            toast("Erst 'Starten' tippen")
            return
        }
        link.shift(direction)
        Bridge.log(if (direction > 0) "Test: Hochschalten gesendet" else "Test: Runterschalten gesendet")
    }

    // ------------------------------------------------------------ permissions

    private fun requiredPermissions(): List<String> {
        val list = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            list += Manifest.permission.BLUETOOTH_SCAN
            list += Manifest.permission.BLUETOOTH_CONNECT
        } else {
            list += Manifest.permission.ACCESS_FINE_LOCATION
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list += Manifest.permission.POST_NOTIFICATIONS
        }
        return list
    }

    private fun startWithPermissions() {
        val missing = requiredPermissions().filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) {
            BridgeService.start(this)
        } else {
            requestPermissions(missing.toTypedArray(), 1)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val bluetoothOk = requiredPermissions()
            .filter { it != Manifest.permission.POST_NOTIFICATIONS }
            .all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        if (bluetoothOk) {
            BridgeService.start(this)
        } else {
            toast("Ohne Bluetooth-Berechtigung kann der Click nicht verbunden werden")
        }
    }

    // ------------------------------------------------------------ rendering

    private fun render() {
        val b = Bridge
        startStop.text = if (b.serviceRunning) "Stoppen" else "Starten"

        val battery = b.battery?.let { " · Akku $it %" } ?: ""
        val clickLine = buildString {
            append(b.clickStatus)
            b.clickName?.let { append(" ($it)") }
            append(battery)
        }
        val linkLine = buildString {
            append(b.linkStatus)
            b.linkClient?.let { append(" – $it") }
        }
        status.text = """
            Click: $clickLine
            MyWhoosh: $linkLine
            IP dieses Handys: ${ipAddress() ?: "kein WLAN?"}
            Zuletzt gedrückt: ${b.lastButtons}
            Geschaltet: ⬆ ${b.shiftsUp}   ⬇ ${b.shiftsDown}
        """.trimIndent()

        deviceList.removeAllViews()
        if (b.devices.isEmpty()) {
            deviceList.addView(TextView(this).apply {
                text = if (b.scanning) "Suche läuft … Click-Taste drücken, damit er aufwacht." else "Noch keine Geräte."
                setPadding(0, 8, 0, 8)
            })
        }
        val saved = b.click?.savedAddress
        for (d in b.devices.values) {
            deviceList.addView(Button(this).apply {
                val mark = if (d.address == saved) "✔ " else ""
                text = "$mark${d.name} – ${ZwiftProtocol.deviceTypeLabel(d.deviceType)}\n${d.address} · ${d.rssi} dBm"
                isAllCaps = false
                textAlignment = TextView.TEXT_ALIGNMENT_VIEW_START
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                setOnClickListener { b.click?.choose(d.address) }
            })
        }

        log.text = b.logLines.joinToString("\n")
    }

    private fun ipAddress(): String? {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return null
        val props = cm.getLinkProperties(cm.activeNetwork) ?: return null
        return props.linkAddresses.map { it.address }.firstOrNull { it is Inet4Address }?.hostAddress
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    companion object {
        private const val HELP = """
            <b>Einmalig:</b><br>
            1. Die App <i>MyWhoosh Link</i> aus dem Play Store auf <b>diesem Handy</b> installieren, öffnen und mit MyWhoosh verbinden. Danach MyWhoosh Link komplett schließen (beide dürfen nicht gleichzeitig laufen).<br>
            2. In MyWhoosh in den Einstellungen <b>Virtual Shifting</b> einschalten.<br>
            3. In MyWhoosh den <b>echten Kickr</b> koppeln (nicht den „– BikeControl“-Eintrag).<br>
            4. Zwift-App und BikeControl dürfen nicht gleichzeitig mit dem Click verbunden sein.<br><br>
            <b>Jedes Mal:</b><br>
            1. Hier <b>Starten</b> tippen, dann am <b>rechten</b> Click (Buchstaben) eine Taste drücken – er wird automatisch verbunden.<br>
            2. MyWhoosh starten. Steht oben „MyWhoosh: Verbunden“, mit <b>Test: Hoch</b> prüfen, ob der Gang in MyWhoosh wechselt.<br>
            3. Am Click: <b>Plus</b> = hochschalten, <b>B</b> = runterschalten. Gedrückt halten schaltet mehrere Gänge.<br><br>
            Klappt etwas nicht: Protokoll unten markieren, kopieren und mir schicken.
        """
    }
}
