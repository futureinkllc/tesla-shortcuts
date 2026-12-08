package com.futureink.teslashortcuts.tesla

import com.futureink.teslashortcuts.data.Shortcut
import com.tesla.generated.carserver.server.CarServer
import com.tesla.generated.universalmessage.UniversalMessage.Domain
import com.tesla.generated.vcsec.Vcsec
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarActionTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test fun everyCatalogActionEncodesAndParses() {
        for (action in CarAction.catalog) {
            val cmd = action.command()
            if (action is CarAction.Wait) continue
            assertNotNull("$action has no command", cmd)
            when (cmd!!.domain) {
                Domain.DOMAIN_INFOTAINMENT -> {
                    val parsed = CarServer.Action.parseFrom(cmd.payload)
                    assertTrue("$action: empty vehicle action", parsed.vehicleAction.vehicleActionMsgCase != CarServer.VehicleAction.VehicleActionMsgCase.VEHICLEACTIONMSG_NOT_SET)
                }
                Domain.DOMAIN_VEHICLE_SECURITY -> {
                    val parsed = Vcsec.UnsignedMessage.parseFrom(cmd.payload)
                    assertTrue("$action: empty VCSEC message", parsed.subMessageCase != Vcsec.UnsignedMessage.SubMessageCase.SUBMESSAGE_NOT_SET)
                }
                else -> error("unexpected domain")
            }
        }
    }

    @Test fun seatHeaterEncodesSeatAndLevel() {
        val cmd = CarAction.SeatHeater(Seat.DRIVER, HeatLevel.HIGH).command()
        val a = CarServer.Action.parseFrom(cmd.payload).vehicleAction.hvacSeatHeaterActions.getHvacSeatHeaterAction(0)
        assertTrue(a.hasCARSEATFRONTLEFT())
        assertTrue(a.hasSEATHEATERHIGH())
    }

    @Test fun temperatureEncodesBothZones() {
        val t = CarServer.Action.parseFrom(CarAction.Temperature(22.5f).command().payload).vehicleAction.hvacTemperatureAdjustmentAction
        assertEquals(22.5f, t.driverTempCelsius)
        assertEquals(22.5f, t.passengerTempCelsius)
    }

    @Test fun shortcutsRoundTripThroughJson() {
        val list = listOf(Shortcut(name = "All", actions = CarAction.catalog))
        val decoded = json.decodeFromString<List<Shortcut>>(json.encodeToString(list))
        assertEquals(list, decoded)
    }

    @Test fun formatsTemperatures() {
        assertEquals("22°C", formatTemp(22f, false))
        assertEquals("21.5°C", formatTemp(21.5f, false))
        assertEquals("72°F", formatTemp(22.2f, true))
    }
}
