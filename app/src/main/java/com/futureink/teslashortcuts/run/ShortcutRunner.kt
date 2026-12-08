package com.futureink.teslashortcuts.run

import com.futureink.teslashortcuts.data.AppSettings
import com.futureink.teslashortcuts.data.Shortcut
import com.futureink.teslashortcuts.tesla.CarAction
import com.futureink.teslashortcuts.tesla.TeslaClient
import com.futureink.teslashortcuts.tesla.VehicleCommander
import com.futureink.teslashortcuts.tesla.VehicleOfflineException
import com.futureink.teslashortcuts.tesla.NotSignedInException
import com.futureink.teslashortcuts.tesla.protocol.KeyNotPairedException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

sealed class RunResult {
    data object Success : RunResult()
    data class PartialFailure(val failed: List<Pair<String, String>>) : RunResult()
    data class Failure(val message: String) : RunResult()
}

/** Wakes the car if needed and executes a shortcut's actions in order. */
class ShortcutRunner(private val settings: AppSettings, private val client: TeslaClient) {

    suspend fun run(shortcut: Shortcut, progress: (String) -> Unit): RunResult {
        val vin = settings.vin ?: return RunResult.Failure("No car selected. Open the app to finish setup.")
        val key = settings.loadKey() ?: return RunResult.Failure("No app key. Open the app to finish setup.")
        if (!settings.signedIn) return RunResult.Failure("Not signed in to Tesla. Open the app to sign in.")
        if (shortcut.actions.isEmpty()) return RunResult.Failure("This shortcut has no actions.")

        return try {
            withTimeout(TOTAL_TIMEOUT_MS) {
                val commander = VehicleCommander(client, settings, vin, key)
                ensureAwake(vin, progress)
                val failed = mutableListOf<Pair<String, String>>()
                for ((index, action) in shortcut.actions.withIndex()) {
                    val label = action.describe(settings.useFahrenheit)
                    progress("${index + 1}/${shortcut.actions.size}: $label")
                    if (action is CarAction.Wait) {
                        delay(action.seconds * 1000L)
                        continue
                    }
                    val command = action.command() ?: continue
                    try {
                        try {
                            commander.execute(command)
                        } catch (e: VehicleOfflineException) {
                            // Car dozed off between steps: wake it and try this step once more.
                            ensureAwake(vin, progress)
                            commander.execute(command)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: KeyNotPairedException) {
                        throw e
                    } catch (e: NotSignedInException) {
                        throw e
                    } catch (e: Exception) {
                        failed += label to (e.message ?: e.javaClass.simpleName)
                    }
                }
                if (failed.isEmpty()) RunResult.Success else RunResult.PartialFailure(failed)
            }
        } catch (e: TimeoutCancellationException) {
            RunResult.Failure("Timed out waiting for the car. It may have poor connectivity.")
        } catch (e: Exception) {
            RunResult.Failure(e.message ?: e.javaClass.simpleName)
        }
    }

    private suspend fun ensureAwake(vin: String, progress: (String) -> Unit) {
        if (client.vehicleState(vin) == "online") return
        progress("Waking up the car…")
        var state = client.wakeUp(vin)
        val start = System.currentTimeMillis()
        var lastWake = start
        while (state != "online") {
            if (System.currentTimeMillis() - start > WAKE_TIMEOUT_MS) throw VehicleOfflineException()
            delay(POLL_INTERVAL_MS)
            state = if (System.currentTimeMillis() - lastWake > REWAKE_AFTER_MS) {
                lastWake = System.currentTimeMillis()
                client.wakeUp(vin)
            } else {
                client.vehicleState(vin)
            }
        }
    }

    private companion object {
        const val TOTAL_TIMEOUT_MS = 180_000L
        const val WAKE_TIMEOUT_MS = 90_000L
        const val REWAKE_AFTER_MS = 30_000L
        const val POLL_INTERVAL_MS = 3_000L
    }
}
