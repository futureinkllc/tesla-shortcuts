package com.futureink.teslashortcuts.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.futureink.teslashortcuts.app
import com.futureink.teslashortcuts.data.Region
import com.futureink.teslashortcuts.tesla.CarAction
import com.futureink.teslashortcuts.data.Shortcut
import com.futureink.teslashortcuts.run.RunResult
import com.futureink.teslashortcuts.run.ShortcutRunner
import com.futureink.teslashortcuts.tesla.VehicleSummary
import com.futureink.teslashortcuts.tesla.protocol.LocalKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val settings = context.app.settings
    val tesla = context.app.tesla
    val scope = rememberCoroutineScope()

    // Bumped after every change so the screen re-reads settings.
    var version by remember { mutableIntStateOf(0) }
    fun refresh() { version++ }
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    fun task(label: String, block: suspend () -> String?) {
        scope.launch {
            busy = label
            message = try { block() } catch (e: Exception) { "✗ ${e.message ?: e.javaClass.simpleName}" }
            busy = null
            refresh()
        }
    }

    val loginLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val code = result.data?.getStringExtra(LoginActivity.EXTRA_CODE)
        val error = result.data?.getStringExtra(LoginActivity.EXTRA_ERROR)
        when {
            code != null -> task("Signing in…") { tesla.exchangeCode(code); "✓ Signed in" }
            error != null -> message = "✗ $error"
        }
    }

    var clientId by remember { mutableStateOf(settings.clientId) }
    var clientSecret by remember { mutableStateOf(settings.clientSecret) }
    var domain by remember { mutableStateOf(settings.domain) }
    var showManualLogin by remember { mutableStateOf(false) }
    var manualCode by remember { mutableStateOf("") }
    var vehicles by remember { mutableStateOf<List<VehicleSummary>>(emptyList()) }
    val key = remember(version) { settings.loadKey() }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Setup") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
        )
    }) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (busy != null || message != null) {
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (busy != null) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.size(12.dp))
                            Text(busy!!)
                        } else Text(message!!)
                    }
                }
            }

            Step(1, "Tesla developer app", done = settings.clientId.isNotBlank() && settings.clientSecret.isNotBlank()) {
                Text(
                    "Create an app on developer.tesla.com with origin https://$domain and redirect URI " +
                        "https://$domain/callback/, then paste its credentials here.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(clientId, { clientId = it }, label = { Text("Client ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    clientSecret, { clientSecret = it }, label = { Text("Client secret") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(domain, { domain = it }, label = { Text("Domain") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Region", style = MaterialTheme.typography.labelLarge)
                Region.entries.forEach { r ->
                    FilterChip(
                        selected = settings.region == r,
                        onClick = { settings.region = r; refresh() },
                        label = { Text(r.label) },
                    )
                }
                Button(onClick = {
                    settings.clientId = clientId
                    settings.clientSecret = clientSecret
                    settings.domain = domain
                    message = "✓ Saved"
                    refresh()
                }) { Text("Save") }
            }

            Step(2, "App key (virtual key)", done = key != null) {
                if (key == null) {
                    Text("Generate the key this app uses to sign commands. Only its public half ever leaves the phone.", style = MaterialTheme.typography.bodySmall)
                    Button(onClick = { settings.saveKey(LocalKey.generate()); message = "✓ Key generated"; refresh() }) { Text("Generate key") }
                } else {
                    Text(
                        "Publish this public key at https://${settings.domain}/.well-known/appspecific/com.tesla.3p.public-key.pem",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    SelectionContainer {
                        Text(key.publicPem(), fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { copy(context, "Public key", key.publicPem()) }) { Text("Copy") }
                        OutlinedButton(onClick = {
                            context.startActivity(Intent.createChooser(
                                Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, key.publicPem()), "Share public key"))
                        }) { Text("Share") }
                        OutlinedButton(onClick = {
                            task("Checking your domain…") { checkPublishedKey(settings.domain, key) }
                        }) { Text("Check") }
                    }
                }
            }

            Step(3, "Register domain with Tesla", done = settings.domainRegistered) {
                Text("Tells Tesla your domain and public key belong to this app. Do this after the key is published.", style = MaterialTheme.typography.bodySmall)
                Button(enabled = busy == null, onClick = {
                    task("Registering…") { tesla.registerDomain(); "✓ Domain registered with Tesla" }
                }) { Text(if (settings.domainRegistered) "Register again" else "Register") }
            }

            Step(4, "Sign in to Tesla", done = settings.signedIn) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = busy == null && settings.clientSecret.isNotBlank(), onClick = {
                        loginLauncher.launch(Intent(context, LoginActivity::class.java))
                    }) { Text(if (settings.signedIn) "Sign in again" else "Sign in") }
                    if (settings.signedIn) TextButton(onClick = { settings.signOut(); refresh() }) { Text("Sign out") }
                }
                // Fallback if Tesla's login page refuses to work inside the app.
                TextButton(onClick = { showManualLogin = !showManualLogin }) { Text("Sign-in page not working?") }
                if (showManualLogin) {
                    Text(
                        "Sign in using your browser instead. After signing in you land on a page showing a code: copy it and paste it here.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedButton(onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(tesla.authorizeUrl("manual"))))
                    }) { Text("Open sign-in in browser") }
                    OutlinedTextField(manualCode, { manualCode = it }, label = { Text("Paste code") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Button(enabled = manualCode.isNotBlank() && busy == null, onClick = {
                        val code = manualCode.trim().let { c -> Uri.parse(c).getQueryParameter("code") ?: c }
                        task("Signing in…") { tesla.exchangeCode(code); manualCode = ""; "✓ Signed in" }
                    }) { Text("Use code") }
                }
            }

            Step(5, "Choose your car", done = settings.vin != null) {
                settings.vin?.let { Text("Selected: ${settings.vehicleName ?: "Tesla"} ($it)") }
                Button(enabled = busy == null && settings.signedIn, onClick = {
                    task("Loading cars…") {
                        vehicles = tesla.listVehicles()
                        if (vehicles.isEmpty()) "No cars found on this account" else null
                    }
                }) { Text("Load cars") }
                vehicles.forEach { v ->
                    FilterChip(
                        selected = settings.vin == v.vin,
                        onClick = {
                            settings.vin = v.vin
                            settings.vehicleName = v.name
                            settings.clearSessionCache()
                            refresh()
                        },
                        label = { Text("${v.name} · ${v.state}") },
                    )
                }
            }

            Step(6, "Pair the key with your car", done = false) {
                Text(
                    "Opens Tesla's pairing page; the Tesla app asks you to approve \"${settings.domain}\". " +
                        "Have your phone key ready. Then test with a light flash.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        val vinParam = settings.vin?.let { "?vin=$it" } ?: ""
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://tesla.com/_ak/${settings.domain}$vinParam")))
                    }) { Text("Pair key") }
                    OutlinedButton(enabled = busy == null && settings.vin != null && key != null && settings.signedIn, onClick = {
                        task("Flashing lights (may wake the car)…") {
                            val test = Shortcut(name = "Test", actions = listOf(CarAction.FlashLights))
                            when (val r = ShortcutRunner(settings, tesla).run(test) { step -> busy = step }) {
                                RunResult.Success -> "✓ It works! The car flashed its lights."
                                is RunResult.PartialFailure -> "✗ ${r.failed.first().second}"
                                is RunResult.Failure -> "✗ ${r.message}"
                            }
                        }
                    }) { Text("Test") }
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Show temperatures in °F", Modifier.weight(1f))
                    Switch(settings.useFahrenheit, { settings.useFahrenheit = it; refresh() })
                }
            }
        }
    }
}

@Composable
private fun Step(number: Int, title: String, done: Boolean, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (done) Icons.Filled.CheckCircle else Icons.Filled.Info, null,
                    tint = if (done) Color(0xFF2E7D32) else MaterialTheme.colorScheme.outline,
                )
                Spacer(Modifier.size(8.dp))
                Text("$number. $title", style = MaterialTheme.typography.titleMedium)
            }
            content()
        }
    }
}

private fun copy(context: Context, label: String, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
}

private suspend fun checkPublishedKey(domain: String, key: LocalKey): String = withContext(Dispatchers.IO) {
    val url = "https://$domain/.well-known/appspecific/com.tesla.3p.public-key.pem"
    OkHttpClient().newCall(Request.Builder().url(url).build()).execute().use { rsp ->
        if (!rsp.isSuccessful) return@withContext "✗ Not found at $url (HTTP ${rsp.code})"
        val published = runCatching { LocalKey.pemBody(rsp.body!!.string()) }.getOrNull()
        if (published != null && published.contentEquals(key.keyPair.public.encoded)) "✓ Your key is published correctly"
        else "✗ A different key is published at $url"
    }
}
