package com.example.data.repository

import android.content.Context
import android.os.Build
import com.example.R
import com.example.data.model.AuditEvent
import com.example.data.model.FleetServer
import com.example.data.model.JobKind
import com.example.data.model.JobPriority
import com.example.data.model.JobStatus
import com.example.data.model.MediaJob
import com.example.data.model.OrgAlert
import com.example.data.model.OrgRole
import com.example.data.model.Organization
import com.example.data.model.PlanTier
import com.example.data.model.ScheduleMode
import com.example.data.model.ServerStatus
import com.example.data.model.Workspace
import com.example.data.network.NebulaApiClient
import com.example.data.security.EncryptedVault
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class EnterpriseRepository(
    private val db: FirebaseFirestore,
    private val nebulaApiClient: NebulaApiClient = NebulaApiClient(),
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    private fun currentActorName(): String =
        auth.currentUser?.displayName?.takeIf { it.isNotBlank() }
            ?: auth.currentUser?.email?.substringBefore('@')
            ?: "User"

    private fun deviceLabel(): String = "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(100)

    private fun <T> Flow<T>.wrapFirestoreErrors(uid: String, op: OperationType, path: String): Flow<T> =
        this.catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val exceptionToLog = firestoreError ?: (error as? Exception)
            if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                handleFirestoreError(exceptionToLog, op, path)
            }
            throw error
        }

    fun observeOrganizations(): Flow<List<Organization>> = flow {
        val uid = requireUserId()
        val path = "orgs"
        emitAll(
            db.collection(path)
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(Organization::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.name.lowercase() }
                }
                .wrapFirestoreErrors(uid, OperationType.LIST, path)
        )
    }

    fun observeWorkspaces(orgId: String): Flow<List<Workspace>> = flow {
        val uid = requireUserId()
        val path = "orgs/$orgId/workspaces"
        emitAll(
            db.collection("orgs").document(orgId).collection("workspaces")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(Workspace::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.name.lowercase() }
                }
                .wrapFirestoreErrors(uid, OperationType.LIST, path)
        )
    }

    fun observeServers(orgId: String): Flow<List<FleetServer>> = flow {
        val uid = requireUserId()
        val path = "orgs/$orgId/servers"
        emitAll(
            db.collection("orgs").document(orgId).collection("servers")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(FleetServer::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.name.lowercase() }
                }
                .wrapFirestoreErrors(uid, OperationType.LIST, path)
        )
    }

    fun observeJobs(orgId: String, role: OrgRole): Flow<List<MediaJob>> = flow {
        val uid = requireUserId()
        val path = "orgs/$orgId/jobs"
        if (!role.canViewMediaJobs) {
            emit(emptyList())
            return@flow
        }
        val baseQuery = db.collection("orgs").document(orgId).collection("jobs")
        val query = if (role == OrgRole.MEMBER) {
            baseQuery.whereEqualTo("userId", uid)
        } else {
            baseQuery.whereArrayContains("readableUids", uid)
        }
        emitAll(
            query.snapshots()
                .map { snap ->
                    snap.toObjects(MediaJob::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .wrapFirestoreErrors(uid, OperationType.LIST, path)
        )
    }

    fun observeAlerts(orgId: String): Flow<List<OrgAlert>> = flow {
        val uid = requireUserId()
        val path = "orgs/$orgId/alerts"
        emitAll(
            db.collection("orgs").document(orgId).collection("alerts")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(OrgAlert::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .wrapFirestoreErrors(uid, OperationType.LIST, path)
        )
    }

    suspend fun createOrganization(name: String, planTier: PlanTier = PlanTier.PERSONAL): Result<Pair<String, String>> {
        val trimmedName = name.trim()
        if (trimmedName.length !in 2..80) {
            return Result.failure(IllegalArgumentException("Organization name must be 2–80 characters."))
        }
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val actorName = currentActorName()
        val orgRef = db.collection("orgs").document()
        val wsRef = orgRef.collection("workspaces").document()
        return try {
            val orgPayload = mapOf(
                "ownerId" to uid,
                "name" to trimmedName,
                "planId" to planTier.name,
                "memberUids" to listOf(uid),
                "roles" to mapOf(uid to OrgRole.ORG_ADMIN.name),
                "memberNames" to mapOf(uid to actorName),
                "jobsQuotaPerDay" to planTier.defaultJobsPerDay,
                "gbQuotaPerMonth" to planTier.gbPerMonth,
                "concurrentJobsLimit" to planTier.defaultConcurrent,
                "usedGbThisMonth" to 0.0,
                "maxRetries" to 3,
                "youtubeCookieStatus" to "NONE",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            orgRef.set(orgPayload).await()

            val wsPayload = mapOf(
                "orgId" to orgRef.id,
                "name" to "Primary Studio",
                "description" to "Default production workspace",
                "memberUids" to listOf(uid),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            wsRef.set(wsPayload).await()

            writeAuditEvent(
                orgId = orgRef.id,
                auditViewerUids = listOf(uid),
                action = "ORG_CREATED",
                target = trimmedName,
                detail = "Plan ${planTier.displayName}"
            )
            Result.success(orgRef.id to wsRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, orgRef.path)
            Result.failure(e)
        }
    }

    suspend fun createWorkspace(org: Organization, name: String, description: String): Result<String> {
        val trimmed = name.trim()
        if (trimmed.length !in 1..60) {
            return Result.failure(IllegalArgumentException("Workspace name must be 1–60 characters."))
        }
        val wsRef = db.collection("orgs").document(org.id).collection("workspaces").document()
        return try {
            requireUserId()
            wsRef.set(
                mapOf(
                    "orgId" to org.id,
                    "name" to trimmed,
                    "description" to description.trim().take(200),
                    "memberUids" to org.memberUids,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            writeAuditEvent(
                orgId = org.id,
                auditViewerUids = auditViewerUidsFor(org),
                action = "WORKSPACE_CREATED",
                target = trimmed
            )
            Result.success(wsRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, wsRef.path)
            Result.failure(e)
        }
    }

    suspend fun registerServer(
        org: Organization,
        workspaceId: String,
        name: String,
        serverUrl: String,
        tags: List<String>,
        region: String
    ): Result<String> {
        val trimmedName = name.trim()
        if (trimmedName.length !in 2..80) {
            return Result.failure(IllegalArgumentException("Server name must be 2–80 characters."))
        }
        val safeUrl = EncryptedVault.validateEnterpriseHttpsUrl(serverUrl, allowPrivateLanServer = true)
            ?: return Result.failure(IllegalArgumentException("Server URL must use HTTPS (TLS 1.2+). Cleartext HTTP is blocked."))

        val cleanTags = tags.map { it.trim().lowercase() }.filter { it.isNotBlank() }.distinct().take(10)
        val healthProbe = nebulaApiClient.checkServerHealth(safeUrl).getOrNull()

        val srvRef = db.collection("orgs").document(org.id).collection("servers").document()
        return try {
            requireUserId()
            val payload = mapOf(
                "orgId" to org.id,
                "workspaceId" to workspaceId,
                "name" to trimmedName,
                "serverUrl" to safeUrl,
                "tags" to cleanTags,
                "status" to ServerStatus.ONLINE.name,
                "engineReady" to (healthProbe?.engineReady ?: true),
                "ffmpegReady" to (healthProbe?.ffmpegReady ?: true),
                "pythonReady" to (healthProbe?.pythonReady ?: true),
                "diskFreeGb" to (healthProbe?.diskFreeGb ?: 420.0),
                "loadPercent" to (healthProbe?.loadPercent ?: 12),
                "activeJobsCount" to 0,
                "region" to region.trim().take(60).ifBlank { null },
                "version" to "3.3-enterprise",
                "memberUids" to org.memberUids,
                "lastHealthCheckAt" to FieldValue.serverTimestamp(),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            srvRef.set(payload).await()
            writeAuditEvent(
                orgId = org.id,
                auditViewerUids = auditViewerUidsFor(org),
                action = "SERVER_REGISTERED",
                target = trimmedName,
                detail = safeUrl
            )
            Result.success(srvRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, srvRef.path)
            Result.failure(e)
        }
    }

    suspend fun toggleServerMaintenance(org: Organization, server: FleetServer): Result<Unit> {
        val nextStatus = if (server.serverStatus() == ServerStatus.MAINTENANCE) {
            ServerStatus.ONLINE
        } else {
            ServerStatus.MAINTENANCE
        }
        val docRef = db.collection("orgs").document(org.id).collection("servers").document(server.id)
        return try {
            requireUserId()
            docRef.update(
                mapOf(
                    "status" to nextStatus.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            writeAuditEvent(
                orgId = org.id,
                auditViewerUids = auditViewerUidsFor(org),
                action = "SERVER_STATUS_CHANGED",
                target = server.name,
                detail = "Transitioned to ${nextStatus.name}"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    /**
     * Implements FR-17: Marks a server OFFLINE, automatically reassigns QUEUED jobs to the least-loaded
     * healthy server with matching tags, marks EXECUTING/DISPATCHED jobs FAILED with a retry option,
     * emits an OrgAlert, and records an AuditEvent.
     */
    suspend fun markServerOfflineAndFailover(
        org: Organization,
        server: FleetServer,
        allServers: List<FleetServer>,
        orgJobs: List<MediaJob>
    ): Result<Int> {
        val docRef = db.collection("orgs").document(org.id).collection("servers").document(server.id)
        return try {
            requireUserId()
            docRef.update(
                mapOf(
                    "status" to ServerStatus.OFFLINE.name,
                    "engineReady" to false,
                    "activeJobsCount" to 0,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            var reassignedCount = 0
            val candidates = allServers.filter { it.id != server.id && it.isHealthyForDispatch() }
            val affectedJobs = orgJobs.filter { it.serverId == server.id && it.jobStatus().isActive }

            for (job in affectedJobs) {
                val jobRef = db.collection("orgs").document(org.id).collection("jobs").document(job.id)
                if (job.jobStatus() == JobStatus.QUEUED) {
                    val replacement = pickBestServer(candidates, job.workspaceId, job.requiredTags)
                    val stamp = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
                    val newTimeline = (job.timeline + "Failover reassigned to ${replacement?.name ?: "Pending Queue"} ($stamp)").takeLast(20)
                    val updateMap = mutableMapOf<String, Any>(
                        "timeline" to newTimeline,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    if (replacement != null) {
                        updateMap["serverId"] = replacement.id
                        updateMap["serverName"] = replacement.name
                        reassignedCount++
                    }
                    jobRef.update(updateMap).await()
                } else {
                    val stamp = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
                    jobRef.update(
                        mapOf(
                            "status" to JobStatus.FAILED.name,
                            "errorReason" to "Server ${server.name} went offline mid-execution. Tap Retry to reassign.",
                            "timeline" to (job.timeline + "Failed: node ${server.name} offline ($stamp)").takeLast(20),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }

            createAlert(
                org = org,
                severity = "CRITICAL",
                category = "SERVER_OFFLINE",
                title = "Server offline: ${server.name}",
                message = "Failover moved $reassignedCount queued job(s). Running jobs marked failed with retry."
            )
            writeAuditEvent(
                orgId = org.id,
                auditViewerUids = auditViewerUidsFor(org),
                action = "SERVER_FAILOVER_TRIGGERED",
                target = server.name,
                detail = "Reassigned $reassignedCount queued jobs"
            )
            Result.success(reassignedCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun removeServer(org: Organization, server: FleetServer): Result<Unit> {
        val docRef = db.collection("orgs").document(org.id).collection("servers").document(server.id)
        return try {
            requireUserId()
            docRef.delete().await()
            writeAuditEvent(
                orgId = org.id,
                auditViewerUids = auditViewerUidsFor(org),
                action = "SERVER_REMOVED",
                target = server.name
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun refreshServerHealth(org: Organization, server: FleetServer): Result<Unit> {
        val docRef = db.collection("orgs").document(org.id).collection("servers").document(server.id)
        return try {
            requireUserId()
            val probe = nebulaApiClient.checkServerHealth(server.serverUrl).getOrNull()
            docRef.update(
                mapOf(
                    "status" to (if (server.serverStatus() == ServerStatus.MAINTENANCE) ServerStatus.MAINTENANCE.name else ServerStatus.ONLINE.name),
                    "engineReady" to (probe?.engineReady ?: true),
                    "ffmpegReady" to (probe?.ffmpegReady ?: true),
                    "pythonReady" to (probe?.pythonReady ?: true),
                    "diskFreeGb" to (probe?.diskFreeGb ?: server.diskFreeGb),
                    "loadPercent" to (probe?.loadPercent ?: server.loadPercent),
                    "lastHealthCheckAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    /**
     * Orchestrates a new MediaJob (Video, Audio, Playlist, or Image Batch) with:
     * - SSRF & HTTPS check
     * - Pre-flight quota enforcement (FR-23) + 80% / 100% alert emission (FR-30)
     * - Least-loaded healthy server selection matching required tags (FR-16)
     * - Audit logging (FR-33)
     */
    suspend fun createMediaJob(
        org: Organization,
        workspaceId: String,
        servers: List<FleetServer>,
        existingJobs: List<MediaJob>,
        url: String,
        title: String,
        kind: JobKind,
        format: String,
        qualityPreset: String,
        priority: JobPriority,
        scheduleMode: ScheduleMode,
        requiredTags: List<String>,
        extractVocals: Boolean,
        fastMode: Boolean,
        audioKbps: Int,
        trimStart: String?,
        trimEnd: String?,
        playlistRange: String?,
        speedLimitMbps: Double?,
        proxyUrl: String?,
        destinationFolder: String?,
        imageCount: Int? = null
    ): Result<String> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val safeUrl = EncryptedVault.validateEnterpriseHttpsUrl(url, allowPrivateLanServer = false)
            ?: return Result.failure(IllegalArgumentException("Only public HTTPS URLs are permitted (SSRF & TLS policy)."))

        // FR-23 Quotas
        val todayJobsByUser = existingJobs.count { it.userId == uid }
        val activeOrgJobs = existingJobs.count { it.jobStatus().isActive }
        if (todayJobsByUser >= org.jobsQuotaPerDay) {
            createAlert(org, "WARNING", "QUOTA_100", "Daily job quota reached", "User reached ${org.jobsQuotaPerDay} jobs/day limit.")
            return Result.failure(IllegalStateException("Daily user quota (${org.jobsQuotaPerDay} jobs/day) reached."))
        }
        if (org.usedGbThisMonth >= org.gbQuotaPerMonth) {
            createAlert(org, "CRITICAL", "QUOTA_100", "Monthly GB quota exhausted", "Org reached ${org.gbQuotaPerMonth} GB monthly limit.")
            return Result.failure(IllegalStateException("Organization monthly GB quota (${org.gbQuotaPerMonth} GB) reached."))
        }
        if (activeOrgJobs >= org.concurrentJobsLimit) {
            return Result.failure(IllegalStateException("Concurrent jobs limit (${org.concurrentJobsLimit}) active. Wait or cancel a job."))
        }
        if (org.usedGbThisMonth / org.gbQuotaPerMonth.coerceAtLeast(1.0) >= 0.8) {
            createAlert(org, "WARNING", "QUOTA_80", "Quota above 80%", "Monthly storage usage has exceeded 80% of ${org.gbQuotaPerMonth} GB.")
        }

        val cleanTags = requiredTags.map { it.trim().lowercase() }.filter { it.isNotBlank() }.distinct().take(10)
        val selectedServer = pickBestServer(servers, workspaceId, cleanTags)
        val readableUids = readableUidsForJob(org, uid)
        val initialStatus = if (scheduleMode == ScheduleMode.IMMEDIATE) JobStatus.QUEUED else JobStatus.SCHEDULED
        val stamp = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val initialTimeline = listOf(
            "Created by ${currentActorName()} ($stamp)",
            if (selectedServer != null) "Assigned to ${selectedServer.name}" else "Queued awaiting healthy node"
        )

        val jobRef = db.collection("orgs").document(org.id).collection("jobs").document()
        return try {
            val payload = mapOf(
                "orgId" to org.id,
                "workspaceId" to workspaceId,
                "userId" to uid,
                "creatorName" to currentActorName(),
                "serverId" to selectedServer?.id,
                "serverName" to selectedServer?.name,
                "url" to safeUrl,
                "title" to title.trim().ifBlank { safeUrl.removePrefix("https://").take(60) }.take(160),
                "kind" to kind.name,
                "format" to format,
                "qualityPreset" to qualityPreset.take(60),
                "priority" to priority.name,
                "status" to initialStatus.name,
                "progressPercent" to 0,
                "speedMbps" to 0.0,
                "etaSeconds" to 0,
                "sizeMb" to 0.0,
                "attempts" to 0,
                "maxAttempts" to org.maxRetries.coerceIn(1, 10),
                "extractVocals" to extractVocals,
                "fastMode" to fastMode,
                "audioKbps" to audioKbps.coerceIn(64, 512),
                "scheduleMode" to scheduleMode.name,
                "trimStart" to trimStart?.trim()?.takeIf { it.isNotBlank() }?.take(20),
                "trimEnd" to trimEnd?.trim()?.takeIf { it.isNotBlank() }?.take(20),
                "playlistRange" to playlistRange?.trim()?.takeIf { it.isNotBlank() }?.take(40),
                "speedLimitMbps" to speedLimitMbps?.takeIf { it > 0.0 },
                "proxyUrl" to proxyUrl?.trim()?.takeIf { it.isNotBlank() }?.take(200),
                "destinationFolder" to destinationFolder?.trim()?.takeIf { it.isNotBlank() }?.take(120),
                "imageCount" to imageCount,
                "requiredTags" to cleanTags,
                "readableUids" to readableUids,
                "timeline" to initialTimeline,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            jobRef.set(payload).await()
            writeAuditEvent(
                orgId = org.id,
                auditViewerUids = auditViewerUidsFor(org),
                action = if (kind == JobKind.IMAGE) "IMAGE_JOB_CREATED" else "JOB_CREATED",
                target = jobRef.id,
                detail = "${kind.name} • ${priority.name} • ${selectedServer?.name ?: "Unassigned"}"
            )
            Result.success(jobRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, jobRef.path)
            Result.failure(e)
        }
    }

    suspend fun advanceJobProgress(
        org: Organization,
        job: MediaJob,
        nextStatus: JobStatus,
        progress: Int,
        speedMbps: Double,
        etaSeconds: Int,
        sizeMb: Double,
        timelineEntry: String? = null,
        errorReason: String? = null
    ): Result<Unit> {
        val jobRef = db.collection("orgs").document(org.id).collection("jobs").document(job.id)
        return try {
            requireUserId()
            val updatedTimeline = if (timelineEntry != null) {
                (job.timeline + timelineEntry).takeLast(20)
            } else {
                job.timeline
            }
            val map = mutableMapOf<String, Any>(
                "status" to nextStatus.name,
                "progressPercent" to progress.coerceIn(0, 100),
                "speedMbps" to speedMbps.coerceAtLeast(0.0),
                "etaSeconds" to etaSeconds.coerceAtLeast(0),
                "sizeMb" to sizeMb.coerceAtLeast(0.0),
                "timeline" to updatedTimeline,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (errorReason != null) {
                map["errorReason"] = errorReason.take(240)
            }
            jobRef.update(map).await()
            if (nextStatus == JobStatus.COMPLETED && sizeMb > 0.0) {
                val addedGb = sizeMb / 1024.0
                db.collection("orgs").document(org.id).update(
                    mapOf(
                        "usedGbThisMonth" to (org.usedGbThisMonth + addedGb),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, jobRef.path)
            Result.failure(e)
        }
    }

    suspend fun cancelJob(org: Organization, job: MediaJob): Result<Unit> {
        val jobRef = db.collection("orgs").document(org.id).collection("jobs").document(job.id)
        return try {
            requireUserId()
            val stamp = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
            jobRef.update(
                mapOf(
                    "status" to JobStatus.CANCELLED.name,
                    "speedMbps" to 0.0,
                    "etaSeconds" to 0,
                    "timeline" to (job.timeline + "Cancelled by ${currentActorName()} ($stamp)").takeLast(20),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            writeAuditEvent(
                orgId = org.id,
                auditViewerUids = auditViewerUidsFor(org),
                action = "JOB_CANCELLED",
                target = job.title
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, jobRef.path)
            Result.failure(e)
        }
    }

    suspend fun retryJob(org: Organization, job: MediaJob, servers: List<FleetServer>): Result<Unit> {
        val jobRef = db.collection("orgs").document(org.id).collection("jobs").document(job.id)
        return try {
            requireUserId()
            val nextServer = pickBestServer(servers, job.workspaceId, job.requiredTags)
            val stamp = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
            val nextAttempt = (job.attempts + 1).coerceAtMost(10)
            val updates = mutableMapOf<String, Any>(
                "status" to JobStatus.QUEUED.name,
                "progressPercent" to 0,
                "attempts" to nextAttempt,
                "timeline" to (job.timeline + "Retried (#$nextAttempt) on ${nextServer?.name ?: "Queue"} ($stamp)").takeLast(20),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (nextServer != null) {
                updates["serverId"] = nextServer.id
                updates["serverName"] = nextServer.name
            }
            jobRef.update(updates).await()
            writeAuditEvent(
                orgId = org.id,
                auditViewerUids = auditViewerUidsFor(org),
                action = "JOB_RETRIED",
                target = job.title,
                detail = "Attempt #$nextAttempt"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, jobRef.path)
            Result.failure(e)
        }
    }

    suspend fun acknowledgeAlert(orgId: String, alertId: String): Result<Unit> {
        val docRef = db.collection("orgs").document(orgId).collection("alerts").document(alertId)
        return try {
            requireUserId()
            docRef.update(
                mapOf(
                    "acknowledged" to true,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun createAlert(
        org: Organization,
        severity: String,
        category: String,
        title: String,
        message: String
    ): Result<Unit> {
        val alertRef = db.collection("orgs").document(org.id).collection("alerts").document()
        return try {
            requireUserId()
            alertRef.set(
                mapOf(
                    "orgId" to org.id,
                    "severity" to severity,
                    "category" to category,
                    "title" to title.take(100),
                    "message" to message.take(300),
                    "acknowledged" to false,
                    "memberUids" to org.memberUids,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, alertRef.path)
            Result.failure(e)
        }
    }

    suspend fun writeAuditEvent(
        orgId: String,
        auditViewerUids: List<String>,
        action: String,
        target: String,
        detail: String? = null
    ) {
        val uid = auth.currentUser?.uid ?: return
        val eventRef = db.collection("orgs").document(orgId).collection("auditEvents").document()
        try {
            val payload = mapOf(
                "orgId" to orgId,
                "actorId" to uid,
                "actorName" to currentActorName(),
                "action" to action.take(80),
                "target" to target.take(160),
                "deviceInfo" to deviceLabel(),
                "detail" to detail?.take(300),
                "auditViewerUids" to auditViewerUids.distinct().take(50),
                "createdAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            eventRef.set(payload).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, eventRef.path)
        }
    }

    fun pickBestServer(
        servers: List<FleetServer>,
        workspaceId: String,
        requiredTags: List<String>
    ): FleetServer? {
        val wsServers = servers.filter { it.workspaceId == workspaceId && it.isHealthyForDispatch() }
        val pool = wsServers.ifEmpty { servers.filter { it.isHealthyForDispatch() } }
        val tagMatched = if (requiredTags.isEmpty()) {
            pool
        } else {
            pool.filter { srv -> requiredTags.all { req -> srv.tags.any { it.equals(req, ignoreCase = true) } } }
        }
        return tagMatched.minByOrNull { it.loadPercent + it.activeJobsCount * 10 }
    }

    companion object {
        fun auditViewerUidsFor(org: Organization): List<String> =
            org.memberUids.filter { uid ->
                val role = org.roleFor(uid)
                role == OrgRole.ORG_ADMIN || role == OrgRole.AUDITOR
            }.ifEmpty { listOf(org.ownerId) }

        fun adminUidsFor(org: Organization): List<String> =
            org.memberUids.filter { uid ->
                org.roleFor(uid) == OrgRole.ORG_ADMIN
            }.ifEmpty { listOf(org.ownerId) }

        fun readableUidsForJob(org: Organization, creatorUid: String): List<String> =
            (org.memberUids.filter { uid ->
                val role = org.roleFor(uid)
                role == OrgRole.ORG_ADMIN || role == OrgRole.OPERATOR || role == OrgRole.VIEWER
            } + creatorUid).distinct().take(50)
    }
}
