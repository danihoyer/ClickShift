package de.clickshift.app

import android.os.Handler
import android.os.Looper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Device seen during a BLE scan. */
data class FoundDevice(
    val address: String,
    val name: String,
    val deviceType: Int?,
    val rssi: Int,
)

/** A controller the app wants to use (connected or not). */
data class ControllerInfo(
    val address: String,
    val name: String,
    val deviceType: Int?,
    val status: String,
    val ready: Boolean,
    val battery: Int?,
)

/**
 * Shared app state between the foreground service and the screen.
 * All mutations happen on the main thread; listeners are called there too.
 */
object Bridge {
    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<() -> Unit>()
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.GERMANY)

    val logLines = ArrayDeque<String>()
    val devices = linkedMapOf<String, FoundDevice>()

    var serviceRunning = false
    var scanning = false
    var controllers: List<ControllerInfo> = emptyList()
    var linkStatus = "Aus"
    var linkClient: String? = null
    var lastButtons = "–"
    var lastAction = "–"
    var shiftsUp = 0
    var shiftsDown = 0

    var link: MyWhooshLink? = null
    var click: ClickController? = null

    /** One-line summary of the controllers, e.g. for the notification. */
    val clickSummary: String
        get() = when {
            !serviceRunning -> "Aus"
            click == null -> "Handy-Steuerung"
            controllers.isEmpty() -> if (scanning) "Suche …" else "Kein Gerät"
            else -> controllers.joinToString { it.status }
        }

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }

    /** Runs [block] on the main thread and notifies the screen. */
    fun update(block: Bridge.() -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
            notifyListeners()
        } else {
            main.post { block(); notifyListeners() }
        }
    }

    fun log(message: String) {
        val line = "${timeFormat.format(Date())}  $message"
        android.util.Log.i("ClickShift", message)
        update {
            logLines.addFirst(line)
            while (logLines.size > 300) logLines.removeLast()
        }
    }

    private fun notifyListeners() {
        listeners.toList().forEach { it() }
    }
}
