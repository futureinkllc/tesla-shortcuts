package com.futureink.teslashortcuts.ui

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.futureink.teslashortcuts.app
import com.futureink.teslashortcuts.data.Shortcut
import com.futureink.teslashortcuts.run.RunService
import com.futureink.teslashortcuts.run.ShortcutIcons
import com.futureink.teslashortcuts.widget.ShortcutWidget

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onSetup: () -> Unit, onEdit: (String?) -> Unit) {
    val context = LocalContext.current
    val repo = context.app.shortcuts
    val settings = context.app.settings
    val shortcuts by repo.shortcuts.collectAsState()
    val running by RunService.running.collectAsState()
    var confirmDelete by remember { mutableStateOf<Shortcut?>(null) }
    val ready = settings.vin != null && settings.signedIn && settings.loadKey() != null

    LaunchedEffect(shortcuts) {
        ShortcutIcons.sync(context, shortcuts)
        ShortcutWidget.refreshAll(context)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(settings.vehicleName ?: "Tesla Shortcuts") },
                actions = { IconButton(onClick = onSetup) { Icon(Icons.Filled.Settings, "Setup") } },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { onEdit(null) }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("New shortcut") })
        },
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(padding),
        ) {
            if (!ready) item {
                Card(Modifier.fillMaxWidth().clickable(onClick = onSetup)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Finish setup", style = MaterialTheme.typography.titleMedium)
                        Text("Connect your Tesla account and pair the app's key with your car.", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            items(shortcuts, key = { it.id }) { s ->
                ShortcutCard(
                    shortcut = s,
                    fahrenheit = settings.useFahrenheit,
                    running = running == s.id,
                    onRun = { RunService.start(context, s.id) },
                    onEdit = { onEdit(s.id) },
                    onPin = {
                        if (!ShortcutIcons.requestPin(context, s)) {
                            Toast.makeText(context, "Your launcher doesn't support pinned shortcuts. Use the widget instead.", Toast.LENGTH_LONG).show()
                        }
                    },
                    onDelete = { confirmDelete = s },
                    onMove = { delta -> repo.move(s.id, delta) },
                )
            }
            item {
                Text(
                    "Tip: long-press your home screen → Widgets → Tesla Shortcuts to add a one-tap widget.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    confirmDelete?.let { s ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete \"${s.name}\"?") },
            confirmButton = { TextButton(onClick = { repo.delete(s.id); confirmDelete = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ShortcutCard(
    shortcut: Shortcut,
    fahrenheit: Boolean,
    running: Boolean,
    onRun: () -> Unit,
    onEdit: () -> Unit,
    onPin: () -> Unit,
    onDelete: () -> Unit,
    onMove: (Int) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().clickable(onClick = onEdit)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(ShortcutIcons.bitmap(shortcut, 120).asImageBitmap(), null, Modifier.size(48.dp))
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Text(shortcut.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    shortcut.actions.joinToString(" · ") { it.describe(fahrenheit) }.ifBlank { "No actions yet" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (running) {
                CircularProgressIndicator(Modifier.size(40.dp).padding(8.dp), strokeWidth = 3.dp)
            } else {
                FilledTonalIconButton(onClick = onRun) { Icon(Icons.Filled.PlayArrow, "Run") }
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Add to home screen") }, leadingIcon = { Icon(Icons.Filled.Home, null) }, onClick = { menu = false; onPin() })
                    DropdownMenuItem(text = { Text("Edit") }, leadingIcon = { Icon(Icons.Filled.Edit, null) }, onClick = { menu = false; onEdit() })
                    DropdownMenuItem(text = { Text("Move up") }, onClick = { menu = false; onMove(-1) })
                    DropdownMenuItem(text = { Text("Move down") }, onClick = { menu = false; onMove(1) })
                    DropdownMenuItem(text = { Text("Delete") }, leadingIcon = { Icon(Icons.Filled.Delete, null) }, onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}
