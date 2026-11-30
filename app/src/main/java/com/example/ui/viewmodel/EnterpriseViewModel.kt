package com.example.ui.viewmodel

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.AnalyzedImageItem
import com.example.data.model.AuditEvent
import com.example.data.model.FleetServer
import com.example.data.model.JobKind
import com.example.data.model.JobPriority
import com.example.data.model.JobStatus
import com.example.data.model.MediaJob
import com.example.data.model.OrgAlert
import com.example.data.model.OrgInvite
import com.example.data.model.OrgInvoice
import com.example.data.model.OrgRole
import com.example.data.model.OrgWebhook
import com.example.data.model.Organization
import com.example.data.model.PlanTier
import com.example.data.model.ScheduleMode
import com.example.data.model.ScopedApiKey
import com.example.data.model.TrustedDevice
import com.example.data.model.UserProfile
import com.example.data.model.Workspace
import com.example.data.network.NebulaApiClient
import com.example.data.repository.AuthRepository
import com.example.data.repository.EnterpriseRepository
import com.example.data.repository.GovernanceRepository
import com.example.data.security.EncryptedVault
import com.example.data.security.VaultStatus
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

@OptIn(ExperimentalCoroutinesApi::class)
class EnterpriseViewModel(
    private val currentUserId: String,
    private val authRepo: AuthRepository,
    private val enterpriseRepo: EnterpriseRepository,
    private val governanceRepo: GovernanceRepository,
    private val nebulaApiClient: NebulaApiClient,
    val vault: EncryptedVault
) : ViewModel() {

    private val _selectedOrgId = MutableStateFlow<String?>(null)
    private val _selectedWorkspaceId = MutableStateFlow<String?>(null)

    private val _userProfile = MutableStateFlow<UserProfile?>(null)
    val userProfile: StateFlow<UserProfile?> = _userProfile.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _newlyGeneratedApiKey = MutableStateFlow<String?>(null)
    val newlyGeneratedApiKey: StateFlow<String?> = _newlyGeneratedApiKey.asStateFlow()

    private val _analyzedImages = MutableStateFlow<List<AnalyzedImageItem>>(emptyList())
    val analyzedImages: StateFlow<List<AnalyzedImageItem>> = _analyzedImages.asStateFlow()

    private val _isAnalyzingImages = MutableStateFlow(false)
    val isAnalyzingImages: StateFlow<Boolean> = _isAnalyzingImages.asStateFlow()

    private val _vaultStatus = MutableStateFlow(vault.getVaultSecuritySummary())
    val vaultStatus: StateFlow<VaultStatus> = _vaultStatus.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    val organizationsState: StateFlow<UiState<List<Organization>>> =
        enterpriseRepo.observeOrganizations()
            .asUiState("Failed to load organizations")
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    val pendingInvites: StateFlow<List<OrgInvite>> =
        governanceRepo.observeMyPendingInvites()
            .catch { error ->
                unwrapAndLog(error, "pendingInvites")
                emit(emptyList())
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val trustedDevices: StateFlow<List<TrustedDevice>> =
        authRepo.observeTrustedDevices()
            .catch { error ->
                unwrapAndLog(error, "trustedDevices")
                emit(emptyList())
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val activeOrg: StateFlow<Organization?> =
        combine(organizationsState, _selectedOrgId) { state, selectedId ->
            val orgs = (state as? UiState.Success)?.data.orEmpty()
            orgs.firstOrNull { it.id == selectedId } ?: orgs.firstOrNull()
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    val activeRole: StateFlow<OrgRole> =
        activeOrg.map { org -> org?.roleFor(currentUserId) ?: OrgRole.MEMBER }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), OrgRole.MEMBER)

    val workspaces: StateFlow<List<Workspace>> =
        activeOrg.flatMapLatest { org ->
            if (org == null) flowOf(emptyList())
            else enterpriseRepo.observeWorkspaces(org.id)
                .catch { error ->
                    unwrapAndLog(error, "workspaces")
                    emit(emptyList())
                }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val activeWorkspace: StateFlow<Workspace?> =
        combine(workspaces, _selectedWorkspaceId) { list, selectedId ->
            list.firstOrNull { it.id == selectedId } ?: list.firstOrNull()
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    val servers: StateFlow<List<FleetServer>> =
        activeOrg.flatMapLatest { org ->
            if (org == null) flowOf(emptyList())
            else enterpriseRepo.observeServers(org.id)
                .catch { error ->
                    unwrapAndLog(error, "servers")
                    emit(emptyList())
                }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val jobsState: StateFlow<UiState<List<MediaJob>>> =
        combine(activeOrg, activeRole) { org, role -> org to role }
            .flatMapLatest { (org, role) ->
                if (org == null) flowOf(UiState.Success(emptyList()))
                else enterpriseRepo.observeJobs(org.id, role)
                    .asUiState("Failed to observe jobs")
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    val alerts: StateFlow<List<OrgAlert>> =
        activeOrg.flatMapLatest { org ->
            if (org == null) flowOf(emptyList())
            else enterpriseRepo.observeAlerts(org.id)
                .catch { error ->
                    unwrapAndLog(error, "alerts")
                    emit(emptyList())
                }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val auditEvents: StateFlow<List<AuditEvent>> =
        combine(activeOrg, activeRole) { org, role -> org to role }
            .flatMapLatest { (org, role) ->
                if (org == null || !role.canViewAuditLog) flowOf(emptyList())
                else governanceRepo.observeAuditEvents(org.id, role)
                    .catch { error ->
                        unwrapAndLog(error, "auditEvents")
                        emit(emptyList())
                    }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val apiKeys: StateFlow<List<ScopedApiKey>> =
        combine(activeOrg, activeRole) { org, role -> org to role }
            .flatMapLatest { (org, role) ->
                if (org == null || !role.canManageApiKeys) flowOf(emptyList())
                else governanceRepo.observeApiKeys(org.id, role)
                    .catch { error ->
                        unwrapAndLog(error, "apiKeys")
                        emit(emptyList())
                    }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val webhooks: StateFlow<List<OrgWebhook>> =
        combine(activeOrg, activeRole) { org, role -> org to role }
            .flatMapLatest { (org, role) ->
                if (org == null || !role.canManageApiKeys) flowOf(emptyList())
                else governanceRepo.observeWebhooks(org.id, role)
                    .catch { error ->
                        unwrapAndLog(error, "webhooks")
                        emit(emptyList())
                    }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val invoices: StateFlow<List<OrgInvoice>> =
        combine(activeOrg, activeRole) { org, role -> org to role }
            .flatMapLatest { (org, role) ->
                if (org == null || !role.canManageBilling) flowOf(emptyList())
                else governanceRepo.observeInvoices(org.id, role)
                    .catch { error ->
                        unwrapAndLog(error, "invoices")
                        emit(emptyList())
                    }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    fun currentDeviceId(context: Context): String = authRepo.currentDeviceId(context)

    fun initializeSession(appContext: Context) {
        viewModelScope.launch {
            val profile = authRepo.ensureUserProfileAndDevice(appContext).getOrNull()
            if (profile != null) {
                _userProfile.value = profile
                if (!profile.activeOrgId.isNullOrBlank()) {
                    _selectedOrgId.value = profile.activeOrgId
                }
                if (!profile.activeWorkspaceId.isNullOrBlank()) {
                    _selectedWorkspaceId.value = profile.activeWorkspaceId
                }
            }
        }
    }

    fun selectOrganization(orgId: String) {
        _selectedOrgId.value = orgId
        _selectedWorkspaceId.value = null
        viewModelScope.launch {
            authRepo.updateActiveSelection(orgId, "")
        }
    }

    fun selectWorkspace(workspaceId: String) {
        _selectedWorkspaceId.value = workspaceId
        val orgId = activeOrg.value?.id ?: return
        viewModelScope.launch {
            authRepo.updateActiveSelection(orgId, workspaceId)
        }
    }

    fun createOrganization(name: String, tier: PlanTier) {
        runAction("Organization '$name' created") {
            enterpriseRepo.createOrganization(name, tier).onSuccess { (orgId, wsId) ->
                _selectedOrgId.value = orgId
                _selectedWorkspaceId.value = wsId
                authRepo.updateActiveSelection(orgId, wsId)
            }.map { Unit }
        }
    }

    fun createWorkspace(name: String, description: String) {
        val org = activeOrg.value ?: return
        runAction("Workspace '$name' created") {
            enterpriseRepo.createWorkspace(org, name, description).onSuccess { wsId ->
                _selectedWorkspaceId.value = wsId
            }.map { Unit }
        }
    }

    fun registerServer(name: String, serverUrl: String, tagsCsv: String, region: String) {
        val org = activeOrg.value ?: return
        val wsId = activeWorkspace.value?.id ?: "default"
        val tags = tagsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }
        runAction("Nebula server '$name' registered") {
            enterpriseRepo.registerServer(org, wsId, name, serverUrl, tags, region).onSuccess {
                vault.setSavedServerUrl(EncryptedVault.validateEnterpriseHttpsUrl(serverUrl, true))
                refreshVaultStatus()
            }.map { Unit }
        }
    }

    fun pairServerFromQrPayload(rawPayload: String) {
        val org = activeOrg.value ?: return
        val wsId = activeWorkspace.value?.id ?: "default"
        viewModelScope.launch {
            _isBusy.value = true
            try {
                // Supported QR formats:
                // 1) tanzeel://pair?url=https://...&code=ABC123&name=StudioNode&tags=gpu,4k
                // 2) https://server.example.com
                val parsed = parseQrPairingPayload(rawPayload)
                if (parsed == null) {
                    _errorMessage.value = "Invalid pairing QR code. Expected HTTPS Nebula server URL."
                    return@launch
                }
                val (url, code, nodeName, tags) = parsed
                if (code.isNotBlank()) {
                    val pairRes = nebulaApiClient.pairWithNebulaServer(
                        serverUrl = url,
                        pairingCode = code,
                        deviceName = android.os.Build.MODEL,
                        deviceModel = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"
                    ).getOrNull()
                    if (pairRes?.pairingToken != null) {
                        vault.setPairingToken(pairRes.pairingToken)
                    } else {
                        vault.setPairingToken("qr_pair_${code.take(12)}")
                    }
                }
                vault.setSavedServerUrl(url)
                refreshVaultStatus()

                enterpriseRepo.registerServer(
                    org = org,
                    workspaceId = wsId,
                    name = nodeName,
                    serverUrl = url,
                    tags = tags,
                    region = "Paired QR"
                ).onSuccess {
                    _statusMessage.value = "Paired & registered $nodeName"
                }.onFailure { e ->
                    _errorMessage.value = e.localizedMessage ?: "Pairing failed"
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun toggleServerMaintenance(server: FleetServer) {
        val org = activeOrg.value ?: return
        runAction("Updated maintenance mode for ${server.name}") {
            enterpriseRepo.toggleServerMaintenance(org, server)
        }
    }

    fun triggerFailover(server: FleetServer) {
        val org = activeOrg.value ?: return
        val currentJobs = (jobsState.value as? UiState.Success)?.data.orEmpty()
        runAction(null) {
            enterpriseRepo.markServerOfflineAndFailover(org, server, servers.value, currentJobs)
                .map { count ->
                    _statusMessage.value = "${server.name} offline — failover reassigned $count queued job(s)"
                }
        }
    }

    fun refreshServerHealth(server: FleetServer) {
        val org = activeOrg.value ?: return
        runAction("Health check refreshed for ${server.name}") {
            enterpriseRepo.refreshServerHealth(org, server)
        }
    }

    fun removeServer(server: FleetServer) {
        val org = activeOrg.value ?: return
        runAction("Removed server ${server.name}") {
            enterpriseRepo.removeServer(org, server)
        }
    }

    fun findDuplicateJob(url: String): MediaJob? {
        val normalized = url.trim().trimEnd('/')
        val currentJobs = (jobsState.value as? UiState.Success)?.data.orEmpty()
        return currentJobs.firstOrNull {
            it.url.trim().trimEnd('/').equals(normalized, ignoreCase = true)
        }
    }

    fun createJob(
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
        proxyUrl: String?,
        destinationFolder: String?,
        imageCount: Int? = null
    ) {
        val org = activeOrg.value ?: return
        val wsId = activeWorkspace.value?.id ?: "default"
        val existingJobs = (jobsState.value as? UiState.Success)?.data.orEmpty()
        val tags = requiredTagsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }
        runAction("Job queued in ${activeWorkspace.value?.name ?: "Workspace"}") {
            enterpriseRepo.createMediaJob(
                org = org,
                workspaceId = wsId,
                servers = servers.value,
                existingJobs = existingJobs,
                url = url,
                title = title,
                kind = kind,
                format = format,
                qualityPreset = qualityPreset,
                priority = priority,
                scheduleMode = scheduleMode,
                requiredTags = tags,
                extractVocals = extractVocals,
                fastMode = fastMode,
                audioKbps = audioKbps,
                trimStart = trimStart,
                trimEnd = trimEnd,
                playlistRange = playlistRange,
                speedLimitMbps = speedLimitMbps,
                proxyUrl = proxyUrl,
                destinationFolder = destinationFolder,
                imageCount = imageCount
            ).map { Unit }
        }
    }

    fun cancelJob(job: MediaJob) {
        val org = activeOrg.value ?: return
        runAction("Job cancelled") { enterpriseRepo.cancelJob(org, job) }
    }

    fun retryJob(job: MediaJob) {
        val org = activeOrg.value ?: return
        runAction("Job re-queued for retry") { enterpriseRepo.retryJob(org, job, servers.value) }
    }

    fun markJobCompleted(job: MediaJob) {
        val org = activeOrg.value ?: return
        val estimatedMb = if (job.sizeMb > 0.0) job.sizeMb else if (job.kind == JobKind.IMAGE.name) 14.2 else 128.4
        runAction("Job marked completed") {
            enterpriseRepo.advanceJobProgress(
                org = org,
                job = job,
                nextStatus = JobStatus.COMPLETED,
                progress = 100,
                speedMbps = 0.0,
                etaSeconds = 0,
                sizeMb = estimatedMb,
                timelineEntry = "Completed & stored (${"%.1f".format(estimatedMb)} MB)"
            )
        }
    }

    fun analyzePageImages(pageUrl: String) {
        viewModelScope.launch {
            _isAnalyzingImages.value = true
            _analyzedImages.value = emptyList()
            val pairedUrl = servers.value.firstOrNull { it.isHealthyForDispatch() }?.serverUrl
                ?: vault.getSavedServerUrl()
            nebulaApiClient.analyzeImagesFromPage(pageUrl, pairedUrl)
                .onSuccess { items ->
                    _analyzedImages.value = items
                    if (items.isEmpty()) {
                        _statusMessage.value = "No extractable HTTPS images found on that page."
                    }
                }
                .onFailure { e ->
                    _errorMessage.value = e.localizedMessage ?: "Failed to scan page for images"
                }
            _isAnalyzingImages.value = false
        }
    }

    fun toggleAnalyzedImageSelection(url: String) {
        _analyzedImages.value = _analyzedImages.value.map {
            if (it.url == url) it.copy(selected = !it.selected) else it
        }
    }

    fun setAllAnalyzedImagesSelected(selected: Boolean) {
        _analyzedImages.value = _analyzedImages.value.map { it.copy(selected = selected) }
    }

    fun queueSelectedImages(pageUrl: String, destinationFolder: String) {
        val selected = _analyzedImages.value.filter { it.selected }
        if (selected.isEmpty()) {
            _errorMessage.value = "Select at least one image to queue."
            return
        }
        createJob(
            url = pageUrl,
            title = "Image Batch (${selected.size} files)",
            kind = JobKind.IMAGE,
            format = "original",
            qualityPreset = "Original Resolution",
            priority = JobPriority.NORMAL,
            scheduleMode = ScheduleMode.IMMEDIATE,
            requiredTagsCsv = "",
            extractVocals = false,
            fastMode = true,
            audioKbps = 192,
            trimStart = null,
            trimEnd = null,
            playlistRange = null,
            speedLimitMbps = null,
            proxyUrl = null,
            destinationFolder = destinationFolder,
            imageCount = selected.size
        )
        _analyzedImages.value = emptyList()
    }

    fun acknowledgeAlert(alert: OrgAlert) {
        val org = activeOrg.value ?: return
        viewModelScope.launch {
            enterpriseRepo.acknowledgeAlert(org.id, alert.id)
        }
    }

    fun inviteMember(email: String, role: OrgRole) {
        val org = activeOrg.value ?: return
        runAction("Invitation sent to $email (expires in 7 days)") {
            governanceRepo.inviteMember(org, email, role).map { Unit }
        }
    }

    fun acceptInvite(invite: OrgInvite) {
        runAction("Joined ${invite.orgName}") {
            governanceRepo.acceptInvite(invite).onSuccess {
                _selectedOrgId.value = invite.orgId
            }
        }
    }

    fun updateMemberRole(targetUid: String, role: OrgRole) {
        val org = activeOrg.value ?: return
        runAction("Role updated to ${role.label}") {
            governanceRepo.updateMemberRole(org, targetUid, role)
        }
    }

    fun removeMember(targetUid: String) {
        val org = activeOrg.value ?: return
        runAction("Member access revoked") {
            governanceRepo.removeMember(org, targetUid)
        }
    }

    fun updateQuotas(jobsPerDay: Int, gbPerMonth: Double, concurrent: Int) {
        val org = activeOrg.value ?: return
        runAction("Organization quotas updated") {
            governanceRepo.updateQuotas(org, jobsPerDay, gbPerMonth, concurrent)
        }
    }

    fun switchPlan(tier: PlanTier, startTrial: Boolean) {
        val org = activeOrg.value ?: return
        runAction(if (startTrial) "14-day ${tier.displayName} trial activated" else "Switched to ${tier.displayName}") {
            governanceRepo.switchPlanOrStartTrial(org, tier, startTrial)
        }
    }

    fun redeemLegacyLicense(key: String) {
        val org = activeOrg.value ?: return
        runAction(null) {
            governanceRepo.redeemLegacyNblLicense(org, key, vault).map { mappedTier ->
                refreshVaultStatus()
                _statusMessage.value = "Legacy key validated & mapped to ${mappedTier.displayName}"
            }
        }
    }

    fun createApiKey(name: String, scopes: List<String>) {
        val org = activeOrg.value ?: return
        runAction(null) {
            governanceRepo.createApiKey(org, name, scopes).map { secret ->
                _newlyGeneratedApiKey.value = secret
                _statusMessage.value = "Scoped API key generated — copy it now."
            }
        }
    }

    fun revokeApiKey(key: ScopedApiKey) {
        val org = activeOrg.value ?: return
        runAction("API key '${key.name}' revoked") {
            governanceRepo.revokeApiKey(org, key)
        }
    }

    fun createWebhook(url: String, events: List<String>) {
        val org = activeOrg.value ?: return
        runAction("HMAC webhook subscribed") {
            governanceRepo.createWebhook(org, url, events)
        }
    }

    fun saveYoutubeCookies(cookiesText: String) {
        val org = activeOrg.value ?: return
        runAction("YouTube cookies encrypted in Keystore vault") {
            governanceRepo.saveYoutubeCookiesStatus(org, cookiesText, vault).onSuccess {
                refreshVaultStatus()
                val pairedUrl = servers.value.firstOrNull { it.isHealthyForDispatch() }?.serverUrl
                val token = vault.getPairingToken()
                if (!pairedUrl.isNullOrBlank() && !token.isNullOrBlank()) {
                    nebulaApiClient.pushCookiesToServer(pairedUrl, token, cookiesText)
                }
            }
        }
    }

    fun revokeDevice(device: TrustedDevice) {
        runAction("Device '${device.deviceName}' revoked") {
            authRepo.revokeDevice(device.id)
        }
    }

    fun configureAppLockPin(pin: String, biometricEnabled: Boolean) {
        try {
            vault.setPin(pin)
            vault.setBiometricEnabled(biometricEnabled)
            vault.setAppLockEnabled(true)
            refreshVaultStatus()
            viewModelScope.launch { authRepo.setTwoFactorEnabled(true) }
            _statusMessage.value = "App lock enabled and PIN hashed in Keystore"
        } catch (e: Exception) {
            _errorMessage.value = e.localizedMessage ?: "Invalid PIN"
        }
    }

    fun disableAppLock() {
        vault.clearPin()
        refreshVaultStatus()
        viewModelScope.launch { authRepo.setTwoFactorEnabled(false) }
        _statusMessage.value = "App lock disabled"
    }

    fun buildUsageReportCsv(): String? {
        val org = activeOrg.value ?: return null
        val jobs = (jobsState.value as? UiState.Success)?.data.orEmpty()
        return governanceRepo.buildUsageCsv(org, jobs)
    }

    fun buildAuditLogCsv(): String = governanceRepo.buildAuditCsv(auditEvents.value)

    fun clearBannerMessages() {
        _statusMessage.value = null
        _errorMessage.value = null
    }

    fun dismissGeneratedApiKey() {
        _newlyGeneratedApiKey.value = null
    }

    private fun refreshVaultStatus() {
        _vaultStatus.value = vault.getVaultSecuritySummary()
    }

    private fun runAction(successMessage: String?, block: suspend () -> Result<Unit>) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                block()
                    .onSuccess { if (successMessage != null) _statusMessage.value = successMessage }
                    .onFailure { e -> _errorMessage.value = e.localizedMessage ?: "Operation failed" }
            } finally {
                _isBusy.value = false
            }
        }
    }

    private fun <T> Flow<T>.asUiState(fallbackMsg: String): Flow<UiState<T>> =
        this.map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val root = unwrapAndLog(error, fallbackMsg)
                emit(UiState.Error(root.message ?: fallbackMsg))
            }

    private fun unwrapAndLog(error: Throwable, tagContext: String): Throwable {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val rootError = firestoreError ?: error
        Log.w(TAG, "Stream error ($tagContext)", rootError)
        return rootError
    }

    private data class ParsedQrPairing(
        val url: String,
        val code: String,
        val name: String,
        val tags: List<String>
    )

    private fun parseQrPairingPayload(raw: String): ParsedQrPairing? {
        val trimmed = raw.trim()
        return try {
            if (trimmed.startsWith("tanzeel://", ignoreCase = true)) {
                val uri = android.net.Uri.parse(trimmed)
                val serverUrl = uri.getQueryParameter("url").orEmpty()
                val safeUrl = EncryptedVault.validateEnterpriseHttpsUrl(serverUrl, allowPrivateLanServer = true)
                    ?: return null
                val code = uri.getQueryParameter("code").orEmpty()
                val name = uri.getQueryParameter("name")?.takeIf { it.isNotBlank() } ?: "Paired Nebula Node"
                val tags = uri.getQueryParameter("tags")?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() }
                    ?: listOf("paired")
                ParsedQrPairing(safeUrl, code, name, tags)
            } else {
                val safeUrl = EncryptedVault.validateEnterpriseHttpsUrl(trimmed, allowPrivateLanServer = true)
                    ?: return null
                ParsedQrPairing(safeUrl, "", "Nebula Server", listOf("tls"))
            }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val TAG = "EnterpriseVM"
        private const val STOP_TIMEOUT_MS = 5000L
    }
}
