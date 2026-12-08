package com.futureink.teslashortcuts.tesla

import com.tesla.generated.carserver.common.Common
import com.tesla.generated.carserver.server.CarServer
import com.tesla.generated.universalmessage.UniversalMessage.Domain
import com.tesla.generated.vcsec.Vcsec
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.Locale
import kotlin.math.roundToInt

enum class Seat(val label: String) {
    DRIVER("Driver seat"),
    PASSENGER("Passenger seat"),
    REAR_LEFT("Rear left seat"),
    REAR_CENTER("Rear center seat"),
    REAR_RIGHT("Rear right seat"),
}

enum class HeatLevel(val label: String) { OFF("Off"), LOW("Low"), MEDIUM("Medium"), HIGH("High") }

enum class KeeperMode(val label: String) { OFF("Off"), KEEP("Keep on"), DOG("Dog mode"), CAMP("Camp mode") }

/** Shown values are converted for display only; the car always receives Celsius. */
fun formatTemp(celsius: Float, fahrenheit: Boolean): String =
    if (fahrenheit) "${(celsius * 9f / 5f + 32f).roundToInt()}°F"
    else String.format(Locale.US, "%.1f°C", celsius).replace(".0°", "°")

/** One step in a shortcut. Each knows how to encode itself as a vehicle command. */
@Serializable
sealed class CarAction {
    abstract fun describe(fahrenheit: Boolean): String

    /** Null for steps that don't talk to the car (e.g. [Wait]). */
    open fun command(): VehicleCommand? = null

    @Serializable @SerialName("climate")
    data class Climate(val on: Boolean) : CarAction() {
        override fun describe(fahrenheit: Boolean) = if (on) "Climate on" else "Climate off"
        override fun command() = infotainment { setHvacAutoAction(CarServer.HvacAutoAction.newBuilder().setPowerOn(on)) }
    }

    @Serializable @SerialName("temperature")
    data class Temperature(val celsius: Float) : CarAction() {
        override fun describe(fahrenheit: Boolean) = "Set temperature to ${formatTemp(celsius, fahrenheit)}"
        override fun command() = infotainment {
            setHvacTemperatureAdjustmentAction(
                CarServer.HvacTemperatureAdjustmentAction.newBuilder()
                    .setDriverTempCelsius(celsius)
                    .setPassengerTempCelsius(celsius)
                    .setLevel(CarServer.HvacTemperatureAdjustmentAction.Temperature.newBuilder().setTEMPMAX(void()))
            )
        }
    }

    @Serializable @SerialName("seat_heater")
    data class SeatHeater(val seat: Seat, val level: HeatLevel) : CarAction() {
        override fun describe(fahrenheit: Boolean) = "${seat.label} heat: ${level.label}"
        override fun command() = infotainment {
            val action = CarServer.HvacSeatHeaterActions.HvacSeatHeaterAction.newBuilder()
            when (level) {
                HeatLevel.OFF -> action.setSEATHEATEROFF(void())
                HeatLevel.LOW -> action.setSEATHEATERLOW(void())
                HeatLevel.MEDIUM -> action.setSEATHEATERMED(void())
                HeatLevel.HIGH -> action.setSEATHEATERHIGH(void())
            }
            when (seat) {
                Seat.DRIVER -> action.setCARSEATFRONTLEFT(void())
                Seat.PASSENGER -> action.setCARSEATFRONTRIGHT(void())
                Seat.REAR_LEFT -> action.setCARSEATREARLEFT(void())
                Seat.REAR_CENTER -> action.setCARSEATREARCENTER(void())
                Seat.REAR_RIGHT -> action.setCARSEATREARRIGHT(void())
            }
            setHvacSeatHeaterActions(CarServer.HvacSeatHeaterActions.newBuilder().addHvacSeatHeaterAction(action))
        }
    }

    @Serializable @SerialName("seat_cooler")
    data class SeatCooler(val passenger: Boolean, val level: HeatLevel) : CarAction() {
        override fun describe(fahrenheit: Boolean) = "${if (passenger) "Passenger" else "Driver"} seat ventilation: ${level.label}"
        override fun command() = infotainment {
            val lvl = when (level) {
                HeatLevel.OFF -> CarServer.HvacSeatCoolerActions.HvacSeatCoolerLevel_E.HvacSeatCoolerLevel_Off
                HeatLevel.LOW -> CarServer.HvacSeatCoolerActions.HvacSeatCoolerLevel_E.HvacSeatCoolerLevel_Low
                HeatLevel.MEDIUM -> CarServer.HvacSeatCoolerActions.HvacSeatCoolerLevel_E.HvacSeatCoolerLevel_Med
                HeatLevel.HIGH -> CarServer.HvacSeatCoolerActions.HvacSeatCoolerLevel_E.HvacSeatCoolerLevel_High
            }
            val pos = if (passenger) CarServer.HvacSeatCoolerActions.HvacSeatCoolerPosition_E.HvacSeatCoolerPosition_FrontRight
            else CarServer.HvacSeatCoolerActions.HvacSeatCoolerPosition_E.HvacSeatCoolerPosition_FrontLeft
            setHvacSeatCoolerActions(
                CarServer.HvacSeatCoolerActions.newBuilder().addHvacSeatCoolerAction(
                    CarServer.HvacSeatCoolerActions.HvacSeatCoolerAction.newBuilder().setSeatCoolerLevel(lvl).setSeatPosition(pos)
                )
            )
        }
    }

    @Serializable @SerialName("steering_wheel_heater")
    data class SteeringWheelHeater(val on: Boolean) : CarAction() {
        override fun describe(fahrenheit: Boolean) = "Steering wheel heat ${if (on) "on" else "off"}"
        override fun command() = infotainment {
            setHvacSteeringWheelHeaterAction(CarServer.HvacSteeringWheelHeaterAction.newBuilder().setPowerOn(on))
        }
    }

    @Serializable @SerialName("defrost")
    data class Defrost(val on: Boolean) : CarAction() {
        override fun describe(fahrenheit: Boolean) = "Defrost (max) ${if (on) "on" else "off"}"
        override fun command() = infotainment {
            setHvacSetPreconditioningMaxAction(CarServer.HvacSetPreconditioningMaxAction.newBuilder().setOn(on))
        }
    }

    @Serializable @SerialName("climate_keeper")
    data class ClimateKeeper(val mode: KeeperMode) : CarAction() {
        override fun describe(fahrenheit: Boolean) = "Climate keeper: ${mode.label}"
        override fun command() = infotainment {
            val m = when (mode) {
                KeeperMode.OFF -> CarServer.HvacClimateKeeperAction.ClimateKeeperAction_E.ClimateKeeperAction_Off
                KeeperMode.KEEP -> CarServer.HvacClimateKeeperAction.ClimateKeeperAction_E.ClimateKeeperAction_On
                KeeperMode.DOG -> CarServer.HvacClimateKeeperAction.ClimateKeeperAction_E.ClimateKeeperAction_Dog
                KeeperMode.CAMP -> CarServer.HvacClimateKeeperAction.ClimateKeeperAction_E.ClimateKeeperAction_Camp
            }
            setHvacClimateKeeperAction(CarServer.HvacClimateKeeperAction.newBuilder().setClimateKeeperAction(m).setManualOverride(true))
        }
    }

    @Serializable @SerialName("lock")
    data class Lock(val lock: Boolean) : CarAction() {
        override fun describe(fahrenheit: Boolean) = if (lock) "Lock doors" else "Unlock doors"
        override fun command() = vcsec {
            setRKEAction(if (lock) Vcsec.RKEAction_E.RKE_ACTION_LOCK else Vcsec.RKEAction_E.RKE_ACTION_UNLOCK)
        }
    }

    @Serializable @SerialName("trunk")
    data object OpenTrunk : CarAction() {
        override fun describe(fahrenheit: Boolean) = "Open trunk"
        override fun command() = vcsec {
            setClosureMoveRequest(Vcsec.ClosureMoveRequest.newBuilder().setRearTrunk(Vcsec.ClosureMoveType_E.CLOSURE_MOVE_TYPE_OPEN))
        }
    }

    @Serializable @SerialName("frunk")
    data object OpenFrunk : CarAction() {
        override fun describe(fahrenheit: Boolean) = "Open frunk"
        override fun command() = vcsec {
            setClosureMoveRequest(Vcsec.ClosureMoveRequest.newBuilder().setFrontTrunk(Vcsec.ClosureMoveType_E.CLOSURE_MOVE_TYPE_OPEN))
        }
    }

    @Serializable @SerialName("charge_port")
    data class ChargePort(val open: Boolean) : CarAction() {
        override fun describe(fahrenheit: Boolean) = if (open) "Open charge port" else "Close charge port"
        override fun command() = infotainment {
            if (open) setChargePortDoorOpen(CarServer.ChargePortDoorOpen.getDefaultInstance())
            else setChargePortDoorClose(CarServer.ChargePortDoorClose.getDefaultInstance())
        }
    }

    @Serializable @SerialName("charging")
    data class Charging(val start: Boolean) : CarAction() {
        override fun describe(fahrenheit: Boolean) = if (start) "Start charging" else "Stop charging"
        override fun command() = infotainment {
            val a = CarServer.ChargingStartStopAction.newBuilder()
            if (start) a.setStart(void()) else a.setStop(void())
            setChargingStartStopAction(a)
        }
    }

    @Serializable @SerialName("charge_limit")
    data class ChargeLimit(val percent: Int) : CarAction() {
        override fun describe(fahrenheit: Boolean) = "Set charge limit to $percent%"
        override fun command() = infotainment {
            setChargingSetLimitAction(CarServer.ChargingSetLimitAction.newBuilder().setPercent(percent))
        }
    }

    @Serializable @SerialName("sentry")
    data class Sentry(val on: Boolean) : CarAction() {
        override fun describe(fahrenheit: Boolean) = "Sentry mode ${if (on) "on" else "off"}"
        override fun command() = infotainment {
            setVehicleControlSetSentryModeAction(CarServer.VehicleControlSetSentryModeAction.newBuilder().setOn(on))
        }
    }

    @Serializable @SerialName("windows")
    data class Windows(val vent: Boolean) : CarAction() {
        override fun describe(fahrenheit: Boolean) = if (vent) "Vent windows" else "Close windows"
        override fun command() = infotainment {
            val a = CarServer.VehicleControlWindowAction.newBuilder()
            if (vent) a.setVent(void()) else a.setClose(void())
            setVehicleControlWindowAction(a)
        }
    }

    @Serializable @SerialName("flash")
    data object FlashLights : CarAction() {
        override fun describe(fahrenheit: Boolean) = "Flash lights"
        override fun command() = infotainment {
            setVehicleControlFlashLightsAction(CarServer.VehicleControlFlashLightsAction.getDefaultInstance())
        }
    }

    @Serializable @SerialName("honk")
    data object HonkHorn : CarAction() {
        override fun describe(fahrenheit: Boolean) = "Honk horn"
        override fun command() = infotainment {
            setVehicleControlHonkHornAction(CarServer.VehicleControlHonkHornAction.getDefaultInstance())
        }
    }

    @Serializable @SerialName("wait")
    data class Wait(val seconds: Int) : CarAction() {
        override fun describe(fahrenheit: Boolean) = "Wait $seconds s"
    }

    companion object {
        /** Templates offered in the "Add action" picker. */
        val catalog: List<CarAction> = listOf(
            Climate(true), Climate(false), Temperature(21.5f),
            SeatHeater(Seat.DRIVER, HeatLevel.HIGH), SeatCooler(false, HeatLevel.MEDIUM),
            SteeringWheelHeater(true), Defrost(true), ClimateKeeper(KeeperMode.DOG),
            Lock(true), Lock(false), OpenTrunk, OpenFrunk,
            ChargePort(true), ChargePort(false), Charging(true), Charging(false), ChargeLimit(80),
            Sentry(true), Windows(true), Windows(false), FlashLights, HonkHorn, Wait(5),
        )
    }
}

class VehicleCommand(val domain: Domain, val payload: ByteArray)

private fun void(): Common.Void = Common.Void.getDefaultInstance()

private inline fun infotainment(build: CarServer.VehicleAction.Builder.() -> Unit): VehicleCommand {
    val action = CarServer.VehicleAction.newBuilder().apply(build)
    return VehicleCommand(Domain.DOMAIN_INFOTAINMENT, CarServer.Action.newBuilder().setVehicleAction(action).build().toByteArray())
}

private inline fun vcsec(build: Vcsec.UnsignedMessage.Builder.() -> Unit): VehicleCommand =
    VehicleCommand(Domain.DOMAIN_VEHICLE_SECURITY, Vcsec.UnsignedMessage.newBuilder().apply(build).build().toByteArray())
