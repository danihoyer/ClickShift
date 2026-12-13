package de.clickshift.app

import android.content.Context
import android.os.Handler
import android.os.Looper

/**
 * Executes actions against MyWhoosh. Used by the Click buttons and by the
 * on-screen control mode alike. Every caller identifies itself with a
 * "source" key, so held buttons (repeat shifting, steering) from different
 * sources do not interfere. Must be called on the main thread.
 */
object Controls {
    private const val REPEAT_FIRST_MS = 600L
    private const val REPEAT_NEXT_MS = 300L

    private val main = Handler(Looper.getMainLooper())
    private lateinit var app: Context
    private val repeats = HashMap<String, Runnable>()
    private val steering = LinkedHashMap<String, Int>()
    private var camera = 0

    fun init(context: Context) {
        app = context.applicationContext
    }

    fun down(source: String, action: Action) {
        when {
            action == Action.NONE -> Unit
            action.isShift -> {
                cancelRepeat(source)
                shift(action)
                val r = object : Runnable {
                    override fun run() {
                        shift(action)
                        main.postDelayed(this, REPEAT_NEXT_MS)
                    }
                }
                repeats[source] = r
                main.postDelayed(r, REPEAT_FIRST_MS)
            }
            action.isSteer -> {
                steering[source] = if (action == Action.STEER_LEFT) -1 else 1
                sendSteering()
            }
            else -> oneShot(action)
        }
    }

    fun up(source: String, action: Action) {
        if (action.isShift) cancelRepeat(source)
        if (action.isSteer && steering.remove(source) != null) sendSteering()
    }

    /** Releases everything held by sources starting with [prefix] ("" = all). */
    fun releaseAll(prefix: String = "") {
        repeats.keys.filter { it.startsWith(prefix) }.forEach { cancelRepeat(it) }
        val steer = steering.keys.filter { it.startsWith(prefix) }
        if (steer.isNotEmpty()) {
            steer.forEach { steering.remove(it) }
            sendSteering()
        }
    }

    private fun cancelRepeat(source: String) {
        repeats.remove(source)?.let { main.removeCallbacks(it) }
    }

    private fun link(): MyWhooshLink? {
        val link = Bridge.link
        if (link == null) Bridge.log("Nicht gesendet – ClickShift ist nicht gestartet")
        return link
    }

    private fun shift(action: Action) {
        val link = link() ?: return
        link.shift(Keymap.gearValue(app, action))
        val up = action == Action.SHIFT_UP
        Bridge.update {
            if (up) shiftsUp++ else shiftsDown++
            lastAction = if (up) "⬆ Hochgeschaltet" else "⬇ Runtergeschaltet"
        }
        Bridge.log(if (up) "⬆ Hochschalten gesendet" else "⬇ Runterschalten gesendet")
    }

    private fun sendSteering() {
        val sum = steering.values.sum().coerceIn(-1, 1)
        val link = link() ?: return
        link.steer(sum)
        val text = when (sum) {
            -1 -> "↰ Lenken links"
            1 -> "↱ Lenken rechts"
            else -> "Geradeaus"
        }
        Bridge.update { lastAction = text }
        Bridge.log(text)
    }

    private fun oneShot(action: Action) {
        val link = link() ?: return
        when (action) {
            Action.UTURN -> link.control("UTurn", "true")
            Action.TUCK -> link.control("Tuck", "true")
            Action.CAMERA -> {
                camera = camera % 10 + 1
                link.control("CameraAngle", camera.toString())
            }
            Action.EMOTE_THUMBS -> link.control("Emote", "7")
            Action.EMOTE_WAVE -> link.control("Emote", "2")
            Action.EMOTE_ELBOW -> link.control("Emote", "5")
            else -> return
        }
        Bridge.update { lastAction = action.label }
        Bridge.log("${action.label} gesendet")
    }
}
