package ru.ytkab0bp.beamklipper.ui.state

import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNoException
import org.junit.Before
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import ru.ytkab0bp.beamklipper.KlipperInstance
import ru.ytkab0bp.beamklipper.testing.FakeMoonraker
import ru.ytkab0bp.beamklipper.testing.PrinterRegistry
import ru.ytkab0bp.beamklipper.testing.RobolectricSupport
import ru.ytkab0bp.beamklipper.testing.TestApp
import ru.ytkab0bp.beamklipper.testing.waitFor
import java.net.BindException

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class PrintMonitorViewModelTest {
    private val store = ViewModelStore()
    private lateinit var printers: PrinterRegistry
    private lateinit var server: FakeMoonraker
    private lateinit var vm: PrintMonitorViewModel

    @Before
    fun setUp() {
        RobolectricSupport.setUpApp()
        printers = PrinterRegistry()
        server = FakeMoonraker()
        val factory = ViewModelProvider.AndroidViewModelFactory.getInstance(RobolectricSupport.context())
        vm = ViewModelProvider(store, factory)[PrintMonitorViewModel::class.java]
    }

    @After
    fun tearDown() {
        store.clear() // cancels the polling loop
        server.close()
        printers.close()
        // selectInstance() writes Compose state. Once a Compose test has run in
        // this sandbox, that posts to the main looper; a message dropped by
        // Robolectric's looper reset leaves later Compose tests never idle.
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun runningPrinter(id: String, port: Int = server.port): KlipperInstance {
        val instance = printers.register(id to "Printer $id").single()
        printers.writeMoonrakerPort(instance, port)
        printers.setState(id, KlipperInstance.State.RUNNING)
        return instance
    }

    private fun pollOnce(id: String): PrinterTemperatures {
        vm.selectInstance(id)
        vm.startTemperaturePolling()
        waitFor("temperatures of $id") { id in vm.temperatures.value }
        return vm.temperatures.value.getValue(id)
    }

    @Test
    fun `no printer is selected at first and the selection can be cleared`() {
        assertNull(vm.selectedInstanceId.value)
        vm.selectInstance("a")
        assertEquals("a", vm.selectedInstanceId.value)
        vm.selectInstance(null)
        assertNull(vm.selectedInstanceId.value)
    }

    @Test
    fun `without printers nothing is active`() {
        printers.register()
        assertFalse(vm.anyRunning)
        assertTrue(vm.activeInstances.isEmpty())
    }

    @Test
    fun `only starting and running printers are active`() {
        printers.register("idle" to "A", "starting" to "B", "running" to "C", "stopping" to "D")
        printers.setState("starting", KlipperInstance.State.STARTING)
        printers.setState("running", KlipperInstance.State.RUNNING)
        printers.setState("stopping", KlipperInstance.State.STOPPING)

        assertTrue(vm.anyRunning)
        assertEquals(setOf("starting", "running"), vm.activeInstances.map { it.id }.toSet())
    }

    @Test
    fun `idle printers do not count as running`() {
        printers.register("a" to "A")
        assertFalse(vm.anyRunning)
        assertTrue(vm.activeInstances.isEmpty())
    }

    @Test
    fun `polling reads nozzle and bed from the port in moonraker conf`() {
        runningPrinter("a")
        server.body = FakeMoonraker.temperatures(204.7, 210.0, 59.9, 60.0)

        val temps = pollOnce("a")

        assertEquals(TemperatureInfo(204.7, 210.0), temps.extruder)
        assertEquals(TemperatureInfo(59.9, 60.0), temps.bed)
        assertEquals(
            "GET /printer/objects/query?extruder&heater_bed HTTP/1.1",
            server.requests.first()
        )
    }

    @Test
    fun `polling picks up new readings`() {
        runningPrinter("a")
        server.body = FakeMoonraker.temperatures(25.0, 210.0, 25.0, 60.0)
        pollOnce("a")

        server.body = FakeMoonraker.temperatures(100.0, 210.0, 40.0, 60.0)

        waitFor("the second reading") { vm.temperatures.value["a"]?.extruder?.current == 100.0 }
        assertEquals(40.0, vm.temperatures.value.getValue("a").bed!!.current, 0.0)
    }

    @Test
    fun `a printer without a heated bed has no bed reading`() {
        runningPrinter("a")
        server.body = """{"result":{"status":{"extruder":{"temperature":30.5,"target":0}}}}"""

        val temps = pollOnce("a")

        assertEquals(TemperatureInfo(30.5, 0.0), temps.extruder)
        assertNull(temps.bed)
    }

    @Test
    fun `missing temperature fields read as zero`() {
        runningPrinter("a")
        server.body = """{"result":{"status":{"extruder":{},"heater_bed":{}}}}"""

        val temps = pollOnce("a")

        assertEquals(TemperatureInfo(0.0, 0.0), temps.extruder)
        assertEquals(TemperatureInfo(0.0, 0.0), temps.bed)
    }

    @Test
    fun `an answer without status gives no readings`() {
        runningPrinter("a")
        server.body = """{"result":{}}"""
        assertEquals(PrinterTemperatures(), pollOnce("a"))
    }

    @Test
    fun `an answer that is not json gives no readings`() {
        runningPrinter("a")
        server.body = "<html>starting</html>"
        assertEquals(PrinterTemperatures(), pollOnce("a"))
    }

    @Test
    fun `an http error gives no readings`() {
        runningPrinter("a")
        server.status = "503 Service Unavailable"
        server.body = FakeMoonraker.temperatures(1.0, 2.0, 3.0, 4.0)
        assertEquals(PrinterTemperatures(), pollOnce("a"))
    }

    @Test
    fun `a moonraker that is down gives no readings`() {
        runningPrinter("a")
        server.close()
        assertEquals(PrinterTemperatures(), pollOnce("a"))
    }

    @Test
    fun `without moonraker conf the default port is used`() {
        val fallback = try {
            FakeMoonraker(7125)
        } catch (e: BindException) {
            assumeNoException("port 7125 is in use on this machine", e)
            return
        }
        fallback.use {
            it.body = FakeMoonraker.temperatures(50.0, 0.0, 20.0, 0.0)
            printers.register("a" to "A")
            printers.setState("a", KlipperInstance.State.RUNNING)

            assertEquals(50.0, pollOnce("a").extruder!!.current, 0.0)
        }
    }

    @Test
    fun `only the selected printer is polled`() {
        val other = FakeMoonraker()
        other.use {
            val all = printers.register("a" to "A", "b" to "B").associateBy { p -> p.id }
            printers.writeMoonrakerPort(all.getValue("a"), server.port)
            printers.writeMoonrakerPort(all.getValue("b"), other.port)
            printers.setState("a", KlipperInstance.State.RUNNING)
            printers.setState("b", KlipperInstance.State.RUNNING)

            pollOnce("b")

            assertEquals(setOf("b"), vm.temperatures.value.keys)
            assertTrue(server.requests.isEmpty())
        }
    }

    @Test
    fun `nothing is requested without a selection`() {
        runningPrinter("a")
        vm.startTemperaturePolling()
        Thread.sleep(1500)
        assertTrue(server.requests.isEmpty())
        assertTrue(vm.temperatures.value.isEmpty())
    }

    @Test
    fun `an idle printer is not polled even when selected`() {
        val instance = printers.register("a" to "A").single()
        printers.writeMoonrakerPort(instance, server.port)
        vm.selectInstance("a")
        vm.startTemperaturePolling()
        Thread.sleep(1500)
        assertTrue(server.requests.isEmpty())
    }

    @Test
    fun `clearing the view model stops the polling`() {
        runningPrinter("a")
        pollOnce("a")

        store.clear()
        Thread.sleep(300) // a request already on its way may still land
        val seen = server.requests.size
        Thread.sleep(1500)

        assertEquals(seen, server.requests.size)
    }

    // Known bugs. Each test describes the expected behaviour and fails today;
    // remove @Ignore together with the fix.

    @Ignore("Bug: every startTemperaturePolling() call adds one more endless loop")
    @Test
    fun `opening the screen again does not add a second polling loop`() {
        runningPrinter("a")
        vm.selectInstance("a")
        repeat(3) { vm.startTemperaturePolling() }
        Thread.sleep(2500)

        assertTrue("${server.requests.size} requests in 2.5s", server.requests.size <= 3)
    }

    @Ignore("Bug: activeInstances reads StateFlow.value, which is stale 5s after the last collector left")
    @Test
    fun `a printer that stops is no longer active when no screen collects the states`() {
        runningPrinter("a")
        printers.close()
        Thread.sleep(5500) // SharingStarted.WhileSubscribed(5000)

        AppState.onInstanceStateChanged(
            ru.ytkab0bp.beamklipper.events.InstanceStateChangedEvent("a", KlipperInstance.State.IDLE)
        )
        Thread.sleep(200)

        assertTrue(vm.activeInstances.isEmpty())
    }
}
