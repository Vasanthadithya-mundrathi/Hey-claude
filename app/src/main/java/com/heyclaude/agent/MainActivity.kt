package com.heyclaude.agent

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.heyclaude.agent.apps.AppInventory
import com.heyclaude.agent.permissions.PermissionChecklist
import com.heyclaude.agent.security.ApiKeyStore
import com.heyclaude.agent.settings.AgentSettings
import com.heyclaude.agent.ui.theme.ClaudeCoral
import com.heyclaude.agent.ui.theme.ClaudeMuted
import com.heyclaude.agent.ui.theme.HeyClaudeTheme
import com.heyclaude.agent.wake.HeyClaudeService

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { HeyClaudeTheme { SetupScreen() } }
    }
}

@Composable
private fun SetupScreen() {
    val context = LocalContext.current
    val activity = context as ComponentActivity
    val apiKeyStore = remember { ApiKeyStore(context) }
    val settings = remember { AgentSettings(context) }
    val appInventory = remember { AppInventory(context) }

    var refreshTick by remember { mutableIntStateOf(0) }
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshTick++
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer) }
    }

    var apiKeyInput by remember { mutableStateOf("") }
    var model by remember { mutableStateOf(settings.model) }
    var screenshots by remember { mutableStateOf(settings.useScreenshots) }
    var testCommand by remember { mutableStateOf("Open the Settings app") }

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refreshTick++ }
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refreshTick++ }

    @Suppress("UNUSED_EXPRESSION") refreshTick // read so status re-evaluates on resume
    val micOk = PermissionChecklist.hasMicrophone(context)
    val notifOk = PermissionChecklist.hasNotifications(context)
    val overlayOk = PermissionChecklist.hasOverlay(context)
    val accOk = PermissionChecklist.hasAccessibility(context)
    val usageOk = appInventory.hasUsageAccess()
    val keyOk = apiKeyStore.hasKey()
    val systemReady = micOk && notifOk && overlayOk && accOk

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("✳", color = ClaudeCoral, fontSize = 34.sp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        "Hey Claude",
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text("On-device voice agent", color = ClaudeMuted, fontSize = 14.sp)
                }
            }

            Spacer(Modifier.height(20.dp))
            SectionCard("Permissions") {
                PermissionRow("Microphone", "Capture your spoken command.", micOk) {
                    micLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                }
                PermissionRow("Notifications", "Show the active/listening signal.", notifOk) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notifLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
                PermissionRow("Display over apps", "Draw the floating overlay.", overlayOk) {
                    activity.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${context.packageName}")
                        )
                    )
                }
                PermissionRow("Accessibility", "Read the screen and tap/type for you.", accOk) {
                    activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
                PermissionRow("Usage access (optional)", "Detect recently-running apps.", usageOk) {
                    activity.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                }
            }

            Spacer(Modifier.height(16.dp))
            SectionCard("Anthropic API key") {
                Text(
                    if (keyOk) "A key is saved (encrypted on this device)."
                    else "No key saved yet. Paste your key and Save.",
                    color = ClaudeMuted,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = apiKeyInput,
                    onValueChange = { apiKeyInput = it },
                    label = { Text("sk-ant-…") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row {
                    Button(
                        onClick = {
                            if (apiKeyInput.isNotBlank()) {
                                apiKeyStore.saveKey(apiKeyInput)
                                apiKeyInput = ""
                                refreshTick++
                            }
                        }
                    ) { Text("Save key") }
                    Spacer(Modifier.width(10.dp))
                    OutlinedButton(onClick = { apiKeyStore.clearKey(); refreshTick++ }) {
                        Text("Clear")
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Tip: rotate any key you've shared in plain text.",
                    color = ClaudeMuted,
                    fontSize = 12.sp
                )
            }

            Spacer(Modifier.height(16.dp))
            SectionCard("Model") {
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it; settings.model = it },
                    label = { Text("Model id") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Send screenshots (vision)", color = MaterialTheme.colorScheme.onSurface)
                        Text(
                            "Uses the accessibility screenshot API for better control.",
                            color = ClaudeMuted,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = screenshots,
                        onCheckedChange = { screenshots = it; settings.useScreenshots = it }
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            SectionCard("Run") {
                Button(
                    onClick = { HeyClaudeService.start(context) },
                    enabled = systemReady,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (systemReady) "Start listening" else "Grant permissions to start") }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { HeyClaudeService.stop(context) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Stop service") }

                Spacer(Modifier.height(14.dp))
                Text("Quick test (skips wake word):", color = ClaudeMuted, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = testCommand,
                    onValueChange = { testCommand = it },
                    label = { Text("Command") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        val intent = Intent(context, HeyClaudeService::class.java)
                            .setAction(AgentIntents.ACTION_RUN_COMMAND)
                            .putExtra(AgentIntents.EXTRA_COMMAND, testCommand)
                        context.startForegroundService(intent)
                    },
                    enabled = systemReady && keyOk,
                    colors = ButtonDefaults.buttonColors(containerColor = ClaudeCoral),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Run test command") }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                title,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun PermissionRow(
    label: String,
    description: String,
    granted: Boolean,
    onGrant: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
            Text(description, color = ClaudeMuted, fontSize = 12.sp)
        }
        Spacer(Modifier.width(10.dp))
        if (granted) {
            Text("✓ Ready", color = ClaudeCoral, fontWeight = FontWeight.SemiBold)
        } else {
            Button(onClick = onGrant) { Text("Grant") }
        }
    }
}
