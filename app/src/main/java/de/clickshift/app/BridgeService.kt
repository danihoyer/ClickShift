package de.clickshift.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * Keeps the MyWhoosh Link server (and, if enabled, the Click connection)
 * alive while MyWhoosh is in the foreground or the phone screen is off.
 */
class BridgeService : Service() {
    companion object {
        private const val CHANNEL = "bridge"
        private const val NOTIFICATION_ID = 1

        fun start(context: Context) {
            context.startForegroundService(Intent(context, BridgeService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, BridgeService::class.java))
        }
    }

    private val tracker = ButtonTracker()
    private val pressedActions = HashMap<ZwiftProtocol.Button, Action>()
    private lateinit var link: MyWhooshLink
    private var click: ClickController? = null
    private val statusListener = { refreshNotification() }

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            AppSettings.KEY_USE_CLICK -> applyClickSetting()
            AppSettings.KEY_DUAL -> click?.setDualMode(AppSettings.dual(this))
        }
    }

    override fun onCreate() {
        super.onCreate()
        Controls.init(this)
        createChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // connectedDevice is allowed via CHANGE_NETWORK_STATE even without Bluetooth permission.
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        link = MyWhooshLink()
        Bridge.update { link = this@BridgeService.link; serviceRunning = true }
        Bridge.addListener(statusListener)
        getSharedPreferences("clickshift", Context.MODE_PRIVATE).registerOnSharedPreferenceChangeListener(prefListener)
        link.start()
        applyClickSetting()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        getSharedPreferences("clickshift", Context.MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(prefListener)
        Bridge.removeListener(statusListener)
        Controls.releaseAll()
        click?.stop()
        click = null
        link.stop()
        Bridge.update { link = null; click = null; serviceRunning = false; scanning = false; controllers = emptyList() }
        Bridge.log("ClickShift gestoppt")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** Starts or stops the Click connection according to the settings. */
    private fun applyClickSetting() {
        val want = AppSettings.useClick(this)
        if (want && click == null && !Permissions.hasBluetooth(this)) {
            Bridge.log("Bluetooth-Berechtigung fehlt – Click kann nicht verbunden werden")
            return
        }
        if (want && click == null) {
            val c = ClickController(this, ::onButtons)
            click = c
            Bridge.update { click = c }
            c.start()
        } else if (!want && click != null) {
            click?.stop()
            click = null
            onButtons(emptySet())
            Bridge.update { click = null; scanning = false; controllers = emptyList() }
            Bridge.log("Click-Controller aus – Steuerung nur übers Handy")
        }
    }

    private fun onButtons(pressed: Set<ZwiftProtocol.Button>) {
        val change = tracker.update(pressed)
        if (pressed.isNotEmpty()) {
            Bridge.update { lastButtons = pressed.joinToString { Keymap.displayName(it) } }
        }
        for (button in change.pressed) {
            val action = Keymap.get(this, button)
            pressedActions[button] = action
            if (action == Action.NONE) Bridge.log("Taste ${Keymap.displayName(button)} gedrückt (nicht belegt)")
            Controls.down("btn:${button.name}", action)
        }
        for (button in change.released) {
            val action = pressedActions.remove(button) ?: continue
            Controls.up("btn:${button.name}", action)
        }
    }

    // ------------------------------------------------------------ notification

    private var lastText = ""

    private fun refreshNotification() {
        val text = statusText()
        if (text == lastText) return
        lastText = text
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
    }

    private fun statusText(): String =
        "MyWhoosh: ${Bridge.linkStatus} · Click: ${Bridge.clickSummary}"

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL, "Verbindung", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("ClickShift läuft")
            .setContentText(statusText())
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }
}
