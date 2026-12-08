package com.futureink.teslashortcuts.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.futureink.teslashortcuts.app
import com.futureink.teslashortcuts.data.Shortcut
import com.futureink.teslashortcuts.tesla.CarAction
import com.futureink.teslashortcuts.tesla.HeatLevel
import com.futureink.teslashortcuts.tesla.KeeperMode
import com.futureink.teslashortcuts.tesla.Seat
import com.futureink.teslashortcuts.tesla.formatTemp
import kotlin.math.roundToInt

private val EMOJIS = listOf("🔥", "❄️", "🌡️", "💺", "🔒", "🔓", "⚡", "🔋", "🚗", "🧳", "🐶", "⛺", "💨", "🌙", "☀️", "🏠")
private val COLORS = listOf(0xFFE53935, 0xFFFB8C00, 0xFFFDD835, 0xFF43A047, 0xFF00897B, 0xFF1E88E5, 0xFF5E35B1, 0xFF546E7A, 0xFF212121)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditShortcutScreen(shortcutId: String?, onDone: () -> Unit) {
    val context = LocalContext.current
    val repo = context.app.shortcuts
    val fahrenheit = context.app.settings.useFahrenheit
    val original = remember { shortcutId?.let { repo.get(it) } ?: Shortcut(name = "") }

    var name by remember { mutableStateOf(original.name) }
    var emoji by remember { mutableStateOf(original.emoji) }
    var color by remember { mutableStateOf(original.color) }
    var actions by remember { mutableStateOf(original.actions) }
    var picking by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Pair<Int, CarAction>?>(null) }

    fun save() {
        repo.save(original.copy(name = name.ifBlank { "Shortcut" }, emoji = emoji, color = color, actions = actions))
        onDone()
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(if (shortcutId == null) "New shortcut" else "Edit shortcut") },
            navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            actions = { TextButton(onClick = ::save) { Text("Save") } },
        )
    }) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())

            Text("Icon", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                EMOJIS.forEach { e ->
                    Box(
                        Modifier.size(44.dp).clip(CircleShape)
                            .background(if (e == emoji) Color(color) else MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { emoji = e },
                        contentAlignment = Alignment.Center,
                    ) { Text(e, fontSize = 22.sp) }
                }
            }
            Text("Color", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                COLORS.forEach { c ->
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).background(Color(c))
                            .then(if (c == color) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                            .clickable { color = c }
                    )
                }
            }

            Text("Actions (run in order)", style = MaterialTheme.typography.labelLarge)
            Card(Modifier.fillMaxWidth()) {
                if (actions.isEmpty()) Text("No actions yet.", Modifier.padding(16.dp))
                actions.forEachIndexed { i, a ->
                    if (i > 0) HorizontalDivider()
                    Row(
                        Modifier.fillMaxWidth().clickable { editing = i to a }.padding(start = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${i + 1}. ${a.describe(fahrenheit)}", Modifier.weight(1f))
                        IconButton(enabled = i > 0, onClick = {
                            actions = actions.toMutableList().apply { add(i - 1, removeAt(i)) }
                        }) { Icon(Icons.Filled.KeyboardArrowUp, "Move up") }
                        IconButton(enabled = i < actions.lastIndex, onClick = {
                            actions = actions.toMutableList().apply { add(i + 1, removeAt(i)) }
                        }) { Icon(Icons.Filled.KeyboardArrowDown, "Move down") }
                        IconButton(onClick = { actions = actions.filterIndexed { j, _ -> j != i } }) { Icon(Icons.Filled.Close, "Remove") }
                    }
                }
            }
            OutlinedButton(onClick = { picking = true }) {
                Icon(Icons.Filled.Add, null)
                Text("Add action")
            }
        }
    }

    if (picking) {
        AlertDialog(
            onDismissRequest = { picking = false },
            title = { Text("Add action") },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(CarAction.catalog) { a ->
                        Text(
                            a.describe(fahrenheit),
                            Modifier.fillMaxWidth().clickable {
                                picking = false
                                if (hasParameters(a)) editing = -1 to a else actions = actions + a
                            }.padding(vertical = 12.dp),
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { picking = false }) { Text("Cancel") } },
        )
    }

    editing?.let { (index, action) ->
        if (!hasParameters(action)) {
            editing = null
            return@let
        }
        ActionEditor(
            action = action,
            fahrenheit = fahrenheit,
            onDismiss = { editing = null },
            onDone = { updated ->
                actions = if (index < 0) actions + updated else actions.toMutableList().apply { set(index, updated) }
                editing = null
            },
        )
    }
}

private fun hasParameters(a: CarAction) = when (a) {
    CarAction.OpenTrunk, CarAction.OpenFrunk, CarAction.FlashLights, CarAction.HonkHorn -> false
    else -> true
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActionEditor(action: CarAction, fahrenheit: Boolean, onDismiss: () -> Unit, onDone: (CarAction) -> Unit) {
    var value by remember { mutableStateOf(action) }

    @Composable
    fun Toggle(label: String, on: Boolean, set: (Boolean) -> CarAction) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f))
            Switch(on, { value = set(it) })
        }
    }

    @Composable
    fun <T> Choice(options: List<T>, selected: T, label: (T) -> String, pick: (T) -> Unit) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { o -> FilterChip(selected = o == selected, onClick = { pick(o) }, label = { Text(label(o)) }) }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(value.describe(fahrenheit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (val v = value) {
                    is CarAction.Climate -> Toggle("Turn climate on", v.on) { CarAction.Climate(it) }
                    is CarAction.SteeringWheelHeater -> Toggle("Heat on", v.on) { CarAction.SteeringWheelHeater(it) }
                    is CarAction.Defrost -> Toggle("Defrost on", v.on) { CarAction.Defrost(it) }
                    is CarAction.Sentry -> Toggle("Sentry on", v.on) { CarAction.Sentry(it) }
                    is CarAction.Lock -> Toggle("Lock (off = unlock)", v.lock) { CarAction.Lock(it) }
                    is CarAction.ChargePort -> Toggle("Open (off = close)", v.open) { CarAction.ChargePort(it) }
                    is CarAction.Charging -> Toggle("Start (off = stop)", v.start) { CarAction.Charging(it) }
                    is CarAction.Windows -> Toggle("Vent (off = close)", v.vent) { CarAction.Windows(it) }
                    is CarAction.Temperature -> {
                        Text(formatTemp(v.celsius, fahrenheit), style = MaterialTheme.typography.headlineMedium)
                        Slider(
                            value = v.celsius, valueRange = 15f..28f, steps = 25,
                            onValueChange = { value = CarAction.Temperature((it * 2).roundToInt() / 2f) },
                        )
                    }
                    is CarAction.SeatHeater -> {
                        Choice(Seat.entries, v.seat, { it.label }) { value = v.copy(seat = it) }
                        Choice(HeatLevel.entries, v.level, { it.label }) { value = v.copy(level = it) }
                    }
                    is CarAction.SeatCooler -> {
                        Choice(listOf(false, true), v.passenger, { if (it) "Passenger" else "Driver" }) { value = v.copy(passenger = it) }
                        Choice(HeatLevel.entries, v.level, { it.label }) { value = v.copy(level = it) }
                    }
                    is CarAction.ClimateKeeper -> Choice(KeeperMode.entries, v.mode, { it.label }) { value = CarAction.ClimateKeeper(it) }
                    is CarAction.ChargeLimit -> {
                        Text("${v.percent}%", style = MaterialTheme.typography.headlineMedium)
                        Slider(v.percent.toFloat(), { value = CarAction.ChargeLimit(it.roundToInt()) }, valueRange = 50f..100f, steps = 49)
                    }
                    is CarAction.Wait -> {
                        Text("${v.seconds} seconds", style = MaterialTheme.typography.headlineMedium)
                        Slider(v.seconds.toFloat(), { value = CarAction.Wait(it.roundToInt()) }, valueRange = 1f..60f, steps = 58)
                    }
                    else -> Text("No options")
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(value) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
