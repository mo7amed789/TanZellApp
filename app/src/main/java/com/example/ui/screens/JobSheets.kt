package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.model.AnalyzedImageItem
import com.example.data.model.JobKind
import com.example.data.model.JobPriority
import com.example.data.model.MediaJob
import com.example.data.model.ScheduleMode
import com.example.data.security.EncryptedVault
import com.example.ui.theme.AmberAlert

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NewDownloadSheet(
    onFindDuplicate: (String) -> MediaJob?,
    onRetryDuplicate: (MediaJob) -> Unit,
    onSubmitJob: (
        url: String,
        title: String,
        kind: JobKind,
        format: String,
        qualityPreset: String,
        priority: JobPriority,
        scheduleMode: ScheduleMode,
        requiredTagsCsv: String,
        extractVocals: Boolean,
        fastMode: Boolean,
        audioKbps: Int,
        trimStart: String?,
        trimEnd: String?,
        playlistRange: String?,
        speedLimitMbps: Double?,
        proxyUrl: String?
    ) -> Unit,
    onDismiss: () -> Unit
) {
    var url by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(JobKind.VIDEO) }
    var format by remember { mutableStateOf("mp4") }
    var qualityPreset by remember { mutableStateOf("1080p HD") }
    var priority by remember { mutableStateOf(JobPriority.NORMAL) }
    var scheduleMode by remember { mutableStateOf(ScheduleMode.IMMEDIATE) }
    var requiredTags by remember { mutableStateOf("") }
    var extractVocals by remember { mutableStateOf(false) }
    var fastMode by remember { mutableStateOf(false) }
    var audioKbps by remember { mutableIntStateOf(192) }
    var showAdvanced by remember { mutableStateOf(false) }
    var trimStart by remember { mutableStateOf("") }
    var trimEnd by remember { mutableStateOf("") }
    var playlistRange by remember { mutableStateOf("") }
    var speedLimit by remember { mutableStateOf("") }
    var proxyUrl by remember { mutableStateOf("") }

    val validUrl = remember(url) {
        EncryptedVault.validateEnterpriseHttpsUrl(url, allowPrivateLanServer = false) != null
    }
    val duplicateJob = remember(url) { if (validUrl) onFindDuplicate(url) else null }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Create Enterprise Job", style = MaterialTheme.typography.headlineMedium)

            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("Source Media URL (HTTPS only)") },
                placeholder = { Text("https://www.youtube.com/watch?v=...") },
                isError = url.isNotBlank() && !validUrl,
                supportingText = if (url.isNotBlank() && !validUrl) {
                    { Text("Must be a public https:// URL (SSRF & cleartext blocked)") }
                } else null,
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("new_job_url_input")
            )

            if (duplicateJob != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = AmberAlert.copy(alpha = 0.14f)),
                    border = BorderStroke(1.dp, AmberAlert.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Warning, contentDescription = null, tint = AmberAlert)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Already in org downloads: ${duplicateJob.title} (${duplicateJob.status})",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        TextButton(
                            onClick = {
                                onRetryDuplicate(duplicateJob)
                                onDismiss()
                            },
                            modifier = Modifier.testTag("dedup_retry_button")
                        ) {
                            Text("Retry Existing")
                        }
                    }
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Job Title (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("new_job_title_input")
            )

            Text("Media Kind & Format", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(JobKind.VIDEO, JobKind.AUDIO, JobKind.PLAYLIST).forEach { k ->
                    FilterChip(
                        selected = kind == k,
                        onClick = {
                            kind = k
                            format = if (k == JobKind.AUDIO) "m4a" else "mp4"
                        },
                        label = { Text(k.name) }
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("mp4", "m4a", "mp3", "webm").forEach { fmt ->
                    FilterChip(
                        selected = format == fmt,
                        onClick = { format = fmt },
                        label = { Text(fmt.uppercase()) }
                    )
                }
            }

            Text("Quality Preset", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("4K UHD", "1080p HD", "720p", "Audio Best").forEach { preset ->
                    FilterChip(
                        selected = qualityPreset == preset,
                        onClick = { qualityPreset = preset },
                        label = { Text(preset) }
                    )
                }
            }

            Text("Priority & Schedule", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                JobPriority.entries.forEach { p ->
                    FilterChip(
                        selected = priority == p,
                        onClick = { priority = p },
                        label = { Text(p.name) }
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ScheduleMode.entries.forEach { s ->
                    FilterChip(
                        selected = scheduleMode == s,
                        onClick = { scheduleMode = s },
                        label = { Text(s.name) }
                    )
                }
            }

            OutlinedTextField(
                value = requiredTags,
                onValueChange = { requiredTags = it },
                label = { Text("Required Server Tags (comma-separated, e.g. gpu,cairo)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Extract Vocals (Demucs)", style = MaterialTheme.typography.bodyLarge)
                Switch(checked = extractVocals, onCheckedChange = { extractVocals = it })
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Fast Mode", style = MaterialTheme.typography.bodyLarge)
                Switch(checked = fastMode, onCheckedChange = { fastMode = it })
            }

            TextButton(onClick = { showAdvanced = !showAdvanced }) {
                Text(if (showAdvanced) "Hide Trim / Playlist / Proxy Options" else "Show Trim / Playlist / Proxy Options")
            }

            if (showAdvanced) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = trimStart,
                        onValueChange = { trimStart = it },
                        label = { Text("Trim Start (00:30)") },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = trimEnd,
                        onValueChange = { trimEnd = it },
                        label = { Text("Trim End (02:45)") },
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = playlistRange,
                        onValueChange = { playlistRange = it },
                        label = { Text("Playlist Range (1-10)") },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = speedLimit,
                        onValueChange = { speedLimit = it },
                        label = { Text("Speed Limit MB/s") },
                        modifier = Modifier.weight(1f)
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(128, 192, 320).forEach { kbps ->
                        FilterChip(
                            selected = audioKbps == kbps,
                            onClick = { audioKbps = kbps },
                            label = { Text("$kbps kbps") }
                        )
                    }
                }
                OutlinedTextField(
                    value = proxyUrl,
                    onValueChange = { proxyUrl = it },
                    label = { Text("Per-Job Egress Proxy URL (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Button(
                onClick = {
                    onSubmitJob(
                        url, title, kind, format, qualityPreset, priority, scheduleMode,
                        requiredTags, extractVocals, fastMode, audioKbps,
                        trimStart.ifBlank { null }, trimEnd.ifBlank { null },
                        playlistRange.ifBlank { null }, speedLimit.toDoubleOrNull(),
                        proxyUrl.ifBlank { null }
                    )
                    onDismiss()
                },
                enabled = validUrl,
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("submit_new_job_button")
            ) {
                Text("Queue Job to Fleet")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImageScannerSheet(
    analyzedImages: List<AnalyzedImageItem>,
    isAnalyzing: Boolean,
    onAnalyzePage: (String) -> Unit,
    onToggleSelect: (String) -> Unit,
    onSelectAll: (Boolean) -> Unit,
    onQueueImages: (pageUrl: String, destinationFolder: String) -> Unit,
    onDismiss: () -> Unit
) {
    var pageUrl by remember { mutableStateOf("") }
    var destinationFolder by remember { mutableStateOf("org-assets/images") }
    val validUrl = remember(pageUrl) {
        EncryptedVault.validateEnterpriseHttpsUrl(pageUrl, allowPrivateLanServer = false) != null
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Enterprise Image Extractor", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Analyze an HTTPS webpage for original-resolution images and queue selected files under your org quota & audit trail.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = pageUrl,
                onValueChange = { pageUrl = it },
                label = { Text("Page URL (HTTPS)") },
                placeholder = { Text("https://example.org/gallery") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("image_scan_url_input")
            )

            OutlinedTextField(
                value = destinationFolder,
                onValueChange = { destinationFolder = it },
                label = { Text("Destination Folder Rule") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = { onAnalyzePage(pageUrl) },
                enabled = validUrl && !isAnalyzing,
                modifier = Modifier.fillMaxWidth().testTag("analyze_images_button")
            ) {
                if (isAnalyzing) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Scanning Page...")
                } else {
                    Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Analyze Page for Images")
                }
            }

            if (analyzedImages.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${analyzedImages.count { it.selected }} / ${analyzedImages.size} selected",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Row {
                        TextButton(onClick = { onSelectAll(true) }) { Text("Select All") }
                        TextButton(onClick = { onSelectAll(false) }) { Text("Clear") }
                    }
                }

                analyzedImages.forEach { item ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggleSelect(item.url) },
                        border = BorderStroke(
                            1.dp,
                            if (item.selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            AsyncImage(
                                model = item.url,
                                contentDescription = item.alt,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(8.dp))
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.alt, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                                Text(
                                    item.url,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                            Icon(
                                imageVector = if (item.selected) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                                contentDescription = "Select image",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                OutlinedButton(
                    onClick = {
                        onQueueImages(pageUrl, destinationFolder)
                        onDismiss()
                    },
                    enabled = analyzedImages.any { it.selected },
                    modifier = Modifier.fillMaxWidth().testTag("queue_selected_images_button")
                ) {
                    Text("Queue ${analyzedImages.count { it.selected }} Selected Images")
                }
            }
        }
    }
}
