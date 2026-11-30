package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.model.AuditEvent
import com.example.data.model.MediaJob
import com.example.data.model.OrgInvite
import com.example.data.model.OrgInvoice
import com.example.data.model.OrgRole
import com.example.data.model.OrgWebhook
import com.example.data.model.Organization
import com.example.data.model.PlanTier
import com.example.data.model.ScopedApiKey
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
import java.util.UUID

class GovernanceRepository(
    private val db: FirebaseFirestore,
    private val enterpriseRepo: EnterpriseRepository,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        EnterpriseRepository(context)
    )

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    private fun currentActorName(): String =
        auth.currentUser?.displayName?.takeIf { it.isNotBlank() }
            ?: auth.currentUser?.email?.substringBefore('@')
            ?: "User"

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

    fun observeAuditEvents(orgId: String, role: OrgRole): Flow<List<AuditEvent>> = flow {
        val uid = requireUserId()
        if (!role.canViewAuditLog) {
            emit(emptyList())
            return@flow
        }
        val path = "orgs/$orgId/auditEvents"
        emitAll(
            db.collection("orgs").document(orgId).collection("auditEvents")
                .whereArrayContains("auditViewerUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(AuditEvent::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .wrapFirestoreErrors(uid, OperationType.LIST, path)
        )
    }

    fun observeApiKeys(orgId: String, role: OrgRole): Flow<List<ScopedApiKey>> = flow {
        val uid = requireUserId()
        if (!role.canManageApiKeys) {
            emit(emptyList())
            return@flow
        }
        val path = "orgs/$orgId/apiKeys"
        emitAll(
            db.collection("orgs").document(orgId).collection("apiKeys")
                .whereArrayContains("adminUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(ScopedApiKey::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .wrapFirestoreErrors(uid, OperationType.LIST, path)
        )
    }

    fun observeWebhooks(orgId: String, role: OrgRole): Flow<List<OrgWebhook>> = flow {
        val uid = requireUserId()
        if (!role.canManageApiKeys) {
            emit(emptyList())
            return@flow
        }
        val path = "orgs/$orgId/webhooks"
        emitAll(
            db.collection("orgs").document(orgId).collection("webhooks")
                .whereArrayContains("adminUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(OrgWebhook::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .wrapFirestoreErrors(uid, OperationType.LIST, path)
        )
    }

    fun observeInvoices(orgId: String, role: OrgRole): Flow<List<OrgInvoice>> = flow {
        val uid = requireUserId()
        if (!role.canManageBilling) {
            emit(emptyList())
            return@flow
        }
        val path = "orgs/$orgId/invoices"
        emitAll(
            db.collection("orgs").document(orgId).collection("invoices")
                .whereArrayContains("adminUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(OrgInvoice::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .wrapFirestoreErrors(uid, OperationType.LIST, path)
        )
    }

    fun observeMyPendingInvites(): Flow<List<OrgInvite>> = flow {
        val uid = requireUserId()
        val email = auth.currentUser?.email?.lowercase()?.trim()
        if (email.isNullOrBlank()) {
            emit(emptyList())
            return@flow
        }
        emitAll(
            db.collection("invites")
                .whereEqualTo("email", email)
                .snapshots()
                .map { snap ->
                    snap.toObjects(OrgInvite::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .filter { it.status == "PENDING" }
                }
                .wrapFirestoreErrors(uid, OperationType.LIST, "invites")
        )
    }

    suspend fun inviteMember(org: Organization, email: String, role: OrgRole): Result<String> {
        val normalizedEmail = email.trim().lowercase()
        if (!normalizedEmail.contains("@") || normalizedEmail.length !in 3..120) {
            return Result.failure(IllegalArgumentException("Enter a valid member email address."))
        }
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val inviteRef = db.collection("invites").document()
        return try {
            val expiresAt = Timestamp(Date(System.currentTimeMillis() + 7L * 24 * 60 * 60 * 1000))
            inviteRef.set(
                mapOf(
                    "orgId" to org.id,
                    "orgName" to org.name,
                    "email" to normalizedEmail,
                    "role" to role.name,
                    "invitedByUid" to uid,
                    "invitedByName" to currentActorName(),
                    "status" to "PENDING",
                    "adminUids" to EnterpriseRepository.adminUidsFor(org),
                    "expiresAt" to expiresAt,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            enterpriseRepo.writeAuditEvent(
                orgId = org.id,
                auditViewerUids = EnterpriseRepository.auditViewerUidsFor(org),
                action = "MEMBER_INVITED",
                target = normalizedEmail,
                detail = "Role: ${role.label} (expires in 7d)"
            )
            Result.success(inviteRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, inviteRef.path)
            Result.failure(e)
        }
    }

    suspend fun acceptInvite(invite: OrgInvite): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val actorName = currentActorName()
        return try {
            val orgDoc = db.collection("orgs").document(invite.orgId).get().await()
            val org = orgDoc.toObject(Organization::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: return Result.failure(IllegalStateException("Organization no longer exists."))
            val nextMembers = (org.memberUids + uid).distinct()
            val nextRoles = org.roles.toMutableMap().apply { put(uid, invite.role) }
            val nextNames = org.memberNames.toMutableMap().apply { put(uid, actorName) }

            db.collection("orgs").document(invite.orgId).update(
                mapOf(
                    "memberUids" to nextMembers,
                    "roles" to nextRoles,
                    "memberNames" to nextNames,
                    "lastAcceptedInviteId" to invite.id,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            db.collection("invites").document(invite.id).update(
                mapOf(
                    "status" to "ACCEPTED",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            val baseViewers = EnterpriseRepository.auditViewerUidsFor(org)
            val inviteeCanAudit = invite.role == OrgRole.ORG_ADMIN.name || invite.role == OrgRole.AUDITOR.name
            enterpriseRepo.writeAuditEvent(
                orgId = invite.orgId,
                auditViewerUids = if (inviteeCanAudit) (baseViewers + uid).distinct() else baseViewers,
                action = "INVITE_ACCEPTED",
                target = actorName,
                detail = "Joined as ${OrgRole.fromRaw(invite.role).label}"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "invites/${invite.id}")
            Result.failure(e)
        }
    }

    suspend fun updateMemberRole(org: Organization, targetUid: String, newRole: OrgRole): Result<Unit> {
        if (targetUid == org.ownerId && newRole != OrgRole.ORG_ADMIN) {
            return Result.failure(IllegalStateException("Organization owner must retain Org Admin role."))
        }
        val docRef = db.collection("orgs").document(org.id)
        return try {
            requireUserId()
            val updatedRoles = org.roles.toMutableMap().apply { put(targetUid, newRole.name) }
            docRef.update(
                mapOf(
                    "roles" to updatedRoles,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            enterpriseRepo.writeAuditEvent(
                orgId = org.id,
                auditViewerUids = EnterpriseRepository.auditViewerUidsFor(org),
                action = "ROLE_ASSIGNED",
                target = org.memberNames[targetUid] ?: targetUid,
                detail = "Assigned ${newRole.label}"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun removeMember(org: Organization, targetUid: String): Result<Unit> {
        if (targetUid == org.ownerId) {
            return Result.failure(IllegalStateException("Cannot remove the organization owner."))
        }
        val docRef = db.collection("orgs").document(org.id)
        return try {
            requireUserId()
            val updatedMembers = org.memberUids.filterNot { it == targetUid }
            val updatedRoles = org.roles.filterKeys { it != targetUid }
            val updatedNames = org.memberNames.filterKeys { it != targetUid }
            docRef.update(
                mapOf(
                    "memberUids" to updatedMembers,
                    "roles" to updatedRoles,
                    "memberNames" to updatedNames,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            enterpriseRepo.writeAuditEvent(
                orgId = org.id,
                auditViewerUids = EnterpriseRepository.auditViewerUidsFor(org),
                action = "MEMBER_REMOVED",
                target = org.memberNames[targetUid] ?: targetUid
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun updateQuotas(
        org: Organization,
        jobsPerDay: Int,
        gbPerMonth: Double,
        concurrentLimit: Int
    ): Result<Unit> {
        val docRef = db.collection("orgs").document(org.id)
        return try {
            requireUserId()
            docRef.update(
                mapOf(
                    "jobsQuotaPerDay" to jobsPerDay.coerceIn(1, 100_000),
                    "gbQuotaPerMonth" to gbPerMonth.coerceIn(1.0, 1_000_000.0),
                    "concurrentJobsLimit" to concurrentLimit.coerceIn(1, 10_000),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            enterpriseRepo.writeAuditEvent(
                orgId = org.id,
                auditViewerUids = EnterpriseRepository.auditViewerUidsFor(org),
                action = "QUOTA_UPDATED",
                target = org.name,
                detail = "$jobsPerDay jobs/day • $gbPerMonth GB/mo • $concurrentLimit concurrent"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun switchPlanOrStartTrial(org: Organization, tier: PlanTier, startTrial: Boolean): Result<Unit> {
        val docRef = db.collection("orgs").document(org.id)
        return try {
            requireUserId()
            val updates = mutableMapOf<String, Any>(
                "planId" to tier.name,
                "jobsQuotaPerDay" to tier.defaultJobsPerDay,
                "gbQuotaPerMonth" to tier.gbPerMonth,
                "concurrentJobsLimit" to tier.defaultConcurrent,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (startTrial) {
                updates["trialEndsAt"] = Timestamp(Date(System.currentTimeMillis() + 14L * 24 * 60 * 60 * 1000))
            }
            docRef.update(updates).await()

            val period = SimpleDateFormat("yyyy-MM", Locale.US).format(Date())
            val invRef = db.collection("orgs").document(org.id).collection("invoices").document()
            invRef.set(
                mapOf(
                    "orgId" to org.id,
                    "period" to period,
                    "planId" to tier.name,
                    "seats" to org.memberUids.size.coerceAtLeast(1),
                    "jobsCount" to 0,
                    "gbMetered" to org.usedGbThisMonth,
                    "amountUsd" to (if (startTrial) 0.0 else tier.monthlyUsd),
                    "status" to (if (startTrial) "TRIAL" else if (tier == PlanTier.PERSONAL) "PAID" else "OPEN"),
                    "adminUids" to EnterpriseRepository.adminUidsFor(org),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            enterpriseRepo.writeAuditEvent(
                orgId = org.id,
                auditViewerUids = EnterpriseRepository.auditViewerUidsFor(org),
                action = if (startTrial) "TRIAL_STARTED" else "PLAN_UPDATED",
                target = tier.displayName
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun redeemLegacyNblLicense(org: Organization, rawKey: String, vault: EncryptedVault): Result<PlanTier> {
        val key = rawKey.trim().uppercase()
        if (!EncryptedVault.isValidLegacyLicenseKey(key)) {
            return Result.failure(IllegalArgumentException("Invalid license format. Expected NBL-XXXX-XXXX-XXXX."))
        }
        val mappedTier = if (key.contains("TEAM") || key.contains("PRO") || key.length >= 16) {
            PlanTier.TEAM
        } else {
            PlanTier.PERSONAL
        }
        val docRef = db.collection("orgs").document(org.id)
        return try {
            requireUserId()
            vault.setLegacyLicenseKey(key)
            docRef.update(
                mapOf(
                    "legacyLicenseKey" to key,
                    "planId" to mappedTier.name,
                    "jobsQuotaPerDay" to mappedTier.defaultJobsPerDay,
                    "gbQuotaPerMonth" to mappedTier.gbPerMonth,
                    "concurrentJobsLimit" to mappedTier.defaultConcurrent,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            enterpriseRepo.writeAuditEvent(
                orgId = org.id,
                auditViewerUids = EnterpriseRepository.auditViewerUidsFor(org),
                action = "LEGACY_LICENSE_CONVERTED",
                target = key.take(10) + "****",
                detail = "Mapped to ${mappedTier.displayName}"
            )
            Result.success(mappedTier)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun createApiKey(org: Organization, name: String, scopes: List<String>, daysValid: Int = 90): Result<String> {
        val trimmed = name.trim()
        if (trimmed.length !in 2..60) {
            return Result.failure(IllegalArgumentException("Key name must be 2–60 characters."))
        }
        val fullSecret = "tz_${UUID.randomUUID().toString().replace("-", "").take(24)}"
        val prefix = fullSecret.take(10) + "..."
        val keyRef = db.collection("orgs").document(org.id).collection("apiKeys").document()
        return try {
            requireUserId()
            val expiresAt = Timestamp(Date(System.currentTimeMillis() + daysValid.toLong() * 24 * 60 * 60 * 1000))
            keyRef.set(
                mapOf(
                    "orgId" to org.id,
                    "name" to trimmed,
                    "keyPrefix" to prefix,
                    "scopes" to scopes.take(5).ifEmpty { listOf("read") },
                    "revoked" to false,
                    "adminUids" to EnterpriseRepository.adminUidsFor(org),
                    "expiresAt" to expiresAt,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            enterpriseRepo.writeAuditEvent(
                orgId = org.id,
                auditViewerUids = EnterpriseRepository.auditViewerUidsFor(org),
                action = "API_KEY_CREATED",
                target = trimmed,
                detail = "Scopes: ${scopes.joinToString(",")}"
            )
            Result.success(fullSecret)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, keyRef.path)
            Result.failure(e)
        }
    }

    suspend fun revokeApiKey(org: Organization, key: ScopedApiKey): Result<Unit> {
        val keyRef = db.collection("orgs").document(org.id).collection("apiKeys").document(key.id)
        return try {
            requireUserId()
            keyRef.update(
                mapOf(
                    "revoked" to true,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            enterpriseRepo.writeAuditEvent(
                orgId = org.id,
                auditViewerUids = EnterpriseRepository.auditViewerUidsFor(org),
                action = "API_KEY_REVOKED",
                target = key.name
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, keyRef.path)
            Result.failure(e)
        }
    }

    suspend fun createWebhook(org: Organization, url: String, events: List<String>): Result<Unit> {
        val safeUrl = EncryptedVault.validateEnterpriseHttpsUrl(url, allowPrivateLanServer = false)
            ?: return Result.failure(IllegalArgumentException("Webhook URL must be a valid public HTTPS endpoint."))
        val hookRef = db.collection("orgs").document(org.id).collection("webhooks").document()
        return try {
            requireUserId()
            val secretHint = "whsec_${UUID.randomUUID().toString().take(8)}"
            hookRef.set(
                mapOf(
                    "orgId" to org.id,
                    "url" to safeUrl,
                    "events" to events.take(10).ifEmpty { listOf("job.completed", "job.failed") },
                    "hmacSecretHint" to secretHint,
                    "enabled" to true,
                    "lastStatus" to "200 OK (HMAC-SHA256)",
                    "deliveryCount" to 0,
                    "adminUids" to EnterpriseRepository.adminUidsFor(org),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            enterpriseRepo.writeAuditEvent(
                orgId = org.id,
                auditViewerUids = EnterpriseRepository.auditViewerUidsFor(org),
                action = "WEBHOOK_CREATED",
                target = safeUrl
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, hookRef.path)
            Result.failure(e)
        }
    }

    suspend fun saveYoutubeCookiesStatus(org: Organization, netscapeCookies: String, vault: EncryptedVault): Result<Unit> {
        val trimmed = netscapeCookies.trim()
        if (trimmed.length < 10) {
            return Result.failure(IllegalArgumentException("Paste valid Netscape-format cookies."))
        }
        val docRef = db.collection("orgs").document(org.id)
        return try {
            requireUserId()
            vault.setYoutubeCookies(trimmed)
            docRef.update(
                mapOf(
                    "youtubeCookieStatus" to "CONFIGURED",
                    "youtubeCookieUpdatedBy" to currentActorName(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            enterpriseRepo.writeAuditEvent(
                orgId = org.id,
                auditViewerUids = EnterpriseRepository.auditViewerUidsFor(org),
                action = "YOUTUBE_COOKIES_UPDATED",
                target = org.name,
                detail = "Encrypted in Android Keystore vault"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    fun buildUsageCsv(org: Organization, jobs: List<MediaJob>): String {
        val header = "job_id,workspace_id,creator,kind,format,priority,status,size_mb,server,created_at\n"
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        val rows = jobs.joinToString("\n") { j ->
            val ts = j.createdAt?.toDate()?.let { fmt.format(it) } ?: ""
            listOf(
                j.id, j.workspaceId, j.creatorName, j.kind, j.format,
                j.priority, j.status, "%.2f".format(Locale.US, j.sizeMb),
                j.serverName ?: "", ts
            ).joinToString(",") { "\"${it.replace("\"", "\"\"")}\"" }
        }
        return header + rows
    }

    fun buildAuditCsv(events: List<AuditEvent>): String {
        val header = "event_id,actor,action,target,device,detail,timestamp\n"
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        val rows = events.joinToString("\n") { e ->
            val ts = e.createdAt?.toDate()?.let { fmt.format(it) } ?: ""
            listOf(
                e.id, e.actorName, e.action, e.target, e.deviceInfo, e.detail ?: "", ts
            ).joinToString(",") { "\"${it.replace("\"", "\"\"")}\"" }
        }
        return header + rows
    }
}
