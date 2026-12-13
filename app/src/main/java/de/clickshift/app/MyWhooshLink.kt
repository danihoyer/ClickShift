package de.clickshift.app

import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors

/**
 * Pretends to be the "MyWhoosh Link" companion app: a TCP server on port 21587.
 * MyWhoosh connects to it and receives one JSON object per line, e.g.
 * {"MessageType":"Controls","InGameControls":{"GearShifting":"1"}}
 */
class MyWhooshLink {
    companion object {
        const val PORT = 21587
    }

    private val sendExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var server: ServerSocket? = null
    @Volatile private var client: Socket? = null
    @Volatile private var output: OutputStream? = null
    @Volatile private var running = false

    val isConnected: Boolean get() = client?.isConnected == true && output != null

    fun start() {
        if (running) return
        running = true
        Thread({ acceptLoop() }, "mywhoosh-link-accept").start()
    }

    fun stop() {
        running = false
        closeClient()
        try { server?.close() } catch (_: IOException) {}
        server = null
        Bridge.update { linkStatus = "Aus"; linkClient = null }
    }

    private fun acceptLoop() {
        var attempt = 0
        while (running) {
            try {
                val s = ServerSocket()
                s.reuseAddress = true
                s.bind(InetSocketAddress(PORT))
                server = s
                attempt = 0
                Bridge.update { linkStatus = "Wartet auf MyWhoosh (Port $PORT)" }
                Bridge.log("MyWhoosh-Link-Server läuft auf Port $PORT")
                while (running) {
                    val socket = s.accept()
                    onClient(socket)
                }
            } catch (e: IOException) {
                if (!running) break
                attempt++
                Bridge.log("Link-Server Fehler: ${e.message}. Ist die echte MyWhoosh-Link-App noch offen? Neuer Versuch …")
                Bridge.update { linkStatus = "Fehler – Port $PORT belegt?" }
                try { server?.close() } catch (_: IOException) {}
                Thread.sleep(if (attempt < 5) 2000L else 10000L)
            }
        }
    }

    private fun onClient(socket: Socket) {
        closeClient()
        socket.tcpNoDelay = true
        socket.keepAlive = true
        client = socket
        output = socket.getOutputStream()
        val who = socket.inetAddress?.hostAddress ?: "?"
        Bridge.log("MyWhoosh verbunden von $who")
        Bridge.update { linkStatus = "Verbunden"; linkClient = who }
        Thread({ readLoop(socket) }, "mywhoosh-link-read").start()
    }

    private fun readLoop(socket: Socket) {
        var logged = 0
        try {
            val input = socket.getInputStream()
            val buffer = ByteArray(4096)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                // MyWhoosh sends status messages; log the first few for diagnosis.
                if (logged < 5) {
                    logged++
                    Bridge.log("Von MyWhoosh: ${String(buffer, 0, n, Charsets.UTF_8).trim().take(300)}")
                }
            }
        } catch (_: IOException) {
        }
        if (client === socket) {
            closeClient()
            Bridge.log("MyWhoosh hat die Verbindung getrennt")
            Bridge.update {
                linkStatus = if (running) "Wartet auf MyWhoosh (Port $PORT)" else "Aus"
                linkClient = null
            }
        }
    }

    private fun closeClient() {
        try { client?.close() } catch (_: IOException) {}
        client = null
        output = null
    }

    /** Sends a gear change of +1 or -1 (MyWhoosh's own direction). */
    fun shift(direction: Int) = control("GearShifting", direction.toString())

    /** Steering: -1 = left, 1 = right, 0 = straight. */
    fun steer(direction: Int) = control("Steering", direction.toString())

    /**
     * Sends one in-game control, e.g. GearShifting, Steering, UTurn, Tuck,
     * CameraAngle or Emote. Values are strings, as MyWhoosh expects.
     */
    fun control(key: String, value: String) {
        send("""{"MessageType":"Controls","InGameControls":{"$key":"$value"}}""")
    }

    private fun send(json: String) {
        sendExecutor.execute {
            val out = output
            if (out == null) {
                Bridge.log("Nicht gesendet – MyWhoosh ist nicht verbunden")
                return@execute
            }
            try {
                out.write((json + "\n").toByteArray(Charsets.UTF_8))
                out.flush()
            } catch (e: IOException) {
                Bridge.log("Senden fehlgeschlagen: ${e.message}")
                closeClient()
                Bridge.update { linkStatus = "Wartet auf MyWhoosh (Port $PORT)"; linkClient = null }
            }
        }
    }
}
