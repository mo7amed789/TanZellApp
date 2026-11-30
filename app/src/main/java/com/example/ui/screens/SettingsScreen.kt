package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Cookie
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.model.OrgRole
import com.example.data.model.Organization
import com.example.data.model.TrustedDevice
import com.example.data.security.VaultStatus
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberAlert
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.MintPulse
import com.example.ui.theme.SkyInfo

@Composable
fun SettingsScreen(
    currentDeviceId: String,
    activeOrg: Organization?,
    activeRole: OrgRole,
    vaultStatus: VaultStatus,
    devices: List<TrustedDevice>,
    onEnableAppLock: (pin: String, biometric: Boolean) -> Unit,
    onDisableAppLock: () -> Unit,
    onRevokeDevice: (TrustedDevice) -> Unit,
    onSaveYoutubeCookies: (String) -> Unit,
    onUpdateQuotas: (jobsPerDay: Int, gbPerMonth: Double, concurrent: Int) -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showPinDialog by remember { mutableStateOf(false) }
    var cookiesText by remember { mutableStateOf("") }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MintPulse.copy(alpha = 0.45f))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Security, contentDescription = null, tint = MintPulse)
                        Spacer(Modifier.width(8.dp))
                        Text("Mobile Hardening & Keystore Vault", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "• Android Keystore AES-256-GCM EncryptedSharedPreferences: Active\n" +
                            "• Cleartext HTTP Traffic: Blocked (TLS 1.2+ enforced)\n" +
                            "• Android Auto-Backup (allowBackup): Disabled\n" +
                            "• Legacy v3.2 ngrok URL & plaintext store: Removed & migrated",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusPill(if (vaultStatus.appLockEnabled) "LOCK ARMED" else "LOCK OFF", if (vaultStatus.appLockEnabled) MintPulse else AmberAlert)
                        StatusPill(if (vaultStatus.hasYoutubeCookies) "COOKIES VAULTED" else "NO COOKIES", SkyInfo)
                    }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("Biometric & PIN App Lock", style = MaterialTheme.typography.titleMedium)
                            Text("Require PIN or biometrics on launch (FR-36)", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (vaultStatus.appLockEnabled) {
                        OutlinedButton(onClick = onDisableAppLock, modifier = Modifier.testTag("disable_app_lock_button")) {
                            Text("Disable")
                        }
                    } else {
                        Button(onClick = { showPinDialog = true }, modifier = Modifier.testTag("enable_app_lock_button")) {
                            Text("Enable")
                        }
                    }
                }
            }
        }

        if (activeOrg != null && activeRole.canManageOrg) {
            item {
                var jobsInput by remember(activeOrg.id) { mutableStateOf(activeOrg.jobsQuotaPerDay.toString()) }
                var gbInput by remember(activeOrg.id) { mutableStateOf(activeOrg.gbQuotaPerMonth.toInt().toString()) }
                var concInput by remember(activeOrg.id) { mutableStateOf(activeOrg.concurrentJobsLimit.toString()) }

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text("Organization Quotas (FR-23)", style = MaterialTheme.typography.titleMedium)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = jobsInput,
                                onValueChange = { if (it.all(Char::isDigit)) jobsInput = it },
                                label = { Text("Jobs/Day") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = gbInput,
                                onValueChange = { if (it.all(Char::isDigit)) gbInput = it },
                                label = { Text("GB/Month") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = concInput,
                                onValueChange = { if (it.all(Char::isDigit)) concInput = it },
                                label = { Text("Concurrent") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Button(
                            onClick = {
                                onUpdateQuotas(
                                    jobsInput.toIntOrNull() ?: activeOrg.jobsQuotaPerDay,
                                    gbInput.toDoubleOrNull() ?: activeOrg.gbQuotaPerMonth,
                                    concInput.toIntOrNull() ?: activeOrg.concurrentJobsLimit
                                )
                            },
                            modifier = Modifier.testTag("save_quotas_button")
                        ) {
                            Text("Save Quotas")
                        }
                    }
                }
            }
        }

        if (activeOrg != null && activeRole.canManageCookies) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Cookie, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(8.dp))
                                Text("YouTube Cookie Vault", style = MaterialTheme.typography.titleMedium)
                            }
                            StatusPill(activeOrg.youtubeCookieStatus ?: "NONE", SkyInfo)
                        }
                        Text(
                            "Netscape cookies are encrypted locally in Android Keystore and synced over TLS to paired servers. Auditors never see cookies.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = cookiesText,
                            onValueChange = { cookiesText = it },
                            label = { Text("Paste Netscape Cookies") },
                            minLines = 3,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth().testTag("youtube_cookies_input")
                        )
                        Button(
                            onClick = {
                                onSaveYoutubeCookies(cookiesText)
                                cookiesText = ""
                            },
                            enabled = cookiesText.trim().length >= 10,
                            modifier = Modifier.testTag("save_cookies_button")
                        ) {
                            Text("Encrypt & Save Cookies")
                        }
                    }
                }
            }
        }

        item { Text("Signed-In Devices & Revocation (FR-05)", style = MaterialTheme.typography.titleLarge) }

        items(devices, key = { it.id }) { dev ->
            val isThisDevice = dev.id == currentDeviceId
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.PhoneAndroid, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(if (isThisDevice) "${dev.deviceModel} (This device)" else dev.deviceModel, style = MaterialTheme.typography.titleMedium)
                            Text(dev.osVersion, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (dev.revoked) {
                        StatusPill("REVOKED", CrimsonAlert)
                    } else if (!isThisDevice) {
                        OutlinedButton(onClick = { onRevokeDevice(dev) }, modifier = Modifier.testTag("revoke_device_${dev.id}")) {
                            Text("Revoke", color = CrimsonAlert)
                        }
                    } else {
                        StatusPill("TRUSTED", MintPulse)
                    }
                }
            }
        }

        item {
            OutlinedButton(
                onClick = onSignOut,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = CrimsonAlert),
                border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth().testTag("sign_out_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Sign Out")
            }
        }
    }

    if (showPinDialog) {
        var pin by remember { mutableStateOf("") }
        var biometric by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text("Configure App Lock PIN") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) pin = it },
                        label = { Text("4–8 Digit Security PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("configure_pin_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Also allow Biometric unlock")
                        Switch(checked = biometric, onCheckedChange = { biometric = it })
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onEnableAppLock(pin, biometric)
                        showPinDialog = false
                    },
                    enabled = pin.length in 4..8,
                    modifier = Modifier.testTag("confirm_pin_button")
                ) {
                    Text("Arm Lock")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPinDialog = false }) { Text("Cancel") }
            }
        )
    }
}
