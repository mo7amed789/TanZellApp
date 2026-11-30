package com.example

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.data.network.NebulaApiClient
import com.example.data.repository.AuthRepository
import com.example.data.repository.EnterpriseRepository
import com.example.data.repository.GovernanceRepository
import com.example.data.repository.authStateFlow
import com.example.data.repository.signOutUser
import com.example.data.security.EncryptedVault
import com.example.ui.components.AlertsCenterSheet
import com.example.ui.components.CreateOrganizationDialog
import com.example.ui.components.OrgWorkspaceSwitcherSheet
import com.example.ui.components.QrPairingDialog
import com.example.ui.screens.AppLockScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.FleetScreen
import com.example.ui.screens.GovernanceScreen
import com.example.ui.screens.ImageScannerSheet
import com.example.ui.screens.JobsScreen
import com.example.ui.screens.NewDownloadSheet
import com.example.ui.screens.OverviewScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.TanzeelTheme
import com.example.ui.viewmodel.EnterpriseViewModel
import com.example.ui.viewmodel.UiState
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

private enum class EnterpriseTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    OVERVIEW("Overview", Icons.Filled.Dashboard, Icons.Outlined.Dashboard),
    JOBS("Jobs", Icons.Filled.CloudDownload, Icons.Outlined.CloudDownload),
    FLEET("Fleet", Icons.Filled.Dns, Icons.Outlined.Dns),
    GOVERNANCE("Govern", Icons.Filled.AdminPanelSettings, Icons.Outlined.AdminPanelSettings),
    SETTINGS("Settings", Icons.Filled.Settings, Icons.Outlined.Settings)
}

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (FirebaseApp.getApps(this).isEmpty()) {
            FirebaseApp.initializeApp(this)
        }
        enableEdgeToEdge()
        setContent {
            TanzeelTheme {
                TanzeelEnterpriseRoot()
            }
        }
    }
}

@Composable
private fun TanzeelEnterpriseRoot() {
    val auth = Firebase.auth
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser

    if (user == null) {
        AuthScreen(onAuthSuccess = {})
    } else {
        key(user.uid) {
            AuthenticatedEnterpriseApp(currentUserId = user.uid)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthenticatedEnterpriseApp(currentUserId: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: EnterpriseViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val dbId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(dbId)
                val nebulaClient = NebulaApiClient()
                val authRepo = AuthRepository(db)
                val enterpriseRepo = EnterpriseRepository(db, nebulaClient)
                val governanceRepo = GovernanceRepository(db, enterpriseRepo)
                val vault = EncryptedVault(app)
                EnterpriseViewModel(
                    currentUserId = currentUserId,
                    authRepo = authRepo,
                    enterpriseRepo = enterpriseRepo,
                    governanceRepo = governanceRepo,
                    nebulaApiClient = nebulaClient,
                    vault = vault
                )
            }
        }
    )

    LaunchedEffect(currentUserId) {
        viewModel.initializeSession(context.applicationContext)
    }

    var unlocked by rememberSaveable(currentUserId) {
        mutableStateOf(!viewModel.vault.isAppLockEnabled())
    }
    if (!unlocked && viewModel.vault.isAppLockEnabled()) {
        AppLockScreen(
            vault = viewModel.vault,
            onUnlocked = { unlocked = true }
        )
        return
    }

    val organizationsState by viewModel.organizationsState.collectAsStateWithLifecycle()
    val activeOrg by viewModel.activeOrg.collectAsStateWithLifecycle()
    val activeRole by viewModel.activeRole.collectAsStateWithLifecycle()
    val workspaces by viewModel.workspaces.collectAsStateWithLifecycle()
    val activeWorkspace by viewModel.activeWorkspace.collectAsStateWithLifecycle()
    val servers by viewModel.servers.collectAsStateWithLifecycle()
    val jobsState by viewModel.jobsState.collectAsStateWithLifecycle()
    val alerts by viewModel.alerts.collectAsStateWithLifecycle()
    val pendingInvites by viewModel.pendingInvites.collectAsStateWithLifecycle()
    val trustedDevices by viewModel.trustedDevices.collectAsStateWithLifecycle()
    val auditEvents by viewModel.auditEvents.collectAsStateWithLifecycle()
    val apiKeys by viewModel.apiKeys.collectAsStateWithLifecycle()
    val webhooks by viewModel.webhooks.collectAsStateWithLifecycle()
    val invoices by viewModel.invoices.collectAsStateWithLifecycle()
    val vaultStatus by viewModel.vaultStatus.collectAsStateWithLifecycle()
    val analyzedImages by viewModel.analyzedImages.collectAsStateWithLifecycle()
    val isAnalyzingImages by viewModel.isAnalyzingImages.collectAsStateWithLifecycle()
    val newlyGeneratedApiKey by viewModel.newlyGeneratedApiKey.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(EnterpriseTab.OVERVIEW) }
    var showOrgSwitcher by remember { mutableStateOf(false) }
    var showCreateOrgDialog by remember { mutableStateOf(false) }
    var showAlertsSheet by remember { mutableStateOf(false) }
    var showNewDownloadSheet by remember { mutableStateOf(false) }
    var showImageScannerSheet by remember { mutableStateOf(false) }
    var showQrScannerDialog by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(statusMessage, errorMessage) {
        val msg = errorMessage ?: statusMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBannerMessages()
        }
    }

    if (currentTab != EnterpriseTab.OVERVIEW) {
        BackHandler { currentTab = EnterpriseTab.OVERVIEW }
    }

    val organizations = (organizationsState as? UiState.Success)?.data.orEmpty()
    val jobs = (jobsState as? UiState.Success)?.data.orEmpty()
    val unreadAlertsCount = alerts.count { !it.acknowledged }
    val currentDeviceId = remember(context, viewModel) { viewModel.currentDeviceId(context) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    title = {
                        Surface(
                            onClick = { showOrgSwitcher = true },
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.testTag("org_switcher_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    Icons.Default.Business,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column {
                                    Text(
                                        text = activeOrg?.name ?: "Tanzeel Enterprise",
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (activeWorkspace != null) {
                                        Text(
                                            text = activeWorkspace!!.name,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1
                                        )
                                    }
                                }
                                Icon(Icons.Default.ExpandMore, contentDescription = "Switch organization or workspace")
                            }
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { showAlertsSheet = true },
                            modifier = Modifier.testTag("alerts_bell_button")
                        ) {
                            BadgedBox(
                                badge = {
                                    if (unreadAlertsCount > 0) {
                                        Badge { Text(unreadAlertsCount.toString()) }
                                    }
                                }
                            ) {
                                Icon(Icons.Default.Notifications, contentDescription = "Alerts center")
                            }
                        }
                    }
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar {
                        EnterpriseTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label, maxLines = 1) },
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(modifier = Modifier.fillMaxHeight()) {
                        Spacer(Modifier.size(8.dp))
                        EnterpriseTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("rail_${tab.name.lowercase()}")
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    if (isBusy) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }

                    when {
                        organizationsState is UiState.Loading -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        }
                        organizationsState is UiState.Error -> {
                            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    text = (organizationsState as UiState.Error).message,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                        else -> {
                            when (currentTab) {
                                EnterpriseTab.OVERVIEW -> OverviewScreen(
                                    activeOrg = activeOrg,
                                    activeWorkspace = activeWorkspace,
                                    activeRole = activeRole,
                                    servers = servers,
                                    jobs = jobs,
                                    alerts = alerts,
                                    pendingInvites = pendingInvites,
                                    onAcceptInvite = viewModel::acceptInvite,
                                    onCreateOrg = { showCreateOrgDialog = true },
                                    onQuickNewJob = {
                                        currentTab = EnterpriseTab.JOBS
                                        showNewDownloadSheet = true
                                    },
                                    onQuickPairServer = {
                                        currentTab = EnterpriseTab.FLEET
                                        showQrScannerDialog = true
                                    },
                                    onAcknowledgeAlert = viewModel::acknowledgeAlert,
                                    onBuildCsv = viewModel::buildUsageReportCsv
                                )
                                EnterpriseTab.JOBS -> JobsScreen(
                                    currentUserId = currentUserId,
                                    activeOrg = activeOrg,
                                    activeRole = activeRole,
                                    jobs = jobs,
                                    onOpenNewDownload = { showNewDownloadSheet = true },
                                    onOpenImageScanner = { showImageScannerSheet = true },
                                    onCancelJob = viewModel::cancelJob,
                                    onRetryJob = viewModel::retryJob,
                                    onMarkCompleted = viewModel::markJobCompleted
                                )
                                EnterpriseTab.FLEET -> FleetScreen(
                                    activeOrg = activeOrg,
                                    activeWorkspace = activeWorkspace,
                                    activeRole = activeRole,
                                    servers = servers,
                                    onRegisterServer = viewModel::registerServer,
                                    onOpenQrScanner = { showQrScannerDialog = true },
                                    onToggleMaintenance = viewModel::toggleServerMaintenance,
                                    onTriggerFailover = viewModel::triggerFailover,
                                    onRefreshHealth = viewModel::refreshServerHealth,
                                    onRemoveServer = viewModel::removeServer
                                )
                                EnterpriseTab.GOVERNANCE -> GovernanceScreen(
                                    currentUserId = currentUserId,
                                    activeOrg = activeOrg,
                                    activeRole = activeRole,
                                    auditEvents = auditEvents,
                                    apiKeys = apiKeys,
                                    webhooks = webhooks,
                                    invoices = invoices,
                                    newlyGeneratedApiKey = newlyGeneratedApiKey,
                                    onDismissApiKey = viewModel::dismissGeneratedApiKey,
                                    onInviteMember = viewModel::inviteMember,
                                    onUpdateMemberRole = viewModel::updateMemberRole,
                                    onRemoveMember = viewModel::removeMember,
                                    onSwitchPlan = viewModel::switchPlan,
                                    onRedeemLicense = viewModel::redeemLegacyLicense,
                                    onCreateApiKey = viewModel::createApiKey,
                                    onRevokeApiKey = viewModel::revokeApiKey,
                                    onCreateWebhook = viewModel::createWebhook,
                                    onBuildAuditCsv = viewModel::buildAuditLogCsv
                                )
                                EnterpriseTab.SETTINGS -> SettingsScreen(
                                    currentDeviceId = currentDeviceId,
                                    activeOrg = activeOrg,
                                    activeRole = activeRole,
                                    vaultStatus = vaultStatus,
                                    devices = trustedDevices,
                                    onEnableAppLock = viewModel::configureAppLockPin,
                                    onDisableAppLock = viewModel::disableAppLock,
                                    onRevokeDevice = viewModel::revokeDevice,
                                    onSaveYoutubeCookies = viewModel::saveYoutubeCookies,
                                    onUpdateQuotas = viewModel::updateQuotas,
                                    onSignOut = {
                                        signOutUser(credentialManager, scope)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showOrgSwitcher) {
        OrgWorkspaceSwitcherSheet(
            organizations = organizations,
            activeOrg = activeOrg,
            workspaces = workspaces,
            activeWorkspace = activeWorkspace,
            activeRole = activeRole,
            onSelectOrg = viewModel::selectOrganization,
            onSelectWorkspace = viewModel::selectWorkspace,
            onCreateOrg = viewModel::createOrganization,
            onCreateWorkspace = viewModel::createWorkspace,
            onDismiss = { showOrgSwitcher = false }
        )
    }

    if (showCreateOrgDialog) {
        CreateOrganizationDialog(
            onConfirm = { name, tier ->
                viewModel.createOrganization(name, tier)
                showCreateOrgDialog = false
            },
            onDismiss = { showCreateOrgDialog = false }
        )
    }

    if (showAlertsSheet) {
        AlertsCenterSheet(
            alerts = alerts,
            onAcknowledge = viewModel::acknowledgeAlert,
            onDismiss = { showAlertsSheet = false }
        )
    }

    if (showNewDownloadSheet) {
        NewDownloadSheet(
            onFindDuplicate = viewModel::findDuplicateJob,
            onRetryDuplicate = viewModel::retryJob,
            onSubmitJob = { url, title, kind, format, preset, priority, schedule, tags, vocals, fast, kbps, tStart, tEnd, pRange, limit, proxy ->
                viewModel.createJob(
                    url = url,
                    title = title,
                    kind = kind,
                    format = format,
                    qualityPreset = preset,
                    priority = priority,
                    scheduleMode = schedule,
                    requiredTagsCsv = tags,
                    extractVocals = vocals,
                    fastMode = fast,
                    audioKbps = kbps,
                    trimStart = tStart,
                    trimEnd = tEnd,
                    playlistRange = pRange,
                    speedLimitMbps = limit,
                    proxyUrl = proxy,
                    destinationFolder = null
                )
            },
            onDismiss = { showNewDownloadSheet = false }
        )
    }

    if (showImageScannerSheet) {
        ImageScannerSheet(
            analyzedImages = analyzedImages,
            isAnalyzing = isAnalyzingImages,
            onAnalyzePage = viewModel::analyzePageImages,
            onToggleSelect = viewModel::toggleAnalyzedImageSelection,
            onSelectAll = viewModel::setAllAnalyzedImagesSelected,
            onQueueImages = viewModel::queueSelectedImages,
            onDismiss = { showImageScannerSheet = false }
        )
    }

    if (showQrScannerDialog) {
        QrPairingDialog(
            onQrScanned = { raw ->
                viewModel.pairServerFromQrPayload(raw)
                showQrScannerDialog = false
            },
            onDismiss = { showQrScannerDialog = false }
        )
    }
}
