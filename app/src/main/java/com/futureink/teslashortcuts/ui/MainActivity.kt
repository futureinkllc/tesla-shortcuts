package com.futureink.teslashortcuts.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.Surface
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        setContent {
            AppTheme {
                Surface {
                    val nav = rememberNavController()
                    NavHost(nav, startDestination = "home") {
                        composable("home") {
                            HomeScreen(
                                onSetup = { nav.navigate("setup") },
                                onEdit = { id -> nav.navigate(if (id == null) "edit" else "edit?id=$id") },
                            )
                        }
                        composable("setup") { SetupScreen(onBack = { nav.popBackStack() }) }
                        composable("edit?id={id}") { entry ->
                            EditShortcutScreen(entry.arguments?.getString("id"), onDone = { nav.popBackStack() })
                        }
                    }
                }
            }
        }
    }
}
