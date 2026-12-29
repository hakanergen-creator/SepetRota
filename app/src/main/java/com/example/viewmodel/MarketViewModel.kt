package com.example.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ActiveLocationState
import com.example.data.AiPriceEstimator
import com.example.data.CollaboratorStatus
import com.example.data.FuelType
import com.example.data.ItemBreakdown
import com.example.data.ItemCategory
import com.example.data.LocationBranchFinder
import com.example.data.MarketCatalog
import com.example.data.MarketFiyatiClient
import com.example.data.MarketFiyatiOffer
import com.example.data.MarketFiyatiResult
import com.example.data.MarketRepository
import com.example.data.OnlineMarketSuggestionClient
import com.example.data.PriceHistoryEntry
import com.example.data.PriceSource
import com.example.data.PriceWebSource
import com.example.data.ProductSuggestion
import com.example.data.ShoppingItem
import com.example.data.ShoppingList
import com.example.data.StoreBranch
import com.example.data.StoreComparison
import com.example.data.StoreKey
import com.example.data.TrafficEngine
import com.example.data.TrafficSlot
import com.example.data.TurkishGrocerySuggestions
import com.example.data.UiState
import com.example.data.VehicleSettings
import com.example.data.normalizeTurkishSearch
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class MarketViewModel(
    private val repository: MarketRepository,
    private val aiEstimator: AiPriceEstimator = AiPriceEstimator(),
    private val marketFiyatiClient: MarketFiyatiClient = MarketFiyatiClient(),
    private val branchFinder: LocationBranchFinder = LocationBranchFinder(marketFiyatiClient),
    private val onlineSuggestionClient: OnlineMarketSuggestionClient = OnlineMarketSuggestionClient()
) : ViewModel() {

    private val _selectedListId = MutableStateFlow<String?>(null)
    val selectedListId: StateFlow<String?> = _selectedListId.asStateFlow()

    private val _isEstimatingAi = MutableStateFlow(false)
    val isEstimatingAi: StateFlow<Boolean> = _isEstimatingAi.asStateFlow()

    private val _isMutating = MutableStateFlow(false)
    val isMutating: StateFlow<Boolean> = _isMutating.asStateFlow()

    private val _fetchingItemIds = MutableStateFlow<Set<String>>(emptySet())
    val fetchingItemIds: StateFlow<Set<String>> = _fetchingItemIds.asStateFlow()

    private val _marketFiyatiResults = MutableStateFlow<Map<String, MarketFiyatiResult>>(emptyMap())
    val marketFiyatiResults: StateFlow<Map<String, MarketFiyatiResult>> = _marketFiyatiResults.asStateFlow()

    private val _productSuggestions = MutableStateFlow<List<ProductSuggestion>>(emptyList())
    val productSuggestions: StateFlow<List<ProductSuggestion>> = _productSuggestions.asStateFlow()

    private val _isSearchingSuggestions = MutableStateFlow(false)
    val isSearchingSuggestions: StateFlow<Boolean> = _isSearchingSuggestions.asStateFlow()

    private val _isSearchingOnlineSuggestions = MutableStateFlow(false)
    val isSearchingOnlineSuggestions: StateFlow<Boolean> = _isSearchingOnlineSuggestions.asStateFlow()

    private var suggestionJob: Job? = null
    private var onlineSuggestionJob: Job? = null

    private val _lastSearchSources = MutableStateFlow<List<PriceWebSource>>(emptyList())
    val lastSearchSources: StateFlow<List<PriceWebSource>> = _lastSearchSources.asStateFlow()

    private val _trafficRefreshTick = MutableStateFlow(0)

    private val _locationState = MutableStateFlow(ActiveLocationState())
    val locationState: StateFlow<ActiveLocationState> = _locationState.asStateFlow()

    private var locationJob: Job? = null

    val currentUid: String
        get() = repository.currentUserId()

    val currentEmail: String
        get() = repository.currentEmailLower()

    private val _collaborators = MutableStateFlow<List<CollaboratorStatus>>(emptyList())
    val collaborators: StateFlow<List<CollaboratorStatus>> = _collaborators.asStateFlow()

    private val _isLoadingCollaborators = MutableStateFlow(false)
    val isLoadingCollaborators: StateFlow<Boolean> = _isLoadingCollaborators.asStateFlow()

    private val _isSharing = MutableStateFlow(false)
    val isSharing: StateFlow<Boolean> = _isSharing.asStateFlow()

    private val claimedListIds = mutableSetOf<String>()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private fun Throwable.unwrapFirestoreOrRethrow(): Throwable {
        val firestoreError = generateSequence(this) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && this is CancellationException) throw this
        return firestoreError ?: this
    }

    val listsState: StateFlow<UiState<List<ShoppingList>>> = repository.observeLists()
        .map<List<ShoppingList>, UiState<List<ShoppingList>>> { UiState.Success(it) }
        .catch { err ->
            val root = err.unwrapFirestoreOrRethrow()
            emit(UiState.Error(root.localizedMessage ?: "Listeler yüklenemedi."))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val settingsState: StateFlow<UiState<VehicleSettings?>> = repository.observeSettings()
        .map<VehicleSettings?, UiState<VehicleSettings?>> { UiState.Success(it) }
        .catch { err ->
            val root = err.unwrapFirestoreOrRethrow()
            emit(UiState.Error(root.localizedMessage ?: "Ayarlar yüklenemedi."))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val priceHistoryState: StateFlow<UiState<List<PriceHistoryEntry>>> = repository.observePriceHistory()
        .map<List<PriceHistoryEntry>, UiState<List<PriceHistoryEntry>>> { UiState.Success(it) }
        .catch { err ->
            val root = err.unwrapFirestoreOrRethrow()
            emit(UiState.Error(root.localizedMessage ?: "Fiyat geçmişi yüklenemedi."))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val activeList: StateFlow<ShoppingList?> = combine(
        listsState,
        settingsState,
        _selectedListId
    ) { listsUi, settingsUi, manualId ->
        val lists = (listsUi as? UiState.Success)?.data.orEmpty()
        if (lists.isEmpty()) return@combine null
        val savedActiveId = (settingsUi as? UiState.Success)?.data?.activeListId
        lists.firstOrNull { it.id == manualId }
            ?: lists.firstOrNull { it.id == savedActiveId }
            ?: lists.first()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val effectiveSettings: StateFlow<VehicleSettings> = settingsState
        .map { (it as? UiState.Success)?.data ?: VehicleSettings() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), VehicleSettings())

    val itemsState: StateFlow<UiState<List<ShoppingItem>>> = activeList
        .flatMapLatest { list ->
            if (list == null) {
                flowOf<UiState<List<ShoppingItem>>>(UiState.Success(emptyList()))
            } else {
                repository.observeItems(list)
                    .map<List<ShoppingItem>, UiState<List<ShoppingItem>>> { UiState.Success(it) }
                    .catch { err ->
                        val root = err.unwrapFirestoreOrRethrow()
                        emit(UiState.Error(root.localizedMessage ?: "Ürünler yüklenemedi."))
                    }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    init {
        viewModelScope.launch {
            listsState.collect { uiState ->
                val lists = (uiState as? UiState.Success)?.data.orEmpty()
                val uid = repository.currentUserId()
                val email = repository.currentEmailLower()
                if (uid.isBlank() || email.isBlank()) return@collect
                lists.forEach { list ->
                    if (list.isShared &&
                        email in list.sharedEmails &&
                        uid !in list.memberUids &&
                        claimedListIds.add(list.id)
                    ) {
                        repository.claimSharedListMembership(list)
                            .onFailure { claimedListIds.remove(list.id) }
                    }
                }
            }
        }
    }

    val comparisonsState: StateFlow<List<StoreComparison>> = combine(
        itemsState,
        effectiveSettings,
        _locationState,
        _trafficRefreshTick
    ) { itemsUi, settings, locState, _ ->
        val items = (itemsUi as? UiState.Success)?.data.orEmpty()
        computeComparisons(items, settings, locState.branches)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    private fun computeComparisons(
        items: List<ShoppingItem>,
        settings: VehicleSettings,
        activeBranches: List<StoreBranch>
    ): List<StoreComparison> {
        val slot = TrafficSlot.fromKey(settings.trafficSlot)
        val raw = activeBranches.map { branch ->
            val traffic = TrafficEngine.estimateTraffic(branch, slot, settings)
            var basket = 0.0
            var pricedCount = 0
            var missingCount = 0
            var manualCount = 0
            var aiCount = 0

            val breakdown = items.map { item ->
                val unitPrice = item.priceFor(branch.storeKey)
                val source = item.sourceFor(branch.storeKey)
                if (unitPrice != null) {
                    val line = unitPrice * item.quantity
                    basket += line
                    pricedCount++
                    when (source) {
                        PriceSource.MANUAL -> manualCount++
                        PriceSource.AI_ESTIMATE -> aiCount++
                        PriceSource.MARKET_FIYATI -> Unit
                        null -> Unit
                    }
                    ItemBreakdown(item, unitPrice, line, source)
                } else {
                    missingCount++
                    ItemBreakdown(item, null, null, null)
                }
            }

            StoreComparison(
                branch = branch,
                basketTotalTry = basket,
                pricedItemCount = pricedCount,
                missingItemCount = missingCount,
                manualPriceCount = manualCount,
                aiPriceCount = aiCount,
                traffic = traffic,
                grandTotalWithFuelTry = basket + traffic.roundTripFuelCostTry,
                diffFromCheapestTry = 0.0,
                isCheapestBasket = false,
                isFastestRoute = false,
                breakdown = breakdown
            )
        }

        val fastestMinutes = raw.minOfOrNull { it.traffic.roundTripMinutes } ?: 0
        // Priority: cheapest basket price first (user confirmed preference).
        // Complete-price stores are ranked ahead of stores with zero priced items.
        val sorted = raw.sortedWith(
            compareByDescending<StoreComparison> { it.pricedItemCount > 0 }
                .thenBy { it.missingItemCount }
                .thenBy { it.basketTotalTry }
                .thenBy { it.traffic.roundTripMinutes }
        )

        val cheapest = sorted.firstOrNull { it.pricedItemCount > 0 }
        return sorted.mapIndexed { idx, entry ->
            val diff = if (cheapest != null && entry.pricedItemCount > 0) {
                (entry.basketTotalTry - cheapest.basketTotalTry).coerceAtLeast(0.0)
            } else 0.0
            entry.copy(
                diffFromCheapestTry = diff,
                isCheapestBasket = idx == 0 && entry.pricedItemCount > 0,
                isFastestRoute = entry.traffic.roundTripMinutes == fastestMinutes
            )
        }
    }

    fun selectList(listId: String) {
        _selectedListId.value = listId
        val current = (settingsState.value as? UiState.Success)?.data
        viewModelScope.launch {
            repository.saveSettings(
                existing = current,
                fuelType = FuelType.fromKey(current?.fuelType),
                consumptionPer100Km = current?.consumptionPer100Km ?: FuelType.GASOLINE.defaultConsumption,
                fuelPricePerUnit = current?.fuelPricePerUnit ?: FuelType.GASOLINE.defaultUnitPrice,
                trafficSlot = TrafficSlot.fromKey(current?.trafficSlot),
                activeListId = listId
            )
        }
    }

    fun createList(name: String) {
        if (name.isBlank()) {
            emitMessage("Lütfen geçerli bir liste adı girin.")
            return
        }
        viewModelScope.launch {
            _isMutating.value = true
            repository.createList(name)
                .onSuccess { newId ->
                    _selectedListId.value = newId
                    emitMessage("Yeni liste oluşturuldu.")
                }
                .onFailure { emitMessage(it.localizedMessage ?: "Liste oluşturulamadı.") }
            _isMutating.value = false
        }
    }

    fun ensureListAndRun(onReady: (ShoppingList) -> Unit) {
        val current = activeList.value
        if (current != null) {
            onReady(current)
            return
        }
        viewModelScope.launch {
            _isMutating.value = true
            repository.createList("Haftalık Market")
                .onSuccess { newId ->
                    _selectedListId.value = newId
                    onReady(
                        ShoppingList(
                            id = newId,
                            userId = repository.currentUserId(),
                            name = "Haftalık Market"
                        )
                    )
                }
                .onFailure { emitMessage(it.localizedMessage ?: "Liste oluşturulamadı.") }
            _isMutating.value = false
        }
    }

    fun syncUserProfile(displayName: String?) {
        viewModelScope.launch {
            repository.syncUserProfile(displayName)
        }
    }

    fun refreshCollaborators(list: ShoppingList?) {
        if (list == null || !list.isShared) {
            _collaborators.value = emptyList()
            _isLoadingCollaborators.value = false
            return
        }
        viewModelScope.launch {
            _isLoadingCollaborators.value = true
            try {
                _collaborators.value = repository.resolveCollaboratorStatuses(list)
            } finally {
                _isLoadingCollaborators.value = false
            }
        }
    }

    fun shareOrInviteList(rawEmail: String, onComplete: (Boolean) -> Unit = {}) {
        val list = activeList.value
        if (list == null) {
            emitMessage("Paylaşmak için önce bir liste oluşturun.")
            onComplete(false)
            return
        }
        val cleanEmail = rawEmail.trim()
        if (cleanEmail.isBlank()) {
            emitMessage("Lütfen geçerli bir e-posta adresi girin.")
            onComplete(false)
            return
        }
        val currentItems = (itemsState.value as? UiState.Success)?.data.orEmpty()
        viewModelScope.launch {
            _isSharing.value = true
            val result = if (list.isShared) {
                repository.inviteToSharedList(list, cleanEmail)
            } else {
                repository.sharePrivateList(list, currentItems, cleanEmail)
            }
            result.fold(
                onSuccess = { outcome ->
                    _selectedListId.value = outcome.sharedListId
                    val savedSettings = (settingsState.value as? UiState.Success)?.data
                    repository.saveSettings(
                        existing = savedSettings,
                        fuelType = FuelType.fromKey(savedSettings?.fuelType),
                        consumptionPer100Km = savedSettings?.consumptionPer100Km ?: FuelType.GASOLINE.defaultConsumption,
                        fuelPricePerUnit = savedSettings?.fuelPricePerUnit ?: FuelType.GASOLINE.defaultUnitPrice,
                        trafficSlot = TrafficSlot.fromKey(savedSettings?.trafficSlot),
                        activeListId = outcome.sharedListId
                    )
                    val refreshedList = if (list.isShared) {
                        list.copy(sharedEmails = (list.sharedEmails + outcome.invitedEmail).distinct())
                    } else {
                        list.copy(
                            id = outcome.sharedListId,
                            ownerUid = repository.currentUserId(),
                            ownerEmail = repository.currentEmailLower(),
                            memberUids = listOf(repository.currentUserId()),
                            sharedEmails = listOf(outcome.invitedEmail)
                        )
                    }
                    refreshCollaborators(refreshedList)
                    val message = if (outcome.userFoundInApp) {
                        "${outcome.invitedEmail} SepetRota kullanıyor! Liste paylaşıldı ve anlık senkronize olacak."
                    } else {
                        "${outcome.invitedEmail} davet listesine eklendi. Uygulamaya bu e-postayla giriş yaptığında liste otomatik açılacak."
                    }
                    emitMessage(message)
                    onComplete(true)
                },
                onFailure = { err ->
                    emitMessage(err.localizedMessage ?: "Liste paylaşılamadı.")
                    onComplete(false)
                }
            )
            _isSharing.value = false
        }
    }

    fun removeCollaborator(emailToRemove: String) {
        val list = activeList.value ?: return
        if (!list.isShared) return
        viewModelScope.launch {
            _isSharing.value = true
            repository.removeCollaborator(list, emailToRemove)
                .onSuccess {
                    emitMessage("$emailToRemove listeden çıkarıldı.")
                    val updated = list.copy(
                        sharedEmails = list.sharedEmails.filterNot { it.equals(emailToRemove, ignoreCase = true) }
                    )
                    refreshCollaborators(updated)
                }
                .onFailure { emitMessage(it.localizedMessage ?: "Katılımcı çıkarılamadı.") }
            _isSharing.value = false
        }
    }

    fun leaveActiveSharedList() {
        val list = activeList.value ?: return
        if (!list.isShared || list.isOwnedBy(repository.currentUserId())) return
        viewModelScope.launch {
            _isMutating.value = true
            repository.leaveSharedList(list)
                .onSuccess {
                    _selectedListId.value = null
                    claimedListIds.remove(list.id)
                    _collaborators.value = emptyList()
                    emitMessage("\"${list.name}\" listesinden ayrıldınız.")
                }
                .onFailure { emitMessage(it.localizedMessage ?: "Listeden ayrılınamadı.") }
            _isMutating.value = false
        }
    }

    fun deleteActiveList() {
        val list = activeList.value ?: return
        if (!list.isOwnedBy(repository.currentUserId())) {
            emitMessage("Ortak listeyi sadece sahibi silebilir. Çıkmak için 'Listeden Ayrıl'ı kullanın.")
            return
        }
        val items = (itemsState.value as? UiState.Success)?.data.orEmpty()
        viewModelScope.launch {
            _isMutating.value = true
            repository.deleteList(list, items.map { it.id })
                .onSuccess {
                    _selectedListId.value = null
                    _collaborators.value = emptyList()
                    emitMessage("\"${list.name}\" silindi.")
                }
                .onFailure { emitMessage(it.localizedMessage ?: "Liste silinemedi.") }
            _isMutating.value = false
        }
    }

    fun seedStarterList() {
        viewModelScope.launch {
            _isMutating.value = true
            repository.seedStarterList("Haftalık Karşıyaka Listesi")
                .onSuccess { newId ->
                    _selectedListId.value = newId
                    emitMessage("10 temel ürün eklendi. Şimdi AI fiyat tahmini alabilirsiniz!")
                }
                .onFailure { emitMessage(it.localizedMessage ?: "Temel liste oluşturulamadı.") }
            _isMutating.value = false
        }
    }

    fun onProductQueryChanged(rawQuery: String) {
        suggestionJob?.cancel()
        onlineSuggestionJob?.cancel()
        _isSearchingOnlineSuggestions.value = false
        val query = rawQuery.trim()
        if (query.isEmpty()) {
            _productSuggestions.value = emptyList()
            _isSearchingSuggestions.value = false
            return
        }

        val currentItems = (itemsState.value as? UiState.Success)?.data.orEmpty()
        val historyEntries = (priceHistoryState.value as? UiState.Success)?.data.orEmpty()
        val local = TurkishGrocerySuggestions.localMatches(
            query = query,
            historyEntries = historyEntries,
            currentItems = currentItems,
            limit = 6
        )
        val cachedOnline = onlineSuggestionClient.getCached(query).orEmpty()
        _productSuggestions.value = mergeSuggestions(local = local, remote = emptyList(), online = cachedOnline)

        if (query.length < 2) {
            _isSearchingSuggestions.value = false
            return
        }

        suggestionJob = viewModelScope.launch {
            _isSearchingSuggestions.value = true
            try {
                delay(350L)
                val loc = _locationState.value
                val remote = marketFiyatiClient.searchSuggestions(
                    query = query,
                    originLat = loc.originLat,
                    originLng = loc.originLng,
                    maxResults = 10
                )
                val latestOnline = onlineSuggestionClient.getCached(query).orEmpty()
                _productSuggestions.value = mergeSuggestions(local = local, remote = remote, online = latestOnline)
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isSearchingSuggestions.value = false
            }
        }
    }

    fun searchOnlineMarketSuggestions(rawQuery: String) {
        val query = rawQuery.trim()
        if (query.length < 2 || _isSearchingOnlineSuggestions.value) return
        onlineSuggestionJob?.cancel()
        onlineSuggestionJob = viewModelScope.launch {
            _isSearchingOnlineSuggestions.value = true
            try {
                onlineSuggestionClient.searchOnlineProductNames(query).fold(
                    onSuccess = { onlineItems ->
                        val existing = _productSuggestions.value
                        val seen = mutableSetOf<String>()
                        val merged = buildList {
                            existing.filter { it.origin == com.example.data.SuggestionOrigin.HISTORY }
                                .forEach { if (seen.add(normalizeTurkishSearch(it.title))) add(it) }
                            onlineItems.forEach {
                                val k = "${normalizeTurkishSearch(it.title)}|${it.sourceStoreKey?.key.orEmpty()}"
                                if (seen.add(k)) add(it)
                            }
                            existing.filter { it.origin == com.example.data.SuggestionOrigin.MARKET_FIYATI }
                                .forEach { if (seen.add(normalizeTurkishSearch(it.title))) add(it) }
                            existing.filter { it.origin == com.example.data.SuggestionOrigin.CATALOG }
                                .forEach { if (seen.add(normalizeTurkishSearch(it.title))) add(it) }
                        }.take(16)
                        _productSuggestions.value = merged
                        if (onlineItems.isEmpty()) {
                            emitMessage("\"$query\" için market sitelerinde ek ürün adı bulunamadı.")
                        }
                    },
                    onFailure = { err ->
                        emitMessage(err.localizedMessage ?: "Market sitelerinde arama yapılamadı.")
                    }
                )
            } finally {
                _isSearchingOnlineSuggestions.value = false
            }
        }
    }

    private fun mergeSuggestions(
        local: List<ProductSuggestion>,
        remote: List<ProductSuggestion>,
        online: List<ProductSuggestion>
    ): List<ProductSuggestion> {
        val seen = mutableSetOf<String>()
        return buildList {
            local.filter { it.origin == com.example.data.SuggestionOrigin.HISTORY }
                .forEach { if (seen.add(normalizeTurkishSearch(it.title))) add(it) }
            online.forEach {
                val k = "${normalizeTurkishSearch(it.title)}|${it.sourceStoreKey?.key.orEmpty()}"
                if (seen.add(k)) add(it)
            }
            remote.forEach { if (seen.add(normalizeTurkishSearch(it.title))) add(it) }
            local.filter { it.origin == com.example.data.SuggestionOrigin.CATALOG }
                .forEach { if (seen.add(normalizeTurkishSearch(it.title))) add(it) }
        }.take(16)
    }

    fun clearProductSuggestions() {
        suggestionJob?.cancel()
        onlineSuggestionJob?.cancel()
        _productSuggestions.value = emptyList()
        _isSearchingSuggestions.value = false
        _isSearchingOnlineSuggestions.value = false
    }

    fun addItem(
        name: String,
        category: ItemCategory,
        quantity: Double,
        unit: String,
        prefilledOffers: Map<StoreKey, MarketFiyatiOffer> = emptyMap()
    ) {
        if (name.isBlank()) {
            emitMessage("Lütfen ürün adını girin.")
            return
        }
        if (quantity <= 0.0) {
            emitMessage("Miktar 0'dan büyük olmalıdır.")
            return
        }
        clearProductSuggestions()
        viewModelScope.launch {
            _isMutating.value = true
            var targetList = activeList.value
            if (targetList == null) {
                val created = repository.createList("Haftalık Market")
                val createdId = created.getOrNull()
                if (createdId == null) {
                    emitMessage(created.exceptionOrNull()?.localizedMessage ?: "Liste oluşturulamadı.")
                    _isMutating.value = false
                    return@launch
                }
                _selectedListId.value = createdId
                targetList = ShoppingList(
                    id = createdId,
                    userId = repository.currentUserId(),
                    name = "Haftalık Market"
                )
            }
            val listForItem = targetList
            repository.addItem(listForItem, name, category, quantity, unit)
                .onSuccess { newItemId ->
                    if (prefilledOffers.isNotEmpty()) {
                        repository.applyMarketFiyatiPrices(listForItem, newItemId, name, unit, prefilledOffers)
                        val storeNames = prefilledOffers.keys.joinToString(", ") { it.shortName }
                        emitMessage("\"$name\" eklendi ($storeNames fiyatı marketfiyati.org.tr'den alındı).")
                        if (prefilledOffers.size < StoreKey.entries.size) {
                            fetchMarketFiyatiInternal(listForItem, newItemId, name, unit)
                        }
                    } else {
                        emitMessage("\"$name\" eklendi, marketfiyati.org.tr fiyatları aranıyor...")
                        fetchMarketFiyatiInternal(listForItem, newItemId, name, unit)
                    }
                }
                .onFailure { emitMessage(it.localizedMessage ?: "Ürün eklenemedi.") }
            _isMutating.value = false
        }
    }

    fun fetchMarketFiyatiForItem(item: ShoppingItem, overrideName: String = item.name, overrideUnit: String = item.unit) {
        val list = activeList.value ?: return
        if (overrideName.isBlank()) return
        fetchMarketFiyatiInternal(list, item.id, overrideName.trim(), overrideUnit.trim().ifBlank { item.unit })
    }

    private fun fetchMarketFiyatiInternal(list: ShoppingList, itemId: String, name: String, unit: String) {
        if (itemId in _fetchingItemIds.value) return
        viewModelScope.launch {
            _fetchingItemIds.value = _fetchingItemIds.value + itemId
            try {
                val loc = _locationState.value
                val fetchResult = marketFiyatiClient.fetchPrices(
                    productName = name,
                    expectedUnit = unit,
                    originLat = loc.originLat,
                    originLng = loc.originLng,
                    maxDistanceKm = MarketCatalog.MAX_RADIUS_KM
                )
                fetchResult.fold(
                    onSuccess = { outcome ->
                        _marketFiyatiResults.value = _marketFiyatiResults.value + (itemId to outcome)
                        if (outcome.matchedStores.isNotEmpty()) {
                            repository.applyMarketFiyatiPrices(
                                list = list,
                                itemId = itemId,
                                itemName = name,
                                itemUnit = unit,
                                offersByStore = outcome.matchedStores
                            ).onSuccess { count ->
                                val storeNames = outcome.matchedStores.keys.joinToString(", ") { it.shortName }
                                val missingNote = if (count < StoreKey.entries.size) {
                                    " Eksik marketler için AI tahmini veya manuel giriş yapabilirsiniz."
                                } else ""
                                emitMessage("\"$name\": marketfiyati.org.tr'den $storeNames fiyatı alındı.$missingNote")
                            }.onFailure { err ->
                                emitMessage(err.localizedMessage ?: "marketfiyati.org.tr fiyatları kaydedilemedi.")
                            }
                        } else if (outcome.otherChainOffers.isNotEmpty()) {
                            val others = outcome.otherChainOffers.take(3).joinToString(", ") { it.marketName }
                            emitMessage("\"$name\": marketfiyati.org.tr'de 5 hedef marketten fiyat yok ($others mevcut). Ürün detayında görebilir veya AI tahmini alabilirsiniz.")
                        } else {
                            emitMessage("\"$name\" için marketfiyati.org.tr'de eşleşen ürün bulunamadı.")
                        }
                    },
                    onFailure = { err ->
                        emitMessage(err.localizedMessage ?: "marketfiyati.org.tr bağlantısı kurulamadı.")
                    }
                )
            } finally {
                _fetchingItemIds.value = _fetchingItemIds.value - itemId
            }
        }
    }

    fun toggleItemChecked(item: ShoppingItem) {
        val list = activeList.value ?: return
        viewModelScope.launch {
            repository.toggleItemChecked(list, item.id, !item.checked)
                .onFailure { emitMessage(it.localizedMessage ?: "Durum güncellenemedi.") }
        }
    }

    fun deleteItem(item: ShoppingItem) {
        val list = activeList.value ?: return
        viewModelScope.launch {
            repository.deleteItem(list, item.id)
                .onSuccess { emitMessage("\"${item.name}\" silindi.") }
                .onFailure { emitMessage(it.localizedMessage ?: "Ürün silinemedi.") }
        }
    }

    fun updateItemPrices(
        item: ShoppingItem,
        newName: String,
        newQuantity: Double,
        newUnit: String,
        prices: Map<StoreKey, Pair<Double, PriceSource>>
    ) {
        val list = activeList.value ?: return
        viewModelScope.launch {
            _isMutating.value = true
            repository.updateItemDetailsAndPrices(list, item, newName, newQuantity, newUnit, prices)
                .onSuccess { emitMessage("Ürün ve fiyatlar kaydedildi.") }
                .onFailure { emitMessage(it.localizedMessage ?: "Fiyatlar kaydedilemedi.") }
            _isMutating.value = false
        }
    }

    fun estimatePricesWithAi(overwriteManual: Boolean = false) {
        val list = activeList.value ?: return
        val items = (itemsState.value as? UiState.Success)?.data.orEmpty()
        if (items.isEmpty()) {
            emitMessage("Fiyat tahmini için önce listeye ürün ekleyin.")
            return
        }
        if (_isEstimatingAi.value) return
        viewModelScope.launch {
            _isEstimatingAi.value = true
            val estimateResult = aiEstimator.estimatePrices(items)
            estimateResult.fold(
                onSuccess = { outcome ->
                    _lastSearchSources.value = outcome.webSources
                    repository.applyAiPriceEstimates(list, items, outcome.pricesByItemId, overwriteManual)
                        .onSuccess { count ->
                            if (count > 0) {
                                val msg = if (outcome.usedWebSearch) {
                                    "Online aramayla ($count ürün, ${outcome.webSources.size} kaynak) fiyatlar güncellendi."
                                } else {
                                    "$count ürün için yapay zeka tahmini fiyatları güncellendi (canlı web kaynağı bulunamadı)."
                                }
                                emitMessage(msg)
                            } else {
                                emitMessage("Tüm fiyatlar zaten manuel girilmiş durumda.")
                            }
                        }
                        .onFailure { err ->
                            emitMessage(err.localizedMessage ?: "AI fiyatları kaydedilemedi.")
                        }
                },
                onFailure = { err ->
                    emitMessage(err.localizedMessage ?: "Yapay zeka fiyat tahmini başarısız oldu.")
                }
            )
            _isEstimatingAi.value = false
        }
    }

    fun selectTrafficSlot(slot: TrafficSlot) {
        val current = (settingsState.value as? UiState.Success)?.data
        viewModelScope.launch {
            repository.saveSettings(
                existing = current,
                fuelType = FuelType.fromKey(current?.fuelType),
                consumptionPer100Km = current?.consumptionPer100Km ?: FuelType.GASOLINE.defaultConsumption,
                fuelPricePerUnit = current?.fuelPricePerUnit ?: FuelType.GASOLINE.defaultUnitPrice,
                trafficSlot = slot,
                activeListId = activeList.value?.id ?: current?.activeListId
            ).onFailure { emitMessage(it.localizedMessage ?: "Trafik zamanı kaydedilemedi.") }
        }
    }

    fun refreshTraffic() {
        _trafficRefreshTick.value++
        emitMessage("Trafik tahmini güncellendi.")
    }

    fun saveVehicleSettings(
        fuelType: FuelType,
        consumptionPer100Km: Double,
        fuelPricePerUnit: Double
    ) {
        val current = (settingsState.value as? UiState.Success)?.data
        viewModelScope.launch {
            _isMutating.value = true
            repository.saveSettings(
                existing = current,
                fuelType = fuelType,
                consumptionPer100Km = consumptionPer100Km,
                fuelPricePerUnit = fuelPricePerUnit,
                trafficSlot = TrafficSlot.fromKey(current?.trafficSlot),
                activeListId = activeList.value?.id ?: current?.activeListId
            ).onSuccess {
                emitMessage("Araç ve yakıt ayarları kaydedildi.")
            }.onFailure {
                emitMessage(it.localizedMessage ?: "Ayarlar kaydedilemedi.")
            }
            _isMutating.value = false
        }
    }

    fun deleteHistoryEntry(entry: PriceHistoryEntry) {
        viewModelScope.launch {
            repository.deleteHistoryEntry(entry.id)
                .onFailure { emitMessage(it.localizedMessage ?: "Geçmiş kaydı silinemedi.") }
        }
    }

    fun useHomeLocation() {
        locationJob?.cancel()
        _locationState.value = ActiveLocationState(
            isUsingGps = false,
            originLat = MarketCatalog.ORIGIN_LAT,
            originLng = MarketCatalog.ORIGIN_LNG,
            originLabel = MarketCatalog.ORIGIN_ADDRESS,
            originShortLabel = "Ev: ${MarketCatalog.ORIGIN_SHORT}",
            branches = MarketCatalog.branches,
            unavailableStores = emptyList(),
            isLocating = false,
            lastUpdatedMs = System.currentTimeMillis()
        )
        emitMessage("Ev adresiniz seçildi: ${MarketCatalog.ORIGIN_SHORT}")
    }

    fun useDeviceLocation(context: Context) {
        val appCtx = context.applicationContext
        if (!branchFinder.hasLocationPermission(appCtx)) {
            emitMessage("En yakın marketleri bulmak için konum izni gerekiyor.")
            return
        }
        locationJob?.cancel()
        locationJob = viewModelScope.launch {
            _locationState.value = _locationState.value.copy(isLocating = true)
            try {
                val loc = branchFinder.getCurrentDeviceLocation(appCtx)
                if (loc == null) {
                    _locationState.value = _locationState.value.copy(isLocating = false)
                    emitMessage("Konum alınamadı. Cihaz GPS'inin açık olduğundan emin olun; ev adresiniz aktif.")
                    return@launch
                }
                val (fullAddr, shortAddr) = branchFinder.reverseGeocode(appCtx, loc.latitude, loc.longitude)
                val discovered = branchFinder.discoverNearestBranches(
                    originLat = loc.latitude,
                    originLng = loc.longitude,
                    maxRadiusKm = MarketCatalog.MAX_RADIUS_KM
                )
                _locationState.value = ActiveLocationState(
                    isUsingGps = true,
                    originLat = loc.latitude,
                    originLng = loc.longitude,
                    originLabel = fullAddr,
                    originShortLabel = shortAddr,
                    branches = discovered.branches,
                    unavailableStores = discovered.unavailableStores,
                    isLocating = false,
                    lastUpdatedMs = System.currentTimeMillis()
                )
                val msg = when {
                    discovered.branches.isEmpty() ->
                        "3 km içinde bu 5 marketten şube bulunamadı."
                    discovered.unavailableStores.isNotEmpty() -> {
                        val missing = discovered.unavailableStores.joinToString(", ") { it.shortName }
                        "3 km içinde ${discovered.branches.size} market bulundu ($missing bulunamadı)."
                    }
                    else ->
                        "Konumunuza en yakın 5 market şubesi güncellendi (≤ 3 km)."
                }
                emitMessage(msg)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _locationState.value = _locationState.value.copy(isLocating = false)
                emitMessage(e.localizedMessage ?: "Yakındaki marketler aranırken hata oluştu.")
            }
        }
    }

    private fun emitMessage(text: String) {
        _messages.tryEmit(text)
    }
}
