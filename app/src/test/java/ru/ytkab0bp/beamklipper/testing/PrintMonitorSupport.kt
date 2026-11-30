package ru.ytkab0bp.beamklipper.testing

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import ru.ytkab0bp.beamklipper.KlipperApp
import ru.ytkab0bp.beamklipper.KlipperInstance
import ru.ytkab0bp.beamklipper.events.InstanceStateChangedEvent
import ru.ytkab0bp.beamklipper.events.InstancesRefreshedEvent
import ru.ytkab0bp.beamklipper.ui.state.AppState
import java.io.Closeable
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

fun waitFor(what: String, timeoutMs: Long = 5000, condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (!condition()) {
        check(System.currentTimeMillis() < deadline) { "Timed out waiting for $what" }
        Thread.sleep(10)
    }
}

// Answers every request with the same body, like Moonraker on 127.0.0.1.
class FakeMoonraker(port: Int = 0) : Closeable {
    private val socket = ServerSocket(port, 50, InetAddress.getByName("127.0.0.1"))
    val port: Int get() = socket.localPort
    val requests = CopyOnWriteArrayList<String>()

    @Volatile var status = "200 OK"
    @Volatile var body = temperatures(0.0, 0.0, 0.0, 0.0)

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                try {
                    socket.accept().use { client ->
                        val reader = client.getInputStream().bufferedReader()
                        val requestLine = reader.readLine() ?: return@use
                        while (!reader.readLine().isNullOrEmpty()) Unit
                        requests.add(requestLine)
                        val bytes = body.toByteArray()
                        val head = "HTTP/1.1 $status\r\nContent-Type: application/json\r\n" +
                            "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                        client.getOutputStream().apply { write(head.toByteArray()); write(bytes); flush() }
                    }
                } catch (_: Exception) {
                    // Closed by the test, or a client that gave up.
                }
            }
        }
    }

    override fun close() = socket.close()

    companion object {
        fun temperatures(nozzle: Double, nozzleTarget: Double, bed: Double, bedTarget: Double) =
            """{"result":{"status":{
                "extruder":{"temperature":$nozzle,"target":$nozzleTarget},
                "heater_bed":{"temperature":$bed,"target":$bedTarget}}}}"""
    }
}

// Puts printers into AppState and keeps its flows subscribed, as the screens
// of the running app do: without a subscriber their .value does not move.
class PrinterRegistry : Closeable {
    private val scope = CoroutineScope(Dispatchers.Default + Job())

    init {
        scope.launch { AppState.instances.collect {} }
        scope.launch { AppState.instanceStates.collect {} }
    }

    fun register(vararg printers: Pair<String, String>): List<KlipperInstance> {
        RobolectricSupport.resetInstanceRegistry()
        printers.forEach { (id, name) ->
            KlipperApp.DATABASE.insert(KlipperInstance().apply { this.id = id; this.name = name })
        }
        AppState.onInstancesRefreshed(InstancesRefreshedEvent())
        val ids = printers.map { it.first }.toSet()
        waitFor("the printers to reach AppState") {
            AppState.instances.value.map { it.id }.toSet() == ids &&
                AppState.instanceStates.value.keys == ids
        }
        return AppState.instances.value
    }

    fun setState(id: String, state: KlipperInstance.State) {
        AppState.onInstanceStateChanged(InstanceStateChangedEvent(id, state))
        waitFor("$id to become $state") { AppState.instanceStates.value[id] == state }
    }

    fun writeMoonrakerPort(instance: KlipperInstance, port: Int) {
        val config = File(instance.publicDirectory, "config")
        check(config.isDirectory || config.mkdirs())
        File(config, "moonraker.conf").writeText("[server]\nhost: 0.0.0.0\nport: $port\n")
    }

    override fun close() = scope.cancel()
}
