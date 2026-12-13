package de.clickshift.app

import android.content.ClipData
import android.content.ClipboardManager
import android.net.ConnectivityManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import de.clickshift.app.ui.App
import de.clickshift.app.ui.ClickShiftTheme
import de.clickshift.app.ui.UiActions
import de.clickshift.app.ui.UiState
import java.net.Inet4Address

class MainActivity : ComponentActivity(), UiActions {
    private var tick by mutableIntStateOf(0)
    private val listener: () -> Unit = { tick++ }
    private var afterPermissions: (() -> Unit)? = null

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            val next = afterPermissions
            afterPermissions = null
            next?.invoke()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Controls.init(applicationContext)
        setContent {
            ClickShiftTheme {
                App(state = snapshot(tick), actions = this)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        Bridge.addListener(listener)
        tick++
    }

    override fun onStop() {
        Bridge.removeListener(listener)
        super.onStop()
    }

    /** Copies the shared state into an immutable object for the UI. */
    private fun snapshot(@Suppress("UNUSED_PARAMETER") tick: Int) = UiState(
        running = Bridge.serviceRunning,
        scanning = Bridge.scanning,
        useClick = AppSettings.useClick(this),
        dual = AppSettings.dual(this),
        invertShift = Keymap.invertShift(this),
        controllers = Bridge.controllers,
        devices = Bridge.devices.values.toList(),
        savedDevices = Bridge.click?.savedAddresses ?: emptySet(),
        linkStatus = Bridge.linkStatus,
        linkClient = Bridge.linkClient,
        phoneIp = ipAddress(),
        lastButtons = Bridge.lastButtons,
        lastAction = Bridge.lastAction,
        shiftsUp = Bridge.shiftsUp,
        shiftsDown = Bridge.shiftsDown,
        log = Bridge.logLines.toList(),
        keymap = (Keymap.RIGHT_PUCK + Keymap.LEFT_PUCK).associateWith { Keymap.get(this, it) },
    )

    // ------------------------------------------------------------ actions

    /** Asks for the permissions the current mode needs, then runs [then]. */
    private fun withPermissions(needBluetooth: Boolean, then: () -> Unit) {
        val wanted = (if (needBluetooth) Permissions.bluetooth() else emptyList()) + Permissions.notifications()
        val missing = wanted.filterNot { Permissions.granted(this, it) }
        if (missing.isEmpty()) {
            then()
        } else {
            afterPermissions = then
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    override fun start() {
        val useClick = AppSettings.useClick(this)
        withPermissions(useClick) {
            if (useClick && !Permissions.hasBluetooth(this)) {
                toast("Ohne Bluetooth-Berechtigung geht nur die Handy-Steuerung")
            }
            BridgeService.start(this)
        }
    }

    override fun stop() = BridgeService.stop(this)

    override fun rescan() {
        Bridge.click?.rescan() ?: toast("Erst starten")
    }

    override fun forgetDevices() {
        Bridge.click?.forgetAll() ?: toast("Erst starten")
    }

    override fun toggleDevice(address: String) {
        Bridge.click?.toggle(address) ?: toast("Erst starten")
    }

    override fun setUseClick(on: Boolean) {
        if (on) {
            withPermissions(true) {
                AppSettings.setUseClick(this, true)
                tick++
            }
        } else {
            AppSettings.setUseClick(this, false)
            tick++
        }
    }

    override fun setDual(on: Boolean) {
        AppSettings.setDual(this, on)
        tick++
    }

    override fun setMapping(button: ZwiftProtocol.Button, action: Action) {
        Keymap.set(this, button, action)
        Bridge.log("Belegung: ${Keymap.displayName(button)} → ${action.label}")
    }

    override fun setInvertShift(on: Boolean) {
        Keymap.setInvertShift(this, on)
        tick++
    }

    override fun press(source: String, action: Action) = Controls.down(source, action)

    override fun release(source: String, action: Action) = Controls.up(source, action)

    override fun copyLog() {
        val text = Bridge.logLines.reversed().joinToString("\n")
        getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("ClickShift-Protokoll", text))
        toast("Protokoll kopiert")
    }

    private fun ipAddress(): String? {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return null
        val props = cm.getLinkProperties(cm.activeNetwork) ?: return null
        return props.linkAddresses.map { it.address }.firstOrNull { it is Inet4Address }?.hostAddress
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
}
