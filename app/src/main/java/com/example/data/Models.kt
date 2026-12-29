package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.Exclude
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class StoreKey(
    val key: String,
    val displayName: String,
    val shortName: String
) {
    PEHLIVANOGLU("pehlivanoglu", "Pehlivanoğlu", "Pehlivanoğlu"),
    GURMAR("gurmar", "Gürmar", "Gürmar"),
    MIGROS("migros", "Migros (MMM)", "Migros"),
    MACRO("macro", "Makro (Macrocenter)", "Makro"),
    CARREFOUR("carrefour", "CarrefourSA", "Carrefour");

    companion object {
        fun fromKey(raw: String?): StoreKey? =
            entries.firstOrNull { it.key == raw }
    }
}

enum class PriceSource(val key: String, val label: String) {
    MARKET_FIYATI("MARKET_FIYATI", "marketfiyati.org.tr"),
    AI_ESTIMATE("AI_ESTIMATE", "AI Tahmini"),
    MANUAL("MANUAL", "Manuel");

    companion object {
        fun fromKey(raw: String?): PriceSource? =
            entries.firstOrNull { it.key == raw }
    }
}

enum class FuelType(
    val key: String,
    val label: String,
    val unitLabel: String,
    val defaultConsumption: Double,
    val defaultUnitPrice: Double
) {
    GASOLINE("GASOLINE", "Benzin", "L", 7.4, 46.5),
    DIESEL("DIESEL", "Dizel", "L", 5.8, 45.2),
    LPG("LPG", "LPG", "L", 9.0, 26.8),
    HYBRID("HYBRID", "Hibrit", "L", 4.6, 46.5),
    ELECTRIC("ELECTRIC", "Elektrik", "kWh", 15.5, 4.9);

    companion object {
        fun fromKey(raw: String?): FuelType =
            entries.firstOrNull { it.key == raw } ?: GASOLINE
    }
}

enum class TrafficSlot(
    val key: String,
    val label: String,
    val shortLabel: String
) {
    NOW("NOW", "Şimdi (Canlı Tahmin)", "Şimdi"),
    MORNING("MORNING", "Sabah (08:00-10:00)", "Sabah"),
    MIDDAY("MIDDAY", "Öğle (12:00-14:00)", "Öğle"),
    RUSH_HOUR("RUSH_HOUR", "İş Çıkışı (17:30-19:30)", "İş Çıkışı"),
    EVENING("EVENING", "Akşam (20:30+)", "Akşam");

    companion object {
        fun fromKey(raw: String?): TrafficSlot =
            entries.firstOrNull { it.key == raw } ?: NOW
    }
}

enum class ItemCategory(val key: String, val label: String) {
    GENEL("GENEL", "Genel"),
    SUT("SUT", "Süt & Kahvaltı"),
    MANAV("MANAV", "Meyve & Sebze"),
    ET("ET", "Et & Şarküteri"),
    BAKLIYAT("BAKLIYAT", "Temel Gıda"),
    ICECEK("ICECEK", "İçecek"),
    FIRIN("FIRIN", "Fırın"),
    TEMIZLIK("TEMIZLIK", "Temizlik");

    companion object {
        fun fromKey(raw: String?): ItemCategory =
            entries.firstOrNull { it.key == raw } ?: GENEL
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val uid: String = "",
    val email: String = "",
    val displayName: String? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ShoppingList(
    @DocumentId val id: String = "",
    val userId: String = "",
    val ownerUid: String = "",
    val ownerEmail: String = "",
    val name: String = "",
    val memberUids: List<String> = emptyList(),
    val sharedEmails: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    @get:Exclude
    val isShared: Boolean
        get() = ownerUid.isNotBlank()

    fun isOwnedBy(uid: String): Boolean =
        if (isShared) ownerUid == uid else userId == uid

    @get:Exclude
    val totalMembersCount: Int
        get() = if (!isShared) 1 else {
            val emails = (sharedEmails + ownerEmail).filter { it.isNotBlank() }.toSet()
            emails.size.coerceAtLeast(memberUids.size).coerceAtLeast(1)
        }
}

data class ShareListOutcome(
    val sharedListId: String,
    val invitedEmail: String,
    val userFoundInApp: Boolean
)

data class CollaboratorStatus(
    val email: String,
    val isActive: Boolean,
    val displayName: String? = null
)

@Keep
@IgnoreExtraProperties
data class ShoppingItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val listId: String = "",
    val name: String = "",
    val category: String = ItemCategory.GENEL.key,
    val quantity: Double = 1.0,
    val unit: String = "adet",
    val checked: Boolean = false,
    val pehlivanogluPrice: Double? = null,
    val pehlivanogluSource: String? = null,
    val gurmarPrice: Double? = null,
    val gurmarSource: String? = null,
    val migrosPrice: Double? = null,
    val migrosSource: String? = null,
    val macroPrice: Double? = null,
    val macroSource: String? = null,
    val carrefourPrice: Double? = null,
    val carrefourSource: String? = null,
    val updatedByEmail: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun priceFor(store: StoreKey): Double? = when (store) {
        StoreKey.PEHLIVANOGLU -> pehlivanogluPrice
        StoreKey.GURMAR -> gurmarPrice
        StoreKey.MIGROS -> migrosPrice
        StoreKey.MACRO -> macroPrice
        StoreKey.CARREFOUR -> carrefourPrice
    }

    fun sourceFor(store: StoreKey): PriceSource? = when (store) {
        StoreKey.PEHLIVANOGLU -> PriceSource.fromKey(pehlivanogluSource)
        StoreKey.GURMAR -> PriceSource.fromKey(gurmarSource)
        StoreKey.MIGROS -> PriceSource.fromKey(migrosSource)
        StoreKey.MACRO -> PriceSource.fromKey(macroSource)
        StoreKey.CARREFOUR -> PriceSource.fromKey(carrefourSource)
    }

    fun cheapestStorePrice(): Pair<StoreKey, Double>? {
        return StoreKey.entries
            .mapNotNull { store -> priceFor(store)?.let { store to it } }
            .minByOrNull { it.second }
    }
}

@Keep
@IgnoreExtraProperties
data class PriceHistoryEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val itemName: String = "",
    val storeKey: String = StoreKey.MIGROS.key,
    val unit: String = "adet",
    val price: Double = 0.0,
    val source: String = PriceSource.MANUAL.key,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class VehicleSettings(
    @DocumentId val id: String = "",
    val userId: String = "",
    val fuelType: String = FuelType.GASOLINE.key,
    val consumptionPer100Km: Double = FuelType.GASOLINE.defaultConsumption,
    val fuelPricePerUnit: Double = FuelType.GASOLINE.defaultUnitPrice,
    val trafficSlot: String = TrafficSlot.NOW.key,
    val activeListId: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class StoreBranch(
    val storeKey: StoreKey,
    val branchName: String,
    val address: String,
    val formatLabel: String,
    val routeNote: String,
    val latitude: Double,
    val longitude: Double,
    val oneWayDistanceKm: Double,
    val baseOneWayMinutes: Int,
    val rushHourPenaltyFactor: Double
)

enum class TrafficLevel(val label: String) {
    LOW("Akıcı"),
    MEDIUM("Orta Yoğun"),
    HIGH("Yoğun")
}

data class TrafficEstimate(
    val oneWayMinutes: Int,
    val roundTripMinutes: Int,
    val level: TrafficLevel,
    val roundTripDistanceKm: Double,
    val roundTripFuelCostTry: Double,
    val slotDescription: String
)

data class ItemBreakdown(
    val item: ShoppingItem,
    val unitPrice: Double?,
    val lineTotal: Double?,
    val source: PriceSource?
)

data class StoreComparison(
    val branch: StoreBranch,
    val basketTotalTry: Double,
    val pricedItemCount: Int,
    val missingItemCount: Int,
    val manualPriceCount: Int,
    val aiPriceCount: Int,
    val traffic: TrafficEstimate,
    val grandTotalWithFuelTry: Double,
    val diffFromCheapestTry: Double,
    val isCheapestBasket: Boolean,
    val isFastestRoute: Boolean,
    val breakdown: List<ItemBreakdown>
)

data class ActiveLocationState(
    val isUsingGps: Boolean = false,
    val originLat: Double = MarketCatalog.ORIGIN_LAT,
    val originLng: Double = MarketCatalog.ORIGIN_LNG,
    val originLabel: String = MarketCatalog.ORIGIN_ADDRESS,
    val originShortLabel: String = "Ev: ${MarketCatalog.ORIGIN_SHORT}",
    val branches: List<StoreBranch> = MarketCatalog.branches,
    val unavailableStores: List<StoreKey> = emptyList(),
    val isLocating: Boolean = false,
    val lastUpdatedMs: Long = 0L
)

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}
