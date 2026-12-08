package com.futureink.teslashortcuts.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.futureink.teslashortcuts.app
import com.futureink.teslashortcuts.run.ShortcutIcons
import com.futureink.teslashortcuts.ui.AppTheme

/** Shown when a widget is placed: pick which shortcut it runs. */
class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        setContent {
            AppTheme {
                Surface(Modifier.fillMaxSize()) {
                    val shortcuts by app.shortcuts.shortcuts.collectAsState()
                    Column(Modifier.padding(16.dp)) {
                        Text("Which shortcut should this widget run?", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.size(16.dp))
                        if (shortcuts.isEmpty()) Text("Create a shortcut in the app first.")
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(shortcuts, key = { it.id }) { s ->
                                Row(
                                    Modifier.fillMaxWidth().clickable {
                                        ShortcutWidget.bind(this@WidgetConfigActivity, widgetId, s.id)
                                        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
                                        finish()
                                    }.padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Image(ShortcutIcons.bitmap(s, 96).asImageBitmap(), null, Modifier.size(40.dp))
                                    Spacer(Modifier.width(12.dp))
                                    Text(s.name, style = MaterialTheme.typography.titleMedium)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
