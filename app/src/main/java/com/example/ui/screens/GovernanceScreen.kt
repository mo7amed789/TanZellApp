package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Webhook
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.AuditEvent
import com.example.data.model.OrgInvoice
import com.example.data.model.OrgRole
import com.example.data.model.OrgWebhook
import com.example.data.model.Organization
import com.example.data.model.PlanTier
import com.example.data.model.ScopedApiKey
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.RoleBadge
import com.example.ui.components.StatusPill
import com.example.ui.components.shareTextReport
import com.example.ui.theme.AmberAlert
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.MintPulse
import com.example.ui.theme.SkyInfo
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun GovernanceScreen(
    currentUserId: String,
    activeOrg: Organization?,
    activeRole: OrgRole,
    auditEvents: List<AuditEvent>,
    apiKeys: List<ScopedApiKey>,
    webhooks: List<OrgWebhook>,
    invoices: List<OrgInvoice>,
    newlyGeneratedApiKey: String?,
    onDismissApiKey: () -> Unit,
    onInviteMember: (email: String, role: OrgRole) -> Unit,
    onUpdateMemberRole: (uid: String, role: OrgRole) -> Unit,
    onRemoveMember: (uid: String) -> Unit,
    onSwitchPlan: (tier: PlanTier, startTrial: Boolean) -> Unit,
    onRedeemLicense: (String) -> Unit,
    onCreateApiKey: (name: String, scopes: List<String>) -> Unit,
    onRevokeApiKey: (ScopedApiKey) -> Unit,
    onCreateWebhook: (url: String, events: List<String>) -> Unit,
    onBuildAuditCsv: () -> String,
    modifier: Modifier = Modifier
) {
    if (activeOrg == null) {
        Column(modifier = modifier.fillMaxSize().padding(16.dp)) {
            EmptyStateCard(
                icon = Icons.Default.History,
                title = "No Organization Selected",
                description = "Create or join an organization to manage members, audit logs, billing, and API keys."
            )
        }
        return
    }

    var selectedTab by remember { mutableIntStateOf(if (activeRole == OrgRole.AUDITOR) 1 else 0) }
    val tabs = listOf("Team", "Audit", "Billing", "API/Hooks")

    Column(modifier = modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = selectedTab) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = selectedTab == index,
                    onClick = { selectedTab = index },
                    text = { Text(title, maxLines = 1) },
                    modifier = Modifier.testTag("gov_tab_$title")
                )
            }
        }

        when (selectedTab) {
            0 -> TeamAndRolesTab(
                currentUserId = currentUserId,
                org = activeOrg,
                activeRole = activeRole,
                onInviteMember = onInviteMember,
                onUpdateMemberRole = onUpdateMemberRole,
                onRemoveMember = onRemoveMember
            )
            1 -> AuditLogTab(
                org = activeOrg,
                activeRole = activeRole,
                events = auditEvents,
                onBuildAuditCsv = onBuildAuditCsv
            )
            2 -> BillingAndPlansTab(
                org = activeOrg,
                activeRole = activeRole,
                invoices = invoices,
                onSwitchPlan = onSwitchPlan,
                onRedeemLicense = onRedeemLicense
            )
            3 -> ApiKeysAndWebhooksTab(
                activeRole = activeRole,
                apiKeys = apiKeys,
                webhooks = webhooks,
                onCreateApiKey = onCreateApiKey,
                onRevokeApiKey = onRevokeApiKey,
                onCreateWebhook = onCreateWebhook
            )
        }
    }

    if (newlyGeneratedApiKey != null) {
        AlertDialog(
            onDismissRequest = onDismissApiKey,
            title = { Text("API Key Created (Shown Once)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Store this scoped token securely. It cannot be viewed again:")
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Text(
                            text = newlyGeneratedApiKey,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = onDismissApiKey) { Text("I Saved It") }
            }
        )
    }
}

@Composable
private fun TeamAndRolesTab(
    currentUserId: String,
    org: Organization,
    activeRole: OrgRole,
    onInviteMember: (String, OrgRole) -> Unit,
    onUpdateMemberRole: (String, OrgRole) -> Unit,
    onRemoveMember: (String) -> Unit
) {
    var showInviteDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (activeRole.canInviteMembers) {
            item {
                Button(
                    onClick = { showInviteDialog = true },
                    modifier = Modifier.fillMaxWidth().testTag("invite_member_button")
                ) {
                    Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Invite Member (7-Day Link)")
                }
            }
        }

        items(org.memberUids, key = { it }) { uid ->
            val role = org.roleFor(uid)
            val name = org.memberNames[uid] ?: uid
            var roleMenuOpen by remember { mutableStateOf(false) }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (uid == currentUserId) "$name (You)" else name,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(role.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RoleBadge(role)
                        if (activeRole.canManageOrg && uid != org.ownerId) {
                            TextButton(onClick = { roleMenuOpen = true }) { Text("Role") }
                            DropdownMenu(expanded = roleMenuOpen, onDismissRequest = { roleMenuOpen = false }) {
                                OrgRole.entries.forEach { candidate ->
                                    DropdownMenuItem(
                                        text = { Text(candidate.label) },
                                        onClick = {
                                            roleMenuOpen = false
                                            onUpdateMemberRole(uid, candidate)
                                        }
                                    )
                                }
                            }
                            IconButton(onClick = { onRemoveMember(uid) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Remove member", tint = CrimsonAlert)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showInviteDialog) {
        var email by remember { mutableStateOf("") }
        var role by remember { mutableStateOf(OrgRole.OPERATOR) }
        AlertDialog(
            onDismissRequest = { showInviteDialog = false },
            title = { Text("Invite Team Member") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = { Text("Google Account Email") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("invite_email_input")
                    )
                    Text("Assign Role", style = MaterialTheme.typography.labelLarge)
                    OrgRole.entries.forEach { candidate ->
                        FilterChip(
                            selected = role == candidate,
                            onClick = { role = candidate },
                            label = { Text("${candidate.label} — ${candidate.description}") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onInviteMember(email, role)
                        showInviteDialog = false
                    },
                    enabled = email.contains("@"),
                    modifier = Modifier.testTag("confirm_invite_button")
                ) {
                    Text("Send Invite")
                }
            },
            dismissButton = {
                TextButton(onClick = { showInviteDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun AuditLogTab(
    org: Organization,
    activeRole: OrgRole,
    events: List<AuditEvent>,
    onBuildAuditCsv: () -> String
) {
    val context = LocalContext.current
    if (!activeRole.canViewAuditLog) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            EmptyStateCard(
                icon = Icons.Default.Lock,
                title = "Audit Log Restricted",
                description = "Only Org Admins and Auditors can inspect or export the immutable compliance audit log."
            )
        }
        return
    }

    var filterText by remember { mutableStateOf("") }
    val filtered = remember(events, filterText) {
        if (filterText.isBlank()) events
        else events.filter {
            it.action.contains(filterText, ignoreCase = true) ||
                it.actorName.contains(filterText, ignoreCase = true) ||
                it.target.contains(filterText, ignoreCase = true)
        }
    }
    val fmt = remember { SimpleDateFormat("MMM d HH:mm:ss", Locale.US) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = filterText,
                    onValueChange = { filterText = it },
                    label = { Text("Filter actions or actors") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("audit_filter_input")
                )
                OutlinedButton(
                    onClick = {
                        shareTextReport(context, "${org.name} Audit Log (CSV)", onBuildAuditCsv())
                    },
                    modifier = Modifier.testTag("export_audit_csv_button")
                ) {
                    Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("CSV")
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.History,
                    title = "No Audit Events Yet",
                    description = "Every privileged action (jobs, servers, roles, cookies, billing, API keys) appends an immutable record here."
                )
            }
        } else {
            items(filtered, key = { it.id }) { evt ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            StatusPill(evt.action, SkyInfo)
                            Text(
                                evt.createdAt?.toDate()?.let { fmt.format(it) } ?: "Pending",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text("${evt.actorName} -> ${evt.target}", style = MaterialTheme.typography.titleMedium)
                        if (!evt.detail.isNullOrBlank()) {
                            Text(evt.detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("Device: ${evt.deviceInfo} • Append-Only", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun BillingAndPlansTab(
    org: Organization,
    activeRole: OrgRole,
    invoices: List<OrgInvoice>,
    onSwitchPlan: (PlanTier, Boolean) -> Unit,
    onRedeemLicense: (String) -> Unit
) {
    if (!activeRole.canManageBilling) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            EmptyStateCard(
                icon = Icons.Default.CreditCard,
                title = "Billing Restricted",
                description = "Only Org Admins can manage plans, 14-day trials, invoices, or NBL- license conversions."
            )
        }
        return
    }

    var nblKey by remember { mutableStateOf(org.legacyLicenseKey ?: "") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Legacy NBL- License Migration (FR-32)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Existing v3.2 NBL- keys remain honored and convert cleanly to an organization plan seat.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = nblKey,
                        onValueChange = { nblKey = it },
                        label = { Text("License Key (e.g. NBL-TEAM-2026-9X4A)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("nbl_license_input")
                    )
                    Button(
                        onClick = { onRedeemLicense(nblKey) },
                        enabled = nblKey.trim().startsWith("NBL-", ignoreCase = true),
                        modifier = Modifier.testTag("redeem_nbl_button")
                    ) {
                        Text("Validate & Convert Key")
                    }
                }
            }
        }

        item { Text("Enterprise Plans", style = MaterialTheme.typography.titleLarge) }

        items(PlanTier.entries) { tier ->
            val current = org.planTier() == tier
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (current) MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
                    else MaterialTheme.colorScheme.surface
                ),
                border = BorderStroke(
                    1.dp,
                    if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                )
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${tier.displayName} — $${tier.monthlyUsd.toInt()}/mo", style = MaterialTheme.typography.titleMedium)
                        Text(tier.summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (current) {
                        StatusPill("ACTIVE", MintPulse)
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (tier == PlanTier.TEAM && org.trialEndsAt == null) {
                                OutlinedButton(onClick = { onSwitchPlan(tier, true) }) {
                                    Text("14d Trial")
                                }
                            }
                            Button(onClick = { onSwitchPlan(tier, false) }) {
                                Text("Select")
                            }
                        }
                    }
                }
            }
        }

        if (invoices.isNotEmpty()) {
            item { Text("Monthly Metered Invoices", style = MaterialTheme.typography.titleLarge) }
            items(invoices, key = { it.id }) { inv ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("${inv.period} • ${inv.planId}", style = MaterialTheme.typography.titleMedium)
                            Text("${inv.seats} seats • ${String.format(Locale.US, "%.2f", inv.gbMetered)} GB metered", style = MaterialTheme.typography.bodyMedium)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("$${String.format(Locale.US, "%.2f", inv.amountUsd)}", style = MaterialTheme.typography.titleMedium)
                            StatusPill(inv.status, if (inv.status == "PAID") MintPulse else AmberAlert)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ApiKeysAndWebhooksTab(
    activeRole: OrgRole,
    apiKeys: List<ScopedApiKey>,
    webhooks: List<OrgWebhook>,
    onCreateApiKey: (String, List<String>) -> Unit,
    onRevokeApiKey: (ScopedApiKey) -> Unit,
    onCreateWebhook: (String, List<String>) -> Unit
) {
    if (!activeRole.canManageApiKeys) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            EmptyStateCard(
                icon = Icons.Default.Key,
                title = "API Keys Restricted",
                description = "Only Org Admins can mint scoped API keys and configure HMAC webhooks."
            )
        }
        return
    }

    var keyName by remember { mutableStateOf("") }
    var scopeRead by remember { mutableStateOf(true) }
    var scopeWrite by remember { mutableStateOf(true) }
    var hookUrl by remember { mutableStateOf("https://") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text("Create Scoped API Key (FR-06)", style = MaterialTheme.typography.titleMedium)
                    }
                    OutlinedTextField(
                        value = keyName,
                        onValueChange = { keyName = it },
                        label = { Text("Key Label (e.g. CI Automation)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("api_key_name_input")
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = scopeRead, onClick = { scopeRead = !scopeRead }, label = { Text("read") })
                        FilterChip(selected = scopeWrite, onClick = { scopeWrite = !scopeWrite }, label = { Text("write") })
                    }
                    Button(
                        onClick = {
                            val scopes = buildList {
                                if (scopeRead) add("read")
                                if (scopeWrite) add("write")
                            }.ifEmpty { listOf("read") }
                            onCreateApiKey(keyName, scopes)
                            keyName = ""
                        },
                        enabled = keyName.trim().length >= 2,
                        modifier = Modifier.testTag("create_api_key_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Generate Scoped Key")
                    }
                }
            }
        }

        items(apiKeys, key = { it.id }) { key ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(key.name, style = MaterialTheme.typography.titleMedium)
                        Text("${key.keyPrefix} • ${key.scopes.joinToString(", ")}", style = MaterialTheme.typography.labelMedium)
                    }
                    if (key.revoked) {
                        StatusPill("REVOKED", CrimsonAlert)
                    } else {
                        OutlinedButton(onClick = { onRevokeApiKey(key) }) { Text("Revoke") }
                    }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Webhook, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text("Add HMAC Webhook (FR-35)", style = MaterialTheme.typography.titleMedium)
                    }
                    OutlinedTextField(
                        value = hookUrl,
                        onValueChange = { hookUrl = it },
                        label = { Text("HTTPS Endpoint") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("webhook_url_input")
                    )
                    Button(
                        onClick = {
                            onCreateWebhook(hookUrl, listOf("job.created", "job.completed", "job.failed"))
                            hookUrl = "https://"
                        },
                        enabled = hookUrl.startsWith("https://") && hookUrl.length > 10,
                        modifier = Modifier.testTag("create_webhook_button")
                    ) {
                        Text("Subscribe Webhook")
                    }
                }
            }
        }

        items(webhooks, key = { it.id }) { hook ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(hook.url, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                        StatusPill(hook.lastStatus, MintPulse)
                    }
                    Text("HMAC: ${hook.hmacSecretHint} • Events: ${hook.events.joinToString(", ")}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
