package de.clickshift.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/**
 * Keeps the Click connection and the MyWhoosh Link server alive while
 * MyWhoosh is in the foreground (or the phone screen is off).
 */
class BridgeService : Service() {
    companion object {
        private const val CHANNEL = "bridge"
        private const val NOTIFICATION_ID = 1
        private const val REPEAT_FIRST_MS = 600L
        private const val REPEAT_NEXT_MS = 300L

        fun start(context: Context) {
            val intent = Intent(context, BridgeService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
            else context.startService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, BridgeService::class.java))
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val mapper = ShiftMapper()
    private lateinit var link: MyWhooshLink
    private lateinit var click: ClickController
    private val statusListener = { refreshNotification() }

    private val repeat = object : Runnable {
        override fun run() {
            val dir = mapper.heldDirection()
            if (dir != 0) {
                shift(dir)
                main.postDelayed(this, REPEAT_NEXT_MS)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        link = MyWhooshLink()
        click = ClickController(this, ::onButtons)
        Bridge.update { link = this@BridgeService.link; click = this@BridgeService.click; serviceRunning = true }
        Bridge.addListener(statusListener)
        link.start()
        click.start()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        Bridge.removeListener(statusListener)
        main.removeCallbacksAndMessages(null)
        click.stop()
        link.stop()
        Bridge.update { link = null; click = null; serviceRunning = false; scanning = false }
        Bridge.log("Dienst gestoppt")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun onButtons(pressed: Set<ZwiftProtocol.Button>) {
        val newly = mapper.newlyPressed(pressed)
        if (pressed.isNotEmpty()) {
            Bridge.update { lastButtons = pressed.joinToString { it.label } }
        }
        main.removeCallbacks(repeat)
        for (button in newly) {
            val dir = mapper.direction(button)
            if (dir != 0) {
                shift(dir)
            } else {
                Bridge.log("Taste ${button.label} gedrückt (nicht belegt)")
            }
        }
        if (mapper.heldDirection() != 0) main.postDelayed(repeat, REPEAT_FIRST_MS)
    }

    private fun shift(direction: Int) {
        link.shift(direction)
        Bridge.update { if (direction > 0) shiftsUp++ else shiftsDown++ }
        Bridge.log(if (direction > 0) "⬆ Hochschalten gesendet" else "⬇ Runterschalten gesendet")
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
        "Click: ${Bridge.clickStatus} · MyWhoosh: ${Bridge.linkStatus}"

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL, "Verbindung", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL)
        else @Suppress("DEPRECATION") Notification.Builder(this)
        return builder
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("ClickShift läuft")
            .setContentText(statusText())
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }
}
