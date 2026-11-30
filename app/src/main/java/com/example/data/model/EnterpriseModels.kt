package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class OrgRole(val label: String, val description: String) {
    ORG_ADMIN("Org Admin", "Full control: members, fleet, quotas, billing, audit"),
    OPERATOR("Operator", "Create, cancel, retry any job & manage YouTube cookies"),
    VIEWER("Viewer", "Read-only access to org jobs, history & analytics"),
    AUDITOR("Auditor", "Read-only audit log & CSV/JSON exports; no media access"),
    MEMBER("Member", "Create & manage own jobs within assigned quota");

    val canManageOrg: Boolean get() = this == ORG_ADMIN
    val canInviteMembers: Boolean get() = this == ORG_ADMIN
    val canManageServers: Boolean get() = this == ORG_ADMIN
    val canManageBilling: Boolean get() = this == ORG_ADMIN
    val canManageApiKeys: Boolean get() = this == ORG_ADMIN
    val canViewAuditLog: Boolean get() = this == ORG_ADMIN || this == AUDITOR
    val canViewMediaJobs: Boolean get() = this != AUDITOR
    val canCreateJobs: Boolean get() = this == ORG_ADMIN || this == OPERATOR || this == MEMBER
    val canManageAllJobs: Boolean get() = this == ORG_ADMIN || this == OPERATOR
    val canManageCookies: Boolean get() = this == ORG_ADMIN || this == OPERATOR

    companion object {
        fun fromRaw(raw: String?): OrgRole =
            entries.firstOrNull { it.name == raw } ?: MEMBER
    }
}

enum class PlanTier(
    val displayName: String,
    val monthlyUsd: Double,
    val maxUsers: Int,
    val maxServers: Int,
    val jobsPerMonth: Int,
    val gbPerMonth: Double,
    val defaultJobsPerDay: Int,
    val defaultConcurrent: Int,
    val summary: String
) {
    PERSONAL("Personal (Free)", 0.0, 1, 1, 100, 25.0, 10, 2, "1 user • 1 server • 100 jobs/mo"),
    TEAM("Team", 29.0, 10, 3, 2_000, 500.0, 100, 8, "10 users • 3 servers • 500 GB/mo"),
    BUSINESS("Business", 99.0, 50, 10, 20_000, 5_000.0, 500, 25, "50 users • 10 servers • 5 TB/mo"),
    ENTERPRISE("Enterprise", 299.0, 500, 100, 100_000, 25_000.0, 2_000, 100, "Unlimited seats & SSO/SCIM");

    companion object {
        fun fromRaw(raw: String?): PlanTier =
            entries.firstOrNull { it.name == raw } ?: PERSONAL
    }
}

enum class ServerStatus {
    ONLINE, MAINTENANCE, OFFLINE;

    companion object {
        fun fromRaw(raw: String?): ServerStatus =
            entries.firstOrNull { it.name == raw } ?: OFFLINE
    }
}

enum class JobKind {
    VIDEO, AUDIO, PLAYLIST, IMAGE;

    companion object {
        fun fromRaw(raw: String?): JobKind =
            entries.firstOrNull { it.name == raw } ?: VIDEO
    }
}

enum class JobPriority(val rank: Int) {
    LOW(1), NORMAL(2), HIGH(3), URGENT(4);

    companion object {
        fun fromRaw(raw: String?): JobPriority =
            entries.firstOrNull { it.name == raw } ?: NORMAL
    }
}

enum class JobStatus {
    QUEUED, DISPATCHED, EXECUTING, COMPLETED, FAILED, CANCELLED, SCHEDULED;

    val isTerminal: Boolean get() = this == COMPLETED || this == FAILED || this == CANCELLED
    val isActive: Boolean get() = this == QUEUED || this == DISPATCHED || this == EXECUTING

    companion object {
        fun fromRaw(raw: String?): JobStatus =
            entries.firstOrNull { it.name == raw } ?: QUEUED
    }
}

enum class ScheduleMode {
    IMMEDIATE, ONCE, DAILY, WEEKLY;

    companion object {
        fun fromRaw(raw: String?): ScheduleMode =
            entries.firstOrNull { it.name == raw } ?: IMMEDIATE
    }
}

enum class AlertSeverity {
    INFO, WARNING, CRITICAL;

    companion object {
        fun fromRaw(raw: String?): AlertSeverity =
            entries.firstOrNull { it.name == raw } ?: INFO
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val email: String = "",
    val displayName: String = "",
    val twoFactorEnabled: Boolean = false,
    val activeOrgId: String? = null,
    val activeWorkspaceId: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class TrustedDevice(
    @DocumentId val id: String = "",
    val userId: String = "",
    val deviceName: String = "",
    val deviceModel: String = "",
    val osVersion: String = "",
    val revoked: Boolean = false,
    val firstSeenAt: Timestamp? = null,
    val lastSeenAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Organization(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val name: String = "",
    val planId: String = PlanTier.PERSONAL.name,
    val memberUids: List<String> = emptyList(),
    val roles: Map<String, String> = emptyMap(),
    val memberNames: Map<String, String> = emptyMap(),
    val jobsQuotaPerDay: Int = 10,
    val gbQuotaPerMonth: Double = 25.0,
    val concurrentJobsLimit: Int = 2,
    val usedGbThisMonth: Double = 0.0,
    val maxRetries: Int = 3,
    val trialEndsAt: Timestamp? = null,
    val legacyLicenseKey: String? = null,
    val youtubeCookieStatus: String? = "NONE",
    val youtubeCookieUpdatedBy: String? = null,
    val allowedDomains: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun roleFor(uid: String): OrgRole = OrgRole.fromRaw(roles[uid])
    fun planTier(): PlanTier = PlanTier.fromRaw(planId)
}

@Keep
@IgnoreExtraProperties
data class Workspace(
    @DocumentId val id: String = "",
    val orgId: String = "",
    val name: String = "",
    val description: String = "",
    val memberUids: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FleetServer(
    @DocumentId val id: String = "",
    val orgId: String = "",
    val workspaceId: String = "",
    val name: String = "",
    val serverUrl: String = "",
    val tags: List<String> = emptyList(),
    val status: String = ServerStatus.ONLINE.name,
    val engineReady: Boolean = true,
    val ffmpegReady: Boolean = true,
    val pythonReady: Boolean = true,
    val diskFreeGb: Double = 250.0,
    val loadPercent: Int = 12,
    val activeJobsCount: Int = 0,
    val region: String? = null,
    val version: String? = null,
    val memberUids: List<String> = emptyList(),
    val lastHealthCheckAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun serverStatus(): ServerStatus = ServerStatus.fromRaw(status)
    fun isHealthyForDispatch(): Boolean =
        serverStatus() == ServerStatus.ONLINE && engineReady && ffmpegReady && pythonReady
}

@Keep
@IgnoreExtraProperties
data class MediaJob(
    @DocumentId val id: String = "",
    val orgId: String = "",
    val workspaceId: String = "",
    val userId: String = "",
    val creatorName: String = "",
    val serverId: String? = null,
    val serverName: String? = null,
    val url: String = "",
    val title: String = "",
    val kind: String = JobKind.VIDEO.name,
    val format: String = "mp4",
    val qualityPreset: String = "1080p HD",
    val priority: String = JobPriority.NORMAL.name,
    val status: String = JobStatus.QUEUED.name,
    val progressPercent: Int = 0,
    val speedMbps: Double = 0.0,
    val etaSeconds: Int = 0,
    val sizeMb: Double = 0.0,
    val attempts: Int = 0,
    val maxAttempts: Int = 3,
    val extractVocals: Boolean = false,
    val fastMode: Boolean = false,
    val audioKbps: Int = 192,
    val scheduleMode: String = ScheduleMode.IMMEDIATE.name,
    val trimStart: String? = null,
    val trimEnd: String? = null,
    val playlistRange: String? = null,
    val speedLimitMbps: Double? = null,
    val proxyUrl: String? = null,
    val destinationFolder: String? = null,
    val errorReason: String? = null,
    val imageCount: Int? = null,
    val requiredTags: List<String> = emptyList(),
    val readableUids: List<String> = emptyList(),
    val timeline: List<String> = emptyList(),
    val scheduledFor: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun jobKind(): JobKind = JobKind.fromRaw(kind)
    fun jobPriority(): JobPriority = JobPriority.fromRaw(priority)
    fun jobStatus(): JobStatus = JobStatus.fromRaw(status)
    fun jobSchedule(): ScheduleMode = ScheduleMode.fromRaw(scheduleMode)
}

@Keep
@IgnoreExtraProperties
data class AuditEvent(
    @DocumentId val id: String = "",
    val orgId: String = "",
    val actorId: String = "",
    val actorName: String = "",
    val action: String = "",
    val target: String = "",
    val deviceInfo: String = "",
    val detail: String? = null,
    val auditViewerUids: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class OrgAlert(
    @DocumentId val id: String = "",
    val orgId: String = "",
    val severity: String = AlertSeverity.INFO.name,
    val category: String = "SERVER_OFFLINE",
    val title: String = "",
    val message: String = "",
    val acknowledged: Boolean = false,
    val memberUids: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun alertSeverity(): AlertSeverity = AlertSeverity.fromRaw(severity)
}

@Keep
@IgnoreExtraProperties
data class ScopedApiKey(
    @DocumentId val id: String = "",
    val orgId: String = "",
    val name: String = "",
    val keyPrefix: String = "",
    val scopes: List<String> = emptyList(),
    val revoked: Boolean = false,
    val adminUids: List<String> = emptyList(),
    val expiresAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class OrgWebhook(
    @DocumentId val id: String = "",
    val orgId: String = "",
    val url: String = "",
    val events: List<String> = emptyList(),
    val hmacSecretHint: String = "",
    val enabled: Boolean = true,
    val lastStatus: String = "READY",
    val deliveryCount: Int = 0,
    val adminUids: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class OrgInvoice(
    @DocumentId val id: String = "",
    val orgId: String = "",
    val period: String = "",
    val planId: String = PlanTier.TEAM.name,
    val seats: Int = 1,
    val jobsCount: Int = 0,
    val gbMetered: Double = 0.0,
    val amountUsd: Double = 0.0,
    val status: String = "OPEN",
    val adminUids: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class OrgInvite(
    @DocumentId val id: String = "",
    val orgId: String = "",
    val orgName: String = "",
    val email: String = "",
    val role: String = OrgRole.MEMBER.name,
    val invitedByUid: String = "",
    val invitedByName: String = "",
    val status: String = "PENDING",
    val adminUids: List<String> = emptyList(),
    val expiresAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class AnalyzedImageItem(
    val url: String,
    val alt: String,
    val selected: Boolean = true
)
