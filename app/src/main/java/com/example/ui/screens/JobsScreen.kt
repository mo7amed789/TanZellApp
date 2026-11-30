package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.JobKind
import com.example.data.model.JobPriority
import com.example.data.model.JobStatus
import com.example.data.model.MediaJob
import com.example.data.model.OrgRole
import com.example.data.model.Organization
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberAlert
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.MintPulse
import com.example.ui.theme.SkyInfo
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun JobsScreen(
    currentUserId: String,
    activeOrg: Organization?,
    activeRole: OrgRole,
    jobs: List<MediaJob>,
    onOpenNewDownload: () -> Unit,
    onOpenImageScanner: () -> Unit,
    onCancelJob: (MediaJob) -> Unit,
    onRetryJob: (MediaJob) -> Unit,
    onMarkCompleted: (MediaJob) -> Unit,
    modifier: Modifier = Modifier
) {
    if (activeOrg == null) {
        Column(modifier = modifier.fillMaxSize().padding(16.dp)) {
            EmptyStateCard(
                icon = Icons.Default.CloudDownload,
                title = "No Organization Selected",
                description = "Create or join an organization on the Overview tab before queueing jobs."
            )
        }
        return
    }

    if (!activeRole.canViewMediaJobs) {
        Column(modifier = modifier.fillMaxSize().padding(16.dp)) {
            EmptyStateCard(
                icon = Icons.Default.Lock,
                title = "Restricted for Auditor Role",
                description = "Per Enterprise RBAC policy (Section 4.1), Auditors inspect append-only audit events and compliance exports without viewing media job URLs or content."
            )
        }
        return
    }

    var searchQuery by remember { mutableStateOf("") }
    var filterKind by remember { mutableStateOf<String>("ALL") }
    var expandedJobId by remember { mutableStateOf<String?>(null) }

    val filtered = remember(jobs, searchQuery, filterKind) {
        jobs.filter { job ->
            val matchesQuery = searchQuery.isBlank() ||
                job.title.contains(searchQuery, ignoreCase = true) ||
                job.url.contains(searchQuery, ignoreCase = true) ||
                job.creatorName.contains(searchQuery, ignoreCase = true)
            val matchesFilter = when (filterKind) {
                "ACTIVE" -> job.jobStatus().isActive || job.jobStatus() == JobStatus.SCHEDULED
                "COMPLETED" -> job.jobStatus() == JobStatus.COMPLETED
                "FAILED" -> job.jobStatus() == JobStatus.FAILED || job.jobStatus() == JobStatus.CANCELLED
                "IMAGE" -> job.jobKind() == JobKind.IMAGE
                else -> true
            }
            matchesQuery && matchesFilter
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (activeRole.canCreateJobs) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onOpenNewDownload,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("jobs_new_download_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("New Download")
                    }
                    OutlinedButton(
                        onClick = onOpenImageScanner,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("jobs_image_scanner_button")
                    ) {
                        Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Scan Images")
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                placeholder = { Text("Search jobs, URLs, or creators") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("jobs_search_input")
            )
        }

        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("ALL" to "All", "ACTIVE" to "Queue", "IMAGE" to "Images", "COMPLETED" to "Done", "FAILED" to "Failed").forEach { (key, label) ->
                    FilterChip(
                        selected = filterKind == key,
                        onClick = { filterKind = key },
                        label = { Text(label) },
                        modifier = Modifier.testTag("jobs_filter_$key")
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.CloudDownload,
                    title = "Queue is Empty",
                    description = "Video, audio, playlist, and image extraction jobs share this unified enterprise queue with quota checks and deduplication.",
                    actionLabel = if (activeRole.canCreateJobs) "Create First Job" else null,
                    testTag = "jobs_empty_create_button",
                    onAction = if (activeRole.canCreateJobs) onOpenNewDownload else null
                )
            }
        } else {
            items(filtered, key = { it.id }) { job ->
                val canModify = activeRole.canManageAllJobs || (activeRole == OrgRole.MEMBER && job.userId == currentUserId)
                JobRowCard(
                    job = job,
                    canModify = canModify,
                    expanded = expandedJobId == job.id,
                    onToggleExpand = {
                        expandedJobId = if (expandedJobId == job.id) null else job.id
                    },
                    onCancel = { onCancelJob(job) },
                    onRetry = { onRetryJob(job) },
                    onMarkCompleted = { onMarkCompleted(job) }
                )
            }
        }
    }
}

@Composable
private fun JobRowCard(
    job: MediaJob,
    canModify: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onMarkCompleted: () -> Unit
) {
    val statusColor = when (job.jobStatus()) {
        JobStatus.COMPLETED -> MintPulse
        JobStatus.FAILED, JobStatus.CANCELLED -> CrimsonAlert
        JobStatus.EXECUTING, JobStatus.DISPATCHED -> SkyInfo
        JobStatus.QUEUED, JobStatus.SCHEDULED -> AmberAlert
    }
    val priorityColor = when (job.jobPriority()) {
        JobPriority.URGENT -> CrimsonAlert
        JobPriority.HIGH -> AmberAlert
        JobPriority.NORMAL -> SkyInfo
        JobPriority.LOW -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggleExpand() }
            .testTag("job_card_${job.id}"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusPill(job.status, statusColor)
                    StatusPill(job.priority, priorityColor)
                    StatusPill(job.format.uppercase(), MaterialTheme.colorScheme.primary)
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = "Toggle job timeline"
                )
            }

            Text(job.title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = job.url,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )

            Text(
                text = "By ${job.creatorName} • Node: ${job.serverName ?: "Pending"} • ${job.qualityPreset}" +
                    (if (job.extractVocals) " • Demucs Vocals" else "") +
                    (if (job.scheduleMode != "IMMEDIATE") " • ${job.scheduleMode}" else ""),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (job.jobStatus().isActive) {
                LinearProgressIndicator(
                    progress = { (job.progressPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("${job.progressPercent}%", style = MaterialTheme.typography.labelSmall)
                    Text(
                        "${String.format(Locale.US, "%.1f", job.speedMbps)} MB/s • ETA ${job.etaSeconds}s",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (!job.errorReason.isNullOrBlank()) {
                Surface(
                    color = CrimsonAlert.copy(alpha = 0.1f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = job.errorReason,
                        style = MaterialTheme.typography.bodyMedium,
                        color = CrimsonAlert,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HorizontalDivider()
                    Text("Job Event Timeline", style = MaterialTheme.typography.labelLarge)
                    job.timeline.forEach { step ->
                        Text(
                            text = "• $step",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (!job.destinationFolder.isNullOrBlank() || !job.playlistRange.isNullOrBlank() || !job.trimStart.isNullOrBlank()) {
                        Text(
                            text = listOfNotNull(
                                job.destinationFolder?.let { "Folder: $it" },
                                job.playlistRange?.let { "Playlist: $it" },
                                job.trimStart?.let { "Trim: $it–${job.trimEnd ?: "end"}" }
                            ).joinToString(" • "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            if (canModify) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (job.jobStatus().isActive || job.jobStatus() == JobStatus.SCHEDULED) {
                        TextButton(
                            onClick = onMarkCompleted,
                            modifier = Modifier.testTag("complete_job_${job.id}")
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Complete")
                        }
                        TextButton(
                            onClick = onCancel,
                            modifier = Modifier.testTag("cancel_job_${job.id}")
                        ) {
                            Icon(Icons.Default.Cancel, contentDescription = null, tint = CrimsonAlert, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Cancel", color = CrimsonAlert)
                        }
                    }
                    if (job.jobStatus() == JobStatus.FAILED || job.jobStatus() == JobStatus.CANCELLED) {
                        OutlinedButton(
                            onClick = onRetry,
                            modifier = Modifier.testTag("retry_job_${job.id}")
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Retry (${job.attempts}/${job.maxAttempts})")
                        }
                    }
                }
            }
        }
    }
}
