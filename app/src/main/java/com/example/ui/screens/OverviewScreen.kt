package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Mail
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.FleetServer
import com.example.data.model.JobStatus
import com.example.data.model.MediaJob
import com.example.data.model.OrgAlert
import com.example.data.model.OrgInvite
import com.example.data.model.OrgRole
import com.example.data.model.Organization
import com.example.data.model.ServerStatus
import com.example.data.model.Workspace
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.RoleBadge
import com.example.ui.components.StatusPill
import com.example.ui.components.shareTextReport
import com.example.ui.theme.AmberAlert
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.EmeraldDeep
import com.example.ui.theme.MintPulse
import com.example.ui.theme.SkyInfo
import com.example.ui.theme.TealAccent
import java.util.Locale

@Composable
fun OverviewScreen(
    activeOrg: Organization?,
    activeWorkspace: Workspace?,
    activeRole: OrgRole,
    servers: List<FleetServer>,
    jobs: List<MediaJob>,
    alerts: List<OrgAlert>,
    pendingInvites: List<OrgInvite>,
    onAcceptInvite: (OrgInvite) -> Unit,
    onCreateOrg: () -> Unit,
    onQuickNewJob: () -> Unit,
    onQuickPairServer: () -> Unit,
    onAcknowledgeAlert: (OrgAlert) -> Unit,
    onBuildCsv: () -> String?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (pendingInvites.isNotEmpty()) {
            item {
                PendingInvitesCard(
                    invites = pendingInvites,
                    onAccept = onAcceptInvite
                )
            }
        }

        if (activeOrg == null) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.Dns,
                    title = "Welcome to Tanzeel Enterprise",
                    description = "Create your first Organization to isolate servers, enforce RBAC roles, meter quotas, and orchestrate media jobs.",
                    actionLabel = "Create Organization",
                    testTag = "overview_create_org_button",
                    onAction = onCreateOrg
                )
            }
            return@LazyColumn
        }

        val workspaceJobs = if (activeWorkspace == null) jobs else jobs.filter { it.workspaceId == activeWorkspace.id }
        val workspaceServers = if (activeWorkspace == null) servers else servers.filter { it.workspaceId == activeWorkspace.id }

        val completedCount = workspaceJobs.count { it.jobStatus() == JobStatus.COMPLETED }
        val finishedCount = workspaceJobs.count { it.jobStatus() == JobStatus.COMPLETED || it.jobStatus() == JobStatus.FAILED }
        val successRate = if (finishedCount == 0) 100 else ((completedCount * 100f) / finishedCount).toInt()
        val healthyServers = workspaceServers.count { it.isHealthyForDispatch() }
        val unreadAlerts = alerts.filter { !it.acknowledged }
        val quotaRatio = (activeOrg.usedGbThisMonth / activeOrg.gbQuotaPerMonth.coerceAtLeast(1.0)).toFloat().coerceIn(0f, 1f)

        item {
            HeroWorkspaceCard(
                org = activeOrg,
                workspace = activeWorkspace,
                role = activeRole,
                healthyServers = healthyServers,
                totalServers = workspaceServers.size,
                onExportCsv = {
                    val csv = onBuildCsv() ?: return@HeroWorkspaceCard
                    shareTextReport(context, "${activeOrg.name} Usage Report (CSV)", csv)
                }
            )
        }

        if (unreadAlerts.isNotEmpty()) {
            item {
                val top = unreadAlerts.first()
                val alertColor = if (top.severity == "CRITICAL") CrimsonAlert else AmberAlert
                Card(
                    colors = CardDefaults.cardColors(containerColor = alertColor.copy(alpha = 0.12f)),
                    border = BorderStroke(1.dp, alertColor.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Default.Warning, contentDescription = null, tint = alertColor)
                            Column {
                                Text(top.title, style = MaterialTheme.typography.titleMedium)
                                Text(top.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        OutlinedButton(
                            onClick = { onAcknowledgeAlert(top) },
                            modifier = Modifier.testTag("overview_ack_alert")
                        ) {
                            Text("Dismiss")
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                KpiMetricCard(
                    title = "Jobs Today",
                    value = if (activeRole == OrgRole.AUDITOR) "Restricted" else "${workspaceJobs.size}",
                    subtitle = "${workspaceJobs.count { it.jobStatus().isActive }} active in queue",
                    icon = Icons.Default.CloudDownload,
                    accent = MintPulse,
                    modifier = Modifier.weight(1f)
                )
                KpiMetricCard(
                    title = "Success Rate",
                    value = if (activeRole == OrgRole.AUDITOR) "—" else "$successRate%",
                    subtitle = "$completedCount completed",
                    icon = Icons.Default.CheckCircle,
                    accent = SkyInfo,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                KpiMetricCard(
                    title = "Metered Storage",
                    value = "${String.format(Locale.US, "%.2f", activeOrg.usedGbThisMonth)} GB",
                    subtitle = "of ${activeOrg.gbQuotaPerMonth.toInt()} GB/mo",
                    icon = Icons.Default.Speed,
                    accent = AmberAlert,
                    modifier = Modifier.weight(1f)
                )
                KpiMetricCard(
                    title = "Active Users",
                    value = "${activeOrg.memberUids.size}",
                    subtitle = "${activeOrg.planTier().displayName} plan",
                    icon = Icons.Default.Group,
                    accent = TealAccent,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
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
                        Text("Organization Monthly Quota", style = MaterialTheme.typography.titleMedium)
                        StatusPill(
                            label = "${(quotaRatio * 100).toInt()}% USED",
                            color = when {
                                quotaRatio >= 1f -> CrimsonAlert
                                quotaRatio >= 0.8f -> AmberAlert
                                else -> MintPulse
                            }
                        )
                    }
                    LinearProgressIndicator(
                        progress = { quotaRatio },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp)),
                        color = when {
                            quotaRatio >= 1f -> CrimsonAlert
                            quotaRatio >= 0.8f -> AmberAlert
                            else -> MaterialTheme.colorScheme.primary
                        }
                    )
                    Text(
                        "Daily limit: ${activeOrg.jobsQuotaPerDay} jobs/user • Concurrency cap: ${activeOrg.concurrentJobsLimit} • Auto-retry: ${activeOrg.maxRetries}x",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (activeRole.canCreateJobs) {
                    Button(
                        onClick = onQuickNewJob,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("overview_new_job_button")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("New Download")
                    }
                }
                if (activeRole.canManageServers) {
                    OutlinedButton(
                        onClick = onQuickPairServer,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("overview_pair_server_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pair Server")
                    }
                }
            }
        }

        item {
            Text("Workspace Fleet Snapshot", style = MaterialTheme.typography.titleLarge)
        }

        if (workspaceServers.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.Dns,
                    title = "No Nebula Servers Connected",
                    description = "Pair a Nebula server with QR code or register an HTTPS node to enable automated dispatch and failover.",
                    actionLabel = if (activeRole.canManageServers) "Pair Nebula Server" else null,
                    testTag = "overview_empty_pair_server",
                    onAction = if (activeRole.canManageServers) onQuickPairServer else null
                )
            }
        } else {
            items(workspaceServers.size) { idx ->
                val srv = workspaceServers[idx]
                val statusColor = when (srv.serverStatus()) {
                    ServerStatus.ONLINE -> MintPulse
                    ServerStatus.MAINTENANCE -> AmberAlert
                    ServerStatus.OFFLINE -> CrimsonAlert
                }
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(srv.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${srv.loadPercent}% load • ${srv.diskFreeGb.toInt()} GB free • ${srv.tags.joinToString(", ").ifBlank { "standard" }}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPill(srv.status, statusColor)
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroWorkspaceCard(
    org: Organization,
    workspace: Workspace?,
    role: OrgRole,
    healthyServers: Int,
    totalServers: Int,
    onExportCsv: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(
                Brush.linearGradient(
                    listOf(EmeraldDeep, Color(0xFF104942))
                )
            )
            .padding(18.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = workspace?.name ?: "All Workspaces",
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White
                    )
                    Text(
                        text = "${org.name} • ${org.planTier().displayName}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFC5DDD6)
                    )
                }
                RoleBadge(role = role)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (healthyServers > 0) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = if (healthyServers > 0) MintPulse else AmberAlert,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "$healthyServers/$totalServers nodes healthy",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White
                    )
                }

                if (role != OrgRole.AUDITOR) {
                    OutlinedButton(
                        onClick = onExportCsv,
                        border = BorderStroke(1.dp, MintPulse.copy(alpha = 0.6f)),
                        modifier = Modifier.testTag("export_usage_csv_button")
                    ) {
                        Icon(Icons.Default.FileDownload, contentDescription = null, tint = MintPulse, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Export CSV", color = MintPulse)
                    }
                }
            }
        }
    }
}

@Composable
private fun KpiMetricCard(
    title: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
            }
            Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PendingInvitesCard(
    invites: List<OrgInvite>,
    onAccept: (OrgInvite) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Mail, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("Pending Organization Invitation", style = MaterialTheme.typography.titleMedium)
            }
            invites.forEach { invite ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(invite.orgName, style = MaterialTheme.typography.labelLarge)
                        Text(
                            "Invited by ${invite.invitedByName} as ${OrgRole.fromRaw(invite.role).label}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = { onAccept(invite) },
                        modifier = Modifier.testTag("accept_invite_${invite.id}")
                    ) {
                        Text("Join")
                    }
                }
            }
        }
    }
}
