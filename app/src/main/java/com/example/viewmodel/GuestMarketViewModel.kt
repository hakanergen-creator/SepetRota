package com.example.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ActiveLocationState
import com.example.data.AiPriceEstimator
import com.example.data.FuelType
import com.example.data.GuestLocalStore
import com.example.data.ItemBreakdown
import com.example.data.ItemCategory
import com.example.data.LocationBranchFinder
import com.example.data.MarketCatalog
import com.example.data.MarketFiyatiClient
import com.example.data.MarketFiyatiOffer
import com.example.data.MarketFiyatiResult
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
import com.example.data.SuggestionOrigin
import com.example.data.TrafficEngine
import com.example.data.TrafficSlot
import com.example.data.TurkishGrocerySuggestions
import com.example.data.UiState
import com.example.data.VehicleSettings
import com.example.data.normalizeTurkishSearch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * ViewModel for device-local guest mode (no Google Sign-In, no Firestore).
 * Supports shopping lists, live marketfiyati.org.tr prices, autocomplete,
 * AI price estimation, traffic & fuel comparison.
 */
class GuestMarketViewModel(
    private val store: GuestLocalStore,
    private val aiEstimator: AiPriceEstimator = AiPriceEstimator(),
    private val marketFiyatiClient: MarketFiyatiClient = MarketFiyatiClient(),
    private val branchFinder: LocationBranchFinder = LocationBranchFinder(marketFiyatiClient),
    private val onlineSuggestionClient: OnlineMarketSuggestionClient = OnlineMarketSuggestionClient()
) : ViewModel() {

    private val _snapshot = MutableStateFlow(store.load())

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

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    val listsState: StateFlow<UiState<List<ShoppingList>>> = _snapshot
        .map<GuestLocalStore.Snapshot, UiState<List<ShoppingList>>> { snap ->
            UiState.Success(snap.lists.sortedByDescending { it.updatedAt?.seconds ?: 0L })
        }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000L),
            UiState.Success(_snapshot.value.lists)
        )

    val effectiveSettings: StateFlow<VehicleSettings> = _snapshot
        .map { it.settings }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), _snapshot.value.settings)

    val priceHistoryState: StateFlow<UiState<List<PriceHistoryEntry>>> = _snapshot
        .map<GuestLocalStore.Snapshot, UiState<List<PriceHistoryEntry>>> { snap ->
            UiState.Success(snap.history.sortedByDescending { it.createdAt?.seconds ?: 0L })
        }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000L),
            UiState.Success(_snapshot.value.history)
        )

    val activeList: StateFlow<ShoppingList?> = _snapshot
        .map { snap ->
            val sorted = snap.lists.sortedByDescending { it.updatedAt?.seconds ?: 0L }
            val savedId = snap.settings.activeListId
            sorted.firstOrNull { it.id == savedId } ?: sorted.firstOrNull()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), _snapshot.value.lists.firstOrNull())

    val itemsState: StateFlow<UiState<List<ShoppingItem>>> = combine(_snapshot, activeList) { snap, active ->
        val items = if (active == null) {
            emptyList()
        } else {
            snap.items
                .filter { it.listId == active.id }
                .sortedByDescending { it.createdAt?.seconds ?: 0L }
        }
        UiState.Success<List<ShoppingItem>>(items)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Success(emptyList()))

    val comparisonsState: StateFlow<List<StoreComparison>> = combine(
        itemsState,
        effectiveSettings,
        _locationState,
        _trafficRefreshTick
    ) { itemsUi, settings, locState, _ ->
        val items = (itemsUi as? UiState.Success)?.data.orEmpty()
        computeComparisons(items, settings, locState.branches)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    private fun updateSnapshot(transform: (GuestLocalStore.Snapshot) -> GuestLocalStore.Snapshot) {
        val next = transform(_snapshot.value)
        _snapshot.value = next
        store.save(next)
    }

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
                        PriceSource.MARKET_FIYATI, null -> Unit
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
        updateSnapshot { snap ->
            snap.copy(settings = snap.settings.copy(activeListId = listId))
        }
    }

    fun createList(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) {
            emitMessage("Lütfen geçerli bir liste adı girin.")
            return
        }
        val now = store.nowTimestamp()
        val id = store.newId()
        val list = ShoppingList(
            id = id,
            userId = GuestLocalStore.GUEST_UID,
            name = clean.take(80),
            createdAt = now,
            updatedAt = now
        )
        updateSnapshot { snap ->
            snap.copy(
                lists = listOf(list) + snap.lists,
                settings = snap.settings.copy(activeListId = id)
            )
        }
        emitMessage("Yeni liste cihazda oluşturuldu.")
    }

    fun deleteActiveList() {
        val list = activeList.value ?: return
        updateSnapshot { snap ->
            val remaining = snap.lists.filterNot { it.id == list.id }
            snap.copy(
                lists = remaining,
                items = snap.items.filterNot { it.listId == list.id },
                settings = snap.settings.copy(activeListId = remaining.firstOrNull()?.id)
            )
        }
        emitMessage("\"${list.name}\" silindi.")
    }

    fun seedStarterList() {
        val now = store.nowTimestamp()
        val listId = store.newId()
        val newList = ShoppingList(
            id = listId,
            userId = GuestLocalStore.GUEST_UID,
            name = "Haftalık Karşıyaka Listesi",
            createdAt = now,
            updatedAt = now
        )
        val starterItems = MarketCatalog.starterGroceryList.map { product ->
            ShoppingItem(
                id = store.newId(),
                userId = GuestLocalStore.GUEST_UID,
                listId = listId,
                name = product.name,
                category = product.category.key,
                quantity = product.quantity,
                unit = product.unit,
                checked = false,
                createdAt = now,
                updatedAt = now
            )
        }
        updateSnapshot { snap ->
            snap.copy(
                lists = listOf(newList) + snap.lists,
                items = starterItems + snap.items,
                settings = snap.settings.copy(activeListId = listId)
            )
        }
        emitMessage("10 temel ürün cihazdaki listeye eklendi.")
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
                            existing.filter { it.origin == SuggestionOrigin.HISTORY }
                                .forEach { if (seen.add(normalizeTurkishSearch(it.title))) add(it) }
                            onlineItems.forEach {
                                val k = "${normalizeTurkishSearch(it.title)}|${it.sourceStoreKey?.key.orEmpty()}"
                                if (seen.add(k)) add(it)
                            }
                            existing.filter { it.origin == SuggestionOrigin.MARKET_FIYATI }
                                .forEach { if (seen.add(normalizeTurkishSearch(it.title))) add(it) }
                            existing.filter { it.origin == SuggestionOrigin.CATALOG }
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
            local.filter { it.origin == SuggestionOrigin.HISTORY }
                .forEach { if (seen.add(normalizeTurkishSearch(it.title))) add(it) }
            online.forEach {
                val k = "${normalizeTurkishSearch(it.title)}|${it.sourceStoreKey?.key.orEmpty()}"
                if (seen.add(k)) add(it)
            }
            remote.forEach { if (seen.add(normalizeTurkishSearch(it.title))) add(it) }
            local.filter { it.origin == SuggestionOrigin.CATALOG }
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
        val cleanName = name.trim()
        val cleanUnit = unit.trim().ifBlank { "adet" }.take(20)
        if (cleanName.isEmpty()) {
            emitMessage("Lütfen ürün adını girin.")
            return
        }
        if (quantity <= 0.0) {
            emitMessage("Miktar 0'dan büyük olmalıdır.")
            return
        }
        clearProductSuggestions()
        val now = store.nowTimestamp()
        var targetList = activeList.value
        val newListIfNeeded = if (targetList == null) {
            ShoppingList(
                id = store.newId(),
                userId = GuestLocalStore.GUEST_UID,
                name = "Haftalık Market",
                createdAt = now,
                updatedAt = now
            ).also { targetList = it }
        } else null

        val listId = targetList!!.id
        val newItemId = store.newId()
        val newItem = ShoppingItem(
            id = newItemId,
            userId = GuestLocalStore.GUEST_UID,
            listId = listId,
            name = cleanName.take(100),
            category = category.key,
            quantity = quantity,
            unit = cleanUnit,
            checked = false,
            createdAt = now,
            updatedAt = now
        )
        updateSnapshot { snap ->
            val updatedLists = if (newListIfNeeded != null) {
                listOf(newListIfNeeded) + snap.lists
            } else {
                snap.lists.map { if (it.id == listId) it.copy(updatedAt = now) else it }
            }
            snap.copy(
                lists = updatedLists,
                items = listOf(newItem) + snap.items,
                settings = snap.settings.copy(activeListId = listId)
            )
        }

        if (prefilledOffers.isNotEmpty()) {
            applyOffersLocally(newItemId, cleanName, cleanUnit, prefilledOffers)
            val storeNames = prefilledOffers.keys.joinToString(", ") { it.shortName }
            emitMessage("\"$cleanName\" eklendi ($storeNames fiyatı marketfiyati.org.tr'den alındı).")
            if (prefilledOffers.size < StoreKey.entries.size) {
                fetchMarketFiyatiInternal(newItemId, cleanName, cleanUnit)
            }
        } else {
            emitMessage("\"$cleanName\" eklendi, marketfiyati.org.tr fiyatları aranıyor...")
            fetchMarketFiyatiInternal(newItemId, cleanName, cleanUnit)
        }
    }

    fun fetchMarketFiyatiForItem(item: ShoppingItem, overrideName: String = item.name, overrideUnit: String = item.unit) {
        if (overrideName.isBlank()) return
        fetchMarketFiyatiInternal(item.id, overrideName.trim(), overrideUnit.trim().ifBlank { item.unit })
    }

    private fun fetchMarketFiyatiInternal(itemId: String, name: String, unit: String) {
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
                            applyOffersLocally(itemId, name, unit, outcome.matchedStores)
                            val storeNames = outcome.matchedStores.keys.joinToString(", ") { it.shortName }
                            emitMessage("\"$name\": marketfiyati.org.tr'den $storeNames fiyatı alındı.")
                        } else if (outcome.otherChainOffers.isNotEmpty()) {
                            val others = outcome.otherChainOffers.take(3).joinToString(", ") { it.marketName }
                            emitMessage("\"$name\": 5 hedef marketten fiyat yok ($others mevcut).")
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

    private fun applyOffersLocally(
        itemId: String,
        itemName: String,
        itemUnit: String,
        offersByStore: Map<StoreKey, MarketFiyatiOffer>
    ) {
        val now = store.nowTimestamp()
        updateSnapshot { snap ->
            val newHistory = offersByStore.map { (storeKey, offer) ->
                PriceHistoryEntry(
                    id = store.newId(),
                    userId = GuestLocalStore.GUEST_UID,
                    itemName = itemName,
                    storeKey = storeKey.key,
                    unit = itemUnit,
                    price = offer.price.coerceIn(0.0, 500000.0),
                    source = PriceSource.MARKET_FIYATI.key,
                    createdAt = now
                )
            }
            val updatedItems = snap.items.map { item ->
                if (item.id != itemId) item else item.copy(
                    pehlivanogluPrice = offersByStore[StoreKey.PEHLIVANOGLU]?.price ?: item.pehlivanogluPrice,
                    pehlivanogluSource = if (StoreKey.PEHLIVANOGLU in offersByStore) PriceSource.MARKET_FIYATI.key else item.pehlivanogluSource,
                    gurmarPrice = offersByStore[StoreKey.GURMAR]?.price ?: item.gurmarPrice,
                    gurmarSource = if (StoreKey.GURMAR in offersByStore) PriceSource.MARKET_FIYATI.key else item.gurmarSource,
                    migrosPrice = offersByStore[StoreKey.MIGROS]?.price ?: item.migrosPrice,
                    migrosSource = if (StoreKey.MIGROS in offersByStore) PriceSource.MARKET_FIYATI.key else item.migrosSource,
                    macroPrice = offersByStore[StoreKey.MACRO]?.price ?: item.macroPrice,
                    macroSource = if (StoreKey.MACRO in offersByStore) PriceSource.MARKET_FIYATI.key else item.macroSource,
                    carrefourPrice = offersByStore[StoreKey.CARREFOUR]?.price ?: item.carrefourPrice,
                    carrefourSource = if (StoreKey.CARREFOUR in offersByStore) PriceSource.MARKET_FIYATI.key else item.carrefourSource,
                    updatedAt = now
                )
            }
            snap.copy(items = updatedItems, history = (newHistory + snap.history).take(100))
        }
    }

    fun toggleItemChecked(item: ShoppingItem) {
        val now = store.nowTimestamp()
        updateSnapshot { snap ->
            snap.copy(
                items = snap.items.map {
                    if (it.id == item.id) it.copy(checked = !it.checked, updatedAt = now) else it
                }
            )
        }
    }

    fun deleteItem(item: ShoppingItem) {
        updateSnapshot { snap ->
            snap.copy(items = snap.items.filterNot { it.id == item.id })
        }
        emitMessage("\"${item.name}\" silindi.")
    }

    fun updateItemPrices(
        item: ShoppingItem,
        newName: String,
        newQuantity: Double,
        newUnit: String,
        prices: Map<StoreKey, Pair<Double, PriceSource>>
    ) {
        val now = store.nowTimestamp()
        val cleanName = newName.trim().ifBlank { item.name }.take(100)
        val cleanUnit = newUnit.trim().ifBlank { item.unit }.take(20)
        updateSnapshot { snap ->
            val newHistory = prices.mapNotNull { (storeKey, pair) ->
                val (price, source) = pair
                val old = item.priceFor(storeKey)
                if (old == null || kotlin.math.abs(old - price) > 0.01) {
                    PriceHistoryEntry(
                        id = store.newId(),
                        userId = GuestLocalStore.GUEST_UID,
                        itemName = cleanName,
                        storeKey = storeKey.key,
                        unit = cleanUnit,
                        price = price,
                        source = source.key,
                        createdAt = now
                    )
                } else null
            }
            val updatedItems = snap.items.map { cur ->
                if (cur.id != item.id) cur else cur.copy(
                    name = cleanName,
                    quantity = newQuantity,
                    unit = cleanUnit,
                    pehlivanogluPrice = prices[StoreKey.PEHLIVANOGLU]?.first ?: cur.pehlivanogluPrice,
                    pehlivanogluSource = prices[StoreKey.PEHLIVANOGLU]?.second?.key ?: cur.pehlivanogluSource,
                    gurmarPrice = prices[StoreKey.GURMAR]?.first ?: cur.gurmarPrice,
                    gurmarSource = prices[StoreKey.GURMAR]?.second?.key ?: cur.gurmarSource,
                    migrosPrice = prices[StoreKey.MIGROS]?.first ?: cur.migrosPrice,
                    migrosSource = prices[StoreKey.MIGROS]?.second?.key ?: cur.migrosSource,
                    macroPrice = prices[StoreKey.MACRO]?.first ?: cur.macroPrice,
                    macroSource = prices[StoreKey.MACRO]?.second?.key ?: cur.macroSource,
                    carrefourPrice = prices[StoreKey.CARREFOUR]?.first ?: cur.carrefourPrice,
                    carrefourSource = prices[StoreKey.CARREFOUR]?.second?.key ?: cur.carrefourSource,
                    updatedAt = now
                )
            }
            snap.copy(items = updatedItems, history = (newHistory + snap.history).take(100))
        }
        emitMessage("Ürün ve fiyatlar cihazda kaydedildi.")
    }

    fun estimatePricesWithAi(overwriteManual: Boolean = false) {
        val items = (itemsState.value as? UiState.Success)?.data.orEmpty()
        if (items.isEmpty()) {
            emitMessage("Fiyat tahmini için önce listeye ürün ekleyin.")
            return
        }
        if (_isEstimatingAi.value) return
        viewModelScope.launch {
            _isEstimatingAi.value = true
            aiEstimator.estimatePrices(items).fold(
                onSuccess = { outcome ->
                    _lastSearchSources.value = outcome.webSources
                    val now = store.nowTimestamp()
                    var updatedCount = 0
                    val addedHistory = mutableListOf<PriceHistoryEntry>()
                    updateSnapshot { snap ->
                        val updatedItems = snap.items.map { item ->
                            val storePrices = outcome.pricesByItemId[item.id] ?: return@map item
                            var cur = item
                            var changed = false
                            storePrices.forEach { (storeKey, rawPrice) ->
                                val existingSource = cur.sourceFor(storeKey)
                                if ((existingSource == PriceSource.MANUAL || existingSource == PriceSource.MARKET_FIYATI) && !overwriteManual) {
                                    return@forEach
                                }
                                val price = rawPrice.coerceIn(0.0, 500000.0)
                                changed = true
                                addedHistory.add(
                                    PriceHistoryEntry(
                                        id = store.newId(),
                                        userId = GuestLocalStore.GUEST_UID,
                                        itemName = item.name,
                                        storeKey = storeKey.key,
                                        unit = item.unit,
                                        price = price,
                                        source = PriceSource.AI_ESTIMATE.key,
                                        createdAt = now
                                    )
                                )
                                cur = when (storeKey) {
                                    StoreKey.PEHLIVANOGLU -> cur.copy(pehlivanogluPrice = price, pehlivanogluSource = PriceSource.AI_ESTIMATE.key)
                                    StoreKey.GURMAR -> cur.copy(gurmarPrice = price, gurmarSource = PriceSource.AI_ESTIMATE.key)
                                    StoreKey.MIGROS -> cur.copy(migrosPrice = price, migrosSource = PriceSource.AI_ESTIMATE.key)
                                    StoreKey.MACRO -> cur.copy(macroPrice = price, macroSource = PriceSource.AI_ESTIMATE.key)
                                    StoreKey.CARREFOUR -> cur.copy(carrefourPrice = price, carrefourSource = PriceSource.AI_ESTIMATE.key)
                                }
                            }
                            if (changed) {
                                updatedCount++
                                cur.copy(updatedAt = now)
                            } else item
                        }
                        snap.copy(items = updatedItems, history = (addedHistory + snap.history).take(100))
                    }
                    emitMessage(
                        if (updatedCount > 0) "$updatedCount ürün için AI fiyatları güncellendi."
                        else "Tüm fiyatlar zaten güncel."
                    )
                },
                onFailure = { err ->
                    emitMessage(err.localizedMessage ?: "AI fiyat tahmini başarısız oldu.")
                }
            )
            _isEstimatingAi.value = false
        }
    }

    fun selectTrafficSlot(slot: TrafficSlot) {
        updateSnapshot { snap ->
            snap.copy(settings = snap.settings.copy(trafficSlot = slot.key))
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
        updateSnapshot { snap ->
            snap.copy(
                settings = snap.settings.copy(
                    fuelType = fuelType.key,
                    consumptionPer100Km = consumptionPer100Km,
                    fuelPricePerUnit = fuelPricePerUnit
                )
            )
        }
        emitMessage("Araç ve yakıt ayarları cihazda kaydedildi.")
    }

    fun deleteHistoryEntry(entry: PriceHistoryEntry) {
        updateSnapshot { snap ->
            snap.copy(history = snap.history.filterNot { it.id == entry.id })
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
