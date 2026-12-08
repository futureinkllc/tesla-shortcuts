package com.futureink.teslashortcuts.data

import android.content.Context
import com.futureink.teslashortcuts.tesla.CarAction
import com.futureink.teslashortcuts.tesla.HeatLevel
import com.futureink.teslashortcuts.tesla.Seat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

@Serializable
data class Shortcut(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val emoji: String = "🔥",
    val color: Long = 0xFFE53935,
    val actions: List<CarAction> = emptyList(),
)

/** Stores shortcuts as JSON in SharedPreferences and exposes them as a flow. */
class ShortcutRepository(context: Context) {
    private val prefs = context.getSharedPreferences("shortcuts", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val state = MutableStateFlow(load())

    val shortcuts: StateFlow<List<Shortcut>> = state

    fun get(id: String): Shortcut? = state.value.firstOrNull { it.id == id }

    fun save(shortcut: Shortcut) {
        val list = state.value.toMutableList()
        val i = list.indexOfFirst { it.id == shortcut.id }
        if (i >= 0) list[i] = shortcut else list.add(shortcut)
        persist(list)
    }

    fun delete(id: String) = persist(state.value.filterNot { it.id == id })

    fun move(id: String, delta: Int) {
        val list = state.value.toMutableList()
        val i = list.indexOfFirst { it.id == id }
        val j = i + delta
        if (i < 0 || j !in list.indices) return
        list.add(j, list.removeAt(i))
        persist(list)
    }

    private fun persist(list: List<Shortcut>) {
        prefs.edit().putString("list", json.encodeToString(list)).apply()
        state.value = list
    }

    private fun load(): List<Shortcut> {
        val raw = prefs.getString("list", null) ?: return defaults().also {
            prefs.edit().putString("list", json.encodeToString(it)).apply()
        }
        return try { json.decodeFromString(raw) } catch (e: Exception) { emptyList() }
    }

    private fun defaults() = listOf(
        Shortcut(
            name = "Warm up", emoji = "🔥", color = 0xFFE53935,
            actions = listOf(
                CarAction.Climate(true),
                CarAction.Temperature(22f),
                CarAction.SeatHeater(Seat.DRIVER, HeatLevel.HIGH),
                CarAction.SteeringWheelHeater(true),
            ),
        ),
        Shortcut(
            name = "Defrost", emoji = "❄️", color = 0xFF1E88E5,
            actions = listOf(CarAction.Defrost(true), CarAction.SeatHeater(Seat.DRIVER, HeatLevel.HIGH)),
        ),
        Shortcut(name = "Lock", emoji = "🔒", color = 0xFF546E7A, actions = listOf(CarAction.Lock(true))),
    )
}
