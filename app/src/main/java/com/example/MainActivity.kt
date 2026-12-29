package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CompareArrows
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ShoppingBasket
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ShoppingBasket
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.performSignOut
import com.example.data.GuestLocalStore
import com.example.data.MarketRepository
import com.example.data.ShoppingItem
import com.example.data.UiState
import com.example.data.configureAppCheck
import com.example.ui.AddItemSheet
import com.example.ui.AuthScreen
import com.example.ui.CompareScreen
import com.example.ui.CreateListDialog
import com.example.ui.EditItemPricesSheet
import com.example.ui.GuestSharePromptDialog
import com.example.ui.ListsScreen
import com.example.ui.SettingsScreen
import com.example.ui.ShareListSheet
import com.example.ui.theme.SepetRotaTheme
import com.example.viewmodel.GuestMarketViewModel
import com.example.viewmodel.MarketViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

private enum class AppTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    LISTS(R.string.nav_lists, Icons.Rounded.ShoppingBasket, Icons.Outlined.ShoppingBasket, "nav_lists"),
    COMPARE(R.string.nav_compare, Icons.Rounded.CompareArrows, Icons.Outlined.CompareArrows, "nav_compare"),
    SETTINGS(R.string.nav_settings, Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent BEFORE Compose UI or ViewModels.
        configureAppCheck(this, intent)

        // STEP 2: Light-only edge-to-edge display and Material 3 theme.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        setContent {
            SepetRotaTheme {
                AppRoot()
            }
        }
    }
}

@Composable
private fun AppRoot() {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    var isGuestMode by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
            if (auth.currentUser != null) {
                isGuestMode = false
            }
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    when {
        user != null -> {
            key(user.uid) {
                AuthenticatedAppContent(
                    uid = user.uid,
                    displayName = user.displayName,
                    email = user.email
                )
            }
        }
        isGuestMode -> {
            GuestAppContent(
                onRequestSignIn = { isGuestMode = false }
            )
        }
        else -> {
            AuthScreen(
                onAuthSuccess = {
                    isGuestMode = false
                    currentUser = Firebase.auth.currentUser
                },
                onContinueAsGuest = {
                    isGuestMode = true
                }
            )
        }
    }
}

@Composable
private fun AuthenticatedAppContent(
    uid: String,
    displayName: String?,
    email: String?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: MarketViewModel = viewModel(
        key = uid,
        factory = viewModelFactory {
            initializer {
                val appCtx = context.applicationContext
                val db = FirebaseFirestore.getInstance(
                    appCtx.getString(R.string.firestore_database_id)
                )
                MarketViewModel(MarketRepository(db))
            }
        }
    )

    val listsState by viewModel.listsState.collectAsStateWithLifecycle()
    val activeList by viewModel.activeList.collectAsStateWithLifecycle()
    val itemsState by viewModel.itemsState.collectAsStateWithLifecycle()
    val comparisons by viewModel.comparisonsState.collectAsStateWithLifecycle()
    val settings by viewModel.effectiveSettings.collectAsStateWithLifecycle()
    val historyState by viewModel.priceHistoryState.collectAsStateWithLifecycle()
    val isEstimatingAi by viewModel.isEstimatingAi.collectAsStateWithLifecycle()
    val isMutating by viewModel.isMutating.collectAsStateWithLifecycle()
    val fetchingItemIds by viewModel.fetchingItemIds.collectAsStateWithLifecycle()
    val marketFiyatiResults by viewModel.marketFiyatiResults.collectAsStateWithLifecycle()
    val productSuggestions by viewModel.productSuggestions.collectAsStateWithLifecycle()
    val isSearchingSuggestions by viewModel.isSearchingSuggestions.collectAsStateWithLifecycle()
    val isSearchingOnlineSuggestions by viewModel.isSearchingOnlineSuggestions.collectAsStateWithLifecycle()
    val searchSources by viewModel.lastSearchSources.collectAsStateWithLifecycle()
    val collaborators by viewModel.collaborators.collectAsStateWithLifecycle()
    val isLoadingCollaborators by viewModel.isLoadingCollaborators.collectAsStateWithLifecycle()
    val isSharing by viewModel.isSharing.collectAsStateWithLifecycle()
    val locationState by viewModel.locationState.collectAsStateWithLifecycle()

    LaunchedEffect(uid) {
        viewModel.syncUserProfile(displayName)
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val permissionDeniedMsg = stringResource(R.string.location_permission_denied)
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            viewModel.useDeviceLocation(context)
        } else {
            scope.launch { snackbarHostState.showSnackbar(permissionDeniedMsg) }
        }
    }
    val onRequestGpsLocation: () -> Unit = {
        val hasFine = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (hasFine || hasCoarse) {
            viewModel.useDeviceLocation(context)
        } else {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    var currentTab by remember { mutableStateOf(AppTab.LISTS) }
    var showCreateListDialog by remember { mutableStateOf(false) }
    var showAddItemSheet by remember { mutableStateOf(false) }
    var showShareListSheet by remember { mutableStateOf(false) }
    var editingItem by remember { mutableStateOf<ShoppingItem?>(null) }

    LaunchedEffect(showShareListSheet, activeList?.id, activeList?.sharedEmails, activeList?.memberUids) {
        if (showShareListSheet) {
            viewModel.refreshCollaborators(activeList)
        }
    }

    // Back navigation returns from secondary tabs to Lists
    BackHandler(enabled = currentTab != AppTab.LISTS) {
        currentTab = AppTab.LISTS
    }

    val bestComparison = comparisons.firstOrNull { it.isCheapestBasket }
    val hasItems = (itemsState as? UiState.Success)?.data?.isNotEmpty() == true

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            floatingActionButton = {
                if (currentTab == AppTab.LISTS) {
                    FloatingActionButton(
                        onClick = { showAddItemSheet = true },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.testTag("add_item_fab")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = stringResource(R.string.action_add_item)
                        )
                    }
                }
            },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar {
                        AppTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag)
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
                if (useNavRail) {
                    NavigationRail {
                        AppTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.TopCenter
                ) {
                    when (currentTab) {
                        AppTab.LISTS -> ListsScreen(
                            currentUid = uid,
                            listsState = listsState,
                            activeList = activeList,
                            itemsState = itemsState,
                            bestComparison = bestComparison,
                            searchSources = searchSources,
                            isEstimatingAi = isEstimatingAi,
                            isMutating = isMutating,
                            fetchingItemIds = fetchingItemIds,
                            activeOriginShortLabel = locationState.originShortLabel,
                            activeStoreCount = locationState.branches.size,
                            onSelectList = viewModel::selectList,
                            onOpenCreateList = { showCreateListDialog = true },
                            onOpenShareList = {
                                viewModel.ensureListAndRun { readyList ->
                                    showShareListSheet = true
                                    viewModel.refreshCollaborators(readyList)
                                }
                            },
                            onDeleteActiveList = viewModel::deleteActiveList,
                            onLeaveActiveList = viewModel::leaveActiveSharedList,
                            onSeedStarterList = viewModel::seedStarterList,
                            onEstimateAi = { overwrite -> viewModel.estimatePricesWithAi(overwrite) },
                            onToggleChecked = viewModel::toggleItemChecked,
                            onEditItem = { editingItem = it },
                            onGoToCompare = { currentTab = AppTab.COMPARE }
                        )

                        AppTab.COMPARE -> CompareScreen(
                            comparisons = comparisons,
                            settings = settings,
                            locationState = locationState,
                            hasItems = hasItems,
                            isEstimatingAi = isEstimatingAi,
                            onUseHomeLocation = viewModel::useHomeLocation,
                            onUseGpsLocation = onRequestGpsLocation,
                            onSelectTrafficSlot = viewModel::selectTrafficSlot,
                            onRefreshTraffic = viewModel::refreshTraffic,
                            onEstimateAi = { viewModel.estimatePricesWithAi(false) },
                            onGoToLists = { currentTab = AppTab.LISTS }
                        )

                        AppTab.SETTINGS -> SettingsScreen(
                            userDisplayName = displayName,
                            userEmail = email,
                            settings = settings,
                            locationState = locationState,
                            historyState = historyState,
                            isMutating = isMutating,
                            onSaveVehicleSettings = viewModel::saveVehicleSettings,
                            onDeleteHistoryEntry = viewModel::deleteHistoryEntry,
                            onSignOut = {
                                performSignOut(credentialManager, scope)
                            }
                        )
                    }
                }
            }
        }
    }

    if (showCreateListDialog) {
        CreateListDialog(
            onDismiss = { showCreateListDialog = false },
            onConfirm = { name ->
                showCreateListDialog = false
                viewModel.createList(name)
            }
        )
    }

    if (showAddItemSheet) {
        AddItemSheet(
            suggestions = productSuggestions,
            isSearchingSuggestions = isSearchingSuggestions,
            isSearchingOnlineSuggestions = isSearchingOnlineSuggestions,
            onQueryChanged = viewModel::onProductQueryChanged,
            onSearchOnlineSuggestions = viewModel::searchOnlineMarketSuggestions,
            onClearSuggestions = viewModel::clearProductSuggestions,
            onDismiss = {
                viewModel.clearProductSuggestions()
                showAddItemSheet = false
            },
            onAdd = { name, category, qty, unit, prefilledOffers ->
                showAddItemSheet = false
                viewModel.addItem(name, category, qty, unit, prefilledOffers)
            }
        )
    }

    editingItem?.let { initialItem ->
        val latestItem = (itemsState as? UiState.Success)?.data
            ?.firstOrNull { it.id == initialItem.id }
            ?: initialItem
        EditItemPricesSheet(
            item = latestItem,
            suggestions = productSuggestions,
            isSearchingSuggestions = isSearchingSuggestions,
            isSearchingOnlineSuggestions = isSearchingOnlineSuggestions,
            onQueryChanged = viewModel::onProductQueryChanged,
            onSearchOnlineSuggestions = viewModel::searchOnlineMarketSuggestions,
            onClearSuggestions = viewModel::clearProductSuggestions,
            isFetchingMarketFiyati = latestItem.id in fetchingItemIds,
            marketFiyatiResult = marketFiyatiResults[latestItem.id],
            onFetchMarketFiyati = { editedName, editedUnit ->
                viewModel.fetchMarketFiyatiForItem(latestItem, editedName, editedUnit)
            },
            onDismiss = {
                viewModel.clearProductSuggestions()
                editingItem = null
            },
            onSave = { newName, newQty, newUnit, prices ->
                viewModel.clearProductSuggestions()
                editingItem = null
                viewModel.updateItemPrices(latestItem, newName, newQty, newUnit, prices)
            },
            onDelete = {
                viewModel.clearProductSuggestions()
                editingItem = null
                viewModel.deleteItem(latestItem)
            }
        )
    }

    if (showShareListSheet) {
        val listToShare = activeList
        if (listToShare != null) {
            ShareListSheet(
                list = listToShare,
                currentUid = uid,
                currentEmail = email.orEmpty(),
                collaborators = collaborators,
                isLoadingCollaborators = isLoadingCollaborators,
                isSharing = isSharing,
                onInviteEmail = { inviteEmail, onComplete ->
                    viewModel.shareOrInviteList(inviteEmail, onComplete)
                },
                onRemoveCollaborator = viewModel::removeCollaborator,
                onLeaveList = {
                    showShareListSheet = false
                    viewModel.leaveActiveSharedList()
                },
                onDismiss = { showShareListSheet = false }
            )
        } else {
            showShareListSheet = false
        }
    }
}

@Composable
private fun GuestAppContent(
    onRequestSignIn: () -> Unit
) {
    val context = LocalContext.current
    val viewModel: GuestMarketViewModel = viewModel(
        key = GuestLocalStore.GUEST_UID,
        factory = viewModelFactory {
            initializer {
                GuestMarketViewModel(GuestLocalStore(context.applicationContext))
            }
        }
    )

    val listsState by viewModel.listsState.collectAsStateWithLifecycle()
    val activeList by viewModel.activeList.collectAsStateWithLifecycle()
    val itemsState by viewModel.itemsState.collectAsStateWithLifecycle()
    val comparisons by viewModel.comparisonsState.collectAsStateWithLifecycle()
    val settings by viewModel.effectiveSettings.collectAsStateWithLifecycle()
    val historyState by viewModel.priceHistoryState.collectAsStateWithLifecycle()
    val isEstimatingAi by viewModel.isEstimatingAi.collectAsStateWithLifecycle()
    val isMutating by viewModel.isMutating.collectAsStateWithLifecycle()
    val fetchingItemIds by viewModel.fetchingItemIds.collectAsStateWithLifecycle()
    val marketFiyatiResults by viewModel.marketFiyatiResults.collectAsStateWithLifecycle()
    val productSuggestions by viewModel.productSuggestions.collectAsStateWithLifecycle()
    val isSearchingSuggestions by viewModel.isSearchingSuggestions.collectAsStateWithLifecycle()
    val isSearchingOnlineSuggestions by viewModel.isSearchingOnlineSuggestions.collectAsStateWithLifecycle()
    val searchSources by viewModel.lastSearchSources.collectAsStateWithLifecycle()
    val locationState by viewModel.locationState.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val guestScope = rememberCoroutineScope()
    val permissionDeniedMsg = stringResource(R.string.location_permission_denied)
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            viewModel.useDeviceLocation(context)
        } else {
            guestScope.launch { snackbarHostState.showSnackbar(permissionDeniedMsg) }
        }
    }
    val onRequestGpsLocation: () -> Unit = {
        val hasFine = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (hasFine || hasCoarse) {
            viewModel.useDeviceLocation(context)
        } else {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    var currentTab by remember { mutableStateOf(AppTab.LISTS) }
    var showCreateListDialog by remember { mutableStateOf(false) }
    var showAddItemSheet by remember { mutableStateOf(false) }
    var showGuestShareDialog by remember { mutableStateOf(false) }
    var editingItem by remember { mutableStateOf<ShoppingItem?>(null) }

    BackHandler(enabled = currentTab != AppTab.LISTS) {
        currentTab = AppTab.LISTS
    }

    val bestComparison = comparisons.firstOrNull { it.isCheapestBasket }
    val hasItems = (itemsState as? UiState.Success)?.data?.isNotEmpty() == true

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            floatingActionButton = {
                if (currentTab == AppTab.LISTS) {
                    FloatingActionButton(
                        onClick = { showAddItemSheet = true },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.testTag("add_item_fab")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = stringResource(R.string.action_add_item)
                        )
                    }
                }
            },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar {
                        AppTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag)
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
                if (useNavRail) {
                    NavigationRail {
                        AppTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.TopCenter
                ) {
                    when (currentTab) {
                        AppTab.LISTS -> ListsScreen(
                            currentUid = GuestLocalStore.GUEST_UID,
                            isGuestMode = true,
                            listsState = listsState,
                            activeList = activeList,
                            itemsState = itemsState,
                            bestComparison = bestComparison,
                            searchSources = searchSources,
                            isEstimatingAi = isEstimatingAi,
                            isMutating = isMutating,
                            fetchingItemIds = fetchingItemIds,
                            activeOriginShortLabel = locationState.originShortLabel,
                            activeStoreCount = locationState.branches.size,
                            onSelectList = viewModel::selectList,
                            onOpenCreateList = { showCreateListDialog = true },
                            onOpenShareList = { showGuestShareDialog = true },
                            onRequestSignIn = onRequestSignIn,
                            onDeleteActiveList = viewModel::deleteActiveList,
                            onLeaveActiveList = {},
                            onSeedStarterList = viewModel::seedStarterList,
                            onEstimateAi = { overwrite -> viewModel.estimatePricesWithAi(overwrite) },
                            onToggleChecked = viewModel::toggleItemChecked,
                            onEditItem = { editingItem = it },
                            onGoToCompare = { currentTab = AppTab.COMPARE }
                        )

                        AppTab.COMPARE -> CompareScreen(
                            comparisons = comparisons,
                            settings = settings,
                            locationState = locationState,
                            hasItems = hasItems,
                            isEstimatingAi = isEstimatingAi,
                            onUseHomeLocation = viewModel::useHomeLocation,
                            onUseGpsLocation = onRequestGpsLocation,
                            onSelectTrafficSlot = viewModel::selectTrafficSlot,
                            onRefreshTraffic = viewModel::refreshTraffic,
                            onEstimateAi = { viewModel.estimatePricesWithAi(false) },
                            onGoToLists = { currentTab = AppTab.LISTS }
                        )

                        AppTab.SETTINGS -> SettingsScreen(
                            isGuestMode = true,
                            userDisplayName = null,
                            userEmail = null,
                            settings = settings,
                            locationState = locationState,
                            historyState = historyState,
                            isMutating = isMutating,
                            onSaveVehicleSettings = viewModel::saveVehicleSettings,
                            onDeleteHistoryEntry = viewModel::deleteHistoryEntry,
                            onSignInRequest = onRequestSignIn,
                            onSignOut = onRequestSignIn
                        )
                    }
                }
            }
        }
    }

    if (showCreateListDialog) {
        CreateListDialog(
            onDismiss = { showCreateListDialog = false },
            onConfirm = { name ->
                showCreateListDialog = false
                viewModel.createList(name)
            }
        )
    }

    if (showAddItemSheet) {
        AddItemSheet(
            suggestions = productSuggestions,
            isSearchingSuggestions = isSearchingSuggestions,
            isSearchingOnlineSuggestions = isSearchingOnlineSuggestions,
            onQueryChanged = viewModel::onProductQueryChanged,
            onSearchOnlineSuggestions = viewModel::searchOnlineMarketSuggestions,
            onClearSuggestions = viewModel::clearProductSuggestions,
            onDismiss = {
                viewModel.clearProductSuggestions()
                showAddItemSheet = false
            },
            onAdd = { name, category, qty, unit, prefilledOffers ->
                showAddItemSheet = false
                viewModel.addItem(name, category, qty, unit, prefilledOffers)
            }
        )
    }

    editingItem?.let { initialItem ->
        val latestItem = (itemsState as? UiState.Success)?.data
            ?.firstOrNull { it.id == initialItem.id }
            ?: initialItem
        EditItemPricesSheet(
            item = latestItem,
            suggestions = productSuggestions,
            isSearchingSuggestions = isSearchingSuggestions,
            isSearchingOnlineSuggestions = isSearchingOnlineSuggestions,
            onQueryChanged = viewModel::onProductQueryChanged,
            onSearchOnlineSuggestions = viewModel::searchOnlineMarketSuggestions,
            onClearSuggestions = viewModel::clearProductSuggestions,
            isFetchingMarketFiyati = latestItem.id in fetchingItemIds,
            marketFiyatiResult = marketFiyatiResults[latestItem.id],
            onFetchMarketFiyati = { editedName, editedUnit ->
                viewModel.fetchMarketFiyatiForItem(latestItem, editedName, editedUnit)
            },
            onDismiss = {
                viewModel.clearProductSuggestions()
                editingItem = null
            },
            onSave = { newName, newQty, newUnit, prices ->
                viewModel.clearProductSuggestions()
                editingItem = null
                viewModel.updateItemPrices(latestItem, newName, newQty, newUnit, prices)
            },
            onDelete = {
                viewModel.clearProductSuggestions()
                editingItem = null
                viewModel.deleteItem(latestItem)
            }
        )
    }

    if (showGuestShareDialog) {
        GuestSharePromptDialog(
            listName = activeList?.name ?: "Haftalık Market",
            onSignInClick = {
                showGuestShareDialog = false
                onRequestSignIn()
            },
            onDismiss = { showGuestShareDialog = false }
        )
    }
}
