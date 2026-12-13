package com.ffocalors.sharedledger.ui.navigation

import android.content.ClipData
import android.content.ClipboardManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.navArgument
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavBackStackEntry
import com.ffocalors.sharedledger.ui.theme.rememberSharedLedgerHaptics
import com.ffocalors.sharedledger.data.auth.AuthRepositoryFactory
import com.ffocalors.sharedledger.data.auth.AuthState
import com.ffocalors.sharedledger.ui.activity.ActivityViewModel
import com.ffocalors.sharedledger.ui.expense.ExpenseFormMode
import com.ffocalors.sharedledger.ui.expense.ExpenseFormParticipant
import com.ffocalors.sharedledger.ui.expense.ExpenseViewModel
import com.ffocalors.sharedledger.ui.expense.toFormDraft
import com.ffocalors.sharedledger.ui.expense.toUiState
import com.ffocalors.sharedledger.data.activity.ActivityType
import com.ffocalors.sharedledger.data.financial.FinancialRecordRepository
import com.ffocalors.sharedledger.data.financial.FinancialRecordRepositoryFactory
import com.ffocalors.sharedledger.data.financial.FinancialWriteResult
import com.ffocalors.sharedledger.data.financial.FinalSettlementSuggestion
import com.ffocalors.sharedledger.data.financial.FinalSettlementMode
import com.ffocalors.sharedledger.data.financial.PrepaymentInput
import com.ffocalors.sharedledger.ui.components.ActivityKind
import com.ffocalors.sharedledger.ui.components.SharedLedgerButton
import com.ffocalors.sharedledger.ui.components.SharedLedgerButtonTone
import com.ffocalors.sharedledger.ui.screens.CreateActivityScreen
import com.ffocalors.sharedledger.ui.screens.CreateSubActivityScreen
import com.ffocalors.sharedledger.ui.screens.AuthScreen
import com.ffocalors.sharedledger.ui.screens.ActivityManagementScreen
import com.ffocalors.sharedledger.ui.screens.ExpenseDetailScreen
import com.ffocalors.sharedledger.ui.screens.JoinActivityScreen
import com.ffocalors.sharedledger.ui.screens.JoinActivityStatus
import com.ffocalors.sharedledger.ui.screens.JoinActivityUiState
import com.ffocalors.sharedledger.ui.screens.TransferDetailScreen
import com.ffocalors.sharedledger.ui.screens.TransferDetailUiState
import com.ffocalors.sharedledger.ui.screens.FinalSettlementScreen
import com.ffocalors.sharedledger.ui.screens.FinalSettlementRequest
import com.ffocalors.sharedledger.ui.screens.isValid
import com.ffocalors.sharedledger.ui.screens.matchesSettlementScope
import com.ffocalors.sharedledger.ui.screens.FundRecordsScreen
import com.ffocalors.sharedledger.ui.screens.HomeScreen
import com.ffocalors.sharedledger.ui.screens.LargeActivityScreen
import com.ffocalors.sharedledger.ui.screens.LedgerUnitScreen
import com.ffocalors.sharedledger.ui.screens.NewExpenseScreen
import com.ffocalors.sharedledger.ui.screens.participantsForLedgerUnit
import com.ffocalors.sharedledger.ui.screens.NormalActivityScreen
import com.ffocalors.sharedledger.ui.screens.PersonalInfoScreen
import com.ffocalors.sharedledger.ui.screens.TransferMode
import com.ffocalors.sharedledger.ui.screens.TransferScreen
import com.ffocalors.sharedledger.ui.screens.PrepaymentMode
import com.ffocalors.sharedledger.ui.screens.PrepaymentScreen
import com.ffocalors.sharedledger.ui.screens.FinalSettlementSuggestionUi
import com.ffocalors.sharedledger.data.transfer.SettlementDirection
import com.ffocalors.sharedledger.ui.transfer.TransferViewModel
import com.ffocalors.sharedledger.ui.attachment.AttachmentClientItem
import com.ffocalors.sharedledger.ui.attachment.AttachmentUiState
import com.ffocalors.sharedledger.ui.attachment.AttachmentViewModel
import com.ffocalors.sharedledger.ui.attachment.AttachmentImagePreviewDialog
import com.ffocalors.sharedledger.ui.attachment.AttachmentInputSourceDialog
import com.ffocalors.sharedledger.ui.attachment.rememberAttachmentInputController
import com.ffocalors.sharedledger.ui.attachment.MAX_CLIENT_ATTACHMENTS
import com.ffocalors.sharedledger.ui.attachment.toExpenseDetailUiState
import com.ffocalors.sharedledger.ui.attachment.toLedgerUnitUiState
import com.ffocalors.sharedledger.ui.attachment.toNewExpenseUiState
import com.ffocalors.sharedledger.ui.financial.FinancialReadViewModel
import com.ffocalors.sharedledger.ui.realtime.ActivityRealtimeViewModel
import com.ffocalors.sharedledger.ui.auth.PasswordChangeUiState
import com.ffocalors.sharedledger.ui.cache.DiskQuerySnapshotStore
import com.ffocalors.sharedledger.ui.cache.QueryCacheKey
import com.ffocalors.sharedledger.ui.cache.QueryCacheState
import com.ffocalors.sharedledger.ui.cache.QuerySnapshotStore
import com.ffocalors.sharedledger.ui.cache.SessionQueryCache
import com.ffocalors.sharedledger.data.exchange.ExchangeRateRepositoryFactory
import com.ffocalors.sharedledger.ui.profile.PersonalOverview
import com.ffocalors.sharedledger.data.realtime.ActivityRealtimeDomain
import com.ffocalors.sharedledger.ui.theme.SharedLedgerMotion
import com.ffocalors.sharedledger.ui.theme.SharedLedgerSpacing
import com.ffocalors.sharedledger.ui.theme.SharedLedgerTextStyles
import java.time.Instant
import kotlinx.coroutines.launch

/**
 * 进入详情类页面的转场：200ms 内 fade + 轻微横向位移（约 1/8 屏宽）。
 * 仅作用于有层级关系的详情路由；route、参数与回调语义不变。
 */
private val DetailEnterTransition = fadeIn(
    animationSpec = tween(
        durationMillis = SharedLedgerMotion.Durations.Content,
        easing = SharedLedgerMotion.Easing.Position,
    ),
) + slideInHorizontally(
    animationSpec = tween(
        durationMillis = SharedLedgerMotion.Durations.Content,
        easing = SharedLedgerMotion.Easing.Position,
    ),
    initialOffsetX = { it / 8 },
)

private val DetailExitTransition = fadeOut(
    animationSpec = tween(
        durationMillis = SharedLedgerMotion.Durations.Content,
        easing = SharedLedgerMotion.Easing.Position,
    ),
)

private val DetailPopEnterTransition = fadeIn(
    animationSpec = tween(
        durationMillis = SharedLedgerMotion.Durations.Content,
        easing = SharedLedgerMotion.Easing.Position,
    ),
)

private val DetailPopExitTransition = fadeOut(
    animationSpec = tween(
        durationMillis = SharedLedgerMotion.Durations.Content,
        easing = SharedLedgerMotion.Easing.Position,
    ),
) + slideOutHorizontally(
    animationSpec = tween(
        durationMillis = SharedLedgerMotion.Durations.Content,
        easing = SharedLedgerMotion.Easing.Position,
    ),
    targetOffsetX = { it / 8 },
)

@Composable
fun SharedLedgerApp(
    modifier: Modifier = Modifier,
    pendingAuthDeepLink: String? = null,
    onAuthDeepLinkConsumed: () -> Unit = {},
) {
    val appContext = LocalContext.current.applicationContext
    val querySnapshotStore = remember(appContext) { DiskQuerySnapshotStore(appContext) }
    val authRepository = remember(appContext, querySnapshotStore) {
        AuthRepositoryFactory.create(
            context = appContext,
            onClearUserCaches = querySnapshotStore::clearUser,
        )
    }
    val authViewModel: com.ffocalors.sharedledger.ui.auth.AuthViewModel = viewModel(
        factory = com.ffocalors.sharedledger.ui.auth.AuthViewModel.Factory(authRepository),
    )
    val authUiState by authViewModel.uiState.collectAsState()

    androidx.compose.runtime.LaunchedEffect(pendingAuthDeepLink) {
        pendingAuthDeepLink?.takeIf(String::isNotBlank)?.let { deepLink ->
            authViewModel.handlePasswordRecoveryLink(deepLink)
            onAuthDeepLinkConsumed()
        }
    }

    if (authUiState.isPasswordRecovery) {
        AuthScreen(
            modifier = modifier,
            errorMessage = authUiState.message,
            isLoading = authUiState.isSubmitting,
            isPasswordRecovery = true,
            onSetNewPassword = authViewModel::updatePassword,
        )
    } else {
        when (val authState = authUiState.authState) {
            AuthState.Loading -> AuthLoadingScreen(modifier)
            is AuthState.Authenticated -> key(authState.user.id) {
                AuthenticatedNavHost(
                    modifier = modifier,
                    currentUserId = authState.user.id,
                    currentUserDisplayName = authState.user.displayName,
                    currentUserEmail = authState.user.email,
                    currentUserAvatarStyle = authState.user.avatarStyle,
                    querySnapshotStore = querySnapshotStore,
                    onSelectAvatarStyle = { styleId -> authRepository.updateAvatarStyle(styleId) },
                    onSignOut = authViewModel::signOut,
                    passwordChangeState = authUiState.passwordChange,
                    onChangePassword = authViewModel::changeAccountPassword,
                    onClearPasswordChangeState = authViewModel::clearPasswordChangeState,
                )
            }
            AuthState.Unauthenticated, is AuthState.Error -> AuthScreen(
                modifier = modifier,
                errorMessage = authUiState.message,
                isLoading = authUiState.isSubmitting,
                onLogin = authViewModel::signIn,
                onRegister = authViewModel::signUp,
                onForgotPassword = authViewModel::requestPasswordReset,
            )
        }
    }
}

@Composable
private fun AuthLoadingScreen(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
    ) {
        CircularProgressIndicator()
        Text(
            text = "正在恢复登录状态…",
            modifier = Modifier.padding(top = SharedLedgerSpacing.Medium),
            style = SharedLedgerTextStyles.BodySecondary,
        )
    }
}

@Composable
private fun RegisterBrowseRefresh(
    backStackEntry: NavBackStackEntry,
    callbacks: MutableMap<String, () -> Unit>,
    onRefresh: () -> Unit,
) {
    val latestRefresh by rememberUpdatedState(onRefresh)
    DisposableEffect(backStackEntry, callbacks) {
        callbacks[backStackEntry.id] = { latestRefresh() }
        onDispose { callbacks.remove(backStackEntry.id) }
    }
}

@Composable
private fun rememberNetworkAvailable(context: android.content.Context): Boolean {
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    fun isValidated(): Boolean = connectivity?.activeNetwork?.let { network ->
        connectivity.getNetworkCapabilities(network)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    } ?: false
    var available by remember(connectivity) { mutableStateOf(isValidated()) }
    DisposableEffect(connectivity) {
        if (connectivity == null) return@DisposableEffect onDispose { }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { available = isValidated() }
            override fun onLost(network: Network) {
                available = isValidated()
            }
        }
        connectivity.registerDefaultNetworkCallback(callback)
        onDispose { connectivity.unregisterNetworkCallback(callback) }
    }
    return available
}

@Composable
private fun AuthenticatedNavHost(
    modifier: Modifier = Modifier,
    currentUserId: String,
    currentUserDisplayName: String,
    currentUserEmail: String,
    currentUserAvatarStyle: String?,
    querySnapshotStore: QuerySnapshotStore,
    onSelectAvatarStyle: suspend (String) -> com.ffocalors.sharedledger.data.auth.AuthResult,
    onSignOut: () -> Unit,
    passwordChangeState: PasswordChangeUiState,
    onChangePassword: (String, String) -> Unit,
    onClearPasswordChangeState: () -> Unit,
) {
    val navController = rememberNavController()
    val haptics = rememberSharedLedgerHaptics()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val sessionQueryCache = remember(currentUserId) {
        SessionQueryCache(ttlMillis = SessionQueryCache.APP_QUERY_TTL_MILLIS)
    }
    val exchangeRateRepository = remember(currentUserId) { ExchangeRateRepositoryFactory.create(context) }
    val networkAvailable = rememberNetworkAvailable(context)
    val foregroundTracker = remember(currentUserId) { ForegroundRefreshTracker() }
    val browseRefreshCallbacks = remember(currentUserId) { mutableMapOf<String, () -> Unit>() }
    val attachmentDraftStore = remember(context) {
        com.ffocalors.sharedledger.ui.attachment.DiskAttachmentDraftStore(context)
    }
    DisposableEffect(sessionQueryCache) {
        onDispose { sessionQueryCache.clear() }
    }
    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    val latestCurrentBackStackEntry by rememberUpdatedState(currentBackStackEntry)
    val realtimeViewModel: ActivityRealtimeViewModel = viewModel(
        key = "realtime-$currentUserId",
    )
    val realtimeState by realtimeViewModel.uiState.collectAsState()
    val currentActivityId = currentBackStackEntry?.arguments?.getString("activityId")
    androidx.compose.runtime.LaunchedEffect(currentActivityId) {
        realtimeViewModel.observeActivity(currentActivityId)
    }
    val activityViewModel: ActivityViewModel = viewModel(
        key = "activity-$currentUserId",
        factory = ActivityViewModel.Factory(
            currentUserId = currentUserId,
            queryCache = sessionQueryCache,
            exchangeRateRepository = exchangeRateRepository,
            snapshotStore = querySnapshotStore,
        ),
    )
    val financialRepository = remember(currentUserId) {
        FinancialRecordRepositoryFactory.create(context = context, currentUserId = currentUserId)
    }
    val financialReadViewModel: FinancialReadViewModel = viewModel(
        key = "financial-$currentUserId",
        factory = FinancialReadViewModel.Factory(
            repository = financialRepository,
            queryCache = sessionQueryCache,
        ),
    )
    val expenseViewModel: ExpenseViewModel = viewModel(
        key = "expense-$currentUserId",
        factory = ExpenseViewModel.Factory(
            currentUserId = currentUserId,
            queryCache = sessionQueryCache,
            snapshotStore = querySnapshotStore,
        ),
    )
    val homeState by activityViewModel.home.collectAsState()
    val personalOverviewState by activityViewModel.personalOverview.collectAsState()
    val supportedCurrencies by activityViewModel.supportedCurrencies.collectAsState()
    val exchangeRates by activityViewModel.exchangeRates.collectAsState()
    val viewModelJoinState by activityViewModel.join.collectAsState()
    var joinInviteCode by rememberSaveable { mutableStateOf("") }
    var selectedJoinParticipantId by rememberSaveable { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(currentUserId) {
        activityViewModel.refreshExchangeRates(force = false)
    }
    DisposableEffect(lifecycleOwner, currentUserId) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> foregroundTracker.onBackgrounded()
                Lifecycle.Event.ON_RESUME -> {
                    val activeEntry = latestCurrentBackStackEntry ?: navController.currentBackStackEntry
                    val onForm = isFormRoute(activeEntry?.destination?.route)
                    val action = foregroundTracker.onResumed(isCurrentRouteForm = onForm)
                    if (action.isReturnFromBackground) {
                        realtimeViewModel.onForeground(forceRefreshDomains = action.shouldForceRealtimeDomains)
                        if (action.shouldRefreshExchangeRates) {
                            activityViewModel.refreshExchangeRates(force = false)
                        }
                        if (action.shouldRefreshBrowse) {
                            activeEntry?.id?.let { entryId ->
                                browseRefreshCallbacks[entryId]?.invoke()
                            }
                        }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            realtimeViewModel.stop()
        }
    }
    fun requireParticipantBinding(activityId: String, action: () -> Unit) {
        val detail = activityViewModel.detail(activityId).value.detail
        if (canPerformFinancialAction(detail, currentUserId)) {
            action()
        } else {
            navController.navigate(SharedLedgerRoutes.activityManagement(activityId)) {
                launchSingleTop = true
            }
        }
    }
    fun invalidateActivityData(activityId: String) {
        activityViewModel.invalidateActivity(activityId)
        expenseViewModel.invalidateActivity(activityId)
    }
    // The Agent entry is overlaid once, above every destination (NavHost body indentation unchanged to keep the diff small).
    androidx.compose.foundation.layout.Box(modifier = modifier) {
    NavHost(
        navController = navController,
        startDestination = SharedLedgerRoutes.HOME,
        modifier = Modifier.fillMaxSize(),
        enterTransition = {
            slideInHorizontally(
                animationSpec = tween(
                    durationMillis = com.ffocalors.sharedledger.ui.theme.SharedLedgerMotion.Durations.Content,
                    easing = com.ffocalors.sharedledger.ui.theme.SharedLedgerMotion.Easing.Standard,
                ),
            ) { fullWidth -> (fullWidth * 0.22f).toInt() } + fadeIn(
                animationSpec = tween(
                    durationMillis = com.ffocalors.sharedledger.ui.theme.SharedLedgerMotion.Durations.Content,
                    easing = com.ffocalors.sharedledger.ui.theme.SharedLedgerMotion.Easing.Standard,
                ),
            )
        },
        exitTransition = {
            slideOutHorizontally(
                animationSpec = tween(
                    durationMillis = com.ffocalors.sharedledger.ui.theme.SharedLedgerMotion.Durations.Content,
                    easing = com.ffocalors.sharedledger.ui.theme.SharedLedgerMotion.Easing.Standard,
                ),
            ) { fullWidth -> (-fullWidth * 0.12f).toInt() } + fadeOut(
                animationSpec = tween(
                    durationMillis = com.ffocalors.sharedledger.ui.theme.SharedLedgerMotion.Durations.Content,
                    easing = com.ffocalors.sharedledger.ui.theme.SharedLedgerMotion.Easing.Standard,
                ),
            )
        },
        popEnterTransition = {
            slideInHorizontally(
                animationSpec = tween(
                    durationMillis = com.ffocalors.sharedledger.ui.theme.SharedLedgerMotion.Durations.Content,
                    easing = com.ffocalors.sharedledger.ui.theme.SharedLedgerMotion.Easing.Standard,
                ),
            ) { fullWidth -> (-fullWidth * 0.12f).toInt() } + fadeIn(
                animationSpec = tween(
                    durationMillis = com.ffocalors.sharedledger.ui.theme.SharedLedgerMotion.Durations.Content,
                    easing = com.ffocalors.sharedledger.ui.theme.SharedLedgerMotion.Easing.Standard,
                ),
            )
        },
        popExitTransition = {
            slideOutHorizontally(
                animationSpec = tween(
                    durationMillis = com.ffocalors.sharedledger.ui.theme.SharedLedgerMotion.Durations.Content,
                    easing = com.ffocalors.sharedledger.ui.theme.SharedLedgerMotion.Easing.Standard,
                ),
            ) { fullWidth -> (fullWidth * 0.22f).toInt() } + fadeOut(
                animationSpec = tween(
                    durationMillis = com.ffocalors.sharedledger.ui.theme.SharedLedgerMotion.Durations.Content,
                    easing = com.ffocalors.sharedledger.ui.theme.SharedLedgerMotion.Easing.Standard,
                ),
            )
        },
    ) {
        composable(SharedLedgerRoutes.HOME) { backStackEntry ->
            val isActiveEntry = currentBackStackEntry?.id == backStackEntry.id
            androidx.compose.runtime.LaunchedEffect(currentUserId, isActiveEntry) {
                if (isActiveEntry) {
                    activityViewModel.resetJoin()
                    activityViewModel.loadHome()
                }
            }
            RegisterBrowseRefresh(backStackEntry, browseRefreshCallbacks) {
                activityViewModel.refreshHome()
            }
            HomeScreen(
                activities = homeState.activities,
                isLoading = homeState.isLoading,
                isRefreshing = homeState.isRefreshing,
                errorMessage = homeState.errorMessage,
                onRetry = { activityViewModel.refreshHome() },
                onRefresh = { activityViewModel.refreshHome() },
                onActivityClick = { activity ->
                    val destination = when (activity.kind) {
                        ActivityKind.Large -> SharedLedgerRoutes.largeActivity(activity.activityId)
                        ActivityKind.Standard -> SharedLedgerRoutes.normalActivity(activity.activityId)
                    }
                    navController.navigate(destination)
                },
                onCreateActivity = { navController.navigate(SharedLedgerRoutes.CREATE_ACTIVITY) },
                onJoinActivity = { navController.navigate(SharedLedgerRoutes.JOIN_ACTIVITY) },
                userDisplayName = currentUserDisplayName,
                userAvatarStyle = currentUserAvatarStyle,
                userId = currentUserId,
                onProfileClick = { navController.navigate(SharedLedgerRoutes.PERSONAL_INFO) },
            )
        }
        composable(SharedLedgerRoutes.PERSONAL_INFO) { backStackEntry ->
            val isActiveEntry = currentBackStackEntry?.id == backStackEntry.id
            androidx.compose.runtime.LaunchedEffect(currentUserId, isActiveEntry) {
                if (isActiveEntry) {
                    activityViewModel.loadPersonalOverview()
                }
            }
            RegisterBrowseRefresh(backStackEntry, browseRefreshCallbacks) {
                activityViewModel.refreshPersonalOverview()
            }
            PersonalInfoScreen(
                displayName = currentUserDisplayName,
                email = currentUserEmail,
                userId = currentUserId,
                avatarStyle = currentUserAvatarStyle,
                onSelectAvatarStyle = onSelectAvatarStyle,
                onBack = { navController.navigateUp() },
                onSignOut = onSignOut,
                passwordChangeState = passwordChangeState,
                onChangePassword = onChangePassword,
                onClearPasswordChangeState = onClearPasswordChangeState,
                overviewState = personalOverviewState,
                onRetryOverview = activityViewModel::refreshPersonalOverview,
                onOpenActivity = { identity ->
                    val destination = when (identity.activityType) {
                        ActivityType.Large -> SharedLedgerRoutes.largeActivity(identity.activityId)
                        ActivityType.Normal -> SharedLedgerRoutes.normalActivity(identity.activityId)
                    }
                    navController.navigate(destination)
                },
            )
        }
        composable(SharedLedgerRoutes.JOIN_ACTIVITY) {
            androidx.compose.runtime.LaunchedEffect(Unit) {
                activityViewModel.resetJoin()
                joinInviteCode = ""
                selectedJoinParticipantId = null
            }
            val joinState = viewModelJoinState.copy(
                inviteCode = viewModelJoinState.inviteCode.ifBlank { joinInviteCode },
                selectedParticipantId = selectedJoinParticipantId ?: viewModelJoinState.selectedParticipantId,
            )
            JoinActivityScreen(
                state = joinState,
                onBackClick = { navController.navigateUp() },
                onInviteCodeChange = { value ->
                    joinInviteCode = value.filter(Char::isDigit).take(8)
                },
                onValidateInviteCode = { code ->
                    activityViewModel.joinActivity(code)
                },
                onParticipantSelected = { participantId ->
                    selectedJoinParticipantId = participantId
                    val selected = joinState.preview.participants.firstOrNull { it.participantId == participantId }
                    activityViewModel.selectJoinParticipant(participantId, selected?.name)
                },
                onJoinActivity = { participantId ->
                    val activityId = activityViewModel.joinedActivityId()
                    if (participantId.isNotBlank() && activityId != null) activityViewModel.claimParticipant(activityId, participantId)
                },
                onCompleteJoinWithoutClaim = {
                    activityViewModel.completeJoinWithoutClaim()
                },
                onUnclaimActivity = {
                    val activityId = activityViewModel.joinedActivityId()
                    if (activityId != null) {
                        activityViewModel.unclaimParticipant(activityId)
                        activityViewModel.resetJoin()
                    }
                },
                onJoinSuccessNavigate = {
                    navController.navigate(SharedLedgerRoutes.HOME) {
                        popUpTo(SharedLedgerRoutes.HOME) { inclusive = false }
                        launchSingleTop = true
                    }
                },
            )
        }
        composable(SharedLedgerRoutes.CREATE_ACTIVITY) {
            val creating by activityViewModel.actionLoading.collectAsState()
            val message by activityViewModel.message.collectAsState()
            CreateActivityScreen(
                onBackClick = { navController.navigateUp() },
                isLoading = creating,
                errorMessage = message,
                supportedCurrencies = supportedCurrencies,
                onCreate = { name, kind, multiCurrency, baseCurrency ->
                    activityViewModel.createActivity(name, kind, multiCurrency, baseCurrency) { created ->
                        val destination = if (created.type == ActivityType.Large) SharedLedgerRoutes.largeActivity(created.id) else SharedLedgerRoutes.normalActivity(created.id)
                        navController.navigate(destination) { popUpTo(SharedLedgerRoutes.CREATE_ACTIVITY) { inclusive = true } }
                    }
                },
            )
        }
        composable(
            route = SharedLedgerRoutes.NORMAL_ACTIVITY_PATTERN,
            arguments = listOf(navArgument("activityId") { type = NavType.StringType }),
            enterTransition = { DetailEnterTransition },
            exitTransition = { DetailExitTransition },
            popEnterTransition = { DetailPopEnterTransition },
            popExitTransition = { DetailPopExitTransition },
        ) { backStackEntry ->
            val activityId = backStackEntry.arguments?.getString("activityId").orEmpty()
            val routeError = "活动路由参数缺失".takeIf { activityId.isBlank() }
            val detailState by activityViewModel.detail(activityId).collectAsState()
            val expenseState by expenseViewModel.listState("activity:$activityId").collectAsState()
            val defaultLedgerUnitId = detailState.detail?.ledgerUnits?.firstOrNull { it.type.equals("default", true) || it.type.equals("root", true) }?.id
            val canWriteActivity = detailState.detail?.let { it.summary.archivedAt == null } == true
            val isActiveEntry = currentBackStackEntry?.id == backStackEntry.id
            androidx.compose.runtime.LaunchedEffect(activityId, isActiveEntry) {
                if (isActiveEntry && activityId.isNotBlank()) {
                    activityViewModel.loadDetail(activityId)
                    expenseViewModel.loadByActivity(
                        activityId,
                        baseCurrency = detailState.detail?.summary?.baseCurrency ?: "CNY",
                    )
                }
            }
            RegisterBrowseRefresh(backStackEntry, browseRefreshCallbacks) {
                if (activityId.isNotBlank()) {
                    activityViewModel.loadDetail(activityId, force = true)
                    expenseViewModel.loadByActivity(
                        activityId,
                        force = true,
                        baseCurrency = detailState.detail?.summary?.baseCurrency ?: "CNY",
                    )
                }
            }
            androidx.compose.runtime.LaunchedEffect(activityId, detailState.detail?.summary?.baseCurrency) {
                if (activityId.isNotBlank()) {
                    expenseViewModel.loadByActivity(
                        activityId,
                        baseCurrency = detailState.detail?.summary?.baseCurrency ?: "CNY",
                    )
                }
            }
            androidx.compose.runtime.LaunchedEffect(
                activityId,
                realtimeState.revisions.activityIdentity,
                realtimeState.revisions.expense,
                realtimeState.revisions.financial,
            ) {
                if (activityId.isNotBlank() && realtimeState.activeActivityId == activityId) {
                    val activityChanged = realtimeState.revisions.activityIdentity > 0L || realtimeState.revisions.financial > 0L
                    val expenseChanged = realtimeState.revisions.expense > 0L || realtimeState.revisions.financial > 0L
                    if (activityChanged || expenseChanged) invalidateActivityData(activityId)
                    if (activityChanged) {
                        activityViewModel.loadDetail(activityId, force = true)
                    }
                    if (expenseChanged) {
                        expenseViewModel.loadByActivity(
                            activityId,
                            force = true,
                            baseCurrency = detailState.detail?.summary?.baseCurrency ?: "CNY",
                        )
                    }
                }
            }
            NormalActivityScreen(
                activity = detailState.detail,
                isLoading = detailState.isLoading,
                isRefreshing = detailState.isRefreshing || expenseState.isRefreshing,
                errorMessage = routeError ?: detailState.errorMessage,
                expenses = expenseState.expenses,
                totalBaseAmount = expenseState.totalBaseAmount,
                participantBound = expenseState.participantBound,
                expenseLoading = expenseState.isLoading,
                expenseErrorMessage = expenseState.errorMessage,
                onExpenseRetry = {
                    expenseViewModel.loadByActivity(
                        activityId,
                        force = true,
                        baseCurrency = detailState.detail?.summary?.baseCurrency ?: "CNY",
                    )
                },
                onRetry = {
                    activityViewModel.loadDetail(activityId, force = true)
                    expenseViewModel.loadByActivity(
                        activityId,
                        force = true,
                        baseCurrency = detailState.detail?.summary?.baseCurrency ?: "CNY",
                    )
                },
                onRefresh = {
                    activityViewModel.loadDetail(activityId, force = true)
                    expenseViewModel.loadByActivity(
                        activityId,
                        force = true,
                        baseCurrency = detailState.detail?.summary?.baseCurrency ?: "CNY",
                    )
                },
                onBack = { navController.navigateUp() },
                onTransfer = if (canWriteActivity) { {
                    requireParticipantBinding(activityId) {
                        navController.navigate(SharedLedgerRoutes.transfer(activityId, TransferRouteMode.TRANSFER))
                    }
                } } else null,
                onNewExpense = if (canWriteActivity) { {
                    requireParticipantBinding(activityId) {
                        defaultLedgerUnitId?.let { navController.navigate(SharedLedgerRoutes.newExpense(activityId, it)) }
                    }
                } } else null,
                onRefund = if (canWriteActivity) { {
                    requireParticipantBinding(activityId) {
                        defaultLedgerUnitId?.let {
                            navController.navigate(SharedLedgerRoutes.newExpense(activityId, it, ExpenseFormRouteMode.REFUND))
                        }
                    }
                } } else null,
                onReceive = if (canWriteActivity) { {
                    requireParticipantBinding(activityId) {
                        navController.navigate(SharedLedgerRoutes.transfer(activityId, TransferRouteMode.RECEIVE))
                    }
                } } else null,
                onFinalSettlement = if (canWriteActivity) { {
                    requireParticipantBinding(activityId) {
                        navController.navigate(SharedLedgerRoutes.finalSettlement(activityId))
                    }
                } } else null,
                onFundRecords = if (activityId.isNotBlank()) {
                    {
                    navController.navigate(SharedLedgerRoutes.fundRecords(activityId)) { launchSingleTop = true }
                    }
                } else { {} },
                onManageActivity = if (activityId.isNotBlank()) {
                    {
                    navController.navigate(SharedLedgerRoutes.activityManagement(activityId))
                    }
                } else null,
                onAddParticipants = if (activityId.isNotBlank() && detailState.detail?.let { it.summary.archivedAt == null && it.permissions.canManageParticipants } == true) {
                    { navController.navigate(SharedLedgerRoutes.activityManagement(activityId, SharedLedgerRoutes.ACTIVITY_MANAGEMENT_FOCUS_PARTICIPANTS)) { launchSingleTop = true } }
                } else null,
                onExpenseClick = { expenseId ->
                    navController.navigate(SharedLedgerRoutes.expenseDetail(activityId, expenseId, defaultLedgerUnitId))
                },
            )
        }
        composable(
            route = SharedLedgerRoutes.LARGE_ACTIVITY_PATTERN,
            arguments = listOf(navArgument("activityId") { type = NavType.StringType }),
            enterTransition = { DetailEnterTransition },
            exitTransition = { DetailExitTransition },
            popEnterTransition = { DetailPopEnterTransition },
            popExitTransition = { DetailPopExitTransition },
        ) { backStackEntry ->
            val activityId = backStackEntry.arguments?.getString("activityId").orEmpty()
            val detailState by activityViewModel.detail(activityId).collectAsState()
            val expenseState by expenseViewModel.listState("activity:$activityId").collectAsState()
            val defaultLedgerUnitId = detailState.detail?.ledgerUnits?.firstOrNull { it.type.equals("default", true) || it.type.equals("root", true) }?.id
            val canWriteActivity = detailState.detail?.let { it.summary.archivedAt == null } == true
            val isActiveEntry = currentBackStackEntry?.id == backStackEntry.id
            androidx.compose.runtime.LaunchedEffect(activityId, isActiveEntry) {
                if (isActiveEntry && activityId.isNotBlank()) {
                    activityViewModel.loadDetail(activityId)
                    expenseViewModel.loadByActivity(
                        activityId,
                        baseCurrency = detailState.detail?.summary?.baseCurrency ?: "CNY",
                    )
                }
            }
            RegisterBrowseRefresh(backStackEntry, browseRefreshCallbacks) {
                if (activityId.isNotBlank()) {
                    activityViewModel.loadDetail(activityId, force = true)
                    expenseViewModel.loadByActivity(
                        activityId,
                        force = true,
                        baseCurrency = detailState.detail?.summary?.baseCurrency ?: "CNY",
                    )
                }
            }
            androidx.compose.runtime.LaunchedEffect(activityId, detailState.detail?.summary?.baseCurrency) {
                if (activityId.isNotBlank()) {
                    expenseViewModel.loadByActivity(
                        activityId,
                        baseCurrency = detailState.detail?.summary?.baseCurrency ?: "CNY",
                    )
                }
            }
            androidx.compose.runtime.LaunchedEffect(
                activityId,
                realtimeState.revisions.activityIdentity,
                realtimeState.revisions.expense,
                realtimeState.revisions.financial,
            ) {
                if (activityId.isNotBlank() && realtimeState.activeActivityId == activityId) {
                    val activityChanged = realtimeState.revisions.activityIdentity > 0L || realtimeState.revisions.financial > 0L
                    val expenseChanged = realtimeState.revisions.expense > 0L || realtimeState.revisions.financial > 0L
                    if (activityChanged || expenseChanged) invalidateActivityData(activityId)
                    if (activityChanged) {
                        activityViewModel.loadDetail(activityId, force = true)
                    }
                    if (expenseChanged) {
                        expenseViewModel.loadByActivity(
                            activityId,
                            force = true,
                            baseCurrency = detailState.detail?.summary?.baseCurrency ?: "CNY",
                        )
                    }
                }
            }
            LargeActivityScreen(
                activity = detailState.detail,
                ledgerUnitAmounts = expenseState.ledgerUnitTotals,
                participantBound = expenseState.participantBound.takeIf { !expenseState.isLoading && expenseState.errorMessage == null },
                isLoading = (detailState.detail == null && detailState.isLoading) ||
                    (expenseState.expenses.isEmpty() && detailState.detail == null && expenseState.isLoading),
                isRefreshing = detailState.isRefreshing || expenseState.isRefreshing,
                errorMessage = detailState.errorMessage ?: expenseState.errorMessage,
                onRetry = {
                    activityViewModel.loadDetail(activityId, force = true)
                    expenseViewModel.loadByActivity(
                        activityId,
                        force = true,
                        baseCurrency = detailState.detail?.summary?.baseCurrency ?: "CNY",
                    )
                },
                onRefresh = {
                    activityViewModel.loadDetail(activityId, force = true)
                    expenseViewModel.loadByActivity(
                        activityId,
                        force = true,
                        baseCurrency = detailState.detail?.summary?.baseCurrency ?: "CNY",
                    )
                },
                onBack = { navController.navigateUp() },
                onSubActivityClick = if (activityId.isNotBlank()) { { id ->
                    navController.navigate(SharedLedgerRoutes.ledgerUnit(activityId, id))
                } } else { { _: String -> } },
                onAddSubActivity = if (detailState.detail?.let { it.summary.archivedAt == null && it.permissions.canCreateSubActivity } == true) { {
                    navController.navigate(SharedLedgerRoutes.createSubActivity(activityId))
                } } else null,
                onFinalSettlement = if (canWriteActivity) { {
                    requireParticipantBinding(activityId) {
                        navController.navigate(SharedLedgerRoutes.finalSettlement(activityId))
                    }
                } } else null,
                onTransfer = if (canWriteActivity) { {
                    requireParticipantBinding(activityId) {
                        navController.navigate(SharedLedgerRoutes.transfer(activityId, TransferRouteMode.TRANSFER))
                    }
                } } else null,
                onRefund = if (canWriteActivity) { {
                    requireParticipantBinding(activityId) {
                        defaultLedgerUnitId?.let {
                            navController.navigate(SharedLedgerRoutes.newExpense(activityId, it, ExpenseFormRouteMode.REFUND))
                        }
                    }
                } } else null,
                onReceive = if (canWriteActivity) { {
                    requireParticipantBinding(activityId) {
                        navController.navigate(SharedLedgerRoutes.transfer(activityId, TransferRouteMode.RECEIVE))
                    }
                } } else null,
                onShowPrepayment = if (canWriteActivity && detailState.detail?.summary?.type == ActivityType.Large) { {
                    navController.navigate(SharedLedgerRoutes.prepayment(activityId, "fund"))
                } } else null,
                onFundRecords = if (activityId.isNotBlank()) {
                    {
                    navController.navigate(SharedLedgerRoutes.fundRecords(activityId)) { launchSingleTop = true }
                    }
                } else { {} },
                onManageActivity = if (activityId.isNotBlank()) {
                    {
                    navController.navigate(SharedLedgerRoutes.activityManagement(activityId))
                    }
                } else null,
                onAddParticipants = if (activityId.isNotBlank() && detailState.detail?.let { it.summary.archivedAt == null && it.permissions.canManageParticipants } == true) {
                    { navController.navigate(SharedLedgerRoutes.activityManagement(activityId, SharedLedgerRoutes.ACTIVITY_MANAGEMENT_FOCUS_PARTICIPANTS)) { launchSingleTop = true } }
                } else null,
            )
        }
        composable(
            route = SharedLedgerRoutes.CREATE_SUB_ACTIVITY_PATTERN,
            arguments = listOf(navArgument("activityId") { type = NavType.StringType }),
        ) { backStackEntry ->
            val activityId = backStackEntry.arguments?.getString("activityId").orEmpty()
            if (activityId.isBlank()) {
                ExpenseRouteStatus("活动路由参数缺失", onBack = { navController.navigateUp() })
            } else {
                val detailState by activityViewModel.detail(activityId).collectAsState()
                val creating by activityViewModel.actionLoading.collectAsState()
                val message by activityViewModel.message.collectAsState()
                androidx.compose.runtime.LaunchedEffect(activityId) {
                    activityViewModel.loadDetail(activityId)
                }
                CreateSubActivityScreen(
                    activity = detailState.detail,
                    isLoading = creating || detailState.isLoading,
                    errorMessage = message ?: detailState.errorMessage,
                    onBack = { navController.navigateUp() },
                    onCreate = { name, participantIds ->
                        activityViewModel.createSubActivity(activityId, name, participantIds) {
                            navController.navigateUp()
                        }
                    },
                )
            }
        }
        composable(
            route = SharedLedgerRoutes.LEDGER_UNIT_PATTERN,
            arguments = listOf(
                navArgument("activityId") { type = NavType.StringType },
                navArgument("ledgerUnitId") { type = NavType.StringType },
            ),
            enterTransition = { DetailEnterTransition },
            exitTransition = { DetailExitTransition },
            popEnterTransition = { DetailPopEnterTransition },
            popExitTransition = { DetailPopExitTransition },
        ) { backStackEntry ->
            val activityId = backStackEntry.arguments?.getString("activityId").orEmpty()
            val ledgerUnitId = backStackEntry.arguments?.getString("ledgerUnitId").orEmpty()
            val routeError = "账本路由参数缺失".takeIf { activityId.isBlank() || ledgerUnitId.isBlank() }
            val detailState by activityViewModel.detail(activityId).collectAsState()
            val expenseState by expenseViewModel.listState("ledger:$ledgerUnitId").collectAsState()
            val activityWritable = isActivityWritable(detailState.detail)
            val currentLedgerUnit = detailState.detail?.ledgerUnits?.firstOrNull { it.id == ledgerUnitId }
            val canDeleteSubActivity = activityWritable &&
                currentLedgerUnit?.type?.equals("sub_activity", ignoreCase = true) == true &&
                !expenseState.isLoading &&
                expenseState.errorMessage == null &&
                expenseState.expenses.none { it.financialLocked }
            val attachmentViewModel: AttachmentViewModel = viewModel(
                key = "attachments-ledger-$activityId-$ledgerUnitId",
                factory = AttachmentViewModel.Factory(queryCache = sessionQueryCache),
            )
            val attachmentState by attachmentViewModel.uiState.collectAsState()
            val attachmentScope = androidx.compose.runtime.rememberCoroutineScope()
            var attachmentMessage by remember { mutableStateOf<String?>(null) }
            var attachmentPreview by remember { mutableStateOf<Pair<String, ByteArray>?>(null) }
            fun refreshLedgerAttachments() {
                if (activityId.isNotBlank() && ledgerUnitId.isNotBlank()) {
                    attachmentViewModel.invalidateLedgerUnitAttachments(activityId, ledgerUnitId)
                    attachmentViewModel.loadLedgerUnit(activityId, ledgerUnitId)
                }
            }
            val attachmentInput = rememberAttachmentInputController(
                currentCount = attachmentState.items.size,
                onUrisSelected = { selections ->
                    var accepted = false
                    selections.forEach { selection ->
                        when (attachmentViewModel.addImage(context.contentResolver, selection.uri, selection.displayName)) {
                            is com.ffocalors.sharedledger.ui.attachment.AttachmentWriteResult.Accepted -> accepted = true
                            is com.ffocalors.sharedledger.ui.attachment.AttachmentWriteResult.RejectedArchived -> attachmentMessage = "活动已归档，附件不可修改"
                            is com.ffocalors.sharedledger.ui.attachment.AttachmentWriteResult.RejectedLimit -> attachmentMessage = "附件最多保留 10 个"
                            is com.ffocalors.sharedledger.ui.attachment.AttachmentWriteResult.RejectedInvalid -> attachmentMessage = "图片处理失败"
                            is com.ffocalors.sharedledger.ui.attachment.AttachmentWriteResult.Failed -> attachmentMessage = "附件添加失败"
                        }
                    }
                    if (accepted) {
                        when (val result = attachmentViewModel.uploadLedgerUnitAttachments()) {
                            is com.ffocalors.sharedledger.ui.attachment.AttachmentBatchResult.Completed -> {
                                attachmentMessage = null
                                refreshLedgerAttachments()
                            }
                            is com.ffocalors.sharedledger.ui.attachment.AttachmentBatchResult.Partial -> {
                                attachmentMessage = "部分附件上传未完成，可逐项重试"
                                refreshLedgerAttachments()
                            }
                            is com.ffocalors.sharedledger.ui.attachment.AttachmentBatchResult.RejectedArchived -> attachmentMessage = result.message
                            is com.ffocalors.sharedledger.ui.attachment.AttachmentBatchResult.Failed -> attachmentMessage = result.message
                        }
                    }
                },
                onError = { attachmentMessage = it.message ?: "附件选择失败" },
            )
            val isActiveEntry = currentBackStackEntry?.id == backStackEntry.id
            androidx.compose.runtime.LaunchedEffect(activityId, ledgerUnitId, isActiveEntry) {
                if (isActiveEntry && activityId.isNotBlank()) {
                    activityViewModel.loadDetail(activityId)
                    expenseViewModel.loadByLedgerUnit(
                        activityId,
                        ledgerUnitId,
                        baseCurrency = detailState.detail?.summary?.baseCurrency ?: "CNY",
                    )
                    if (ledgerUnitId.isNotBlank()) {
                        attachmentViewModel.loadLedgerUnit(activityId, ledgerUnitId)
                    }
                }
            }
            RegisterBrowseRefresh(backStackEntry, browseRefreshCallbacks) {
                if (activityId.isNotBlank()) {
                    activityViewModel.loadDetail(activityId, force = true)
                    expenseViewModel.loadByLedgerUnit(
                        activityId,
                        ledgerUnitId,
                        force = true,
                        baseCurrency = detailState.detail?.summary?.baseCurrency ?: "CNY",
                    )
                    if (ledgerUnitId.isNotBlank() && canReloadExternalAttachments(attachmentState)) {
                        attachmentViewModel.invalidateLedgerUnitAttachments(activityId, ledgerUnitId)
                        attachmentViewModel.loadLedgerUnit(activityId, ledgerUnitId)
                    }
                }
            }
            androidx.compose.runtime.LaunchedEffect(activityId, ledgerUnitId, detailState.detail?.summary?.baseCurrency) {
                if (routeError == null) {
                    expenseViewModel.loadByLedgerUnit(
                        activityId,
                        ledgerUnitId,
                        baseCurrency = detailState.detail?.summary?.baseCurrency ?: "CNY",
                    )
                }
            }
            androidx.compose.runtime.LaunchedEffect(activityId, ledgerUnitId, realtimeState.revisions.attachment) {
                if (realtimeState.revisions.attachment > 0L &&
                    activityId.isNotBlank() && ledgerUnitId.isNotBlank() &&
                    canReloadExternalAttachments(attachmentState)
                ) {
                    attachmentViewModel.invalidateLedgerUnitAttachments(activityId, ledgerUnitId)
                    attachmentViewModel.loadLedgerUnit(activityId, ledgerUnitId)
                }
            }
            androidx.compose.runtime.LaunchedEffect(activityId, ledgerUnitId, realtimeState.revisions.expense, realtimeState.revisions.financial) {
                if (realtimeState.activeActivityId == activityId &&
                    (realtimeState.revisions.expense > 0L || realtimeState.revisions.financial > 0L)
                ) {
                    invalidateActivityData(activityId)
                    expenseViewModel.loadByLedgerUnit(
                        activityId,
                        ledgerUnitId,
                        force = true,
                        baseCurrency = detailState.detail?.summary?.baseCurrency ?: "CNY",
                    )
                }
            }
            androidx.compose.runtime.LaunchedEffect(activityId, realtimeState.revisions.activityIdentity) {
                if (realtimeState.activeActivityId == activityId && realtimeState.revisions.activityIdentity > 0L) {
                    invalidateActivityData(activityId)
                    activityViewModel.loadDetail(activityId, force = true)
                }
            }
            androidx.compose.runtime.LaunchedEffect(activityId, ledgerUnitId, detailState.detail) {
                val detail = detailState.detail
                if (detail != null &&
                    detail.summary.type == ActivityType.Large &&
                    detail.ledgerUnits.none { it.id == ledgerUnitId } &&
                    detail.deletedLedgerUnits.any { it.id == ledgerUnitId }
                ) {
                    activityViewModel.showMessage("子活动已被其他成员删除，账单和附件已隐藏")
                    navController.navigateUp()
                }
            }
            androidx.compose.runtime.LaunchedEffect(detailState.detail) {
                attachmentViewModel.writesEnabled = activityWritable
            }
            AttachmentInputSourceDialog(attachmentInput)
            LedgerUnitScreen(
                activityId = activityId,
                ledgerUnitId = ledgerUnitId,
                activity = detailState.detail,
                isLoading = detailState.isLoading,
                isRefreshing = detailState.isRefreshing || expenseState.isRefreshing,
                errorMessage = routeError ?: detailState.errorMessage,
                expenses = expenseState.expenses,
                totalBaseAmount = expenseState.totalBaseAmount,
                participantBound = expenseState.participantBound,
                expenseLoading = expenseState.isLoading,
                expenseErrorMessage = expenseState.errorMessage,
                onExpenseRetry = {
                    expenseViewModel.loadByLedgerUnit(
                        activityId,
                        ledgerUnitId,
                        force = true,
                        baseCurrency = detailState.detail?.summary?.baseCurrency ?: "CNY",
                    )
                },
                onRetry = {
                    activityViewModel.loadDetail(activityId, force = true)
                    expenseViewModel.loadByLedgerUnit(
                        activityId,
                        ledgerUnitId,
                        force = true,
                        baseCurrency = detailState.detail?.summary?.baseCurrency ?: "CNY",
                    )
                },
                onRefresh = {
                    activityViewModel.loadDetail(activityId, force = true)
                    expenseViewModel.loadByLedgerUnit(
                        activityId,
                        ledgerUnitId,
                        force = true,
                        baseCurrency = detailState.detail?.summary?.baseCurrency ?: "CNY",
                    )
                    if (activityId.isNotBlank() && ledgerUnitId.isNotBlank() && canReloadExternalAttachments(attachmentState)) {
                        attachmentViewModel.invalidateLedgerUnitAttachments(activityId, ledgerUnitId)
                        attachmentViewModel.loadLedgerUnit(activityId, ledgerUnitId)
                    }
                },
                onBack = { navController.navigateUp() },
                onTransfer = if (activityWritable) { {
                    requireParticipantBinding(activityId) {
                        navController.navigate(
                            SharedLedgerRoutes.transfer(activityId, TransferRouteMode.TRANSFER, ledgerUnitId),
                        )
                    }
                } } else null,
                onNewExpense = if (activityWritable) { {
                    requireParticipantBinding(activityId) {
                        navController.navigate(SharedLedgerRoutes.newExpense(activityId, ledgerUnitId))
                    }
                } } else null,
                onRefund = if (activityWritable) { {
                    requireParticipantBinding(activityId) {
                        navController.navigate(
                            SharedLedgerRoutes.newExpense(activityId, ledgerUnitId, ExpenseFormRouteMode.REFUND),
                        )
                    }
                } } else null,
                onReceive = if (activityWritable) { {
                    requireParticipantBinding(activityId) {
                        navController.navigate(
                            SharedLedgerRoutes.transfer(activityId, TransferRouteMode.RECEIVE, ledgerUnitId),
                        )
                    }
                } } else null,
                onDeleteSubActivity = if (canDeleteSubActivity) {
                    {
                        activityViewModel.deleteSubActivity(activityId, ledgerUnitId) {
                            navController.navigateUp()
                        }
                    }
                } else null,
                attachments = attachmentState.toLedgerUnitUiState { item -> canDeleteAttachment(item, detailState.detail, currentUserId) },
                attachmentMessage = attachmentMessage ?: attachmentState.errorMessage,
                onAddParticipants = if (activityId.isNotBlank() && detailState.detail?.let { it.summary.archivedAt == null && it.permissions.canManageParticipants } == true) {
                    { navController.navigate(SharedLedgerRoutes.activityManagement(activityId, SharedLedgerRoutes.ACTIVITY_MANAGEMENT_FOCUS_PARTICIPANTS)) { launchSingleTop = true } }
                } else null,
                onAddAttachment = if (activityWritable && attachmentState.items.size < MAX_CLIENT_ATTACHMENTS) attachmentInput.requestSourceChooser else null,
                onAttachmentClick = { attachmentId ->
                    attachmentMessage = "正在加载附件…"
                    attachmentScope.launch {
                        attachmentViewModel.downloadReady(attachmentId).fold(
                            onSuccess = { bytes ->
                                val item = attachmentState.items.firstOrNull { it.clientId == attachmentId }
                                attachmentPreview = (item?.fileName ?: "附件") to bytes
                                attachmentMessage = null
                            },
                            onFailure = { attachmentMessage = it.message ?: "附件加载失败" },
                        )
                    }
                },
                onRetryAttachment = if (activityWritable) { { attachmentId ->
                    attachmentScope.launch {
                            when (val result = attachmentViewModel.retryAttachment(attachmentId)) {
                            is com.ffocalors.sharedledger.ui.attachment.AttachmentWriteResult.Accepted -> {
                                attachmentMessage = null
                                refreshLedgerAttachments()
                            }
                            is com.ffocalors.sharedledger.ui.attachment.AttachmentWriteResult.RejectedArchived -> attachmentMessage = result.message
                            is com.ffocalors.sharedledger.ui.attachment.AttachmentWriteResult.Failed -> attachmentMessage = result.message
                            else -> attachmentMessage = "附件重试失败"
                        }
                    }
                } } else null,
                onDeleteAttachment = if (activityWritable) { { attachmentId ->
                    attachmentScope.launch {
                            when (val result = attachmentViewModel.deleteAttachment(attachmentId)) {
                            is com.ffocalors.sharedledger.ui.attachment.AttachmentWriteResult.Accepted -> {
                                attachmentMessage = null
                                refreshLedgerAttachments()
                            }
                            is com.ffocalors.sharedledger.ui.attachment.AttachmentWriteResult.RejectedArchived -> attachmentMessage = result.message
                            is com.ffocalors.sharedledger.ui.attachment.AttachmentWriteResult.Failed -> attachmentMessage = result.message
                            else -> attachmentMessage = "附件删除失败"
                        }
                    }
                } } else null,
                onFundRecords = {
                    navController.navigate(SharedLedgerRoutes.fundRecords(activityId, ledgerUnitId)) {
                        launchSingleTop = true
                    }
                },
                onExpenseClick = { expenseId ->
                    navController.navigate(SharedLedgerRoutes.expenseDetail(activityId, expenseId, ledgerUnitId))
                },
            )
            attachmentPreview?.let { (fileName, bytes) ->
                AttachmentImagePreviewDialog(bytes = bytes, filename = fileName, onDismiss = { attachmentPreview = null })
            }
        }
        composable(
            route = SharedLedgerRoutes.NEW_EXPENSE_PATTERN,
            arguments = listOf(
                navArgument("activityId") { type = NavType.StringType },
                navArgument("ledgerUnitId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("mode") { type = NavType.StringType; defaultValue = ExpenseFormRouteMode.CREATE.value },
                navArgument("expenseId") { type = NavType.StringType; nullable = true; defaultValue = null },
            ),
        ) { backStackEntry ->
            val activityId = backStackEntry.arguments?.getString("activityId").orEmpty()
            val routeLedgerUnitId = backStackEntry.arguments?.getString("ledgerUnitId")
            val expenseId = backStackEntry.arguments?.getString("expenseId")
            val routeMode = parseExpenseFormMode(backStackEntry.arguments?.getString("mode"))
            val activityState by activityViewModel.detail(activityId).collectAsState()
            val detailExpenseState = if (expenseId == null) {
                com.ffocalors.sharedledger.ui.expense.ExpenseDetailRouteState(isLoading = false)
            } else {
                val state by expenseViewModel.detailState(expenseId).collectAsState()
                state
            }
            val formState by expenseViewModel.form.collectAsState()
            val draftAttachmentKey = rememberSaveable(activityId, expenseId, routeMode.value) {
                java.util.UUID.randomUUID().toString()
            }
            val attachmentViewModel: AttachmentViewModel = viewModel(
                key = "attachments-expense-form-$activityId-${expenseId ?: "new"}-$draftAttachmentKey",
                factory = AttachmentViewModel.Factory(
                    queryCache = sessionQueryCache,
                    draftStore = attachmentDraftStore,
                    draftKey = draftAttachmentKey,
                ),
            )
            val attachmentState by attachmentViewModel.uiState.collectAsState()
            val attachmentScope = androidx.compose.runtime.rememberCoroutineScope()
            var attachmentMessage by remember { mutableStateOf<String?>(null) }
            var persistedExpenseId by remember(activityId, expenseId, routeMode) {
                mutableStateOf<String?>(null)
            }
            val attachmentInput = rememberAttachmentInputController(
                currentCount = attachmentState.items.size,
                onUrisSelected = { selections ->
                    selections.forEach { selection ->
                        when (attachmentViewModel.addImage(context.contentResolver, selection.uri, selection.displayName)) {
                            is com.ffocalors.sharedledger.ui.attachment.AttachmentWriteResult.Accepted -> Unit
                            is com.ffocalors.sharedledger.ui.attachment.AttachmentWriteResult.RejectedArchived -> attachmentMessage = "活动已归档，附件不可修改"
                            is com.ffocalors.sharedledger.ui.attachment.AttachmentWriteResult.RejectedLimit -> attachmentMessage = "附件最多保留 10 个"
                            is com.ffocalors.sharedledger.ui.attachment.AttachmentWriteResult.RejectedInvalid -> attachmentMessage = "图片处理失败"
                            is com.ffocalors.sharedledger.ui.attachment.AttachmentWriteResult.Failed -> attachmentMessage = "附件添加失败"
                        }
                    }
                },
                onError = { attachmentMessage = it.message ?: "附件选择失败" },
            )
            androidx.compose.runtime.LaunchedEffect(activityId, expenseId) {
                expenseViewModel.clearFormError()
                activityViewModel.loadDetail(activityId)
                if (expenseId != null) expenseViewModel.loadDetail(expenseId)
            }
            val activityDetail = activityState.detail
            val activityWritable = isActivityWritable(activityDetail)
            var lastResolvedLedgerUnitId by rememberSaveable(activityId, expenseId, routeMode.value) {
                mutableStateOf<String?>(null)
            }
            val resolvedLedgerUnitId = routeLedgerUnitId
                ?: detailExpenseState.detail?.ledgerUnit?.id
                ?: activityDetail?.ledgerUnits?.firstOrNull { it.type.equals("default", true) || it.type.equals("root", true) }?.id
                ?: lastResolvedLedgerUnitId
            if (resolvedLedgerUnitId != null && lastResolvedLedgerUnitId != resolvedLedgerUnitId) {
                lastResolvedLedgerUnitId = resolvedLedgerUnitId
            }
            var expenseFormMounted by rememberSaveable(activityId, expenseId, routeMode.value) {
                mutableStateOf(false)
            }
            val formDataReady = resolvedLedgerUnitId != null &&
                activityDetail != null &&
                (expenseId == null || detailExpenseState.detail != null)
            if (formDataReady && activityWritable) {
                expenseFormMounted = true
            }
            val resolvedLedgerUnit = resolvedLedgerUnitId?.let { targetId ->
                activityDetail?.let { detail ->
                    (detail.ledgerUnits + detail.deletedLedgerUnits).firstOrNull { it.id == targetId }
                }
            }
            val allExpenseParticipants = activityDetail?.participants.orEmpty()
                .map { ExpenseFormParticipant(it.id, it.name, it.claimedUserId, it.avatarStyle) }
            val scopedParticipants = participantsForLedgerUnit(allExpenseParticipants, resolvedLedgerUnit)
            val participantScopeReady = activityDetail != null && resolvedLedgerUnitId != null &&
                resolvedLedgerUnit != null && !resolvedLedgerUnit.isDeleted && scopedParticipants != null
            val participants = scopedParticipants.orEmpty()
            val currentParticipantId = activityDetail?.members
                ?.firstOrNull { it.userId == currentUserId }
                ?.claimedParticipantId
            val expenseBaseCurrency = activityDetail?.summary?.baseCurrency
                ?: detailExpenseState.detail?.expense?.originalCurrency
                ?: "CNY"
            val existingExpenseCurrency = detailExpenseState.detail?.expense?.originalCurrency ?: expenseBaseCurrency
            androidx.compose.runtime.LaunchedEffect(expenseBaseCurrency, existingExpenseCurrency, networkAvailable) {
                if (networkAvailable) {
                    activityViewModel.refreshExchangeRate(expenseBaseCurrency, existingExpenseCurrency)
                } else {
                    activityViewModel.loadCachedExchangeRates(expenseBaseCurrency)
                }
            }
            androidx.compose.runtime.LaunchedEffect(expenseBaseCurrency, networkAvailable, supportedCurrencies) {
                if (!networkAvailable && supportedCurrencies.isNotEmpty()) {
                    activityViewModel.loadCachedExchangeRates(expenseBaseCurrency)
                }
            }
            androidx.compose.runtime.LaunchedEffect(activityId, resolvedLedgerUnitId, expenseId, routeMode) {
                if (resolvedLedgerUnitId.isNullOrBlank()) return@LaunchedEffect
                if (routeMode == ExpenseFormRouteMode.EDIT && expenseId != null) {
                    attachmentViewModel.loadExpense(activityId, resolvedLedgerUnitId, expenseId)
                } else {
                    attachmentViewModel.beginExpenseDraft(activityId, resolvedLedgerUnitId)
                }
            }
            androidx.compose.runtime.LaunchedEffect(activityDetail) {
                attachmentViewModel.writesEnabled = isActivityWritable(activityDetail)
            }
            AttachmentInputSourceDialog(attachmentInput)
            suspend fun uploadExpenseAttachments(targetExpenseId: String) {
                when (val result = attachmentViewModel.uploadExpenseAttachments(targetExpenseId)) {
                    is com.ffocalors.sharedledger.ui.attachment.AttachmentBatchResult.Completed -> {
                        attachmentMessage = null
                        attachmentViewModel.invalidateExpenseAttachments(activityId, targetExpenseId)
                        resolvedLedgerUnitId?.let { attachmentViewModel.loadExpense(activityId, it, targetExpenseId) }
                        navController.navigateUp()
                    }
                    is com.ffocalors.sharedledger.ui.attachment.AttachmentBatchResult.Partial -> {
                        attachmentMessage = "部分附件上传未完成，可逐项重试后再次保存"
                        attachmentViewModel.invalidateExpenseAttachments(activityId, targetExpenseId)
                        resolvedLedgerUnitId?.let { attachmentViewModel.loadExpense(activityId, it, targetExpenseId) }
                    }
                    is com.ffocalors.sharedledger.ui.attachment.AttachmentBatchResult.RejectedArchived -> attachmentMessage = result.message
                    is com.ffocalors.sharedledger.ui.attachment.AttachmentBatchResult.Failed -> attachmentMessage = result.message
                }
            }
            if (!expenseFormMounted && (activityState.errorMessage != null || detailExpenseState.errorMessage != null)) {
                ExpenseRouteStatus(activityState.errorMessage ?: detailExpenseState.errorMessage ?: "账单加载失败", onBack = { navController.navigateUp() })
            } else if (!expenseFormMounted && (activityState.isLoading || resolvedLedgerUnitId == null || (expenseId != null && detailExpenseState.isLoading))) {
                ExpenseRouteStatus("正在加载账单表单…", onBack = { navController.navigateUp() })
            } else if (!expenseFormMounted && !isActivityWritable(activityDetail)) {
                ExpenseRouteStatus("活动已归档或状态不可用，当前为只读状态，不能新增、修改或退款账单。", onBack = { navController.navigateUp() })
            } else {
                val safeLedgerUnitId = resolvedLedgerUnitId.orEmpty()
                val formMode = when (routeMode) {
                    ExpenseFormRouteMode.EDIT -> ExpenseFormMode.Edit
                    ExpenseFormRouteMode.REFUND -> ExpenseFormMode.Refund
                    ExpenseFormRouteMode.CREATE -> ExpenseFormMode.Create
                }
                val presentationOnly = formMode == ExpenseFormMode.Edit &&
                    detailExpenseState.detail?.expense?.financialLocked == true
                val readOnlyBannerMessage = if (activityDetail != null && !isActivityWritable(activityDetail)) {
                    "活动已归档或状态不可用，当前为只读状态，不能新增、修改或退款账单。"
                } else {
                    null
                }
                NewExpenseScreen(
                    ledgerUnitId = safeLedgerUnitId,
                    participants = participants,
                    participantScopeReady = participantScopeReady,
                    baseCurrency = expenseBaseCurrency,
                    multiCurrencyEnabled = activityDetail?.summary?.multiCurrencyEnabled == true,
                    supportedCurrencies = supportedCurrencies,
                    exchangeRates = exchangeRates,
                    onCurrencySelected = { currency ->
                        if (networkAvailable) {
                            activityViewModel.refreshExchangeRate(expenseBaseCurrency, currency)
                        }
                    },
                    isOffline = !networkAvailable,
                    currentParticipantId = currentParticipantId,
                    mode = formMode,
                    presentationOnly = presentationOnly,
                    initialDraft = detailExpenseState.detail?.toFormDraft(formMode),
                    attachments = attachmentState.toNewExpenseUiState { item -> canDeleteAttachment(item, activityDetail, currentUserId) },
                    isSubmitting = formState.isSubmitting || attachmentState.isLoading || attachmentState.isWriting,
                    errorMessage = formState.errorMessage
                        ?: attachmentMessage
                        ?: attachmentState.errorMessage
                        ?: activityState.errorMessage
                        ?: detailExpenseState.errorMessage,
                    readOnlyBannerMessage = readOnlyBannerMessage,
                    onBack = { navController.navigateUp() },
                    onRefreshConfirmation = if (formState.writeState == com.ffocalors.sharedledger.data.expense.ExpenseWriteState.UNKNOWN) {
                        {
                            expenseViewModel.recoverFromUnknownWrite(
                                activityId = activityId,
                                ledgerUnitId = safeLedgerUnitId,
                                expenseId = persistedExpenseId ?: expenseId,
                                onConfirmed = { navController.navigateUp() },
                            )
                        }
                    } else null,
                    onSave = { draft ->
                        val savedExpenseId = persistedExpenseId
                        if (savedExpenseId != null) {
                            expenseViewModel.submit(ExpenseFormMode.Edit, savedExpenseId, activityId, draft, onSuccess = { updatedExpenseId ->
                                haptics.success()
                                persistedExpenseId = updatedExpenseId
                                attachmentScope.launch { uploadExpenseAttachments(updatedExpenseId) }
                            }, presentationOnly = presentationOnly)
                        } else {
                            expenseViewModel.submit(formMode, expenseId, activityId, draft, onSuccess = { createdExpenseId ->
                                haptics.success()
                                persistedExpenseId = createdExpenseId
                                attachmentScope.launch { uploadExpenseAttachments(createdExpenseId) }
                            }, presentationOnly = presentationOnly)
                        }
                    },
                    onAddAttachment = if (activityWritable && attachmentState.items.size < MAX_CLIENT_ATTACHMENTS) attachmentInput.requestSourceChooser else null,
                    onRemoveAttachment = if (activityWritable) { { attachmentId ->
                        attachmentScope.launch {
                            when (val result = attachmentViewModel.deleteAttachment(attachmentId)) {
                                is com.ffocalors.sharedledger.ui.attachment.AttachmentWriteResult.Accepted -> {
                                    attachmentMessage = null
                                    if (expenseId != null) {
                                        attachmentViewModel.invalidateExpenseAttachments(activityId, expenseId)
                                        resolvedLedgerUnitId?.let { attachmentViewModel.loadExpense(activityId, it, expenseId) }
                                    }
                                }
                                is com.ffocalors.sharedledger.ui.attachment.AttachmentWriteResult.RejectedArchived -> attachmentMessage = result.message
                                is com.ffocalors.sharedledger.ui.attachment.AttachmentWriteResult.Failed -> attachmentMessage = result.message
                                else -> attachmentMessage = "附件移除失败"
                            }
                        }
                    } } else null,
                    onRetryAttachment = if (activityWritable) { { attachmentId ->
                        attachmentScope.launch {
                            when (val result = attachmentViewModel.retryAttachment(attachmentId)) {
                                is com.ffocalors.sharedledger.ui.attachment.AttachmentWriteResult.Accepted -> {
                                    attachmentMessage = null
                                    if (expenseId != null) {
                                        attachmentViewModel.invalidateExpenseAttachments(activityId, expenseId)
                                        resolvedLedgerUnitId?.let { attachmentViewModel.loadExpense(activityId, it, expenseId) }
                                    }
                                }
                                is com.ffocalors.sharedledger.ui.attachment.AttachmentWriteResult.RejectedArchived -> attachmentMessage = result.message
                                is com.ffocalors.sharedledger.ui.attachment.AttachmentWriteResult.Failed -> attachmentMessage = result.message
                                else -> attachmentMessage = "附件重试失败"
                            }
                        }
                    } } else null,
                )
            }
        }
        composable(
            route = SharedLedgerRoutes.TRANSFER_PATTERN,
            arguments = listOf(
                navArgument("activityId") { type = NavType.StringType },
                navArgument("ledgerUnitId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("mode") {
                    type = NavType.StringType
                    defaultValue = TransferRouteMode.TRANSFER.value
                },
            ),
        ) { backStackEntry ->
            val activityId = backStackEntry.arguments?.getString("activityId").orEmpty()
            val ledgerUnitId = backStackEntry.arguments?.getString("ledgerUnitId")
            val mode = when (SharedLedgerRoutes.parseTransferMode(backStackEntry.arguments?.getString("mode"))) {
                TransferRouteMode.RECEIVE -> TransferMode.RECEIVE
                TransferRouteMode.TRANSFER -> TransferMode.TRANSFER
            }
            val transferViewModel: TransferViewModel = viewModel(
                key = "transfer-$activityId-${mode.name}",
                factory = TransferViewModel.Factory(
                    queryCache = sessionQueryCache,
                    currentUserId = currentUserId,
                    context = context,
                ),
            )
            val transferState by transferViewModel.uiState.collectAsState()
            val activityDetailState by activityViewModel.detail(activityId).collectAsState()
            val detailLoaded = activityDetailState.detail != null
            val transferWritesEnabled = activityId.isNotBlank() &&
                detailLoaded &&
                canPerformFinancialAction(activityDetailState.detail, currentUserId)
            val transferRouteError = when {
                activityId.isBlank() -> "活动路由参数缺失"
                !detailLoaded && activityDetailState.isLoading -> "正在验证活动权限…"
                !detailLoaded && activityDetailState.errorMessage != null -> activityDetailState.errorMessage
                detailLoaded && !transferWritesEnabled -> "活动已归档、已移除成员，或当前成员无权执行资金操作"
                else -> null
            }
            androidx.compose.runtime.LaunchedEffect(activityId) {
                if (activityId.isNotBlank()) activityViewModel.loadDetail(activityId)
            }
            androidx.compose.runtime.LaunchedEffect(activityId, realtimeState.revisions.activityIdentity) {
                if (activityId.isNotBlank() && realtimeState.activeActivityId == activityId &&
                    realtimeState.revisions.activityIdentity > 0L
                ) {
                    transferViewModel.invalidateActivity(activityId)
                }
            }
            androidx.compose.runtime.LaunchedEffect(activityId, mode) {
                if (activityId.isNotBlank()) {
                    transferViewModel.load(
                        activityId,
                        if (mode == TransferMode.RECEIVE) SettlementDirection.RECEIVE else SettlementDirection.TRANSFER,
                        force = false,
                    )
                }
            }
            androidx.compose.runtime.LaunchedEffect(activityId, mode, realtimeState.revisions.financial) {
                if (realtimeState.revisions.financial > 0L && realtimeState.activeActivityId == activityId) {
                    transferViewModel.invalidateActivity(activityId)
                }
            }
            TransferScreen(
                mode = mode,
                activityId = activityId,
                ledgerUnitId = ledgerUnitId,
                state = transferState.copy(
                    errorMessage = transferRouteError ?: transferState.errorMessage,
                ),
                onBack = { navController.navigateUp() },
                onRetry = {
                    activityViewModel.loadDetail(activityId, force = true)
                    transferViewModel.retry { transferResult ->
                        financialReadViewModel.invalidateAfterWrite(activityId, transferResult.transferId)
                        financialReadViewModel.loadRecords(activityId, force = true)
                        invalidateActivityData(activityId)
                        activityViewModel.loadDetail(activityId, force = true)
                        activityViewModel.refreshHome()
                        navController.navigateUp()
                    }
                },
                onPreview = if (transferWritesEnabled) { draft ->
                    transferViewModel.preview(draft)
                } else null,
                onConfirm = if (transferWritesEnabled) { { draft ->
                    transferViewModel.submit(draft) { transferResult ->
                        haptics.success()
                        financialReadViewModel.invalidateAfterWrite(draft.activityId, transferResult.transferId)
                        financialReadViewModel.loadRecords(draft.activityId, force = true)
                        invalidateActivityData(draft.activityId)
                        activityViewModel.loadDetail(draft.activityId, force = true)
                        activityViewModel.refreshHome()
                        navController.navigateUp()
                    }
                } } else null,
            )
        }
        composable(
            route = SharedLedgerRoutes.FUND_RECORDS_PATTERN,
            arguments = listOf(
                navArgument("activityId") { type = NavType.StringType },
                navArgument("ledgerUnitId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) { backStackEntry ->
            val activityId = backStackEntry.arguments?.getString("activityId").orEmpty()
            if (activityId.isBlank()) {
                ExpenseRouteStatus("活动路由参数缺失", onBack = { navController.navigateUp() })
            } else {
                val ledgerUnitId = backStackEntry.arguments?.getString("ledgerUnitId")
                val activityDetailState by activityViewModel.detail(activityId).collectAsState()
                val prepaymentEnabled = activityDetailState.detail?.summary?.type == ActivityType.Large
                val isActiveEntry = currentBackStackEntry?.id == backStackEntry.id
                androidx.compose.runtime.LaunchedEffect(activityId, isActiveEntry) {
                    if (isActiveEntry) {
                        activityViewModel.loadDetail(activityId)
                        financialReadViewModel.loadRecords(activityId)
                    }
                }
                RegisterBrowseRefresh(backStackEntry, browseRefreshCallbacks) {
                    activityViewModel.loadDetail(activityId, force = true)
                    financialReadViewModel.loadRecords(activityId, force = true)
                }
                androidx.compose.runtime.LaunchedEffect(
                    activityId,
                    realtimeState.revisions.activityIdentity,
                    realtimeState.revisions.financial,
                ) {
                    if (realtimeState.activeActivityId == activityId && realtimeState.revisions.financial > 0L) {
                        financialReadViewModel.invalidateActivity(activityId)
                        financialReadViewModel.loadRecords(activityId, force = true)
                    }
                    if (realtimeState.activeActivityId == activityId && realtimeState.revisions.activityIdentity > 0L) {
                        activityViewModel.loadDetail(activityId, force = true)
                    }
                }
                FundRecordsScreen(
                    activityId = activityId,
                    ledgerUnitId = ledgerUnitId,
                    financialViewModel = financialReadViewModel,
                    prepaymentEnabled = prepaymentEnabled,
                    onBack = { navController.navigateUp() },
                    onRecordClick = { record ->
                        if (record.source == com.ffocalors.sharedledger.domain.financial.FundRecordSource.REFUND_EXPENSE) {
                            record.sourceExpenseId?.let { navController.navigate(SharedLedgerRoutes.expenseDetail(activityId, it)) }
                        } else {
                            navController.navigate(SharedLedgerRoutes.transferDetail(activityId, record.transferId, ledgerUnitId)) {
                                launchSingleTop = true
                            }
                        }
                    },
                    onPrepayment = if (prepaymentEnabled) {
                        { navController.navigate(SharedLedgerRoutes.prepayment(activityId, "fund")) }
                    } else null,
                    onPrepaymentReturn = if (prepaymentEnabled) {
                        { navController.navigate(SharedLedgerRoutes.prepayment(activityId, "return")) }
                    } else null,
                )
            }
        }
        composable(
            route = SharedLedgerRoutes.ACTIVITY_MANAGEMENT_PATTERN,
            arguments = listOf(
                navArgument("activityId") { type = NavType.StringType },
                navArgument("focus") { type = NavType.StringType; nullable = true; defaultValue = null },
            ),
        ) { backStackEntry ->
            val activityId = backStackEntry.arguments?.getString("activityId").orEmpty()
            val focus = backStackEntry.arguments?.getString("focus")
            if (activityId.isBlank()) {
                ExpenseRouteStatus("活动路由参数缺失", onBack = { navController.navigateUp() })
            } else {
                val detailState by activityViewModel.detail(activityId).collectAsState()
                val managementState = activityViewModel.managementState(activityId)
                val actionLoading by activityViewModel.actionLoading.collectAsState()
                val managementMessage by activityViewModel.message.collectAsState()
                androidx.compose.runtime.LaunchedEffect(activityId) {
                    activityViewModel.loadDetail(activityId)
                }
                androidx.compose.runtime.LaunchedEffect(
                    activityId,
                    realtimeState.revisions.activityIdentity,
                    realtimeState.revisions.financial,
                ) {
                    if (realtimeState.activeActivityId == activityId &&
                        (realtimeState.revisions.activityIdentity > 0L || realtimeState.revisions.financial > 0L)
                    ) {
                        invalidateActivityData(activityId)
                        activityViewModel.loadDetail(activityId, force = true)
                    }
                }
                ActivityManagementScreen(
                    activityId = activityId,
                    state = managementState
                        ?: com.ffocalors.sharedledger.ui.screens.ActivityManagementUiState(),
                    isLoading = detailState.isLoading || managementState == null,
                    actionInProgress = actionLoading,
                    errorMessage = detailState.errorMessage,
                    focusParticipants = focus == SharedLedgerRoutes.ACTIVITY_MANAGEMENT_FOCUS_PARTICIPANTS,
                    message = managementMessage,
                    onMessageShown = activityViewModel::clearMessage,
                    onRetry = { activityViewModel.loadDetail(activityId, force = true) },
                    onBackClick = { navController.navigateUp() },
                    onCopyJoinCode = { _, joinCode ->
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        clipboard?.setPrimaryClip(
                            ClipData.newPlainText("SharedLedger 加入码", joinCode.replace(" ", "")),
                        )
                    },
                    onUpdateActivityName = { targetActivityId, name ->
                        if (targetActivityId == activityId) {
                            activityViewModel.updateSettings(
                                activityId = activityId,
                                name = name,
                                multiCurrency = managementState?.multiCurrencyEnabled ?: false,
                            )
                        }
                    },
                    onMultiCurrencyChange = { targetActivityId, enabled ->
                        if (targetActivityId == activityId) {
                            activityViewModel.updateSettings(
                                activityId = activityId,
                                name = managementState?.activityName.orEmpty(),
                                multiCurrency = enabled,
                            )
                        }
                    },
                    onCreateParticipant = { targetActivityId, name ->
                        if (targetActivityId == activityId) {
                            activityViewModel.createParticipant(activityId, name)
                        }
                    },
                    onDeleteParticipant = { targetActivityId, participantId ->
                        if (targetActivityId == activityId) {
                            activityViewModel.deleteParticipant(participantId, activityId)
                        }
                    },
                    onBindParticipant = { targetActivityId, participantId ->
                        if (targetActivityId == activityId) {
                            activityViewModel.bindCurrentUser(activityId, participantId)
                        }
                    },
                    onUnbindParticipant = { targetActivityId ->
                        if (targetActivityId == activityId) {
                            activityViewModel.unbindCurrentUser(activityId)
                        }
                    },
                    onTransferOwnership = { targetActivityId, memberId ->
                        if (targetActivityId == activityId) {
                            activityViewModel.transferCreator(activityId, memberId)
                        }
                    },
                    onRemoveMember = { targetActivityId, memberId ->
                        if (targetActivityId == activityId) {
                            activityViewModel.removeMember(activityId, memberId)
                        }
                    },
                    onArchiveActivity = { targetActivityId ->
                        if (targetActivityId == activityId) {
                            activityViewModel.archiveActivity(activityId) { navController.navigateUp() }
                        }
                    },
                    onUnarchiveActivity = { targetActivityId ->
                        if (targetActivityId == activityId) {
                            activityViewModel.unarchiveActivity(activityId)
                        }
                    },
                    onLeaveActivity = { targetActivityId ->
                        if (targetActivityId == activityId) {
                            activityViewModel.removeMember(activityId, currentUserId)
                            navController.navigateUp()
                        }
                    },
                    onDeleteActivity = { targetActivityId ->
                        if (targetActivityId == activityId) {
                            activityViewModel.deleteActivity(activityId) { navController.navigateUp() }
                        }
                    },
                    onRestoreSubActivity = { targetActivityId, ledgerUnitId ->
                        if (targetActivityId == activityId) {
                            activityViewModel.restoreSubActivity(activityId, ledgerUnitId)
                        }
                    },
                )
            }
        }
        composable(
            route = SharedLedgerRoutes.EXPENSE_DETAIL_PATTERN,
            arguments = listOf(
                navArgument("expenseId") { type = NavType.StringType },
                navArgument("activityId") { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument("ledgerUnitId") { type = NavType.StringType; nullable = true; defaultValue = null },
            ),
            enterTransition = { DetailEnterTransition },
            exitTransition = { DetailExitTransition },
            popEnterTransition = { DetailPopEnterTransition },
            popExitTransition = { DetailPopExitTransition },
        ) { backStackEntry ->
            val expenseId = backStackEntry.arguments?.getString("expenseId").orEmpty()
            val routeActivityId = backStackEntry.arguments?.getString("activityId")
            val routeLedgerUnitId = backStackEntry.arguments?.getString("ledgerUnitId")
            val state by expenseViewModel.detailState(expenseId).collectAsState()
            val expenseFormState by expenseViewModel.form.collectAsState()
            val activityIdForDetail = routeActivityId ?: state.detail?.ledgerUnit?.activityId.orEmpty()
            val attachmentLedgerUnitId = routeLedgerUnitId ?: state.detail?.ledgerUnit?.id.orEmpty()
            val activityState by activityViewModel.detail(activityIdForDetail).collectAsState()
            val attachmentViewModel: AttachmentViewModel = viewModel(
                key = "attachments-expense-detail-$activityIdForDetail-$expenseId",
                factory = AttachmentViewModel.Factory(queryCache = sessionQueryCache),
            )
            val attachmentState by attachmentViewModel.uiState.collectAsState()
            val attachmentScope = androidx.compose.runtime.rememberCoroutineScope()
            var attachmentMessage by remember { mutableStateOf<String?>(null) }
            var attachmentPreview by remember { mutableStateOf<Pair<String, ByteArray>?>(null) }
            fun refreshExpenseDetailAttachments() {
                if (activityIdForDetail.isNotBlank() && attachmentLedgerUnitId.isNotBlank()) {
                    attachmentViewModel.invalidateExpenseAttachments(activityIdForDetail, expenseId)
                    attachmentViewModel.loadExpense(activityIdForDetail, attachmentLedgerUnitId, expenseId)
                }
            }
            androidx.compose.runtime.LaunchedEffect(expenseId, realtimeState.revisions.expense, realtimeState.revisions.financial) {
                if (realtimeState.activeActivityId == activityIdForDetail &&
                    (realtimeState.revisions.expense > 0L || realtimeState.revisions.financial > 0L)
                ) {
                    if (activityIdForDetail.isNotBlank()) expenseViewModel.invalidateActivity(activityIdForDetail)
                    expenseViewModel.loadDetail(expenseId, force = true)
                }
            }
            androidx.compose.runtime.LaunchedEffect(expenseId, activityIdForDetail, realtimeState.revisions.activityIdentity, realtimeState.revisions.financial) {
                if (realtimeState.activeActivityId == activityIdForDetail &&
                    (realtimeState.revisions.activityIdentity > 0L || realtimeState.revisions.financial > 0L)
                ) {
                    if (activityIdForDetail.isNotBlank()) activityViewModel.invalidateActivity(activityIdForDetail)
                    activityViewModel.loadDetail(activityIdForDetail, force = true)
                }
            }
            androidx.compose.runtime.LaunchedEffect(expenseId, activityIdForDetail, attachmentLedgerUnitId, realtimeState.revisions.attachment) {
                if (realtimeState.revisions.attachment > 0L &&
                    activityIdForDetail.isNotBlank() && attachmentLedgerUnitId.isNotBlank() &&
                    canReloadExternalAttachments(attachmentState)
                ) {
                    attachmentViewModel.invalidateExpenseAttachments(activityIdForDetail, expenseId)
                    attachmentViewModel.loadExpense(activityIdForDetail, attachmentLedgerUnitId, expenseId)
                }
            }
            val isActiveEntry = currentBackStackEntry?.id == backStackEntry.id
            androidx.compose.runtime.LaunchedEffect(expenseId, activityIdForDetail, attachmentLedgerUnitId, isActiveEntry) {
                if (isActiveEntry) {
                    expenseViewModel.loadDetail(expenseId)
                    if (activityIdForDetail.isNotBlank()) activityViewModel.loadDetail(activityIdForDetail)
                    if (activityIdForDetail.isNotBlank() && attachmentLedgerUnitId.isNotBlank()) {
                        attachmentViewModel.loadExpense(activityIdForDetail, attachmentLedgerUnitId, expenseId)
                    }
                }
            }
            RegisterBrowseRefresh(backStackEntry, browseRefreshCallbacks) {
                expenseViewModel.loadDetail(expenseId, force = true)
                if (activityIdForDetail.isNotBlank()) activityViewModel.loadDetail(activityIdForDetail, force = true)
                if (activityIdForDetail.isNotBlank() && attachmentLedgerUnitId.isNotBlank() &&
                    canReloadExternalAttachments(attachmentState)
                ) {
                    attachmentViewModel.invalidateExpenseAttachments(activityIdForDetail, expenseId)
                    attachmentViewModel.loadExpense(activityIdForDetail, attachmentLedgerUnitId, expenseId)
                }
            }
            androidx.compose.runtime.LaunchedEffect(activityState.detail) {
                attachmentViewModel.writesEnabled = isActivityWritable(activityState.detail)
            }
            val detail = state.detail
            if (state.isLoading) {
                ExpenseRouteStatus("正在加载账单详情…", onBack = { navController.navigateUp() })
            } else if (state.errorMessage != null || detail == null) {
                ExpenseRouteStatus(state.errorMessage ?: "账单不存在或已被删除", onBack = { navController.navigateUp() })
            } else {
                val activityId = routeActivityId ?: detail.ledgerUnit.activityId
                val ledgerUnitId = routeLedgerUnitId ?: detail.ledgerUnit.id
                val activityWritable = isActivityWritable(activityState.detail)
                val currentParticipantId = activityState.detail?.members
                    ?.firstOrNull { it.userId == currentUserId }
                    ?.claimedParticipantId
                ExpenseDetailScreen(
                    uiState = detail.toUiState(currentParticipantId, activityState.detail?.participants.orEmpty()).copy(
                        actionMessage = state.actionMessage,
                        attachments = attachmentState.toExpenseDetailUiState { item -> canDeleteAttachment(item, activityState.detail, currentUserId) },
                        attachmentMessage = attachmentMessage
                            ?: attachmentState.errorMessage
                            ?: "正在加载附件…".takeIf { attachmentState.isLoading },
                    ),
                    onBack = { navController.navigateUp() },
                    onEdit = if (activityWritable) { { id -> requireParticipantBinding(activityId) {
                        navController.navigate(SharedLedgerRoutes.newExpense(activityId, ledgerUnitId, ExpenseFormRouteMode.EDIT, id))
                    } } } else null,
                    onVoid = if (activityWritable && !detail.expense.financialLocked) { { id -> requireParticipantBinding(activityId) { expenseViewModel.delete(id) } } } else null,
                    onAddRefund = if (activityWritable) { { id -> requireParticipantBinding(activityId) {
                        navController.navigate(SharedLedgerRoutes.newExpense(activityId, ledgerUnitId, ExpenseFormRouteMode.REFUND, id))
                    } } } else null,
                    onRefreshConfirmation = if (
                        expenseFormState.writeState == com.ffocalors.sharedledger.data.expense.ExpenseWriteState.UNKNOWN &&
                        activityId.isNotBlank() && ledgerUnitId.isNotBlank()
                    ) {
                        {
                            expenseViewModel.recoverFromUnknownWrite(activityId, ledgerUnitId, expenseId)
                        }
                    } else null,
                    onAttachmentClick = { _, attachmentId ->
                        attachmentMessage = "正在加载附件…"
                        attachmentScope.launch {
                            attachmentViewModel.downloadReady(attachmentId).fold(
                                onSuccess = { bytes ->
                                    val item = attachmentState.items.firstOrNull { it.clientId == attachmentId }
                                    attachmentPreview = (item?.fileName ?: "附件") to bytes
                                    attachmentMessage = null
                                },
                                onFailure = { attachmentMessage = it.message ?: "附件加载失败" },
                            )
                        }
                    },
                    onAttachmentDelete = if (activityWritable) { { _, attachmentId ->
                        attachmentScope.launch {
                            when (val result = attachmentViewModel.deleteAttachment(attachmentId)) {
                                is com.ffocalors.sharedledger.ui.attachment.AttachmentWriteResult.Accepted -> {
                                    attachmentMessage = null
                                    refreshExpenseDetailAttachments()
                                }
                                is com.ffocalors.sharedledger.ui.attachment.AttachmentWriteResult.RejectedArchived -> attachmentMessage = result.message
                                is com.ffocalors.sharedledger.ui.attachment.AttachmentWriteResult.Failed -> attachmentMessage = result.message
                                else -> attachmentMessage = "附件删除失败"
                            }
                        }
                    } } else null,
                )
            }
            attachmentPreview?.let { (fileName, bytes) ->
                AttachmentImagePreviewDialog(bytes = bytes, filename = fileName, onDismiss = { attachmentPreview = null })
            }
        }
        composable(
            route = SharedLedgerRoutes.TRANSFER_DETAIL_PATTERN,
            arguments = listOf(
                navArgument("activityId") { type = NavType.StringType },
                navArgument("transferId") { type = NavType.StringType },
                navArgument("ledgerUnitId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
            enterTransition = { DetailEnterTransition },
            exitTransition = { DetailExitTransition },
            popEnterTransition = { DetailPopEnterTransition },
            popExitTransition = { DetailPopExitTransition },
        ) { backStackEntry ->
            val activityId = backStackEntry.arguments?.getString("activityId").orEmpty()
            val ledgerUnitId = backStackEntry.arguments?.getString("ledgerUnitId")
            val transferId = backStackEntry.arguments?.getString("transferId").orEmpty()
            if (activityId.isBlank() || transferId.isBlank()) {
                ExpenseRouteStatus("资金记录路由参数缺失", onBack = { navController.navigateUp() })
            } else {
                val activityDetailState by activityViewModel.detail(activityId).collectAsState()
                val financialWritesEnabled = canPerformFinancialAction(activityDetailState.detail, currentUserId)
                androidx.compose.runtime.LaunchedEffect(activityId) {
                    activityViewModel.loadDetail(activityId)
                }
                androidx.compose.runtime.LaunchedEffect(activityId, realtimeState.revisions.activityIdentity) {
                    if (realtimeState.activeActivityId == activityId && realtimeState.revisions.activityIdentity > 0L) {
                        financialReadViewModel.invalidateActivity(activityId)
                        activityViewModel.invalidateActivity(activityId)
                        activityViewModel.loadDetail(activityId, force = true)
                    }
                }
                FinancialRecordDetailRoute(
                    activityId = activityId,
                    transferId = transferId,
                    ledgerUnitId = ledgerUnitId,
                    externalRefreshToken = realtimeState.revisions.financial,
                    writesEnabled = financialWritesEnabled,
                    repository = financialRepository,
                    financialViewModel = financialReadViewModel,
                    currentParticipantId = activityDetailState.detail?.members
                        ?.firstOrNull { it.userId == currentUserId }
                        ?.claimedParticipantId,
                    onBack = { navController.navigateUp() },
                    onRecreateCorrectRecord = {
                        navController.navigate(SharedLedgerRoutes.transfer(activityId, TransferRouteMode.TRANSFER, ledgerUnitId))
                    },
                )
            }
        }
        composable(
            route = SharedLedgerRoutes.PREPAYMENT_PATTERN,
            arguments = listOf(
                navArgument("activityId") { type = NavType.StringType },
                navArgument("mode") { type = NavType.StringType; defaultValue = "fund" },
            ),
        ) { backStackEntry ->
            val activityId = backStackEntry.arguments?.getString("activityId").orEmpty()
            val mode = if (backStackEntry.arguments?.getString("mode") == "return") PrepaymentMode.RETURN else PrepaymentMode.FUND
            val activityDetailState by activityViewModel.detail(activityId).collectAsState()
            val isLargeActivity = activityDetailState.detail?.summary?.type == ActivityType.Large
            // FUND is an activity-level operation; the selected payer/holder need not be
            // the current user's claimed participant. RETURN keeps the existing actor gate.
            val financialWritesEnabled = isLargeActivity && if (mode == PrepaymentMode.FUND) {
                activityDetailState.detail?.let { it.summary.archivedAt == null } == true
            } else {
                canPerformFinancialAction(activityDetailState.detail, currentUserId)
            }
            val contextState by financialReadViewModel.contextState(activityId).collectAsState()
            var submitting by remember(activityId) { mutableStateOf(false) }
            var actionError by remember(activityId) { mutableStateOf<String?>(null) }
            var actionNotice by remember(activityId) { mutableStateOf<String?>(null) }
            var prepaymentPreview by remember(activityId) { mutableStateOf<com.ffocalors.sharedledger.data.financial.PrepaymentPreview?>(null) }
            val prepaymentParityChecker = remember {
                if (com.ffocalors.sharedledger.BuildConfig.DEBUG) {
                    com.ffocalors.sharedledger.ui.debug.LocalPreviewParityChecker(enabled = true)
                } else {
                    null
                }
            }
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            androidx.compose.runtime.LaunchedEffect(activityId) {
                if (activityId.isNotBlank()) {
                    activityViewModel.loadDetail(activityId)
                }
            }
            androidx.compose.runtime.LaunchedEffect(activityId, isLargeActivity) {
                if (activityId.isNotBlank() && isLargeActivity) {
                    financialReadViewModel.loadContext(activityId)
                } else {
                    prepaymentPreview = null
                    actionError = null
                }
            }
            var prepaymentFormMounted by rememberSaveable(activityId, mode.name) {
                mutableStateOf(false)
            }
            if (contextState.data != null && isLargeActivity && financialWritesEnabled) {
                prepaymentFormMounted = true
            }
            // 预存表单页不在切后台返回或 Realtime 推送时强刷覆盖界面，仅作废后台缓存
            androidx.compose.runtime.LaunchedEffect(activityId, isLargeActivity, realtimeState.revisions.financial) {
                if (isLargeActivity && realtimeState.activeActivityId == activityId && realtimeState.revisions.financial > 0L) {
                    financialReadViewModel.invalidateActivity(activityId)
                }
            }
            if (!prepaymentFormMounted && activityId.isBlank()) {
                ExpenseRouteStatus("活动路由参数缺失", onBack = { navController.navigateUp() })
            } else if (!prepaymentFormMounted && activityDetailState.isLoading) {
                ExpenseRouteStatus("正在验证活动权限…", onBack = { navController.navigateUp() })
            } else if (!prepaymentFormMounted && activityDetailState.errorMessage != null) {
                ExpenseRouteStatus(activityDetailState.errorMessage ?: "活动详情加载失败", onBack = { navController.navigateUp() })
            } else if (!prepaymentFormMounted && activityDetailState.detail == null) {
                ExpenseRouteStatus("正在验证活动权限…", onBack = { navController.navigateUp() })
            } else if (!prepaymentFormMounted && !isLargeActivity) {
                ExpenseRouteStatus("普通活动不支持预存", onBack = { navController.navigateUp() })
            } else if (!prepaymentFormMounted && !financialWritesEnabled) {
                ExpenseRouteStatus("活动已归档或当前成员无权执行预存操作", onBack = { navController.navigateUp() })
            } else {
                val readOnlyError = if (activityDetailState.detail != null && (!isLargeActivity || !financialWritesEnabled)) {
                    "活动已归档或当前成员无权执行预存操作"
                } else {
                    null
                }
                PrepaymentScreen(
                    mode = mode,
                    context = contextState.data,
                    isLoading = contextState.isLoading,
                    isSubmitting = submitting,
                    errorMessage = actionError
                        ?: readOnlyError
                        ?: contextState.errorMessage
                        ?: activityDetailState.errorMessage,
                    noticeMessage = actionNotice,
                    onRetry = { financialReadViewModel.loadContext(activityId, force = true) },
                    onBack = { navController.navigateUp() },
                    preview = prepaymentPreview,
                    onPreviewRequested = { ownerId, custodianId, amount, currency, onBehalfOfParticipantId ->
                        val contextValue = contextState.data
                        if (contextValue == null) {
                            prepaymentPreview = null
                        } else {
                            when (
                                val local = com.ffocalors.sharedledger.domain.settlement.LocalPrepaymentPreviewEngine.preview(
                                    context = contextValue,
                                    ownerParticipantId = ownerId,
                                    custodianParticipantId = custodianId,
                                    amount = amount,
                                    currency = currency,
                                )
                            ) {
                                is com.ffocalors.sharedledger.domain.settlement.LocalPrepaymentPreviewResult.Ready -> {
                                    prepaymentPreview = local.preview
                                    prepaymentParityChecker?.checkPrepayment(
                                        scope = scope,
                                        repository = financialRepository,
                                        input = PrepaymentInput(
                                            activityId = activityId,
                                            ownerParticipantId = ownerId,
                                            custodianParticipantId = custodianId,
                                            amount = amount,
                                            occurredAt = Instant.now().toString(),
                                            onBehalfOfParticipantId = onBehalfOfParticipantId.takeIf { mode == PrepaymentMode.RETURN },
                                            currency = currency,
                                            sourceFinancialVersion = contextValue.financialVersion,
                                        ),
                                        localPreview = local.preview,
                                    )
                                }
                                is com.ffocalors.sharedledger.domain.settlement.LocalPrepaymentPreviewResult.Rejected -> {
                                    prepaymentPreview = null
                                }
                            }
                        }
                    },
                    onSubmit = { ownerId, custodianId, amount, currency, onBehalfOfParticipantId ->
                    val endpointIds = setOf(ownerId, custodianId)
                    val contextValue = contextState.data
                    val currentIsParty = contextValue?.currentParticipantId in endpointIds
                    val validOnBehalf = if (mode == PrepaymentMode.FUND) {
                        true
                    } else {
                        contextValue != null && when {
                            onBehalfOfParticipantId == null -> currentIsParty
                            else -> contextValue.canActOnBehalf &&
                                onBehalfOfParticipantId in endpointIds &&
                                contextValue.unclaimedParticipants.any { it.participantId == onBehalfOfParticipantId }
                        }
                    }
                    if (ownerId == custodianId) {
                        actionError = "预存所有者和保管人不能是同一位参与人"
                    } else if (mode == PrepaymentMode.RETURN && !validOnBehalf) {
                        actionError = "请选择有效的代记参与人"
                    } else if (!submitting) {
                        submitting = true
                        actionError = null
                        actionNotice = null
                        val previewVersion = prepaymentPreview
                            ?.takeIf {
                                it.ownerParticipantId == ownerId &&
                                    it.custodianParticipantId == custodianId &&
                                    it.currency.equals(currency, ignoreCase = true) &&
                                    it.requestedAmount == amount
                            }
                        val input = PrepaymentInput(
                            activityId = activityId,
                            ownerParticipantId = ownerId,
                            custodianParticipantId = custodianId,
                            amount = amount,
                            occurredAt = Instant.now().toString(),
                            onBehalfOfParticipantId = onBehalfOfParticipantId.takeIf { mode == PrepaymentMode.RETURN },
                            currency = currency,
                            sourceFinancialVersion = previewVersion?.financialVersion ?: contextValue?.financialVersion,
                        )
                        scope.launch {
                            val result = if (mode == PrepaymentMode.FUND) financialRepository.createPrepayment(input) else financialRepository.createPrepaymentReturn(input)
                            submitting = false
                            if (result.isSuccess) {
                                financialReadViewModel.invalidateAfterWrite(activityId, result.value?.transferId)
                                financialReadViewModel.loadRecords(activityId, force = true)
                                invalidateActivityData(activityId)
                                activityViewModel.loadDetail(activityId, force = true)
                                activityViewModel.refreshHome()
                                navController.navigate(SharedLedgerRoutes.transferDetail(activityId, result.value!!.transferId)) {
                                    popUpTo(SharedLedgerRoutes.PREPAYMENT_PATTERN) { inclusive = true }
                                }
                            } else if (result.isCommitted && result.committedOperationId != null) {
                                financialReadViewModel.invalidateAfterWrite(activityId, result.committedOperationId)
                                financialReadViewModel.loadRecords(activityId, force = true)
                                invalidateActivityData(activityId)
                                activityViewModel.loadDetail(activityId, force = true)
                                activityViewModel.refreshHome()
                                navController.navigate(SharedLedgerRoutes.transferDetail(activityId, result.committedOperationId)) {
                                    popUpTo(SharedLedgerRoutes.PREPAYMENT_PATTERN) { inclusive = true }
                                }
                            } else {
                                if (result.isUnknown) financialReadViewModel.invalidateActivity(activityId)
                                val isVersionMismatch = result.isStaleVersion ||
                                    listOf("version", "版本", "过期", "最新").any { token -> result.errorMessage.orEmpty().contains(token, ignoreCase = true) }
                                if (isVersionMismatch) {
                                    actionError = null
                                    actionNotice = com.ffocalors.sharedledger.ui.transfer.STALE_VERSION_RECALCULATED_MESSAGE
                                    financialReadViewModel.loadContext(activityId, force = true)
                                } else {
                                    actionError = result.errorMessage
                                }
                            }
                        }
                    }
                    },
                )
            }
        }
        composable(
            route = SharedLedgerRoutes.FINAL_SETTLEMENT_PATTERN,
            arguments = listOf(navArgument("activityId") { type = NavType.StringType }),
        ) { backStackEntry ->
            val activityId = backStackEntry.arguments?.getString("activityId").orEmpty()
            val activityDetailState by activityViewModel.detail(activityId).collectAsState()
            val financialWritesEnabled = canRecordFinalSettlement(activityDetailState.detail, currentUserId)
            var settlementMode by remember(activityId) { mutableStateOf(FinalSettlementMode.BASE_UNIFIED) }
            val previewState by financialReadViewModel.previewState(activityId, settlementMode).collectAsState()
            val latestSettlementMode by rememberUpdatedState(settlementMode)
            var submitting by remember(activityId) { mutableStateOf(false) }
            var actionError by remember(activityId) { mutableStateOf<String?>(null) }
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            val isActiveEntry = currentBackStackEntry?.id == backStackEntry.id
            androidx.compose.runtime.LaunchedEffect(activityId, isActiveEntry) {
                if (isActiveEntry && activityId.isNotBlank()) {
                    activityViewModel.loadDetail(activityId)
                    financialReadViewModel.loadSettlementPreview(activityId, latestSettlementMode)
                }
            }
            RegisterBrowseRefresh(backStackEntry, browseRefreshCallbacks) {
                if (activityId.isNotBlank()) {
                    activityViewModel.loadDetail(activityId, force = true)
                    financialReadViewModel.loadSettlementPreview(activityId, latestSettlementMode, force = true)
                }
            }
            androidx.compose.runtime.LaunchedEffect(activityId, realtimeState.revisions.financial) {
                if (realtimeState.activeActivityId == activityId && realtimeState.revisions.financial > 0L) {
                    financialReadViewModel.invalidateActivity(activityId)
                    financialReadViewModel.loadSettlementPreview(activityId, latestSettlementMode, force = true)
                }
            }
            val isRefreshing = previewState.isRefreshing
            val latestIsRefreshing by rememberUpdatedState(isRefreshing)
            androidx.compose.runtime.LaunchedEffect(
                activityId,
                settlementMode,
                previewState.isLoading,
                previewState.isRefreshing,
                previewState.data,
                previewState.errorMessage,
            ) {
                // An action error belongs to the snapshot that was visible when the action
                // failed. Once the preview has completed successfully, the UI is showing a new
                // authoritative snapshot and must not keep the old error page pinned above it.
                if (!previewState.isLoading &&
                    !previewState.isRefreshing &&
                    previewState.data != null &&
                    previewState.errorMessage == null
                ) {
                    actionError = null
                }
            }
            val suggestions = previewState.data.orEmpty().map { item ->
                        FinalSettlementSuggestionUi(
                            id = item.id,
                            fromParticipantId = item.from.participantId,
                            toParticipantId = item.to.participantId,
                            from = com.ffocalors.sharedledger.ui.components.ParticipantUiModel(
                                item.from.displayName,
                                if (item.from.claimedUserId != null) com.ffocalors.sharedledger.ui.theme.AvatarBackground.Bound(item.from.avatarStyle, item.from.claimedUserId)
                                else com.ffocalors.sharedledger.ui.theme.AvatarBackground.Unbound(item.from.participantId),
                            ),
                            to = com.ffocalors.sharedledger.ui.components.ParticipantUiModel(
                                item.to.displayName,
                                if (item.to.claimedUserId != null) com.ffocalors.sharedledger.ui.theme.AvatarBackground.Bound(item.to.avatarStyle, item.to.claimedUserId)
                                else com.ffocalors.sharedledger.ui.theme.AvatarBackground.Unbound(item.to.participantId),
                            ),
                            amount = item.amount,
                            currency = item.currency,
                            ordinaryAmount = item.ordinaryAmount,
                            prepaymentReturnAmount = item.prepaymentReturnAmount,
                            sourceFinancialVersion = item.sourceFinancialVersion,
                            mode = item.mode,
                            planNo = item.planNo,
                            pathNo = item.pathNo,
                            hopNo = item.hopNo,
                        )
                    }
            val error = actionError ?: previewState.errorMessage
            val loading = previewState.isLoading && previewState.data == null
            if (activityId.isBlank()) {
                ExpenseRouteStatus("活动路由参数缺失", onBack = { navController.navigateUp() })
            } else if (activityDetailState.isLoading) {
                ExpenseRouteStatus("正在验证活动权限…", onBack = { navController.navigateUp() })
            } else if (activityDetailState.errorMessage != null) {
                ExpenseRouteStatus(activityDetailState.errorMessage ?: "活动详情加载失败", onBack = { navController.navigateUp() })
            } else if (!financialWritesEnabled) {
                ExpenseRouteStatus("活动已归档或当前成员无权执行最终结算", onBack = { navController.navigateUp() })
            } else {
                FinalSettlementScreen(
                    activityId = activityId,
                    onBack = { navController.navigateUp() },
                    suggestions = suggestions,
                    isLoading = loading,
                    isRefreshing = isRefreshing,
                    errorMessage = error,
                    onRetry = {
                        actionError = null
                        financialReadViewModel.loadSettlementPreview(activityId, latestSettlementMode, force = true)
                    },
                    mode = settlementMode,
                    onModeChange = { mode ->
                        if (mode != latestSettlementMode) {
                            actionError = null
                            settlementMode = mode
                            financialReadViewModel.loadSettlementPreview(activityId, mode, force = true)
                        }
                    },
                    onFinalize = { request ->
                        if (!submitting) {
                            when {
                                latestIsRefreshing -> {
                                    actionError = "正在刷新最新结算方案，请稍候。"
                                }
                                !request.matchesSettlementScope(activityId, latestSettlementMode) -> {
                                    actionError = "当前结算方案已发生变化，请重新查看最新方案。"
                                    financialReadViewModel.loadSettlementPreview(activityId, latestSettlementMode, force = true)
                                }
                                !request.isValid() -> {
                                    actionError = "当前结算项目数据不完整，请重新读取方案。"
                                    financialReadViewModel.loadSettlementPreview(activityId, latestSettlementMode, force = true)
                                }
                                else -> {
                                    actionError = null
                                    submitting = true
                                    scope.launch {
                                        // This object is reconstructed solely from the immutable
                                        // click request. Do not look up a mutable/recomposed UI
                                        // suggestion by id here; the RPC validates the source
                                        // financial version and current plan atomically.
                                        val remoteItem = FinalSettlementSuggestion(
                                            id = request.previewItemId,
                                            activityId = request.activityId,
                                            from = com.ffocalors.sharedledger.domain.financial.ParticipantInfo(
                                                request.fromParticipantId,
                                                request.fromParticipantName,
                                            ),
                                            to = com.ffocalors.sharedledger.domain.financial.ParticipantInfo(
                                                request.toParticipantId,
                                                request.toParticipantName,
                                            ),
                                            amount = request.amount,
                                            ordinaryAmount = request.ordinaryAmount,
                                            prepaymentReturnAmount = request.prepaymentReturnAmount,
                                            currency = request.currency,
                                            sourceFinancialVersion = request.sourceFinancialVersion,
                                            mode = request.mode,
                                            planNo = request.planNo,
                                            pathNo = request.pathNo,
                                            hopNo = request.hopNo,
                                        )
                                        val written = financialRepository.executeFinalSettlement(remoteItem, Instant.now().toString())
                                        submitting = false
                                        if (written.isSuccess) {
                                            financialReadViewModel.invalidateAfterWrite(activityId, written.value?.transferId)
                                            financialReadViewModel.loadRecords(activityId, force = true)
                                            financialReadViewModel.loadSettlementPreview(activityId, latestSettlementMode, force = true)
                                            invalidateActivityData(activityId)
                                            activityViewModel.loadDetail(activityId, force = true)
                                            activityViewModel.refreshHome()
                                            navController.navigate(SharedLedgerRoutes.transferDetail(activityId, written.value!!.transferId)) {
                                                popUpTo(SharedLedgerRoutes.FINAL_SETTLEMENT_PATTERN) { inclusive = true }
                                                launchSingleTop = true
                                            }
                                        } else if (written.isCommitted && written.committedOperationId != null) {
                                            financialReadViewModel.invalidateAfterWrite(activityId, written.committedOperationId)
                                            financialReadViewModel.loadRecords(activityId, force = true)
                                            financialReadViewModel.loadSettlementPreview(activityId, latestSettlementMode, force = true)
                                            invalidateActivityData(activityId)
                                            activityViewModel.loadDetail(activityId, force = true)
                                            activityViewModel.refreshHome()
                                            navController.navigate(SharedLedgerRoutes.transferDetail(activityId, written.committedOperationId)) {
                                                popUpTo(SharedLedgerRoutes.FINAL_SETTLEMENT_PATTERN) { inclusive = true }
                                                launchSingleTop = true
                                            }
                                        } else {
                                            if (written.isUnknown) financialReadViewModel.invalidateActivity(activityId)
                                            actionError = written.errorMessage
                                            financialReadViewModel.loadSettlementPreview(activityId, latestSettlementMode, force = true)
                                        }
                                    }
                                }
                            }
                        }
                    },
                )
            }
        }
    }
    com.ffocalors.sharedledger.ui.agent.AgentAssistantHost(
        backStackEntry = currentBackStackEntry,
        currentUserId = currentUserId,
        activityViewModel = activityViewModel,
        modifier = Modifier.fillMaxSize(),
    )
    }
}

internal fun canReloadExternalAttachments(state: AttachmentUiState): Boolean =
    !state.isWriting && state.items.none { item ->
        item.bytes != null || item.pendingUpload != null || item.deleteRecovery != null
    }

@Composable
private fun ExpenseRouteStatus(message: String, onBack: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(SharedLedgerSpacing.Large),
        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(SharedLedgerSpacing.Medium, androidx.compose.ui.Alignment.CenterVertically),
    ) {
        if (message.startsWith("正在")) CircularProgressIndicator()
        Text(message, style = SharedLedgerTextStyles.BodySecondary)
        SharedLedgerButton("返回", onBack, tone = SharedLedgerButtonTone.Neutral)
    }
}

@Composable
private fun FinancialRecordDetailRoute(
    activityId: String,
    transferId: String,
    ledgerUnitId: String?,
    externalRefreshToken: Long = 0L,
    writesEnabled: Boolean,
    repository: FinancialRecordRepository,
    financialViewModel: FinancialReadViewModel,
    currentParticipantId: String?,
    onBack: () -> Unit,
    onRecreateCorrectRecord: () -> Unit,
) {
    var actionError by remember(activityId, transferId) { mutableStateOf<String?>(null) }
    var isSubmitting by remember(activityId, transferId) { mutableStateOf(false) }
    val detailState by financialViewModel.detailState(activityId, transferId).collectAsState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    fun handleFinancialActionResult(result: FinancialWriteResult<*>) {
        actionError = result.errorMessage
        if (result.isSuccess || result.isCommitted || result.isUnknown) {
            financialViewModel.invalidateAfterWrite(activityId, transferId)
            financialViewModel.loadDetail(activityId, transferId, force = true)
        }
    }

    androidx.compose.runtime.LaunchedEffect(activityId, transferId) {
        financialViewModel.loadDetail(activityId, transferId)
    }
    androidx.compose.runtime.LaunchedEffect(activityId, transferId, externalRefreshToken) {
        if (externalRefreshToken > 0L) {
            financialViewModel.invalidateTransfer(activityId, transferId)
            financialViewModel.loadDetail(activityId, transferId, force = true)
        }
    }

    when {
        detailState.data == null && detailState.isLoading -> FinancialStateScreen("正在加载资金记录详情…", onBack)
        detailState.data == null -> FinancialErrorScreen(detailState.errorMessage ?: "资金记录不存在或已被删除", onBack) {
            financialViewModel.loadDetail(activityId, transferId, force = true)
        }
        else -> {
            val record = detailState.data!!
            TransferDetailScreen(
                uiState = TransferDetailUiState(
                    record = record,
                    activityId = activityId,
                    transferId = transferId,
                    ledgerUnitId = ledgerUnitId,
                    errorMessage = actionError ?: detailState.errorMessage,
                    currentParticipantId = currentParticipantId,
                    currentParticipantName = currentParticipantId?.let { participantId ->
                        listOf(record.from, record.to).firstOrNull { it.participantId == participantId }?.displayName
                    },
                ),
                onBack = onBack,
                onAddDispute = if (writesEnabled) { { _, note ->
                    if (currentParticipantId == null) {
                        actionError = "当前用户不是这笔记录的交易双方"
                    } else if (!isSubmitting) {
                        isSubmitting = true
                        scope.launch {
                            val result = repository.addDispute(activityId, transferId, currentParticipantId!!, note)
                            isSubmitting = false
                            handleFinancialActionResult(result)
                        }
                    }
                } } else null,
                onResolveDispute = if (writesEnabled) { { disputeId ->
                    if (!isSubmitting) {
                        isSubmitting = true
                        scope.launch {
                            val result = repository.resolveDispute(activityId, disputeId)
                            isSubmitting = false
                            handleFinancialActionResult(result)
                        }
                    }
                } } else null,
                onVoid = if (writesEnabled) { { _, reason ->
                    if (!isSubmitting) {
                        isSubmitting = true
                        scope.launch {
                            val result = repository.void(activityId, transferId, reason)
                            isSubmitting = false
                            handleFinancialActionResult(result)
                        }
                    }
                } } else null,
                onRecreateCorrectRecord = if (writesEnabled) { { _: String -> onRecreateCorrectRecord() } } else null,
            )
        }
    }
}

@Composable
private fun FinancialStateScreen(message: String, onBack: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(SharedLedgerSpacing.Large),
        verticalArrangement = Arrangement.spacedBy(SharedLedgerSpacing.Medium),
    ) {
        Text(message, style = SharedLedgerTextStyles.BodySecondary)
        CircularProgressIndicator()
        SharedLedgerButton("返回", onBack, tone = SharedLedgerButtonTone.Neutral)
    }
}

@Composable
private fun FinancialErrorScreen(message: String, onBack: () -> Unit, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(SharedLedgerSpacing.Large),
        verticalArrangement = Arrangement.spacedBy(SharedLedgerSpacing.Medium),
    ) {
        Text("资金记录加载失败", style = SharedLedgerTextStyles.PageTitle)
        Text(message, style = SharedLedgerTextStyles.BodySecondary)
        SharedLedgerButton("重试", onRetry, tone = SharedLedgerButtonTone.SoftPrimary)
        SharedLedgerButton("返回", onBack, tone = SharedLedgerButtonTone.Neutral)
    }
}

internal fun canPerformFinancialAction(
    detail: com.ffocalors.sharedledger.data.activity.ActivityDetail?,
    currentUserId: String,
): Boolean = detail?.let { activity ->
    activity.summary.archivedAt == null && (
        activity.summary.createdBy == currentUserId ||
            activity.members.any { member ->
                member.userId == currentUserId && member.claimedParticipantId != null
            }
        )
} == true

/** Final settlement records belong to the activity's participant plan, not a claimed account. */
internal fun canRecordFinalSettlement(
    detail: com.ffocalors.sharedledger.data.activity.ActivityDetail?,
    currentUserId: String,
): Boolean = detail?.let { activity ->
    activity.summary.archivedAt == null && (
        activity.summary.createdBy == currentUserId ||
            activity.members.any { member -> member.userId == currentUserId }
        )
} == true

internal fun isActivityWritable(
    detail: com.ffocalors.sharedledger.data.activity.ActivityDetail?,
): Boolean = detail != null && detail.summary.archivedAt == null

private fun canDeleteAttachment(
    item: AttachmentClientItem,
    detail: com.ffocalors.sharedledger.data.activity.ActivityDetail?,
    currentUserId: String,
): Boolean = item.metadata == null ||
    item.metadata.uploadedBy == currentUserId ||
    detail?.summary?.createdBy == currentUserId
