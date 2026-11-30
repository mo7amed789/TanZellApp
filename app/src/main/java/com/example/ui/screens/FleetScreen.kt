package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.PowerOff
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.FleetServer
import com.example.data.model.OrgRole
import com.example.data.model.Organization
import com.example.data.model.ServerStatus
import com.example.data.model.Workspace
import com.example.data.security.EncryptedVault
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.StatusPill
import com.example.ui.components.generateQrCodeBitmap
import com.example.ui.theme.AmberAlert
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.MintPulse
import com.example.ui.theme.SkyInfo
import java.util.UUID

@Composable
fun FleetScreen(
    activeOrg: Organization?,
    activeWorkspace: Workspace?,
    activeRole: OrgRole,
    servers: List<FleetServer>,
    onRegisterServer: (name: String, url: String, tagsCsv: String, region: String) -> Unit,
    onOpenQrScanner: () -> Unit,
    onToggleMaintenance: (FleetServer) -> Unit,
    onTriggerFailover: (FleetServer) -> Unit,
    onRefreshHealth: (FleetServer) -> Unit,
    onRemoveServer: (FleetServer) -> Unit,
    modifier: Modifier = Modifier
) {
    var showAddServerDialog by remember { mutableStateOf(false) }
    var qrPreviewServer by remember { mutableStateOf<FleetServer?>(null) }

    if (activeOrg == null) {
        Column(modifier = modifier.fillMaxSize().padding(16.dp)) {
            EmptyStateCard(
                icon = Icons.Default.Dns,
                title = "No Organization Selected",
                description = "Create or join an organization on the Overview tab to manage a Nebula server fleet."
            )
        }
        return
    }

    val wsServers = if (activeWorkspace == null) servers else servers.filter { it.workspaceId == activeWorkspace.id }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (activeRole.canManageServers) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { showAddServerDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("fleet_add_server_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add HTTPS Server")
                    }
                    OutlinedButton(
                        onClick = onOpenQrScanner,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("fleet_qr_pair_button")
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("QR Pair")
                    }
                }
            }
        }

        if (wsServers.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.Dns,
                    title = "No Fleet Nodes in Workspace",
                    description = "Connect Nebula servers via HTTPS URL or single-use 15-minute QR pairing. No hard-coded tunnel URLs are shipped.",
                    actionLabel = if (activeRole.canManageServers) "Register Server" else null,
                    testTag = "fleet_empty_register_button",
                    onAction = if (activeRole.canManageServers) { { showAddServerDialog = true } } else null
                )
            }
        } else {
            items(wsServers, key = { it.id }) { server ->
                FleetServerCard(
                    server = server,
                    canManage = activeRole.canManageServers,
                    onToggleMaintenance = { onToggleMaintenance(server) },
                    onTriggerFailover = { onTriggerFailover(server) },
                    onRefreshHealth = { onRefreshHealth(server) },
                    onShowPairingQr = { qrPreviewServer = server },
                    onRemove = { onRemoveServer(server) }
                )
            }
        }
    }

    if (showAddServerDialog) {
        RegisterServerDialog(
            onConfirm = { name, url, tags, region ->
                onRegisterServer(name, url, tags, region)
                showAddServerDialog = false
            },
            onDismiss = { showAddServerDialog = false }
        )
    }

    qrPreviewServer?.let { srv ->
        val oneTimeCode = remember(srv.id) { UUID.randomUUID().toString().take(8).uppercase() }
        val payload = "tanzeel://pair?url=${srv.serverUrl}&code=$oneTimeCode&name=${srv.name}&tags=${srv.tags.joinToString(",")}"
        val bitmap = remember(payload) { generateQrCodeBitmap(payload) }
        AlertDialog(
            onDismissRequest = { qrPreviewServer = null },
            title = { Text("Single-Use Pairing QR (15m TTL)") },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "Server pairing QR code",
                            modifier = Modifier.size(200.dp)
                        )
                    }
                    Text(
                        text = "Code: $oneTimeCode • ${srv.serverUrl}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { qrPreviewServer = null }) { Text("Done") }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FleetServerCard(
    server: FleetServer,
    canManage: Boolean,
    onToggleMaintenance: () -> Unit,
    onTriggerFailover: () -> Unit,
    onRefreshHealth: () -> Unit,
    onShowPairingQr: () -> Unit,
    onRemove: () -> Unit
) {
    val statusColor = when (server.serverStatus()) {
        ServerStatus.ONLINE -> MintPulse
        ServerStatus.MAINTENANCE -> AmberAlert
        ServerStatus.OFFLINE -> CrimsonAlert
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.4f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(server.name, style = MaterialTheme.typography.titleLarge)
                    Text(
                        server.serverUrl,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                StatusPill(server.status, statusColor)
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusPill("yt-dlp ${if (server.engineReady) "OK" else "DOWN"}", if (server.engineReady) MintPulse else CrimsonAlert)
                StatusPill("FFmpeg ${if (server.ffmpegReady) "OK" else "DOWN"}", if (server.ffmpegReady) MintPulse else CrimsonAlert)
                StatusPill("Python ${if (server.pythonReady) "OK" else "DOWN"}", if (server.pythonReady) MintPulse else CrimsonAlert)
                server.tags.forEach { tag ->
                    StatusPill("#$tag", SkyInfo)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("CPU / Queue Load: ${server.loadPercent}%", style = MaterialTheme.typography.labelMedium)
                    Text("${server.diskFreeGb.toInt()} GB free • ${server.activeJobsCount} active", style = MaterialTheme.typography.labelMedium)
                }
                LinearProgressIndicator(
                    progress = { (server.loadPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                )
            }

            if (canManage) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = onRefreshHealth,
                        modifier = Modifier.testTag("refresh_server_${server.id}")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Probe")
                    }
                    OutlinedButton(
                        onClick = onToggleMaintenance,
                        modifier = Modifier.testTag("maint_server_${server.id}")
                    ) {
                        Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (server.serverStatus() == ServerStatus.MAINTENANCE) "Resume" else "Drain")
                    }
                    if (server.serverStatus() != ServerStatus.OFFLINE) {
                        OutlinedButton(
                            onClick = onTriggerFailover,
                            modifier = Modifier.testTag("failover_server_${server.id}")
                        ) {
                            Icon(Icons.Default.PowerOff, contentDescription = null, tint = CrimsonAlert, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Failover", color = CrimsonAlert)
                        }
                    }
                    IconButton(onClick = onShowPairingQr, modifier = Modifier.testTag("qr_server_${server.id}")) {
                        Icon(Icons.Default.QrCode2, contentDescription = "Show single-use pairing QR")
                    }
                    IconButton(onClick = onRemove, modifier = Modifier.testTag("delete_server_${server.id}")) {
                        Icon(Icons.Default.Delete, contentDescription = "Remove server", tint = CrimsonAlert)
                    }
                }
            }
        }
    }
}

@Composable
private fun RegisterServerDialog(
    onConfirm: (name: String, url: String, tagsCsv: String, region: String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    var serverUrl by remember { mutableStateOf("https://") }
    var tagsCsv by remember { mutableStateOf("gpu,cairo") }
    var region by remember { mutableStateOf("eu-central") }

    val validUrl = remember(serverUrl) {
        EncryptedVault.validateEnterpriseHttpsUrl(serverUrl, allowPrivateLanServer = true) != null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Register Nebula Server") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Server Name") },
                    placeholder = { Text("Cairo GPU Node 01") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("register_server_name_input")
                )
                OutlinedTextField(
                    value = serverUrl,
                    onValueChange = { serverUrl = it },
                    label = { Text("HTTPS Server URL") },
                    isError = serverUrl.length > 8 && !validUrl,
                    supportingText = { Text("TLS 1.2+ required (https://)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("register_server_url_input")
                )
                OutlinedTextField(
                    value = tagsCsv,
                    onValueChange = { tagsCsv = it },
                    label = { Text("Capability Tags (comma-separated)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("register_server_tags_input")
                )
                OutlinedTextField(
                    value = region,
                    onValueChange = { region = it },
                    label = { Text("Region") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name, serverUrl, tagsCsv, region) },
                enabled = name.trim().length >= 2 && validUrl,
                modifier = Modifier.testTag("confirm_register_server_button")
            ) {
                Text("Register")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
