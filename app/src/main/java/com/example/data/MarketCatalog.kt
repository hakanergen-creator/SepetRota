package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.util.Calendar
import kotlin.math.roundToInt

object MarketCatalog {
    const val ORIGIN_ADDRESS = "6421 Sokak, Yalı Mahallesi, Karşıyaka, İzmir"
    const val ORIGIN_SHORT = "6421 Sk., Yalı Mah."
    const val ORIGIN_LAT = 38.466313
    const val ORIGIN_LNG = 27.093773
    const val MAX_RADIUS_KM = 3.0

    /**
     * Real large-format branches strictly within 3 km of 6421 Sokak, Yalı Mahallesi, Karşıyaka.
     */
    val branches: List<StoreBranch> = listOf(
        StoreBranch(
            storeKey = StoreKey.PEHLIVANOGLU,
            branchName = "Pehlivanoğlu Atakent",
            address = "Caher Dudayev Blv. No:95/A, Karşıyaka",
            formatLabel = "Geniş Bulvar Süpermarketi",
            routeNote = "6418 Sk. → Caher Dudayev Blv.",
            latitude = 38.46995,
            longitude = 27.08650,
            oneWayDistanceKm = 1.1,
            baseOneWayMinutes = 4,
            rushHourPenaltyFactor = 1.55
        ),
        StoreBranch(
            storeKey = StoreKey.GURMAR,
            branchName = "Gürmar Atakent Büyük Şube",
            address = "Yalı Mah. Caher Dudayev Blv. No:123/1, Karşıyaka",
            formatLabel = "Büyük Mağaza",
            routeNote = "Caher Dudayev Blv. üzeri",
            latitude = 38.47545,
            longitude = 27.08044,
            oneWayDistanceKm = 2.0,
            baseOneWayMinutes = 6,
            rushHourPenaltyFactor = 1.75
        ),
        StoreBranch(
            storeKey = StoreKey.MIGROS,
            branchName = "Park Mavişehir MMM Migros",
            address = "Yalı Mah. 6500 Sk. No:8/A, Mavişehir / Karşıyaka",
            formatLabel = "3M (MMM) Büyük Format",
            routeNote = "Ahmet Kemal Baysak Blv. → 6500 Sk.",
            latitude = 38.47420,
            longitude = 27.07720,
            oneWayDistanceKm = 2.3,
            baseOneWayMinutes = 7,
            rushHourPenaltyFactor = 1.80
        ),
        StoreBranch(
            storeKey = StoreKey.MACRO,
            branchName = "Macrocenter MaviBahçe AVM",
            address = "Caher Dudayev Blv. No:40, MaviBahçe AVM Zemin Kat",
            formatLabel = "Büyük AVM Konsept Mağaza",
            routeNote = "Caher Dudayev Blv. → MaviBahçe otopark",
            latitude = 38.47361,
            longitude = 27.07472,
            oneWayDistanceKm = 2.5,
            baseOneWayMinutes = 8,
            rushHourPenaltyFactor = 1.95
        ),
        StoreBranch(
            storeKey = StoreKey.CARREFOUR,
            branchName = "CarrefourSA Hilltown AVM",
            address = "Mavişehir Mah. 6522 Sk. No:1, Hilltown AVM Zemin Kat, Karşıyaka",
            formatLabel = "Hipermarket",
            routeNote = "Caher Dudayev Blv. → Hilltown AVM",
            latitude = 38.47878,
            longitude = 27.07359,
            oneWayDistanceKm = 2.7,
            baseOneWayMinutes = 8,
            rushHourPenaltyFactor = 1.90
        )
    )

    fun branchFor(key: StoreKey): StoreBranch =
        branches.first { it.storeKey == key }

    data class StarterProduct(
        val name: String,
        val category: ItemCategory,
        val quantity: Double,
        val unit: String
    )

    val starterGroceryList = listOf(
        StarterProduct("Tam Yağlı Süt", ItemCategory.SUT, 2.0, "L"),
        StarterProduct("Gezen Tavuk Yumurta (15'li)", ItemCategory.SUT, 1.0, "paket"),
        StarterProduct("Süzme Peynir (500g)", ItemCategory.SUT, 1.0, "paket"),
        StarterProduct("Sızma Zeytinyağı (1L)", ItemCategory.BAKLIYAT, 1.0, "L"),
        StarterProduct("Baldo Pirinç (1kg)", ItemCategory.BAKLIYAT, 1.0, "kg"),
        StarterProduct("Salkım Domates", ItemCategory.MANAV, 1.5, "kg"),
        StarterProduct("Piliç Göğsü", ItemCategory.ET, 1.0, "kg"),
        StarterProduct("Doğal Maden Suyu (6'lı)", ItemCategory.ICECEK, 1.0, "paket"),
        StarterProduct("Tam Buğday Ekmeği", ItemCategory.FIRIN, 2.0, "adet"),
        StarterProduct("Bulaşık Makinesi Tableti (30'lu)", ItemCategory.TEMIZLIK, 1.0, "paket"),
    )
}

object TrafficEngine {
    fun estimateTraffic(
        branch: StoreBranch,
        slot: TrafficSlot,
        settings: VehicleSettings
    ): TrafficEstimate {
        val hourOfDay = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val effectiveMultiplier = when (slot) {
            TrafficSlot.NOW -> multiplierForHour(hourOfDay, branch.rushHourPenaltyFactor)
            TrafficSlot.MORNING -> 1.0 + (branch.rushHourPenaltyFactor - 1.0) * 0.72
            TrafficSlot.MIDDAY -> 1.0 + (branch.rushHourPenaltyFactor - 1.0) * 0.45
            TrafficSlot.RUSH_HOUR -> branch.rushHourPenaltyFactor
            TrafficSlot.EVENING -> 1.08
        }

        val slotDesc = when (slot) {
            TrafficSlot.NOW -> descriptionForHour(hourOfDay)
            TrafficSlot.MORNING -> "Sabah işe gidiş yoğunluğu"
            TrafficSlot.MIDDAY -> "Öğle saatleri normal akış"
            TrafficSlot.RUSH_HOUR -> "İş çıkışı ve AVM girişi yoğunluğu"
            TrafficSlot.EVENING -> "Akşam saatleri akıcı trafik"
        }

        val oneWayMin = (branch.baseOneWayMinutes * effectiveMultiplier).roundToInt().coerceAtLeast(3)
        val roundTripMin = oneWayMin * 2
        val level = when {
            effectiveMultiplier >= 1.55 -> TrafficLevel.HIGH
            effectiveMultiplier >= 1.25 -> TrafficLevel.MEDIUM
            else -> TrafficLevel.LOW
        }

        val roundTripKm = branch.oneWayDistanceKm * 2.0
        // Slight fuel overhead in stop-and-go traffic
        val trafficFuelFactor = when (level) {
            TrafficLevel.LOW -> 1.0
            TrafficLevel.MEDIUM -> 1.08
            TrafficLevel.HIGH -> 1.18
        }
        val fuelCost = (roundTripKm / 100.0) *
            settings.consumptionPer100Km *
            settings.fuelPricePerUnit *
            trafficFuelFactor

        return TrafficEstimate(
            oneWayMinutes = oneWayMin,
            roundTripMinutes = roundTripMin,
            level = level,
            roundTripDistanceKm = roundTripKm,
            roundTripFuelCostTry = fuelCost,
            slotDescription = slotDesc
        )
    }

    private fun multiplierForHour(hour: Int, rushPenalty: Double): Double = when (hour) {
        in 7..9 -> 1.0 + (rushPenalty - 1.0) * 0.75
        in 10..11 -> 1.15
        in 12..14 -> 1.0 + (rushPenalty - 1.0) * 0.45
        in 15..16 -> 1.32
        in 17..19 -> rushPenalty
        20 -> 1.25
        else -> 1.05
    }

    private fun descriptionForHour(hour: Int): String = when (hour) {
        in 7..9 -> "Şu an: Sabah yoğunluğu ($hour:00)"
        in 10..14 -> "Şu an: Orta/akıcı gündüz trafiği ($hour:00)"
        in 15..16 -> "Şu an: Yoğunlaşan öğleden sonra ($hour:00)"
        in 17..19 -> "Şu an: İş çıkışı yoğunluğu ($hour:00)"
        20 -> "Şu an: Hafifleyen akşam trafiği ($hour:00)"
        else -> "Şu an: Akıcı trafik ($hour:00)"
    }

    fun openDrivingDirections(
        context: Context,
        branch: StoreBranch,
        originLat: Double = MarketCatalog.ORIGIN_LAT,
        originLng: Double = MarketCatalog.ORIGIN_LNG
    ) {
        val origin = "$originLat,$originLng"
        val dest = "${branch.latitude},${branch.longitude}"
        val webUri = Uri.parse(
            "https://www.google.com/maps/dir/?api=1&origin=$origin&destination=$dest&travelmode=driving"
        )
        val mapsIntent = Intent(Intent.ACTION_VIEW, webUri).apply {
            setPackage("com.google.android.apps.maps")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(mapsIntent)
        } catch (_: Exception) {
            val fallback = Intent(Intent.ACTION_VIEW, webUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(fallback)
        }
    }
}

object OnlineMarketLinks {
    fun searchUrlFor(store: StoreKey, productName: String): String {
        val encoded = Uri.encode(productName.trim())
        return when (store) {
            StoreKey.MIGROS -> "https://www.migros.com.tr/arama?q=$encoded"
            StoreKey.MACRO -> "https://www.macrocenter.com.tr/arama?q=$encoded"
            StoreKey.GURMAR -> "https://www.gurmar.com.tr/arama?q=$encoded"
            StoreKey.CARREFOUR -> "https://www.carrefoursa.com/arama?text=$encoded"
            StoreKey.PEHLIVANOGLU -> "https://www.google.com/search?q=${Uri.encode("Ali Pehlivanoğlu ${productName.trim()} fiyat")}"
        }
    }

    fun labelFor(store: StoreKey): String = when (store) {
        StoreKey.MIGROS -> "Migros Sanal Market'te ara"
        StoreKey.MACRO -> "Macroonline'da ara"
        StoreKey.GURMAR -> "Gürmar Online'da ara"
        StoreKey.CARREFOUR -> "CarrefourSA Online'da ara"
        StoreKey.PEHLIVANOGLU -> "Pehlivanoğlu fiyatlarını ara"
    }

    fun openProductSearch(context: Context, store: StoreKey, productName: String) {
        val url = searchUrlFor(store, productName)
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            // No browser installed
        }
    }
}

object TurkishGrocerySuggestions {
    private val curatedProducts = listOf(
        // Süt & Kahvaltı
        MarketCatalog.StarterProduct("Tam Yağlı Süt", ItemCategory.SUT, 1.0, "L"),
        MarketCatalog.StarterProduct("Yarım Yağlı Süt", ItemCategory.SUT, 1.0, "L"),
        MarketCatalog.StarterProduct("Laktozsuz Süt", ItemCategory.SUT, 1.0, "L"),
        MarketCatalog.StarterProduct("Süzme Peynir (500g)", ItemCategory.SUT, 1.0, "paket"),
        MarketCatalog.StarterProduct("Beyaz Peynir", ItemCategory.SUT, 1.0, "kg"),
        MarketCatalog.StarterProduct("Kaşar Peyniri", ItemCategory.SUT, 1.0, "paket"),
        MarketCatalog.StarterProduct("Lor Peyniri", ItemCategory.SUT, 1.0, "paket"),
        MarketCatalog.StarterProduct("Doğal Yoğurt", ItemCategory.SUT, 1.0, "kg"),
        MarketCatalog.StarterProduct("Süzme Yoğurt", ItemCategory.SUT, 1.0, "kg"),
        MarketCatalog.StarterProduct("Tereyağı (500g)", ItemCategory.SUT, 1.0, "paket"),
        MarketCatalog.StarterProduct("Gezen Tavuk Yumurta (15'li)", ItemCategory.SUT, 1.0, "paket"),
        MarketCatalog.StarterProduct("Yumurta (30'lu)", ItemCategory.SUT, 1.0, "paket"),
        MarketCatalog.StarterProduct("Siyah Zeytin", ItemCategory.SUT, 1.0, "kg"),
        MarketCatalog.StarterProduct("Yeşil Zeytin", ItemCategory.SUT, 1.0, "kg"),
        MarketCatalog.StarterProduct("Labne Peynir", ItemCategory.SUT, 1.0, "kutu"),
        MarketCatalog.StarterProduct("Kefir", ItemCategory.SUT, 1.0, "L"),
        MarketCatalog.StarterProduct("Kaymak", ItemCategory.SUT, 1.0, "kutu"),
        MarketCatalog.StarterProduct("Süzme Bal", ItemCategory.SUT, 1.0, "kutu"),
        // Meyve & Sebze
        MarketCatalog.StarterProduct("Salkım Domates", ItemCategory.MANAV, 1.0, "kg"),
        MarketCatalog.StarterProduct("Salatalık", ItemCategory.MANAV, 1.0, "kg"),
        MarketCatalog.StarterProduct("Patates", ItemCategory.MANAV, 1.0, "kg"),
        MarketCatalog.StarterProduct("Kuru Soğan", ItemCategory.MANAV, 1.0, "kg"),
        MarketCatalog.StarterProduct("Sarımsak", ItemCategory.MANAV, 1.0, "kg"),
        MarketCatalog.StarterProduct("Yeşil Biber", ItemCategory.MANAV, 1.0, "kg"),
        MarketCatalog.StarterProduct("Kapya Biber", ItemCategory.MANAV, 1.0, "kg"),
        MarketCatalog.StarterProduct("Patlıcan", ItemCategory.MANAV, 1.0, "kg"),
        MarketCatalog.StarterProduct("Kabak", ItemCategory.MANAV, 1.0, "kg"),
        MarketCatalog.StarterProduct("Havuç", ItemCategory.MANAV, 1.0, "kg"),
        MarketCatalog.StarterProduct("Limon", ItemCategory.MANAV, 1.0, "kg"),
        MarketCatalog.StarterProduct("Maydanoz", ItemCategory.MANAV, 1.0, "adet"),
        MarketCatalog.StarterProduct("Muz", ItemCategory.MANAV, 1.0, "kg"),
        MarketCatalog.StarterProduct("Elma", ItemCategory.MANAV, 1.0, "kg"),
        MarketCatalog.StarterProduct("Portakal", ItemCategory.MANAV, 1.0, "kg"),
        MarketCatalog.StarterProduct("Mandalina", ItemCategory.MANAV, 1.0, "kg"),
        MarketCatalog.StarterProduct("Çilek", ItemCategory.MANAV, 1.0, "kg"),
        MarketCatalog.StarterProduct("Avokado", ItemCategory.MANAV, 1.0, "adet"),
        // Et & Şarküteri
        MarketCatalog.StarterProduct("Piliç Göğsü", ItemCategory.ET, 1.0, "kg"),
        MarketCatalog.StarterProduct("Piliç But", ItemCategory.ET, 1.0, "kg"),
        MarketCatalog.StarterProduct("Dana Kıyma", ItemCategory.ET, 1.0, "kg"),
        MarketCatalog.StarterProduct("Dana Kuşbaşı", ItemCategory.ET, 1.0, "kg"),
        MarketCatalog.StarterProduct("Dana Sucuk", ItemCategory.ET, 1.0, "paket"),
        MarketCatalog.StarterProduct("Hindi Füme", ItemCategory.ET, 1.0, "paket"),
        MarketCatalog.StarterProduct("Ton Balığı (3'lü)", ItemCategory.ET, 1.0, "paket"),
        // Temel Gıda
        MarketCatalog.StarterProduct("Sızma Zeytinyağı (1L)", ItemCategory.BAKLIYAT, 1.0, "L"),
        MarketCatalog.StarterProduct("Ayçiçek Yağı (2L)", ItemCategory.BAKLIYAT, 1.0, "L"),
        MarketCatalog.StarterProduct("Ayçiçek Yağı (5L)", ItemCategory.BAKLIYAT, 1.0, "L"),
        MarketCatalog.StarterProduct("Baldo Pirinç (1kg)", ItemCategory.BAKLIYAT, 1.0, "kg"),
        MarketCatalog.StarterProduct("Osmancık Pirinç (1kg)", ItemCategory.BAKLIYAT, 1.0, "kg"),
        MarketCatalog.StarterProduct("Pilavlık Bulgur", ItemCategory.BAKLIYAT, 1.0, "kg"),
        MarketCatalog.StarterProduct("Kırmızı Mercimek", ItemCategory.BAKLIYAT, 1.0, "kg"),
        MarketCatalog.StarterProduct("Nohut", ItemCategory.BAKLIYAT, 1.0, "kg"),
        MarketCatalog.StarterProduct("Kuru Fasulye", ItemCategory.BAKLIYAT, 1.0, "kg"),
        MarketCatalog.StarterProduct("Makarna (500g)", ItemCategory.BAKLIYAT, 1.0, "paket"),
        MarketCatalog.StarterProduct("Domates Salçası", ItemCategory.BAKLIYAT, 1.0, "kutu"),
        MarketCatalog.StarterProduct("Buğday Unu (2kg)", ItemCategory.BAKLIYAT, 1.0, "paket"),
        MarketCatalog.StarterProduct("Toz Şeker (1kg)", ItemCategory.BAKLIYAT, 1.0, "kg"),
        MarketCatalog.StarterProduct("İyotlu Sofra Tuzu", ItemCategory.BAKLIYAT, 1.0, "paket"),
        MarketCatalog.StarterProduct("Siyah Çay (1kg)", ItemCategory.BAKLIYAT, 1.0, "paket"),
        MarketCatalog.StarterProduct("Türk Kahvesi (100g)", ItemCategory.BAKLIYAT, 1.0, "paket"),
        // İçecek
        MarketCatalog.StarterProduct("Doğal Maden Suyu (6'lı)", ItemCategory.ICECEK, 1.0, "paket"),
        MarketCatalog.StarterProduct("İçme Suyu (5L)", ItemCategory.ICECEK, 1.0, "L"),
        MarketCatalog.StarterProduct("Ayran (1L)", ItemCategory.ICECEK, 1.0, "L"),
        MarketCatalog.StarterProduct("Portakal Suyu (1L)", ItemCategory.ICECEK, 1.0, "L"),
        MarketCatalog.StarterProduct("Şekersiz Kola", ItemCategory.ICECEK, 1.0, "L"),
        // Fırın
        MarketCatalog.StarterProduct("Tam Buğday Ekmeği", ItemCategory.FIRIN, 1.0, "adet"),
        MarketCatalog.StarterProduct("Ekşi Mayalı Ekmek", ItemCategory.FIRIN, 1.0, "adet"),
        MarketCatalog.StarterProduct("Simit", ItemCategory.FIRIN, 1.0, "adet"),
        MarketCatalog.StarterProduct("Tost Ekmeği", ItemCategory.FIRIN, 1.0, "paket"),
        MarketCatalog.StarterProduct("Lavaş", ItemCategory.FIRIN, 1.0, "paket"),
        MarketCatalog.StarterProduct("Yufka (5'li)", ItemCategory.FIRIN, 1.0, "paket"),
        // Temizlik
        MarketCatalog.StarterProduct("Bulaşık Makinesi Tableti (30'lu)", ItemCategory.TEMIZLIK, 1.0, "paket"),
        MarketCatalog.StarterProduct("Sıvı Bulaşık Deterjanı", ItemCategory.TEMIZLIK, 1.0, "L"),
        MarketCatalog.StarterProduct("Çamaşır Deterjanı", ItemCategory.TEMIZLIK, 1.0, "paket"),
        MarketCatalog.StarterProduct("Yumuşatıcı", ItemCategory.TEMIZLIK, 1.0, "L"),
        MarketCatalog.StarterProduct("Kağıt Havlu (6'lı)", ItemCategory.TEMIZLIK, 1.0, "paket"),
        MarketCatalog.StarterProduct("Tuvalet Kağıdı (16'lı)", ItemCategory.TEMIZLIK, 1.0, "paket"),
        MarketCatalog.StarterProduct("Çöp Poşeti", ItemCategory.TEMIZLIK, 1.0, "paket"),
        MarketCatalog.StarterProduct("Islak Mendil", ItemCategory.TEMIZLIK, 1.0, "paket"),
        MarketCatalog.StarterProduct("Sıvı El Sabunu", ItemCategory.TEMIZLIK, 1.0, "adet"),
        MarketCatalog.StarterProduct("Şampuan", ItemCategory.TEMIZLIK, 1.0, "adet"),
        MarketCatalog.StarterProduct("Diş Macunu", ItemCategory.TEMIZLIK, 1.0, "adet"),
        MarketCatalog.StarterProduct("Çamaşır Suyu", ItemCategory.TEMIZLIK, 1.0, "L")
    )

    fun localMatches(
        query: String,
        historyEntries: List<PriceHistoryEntry>,
        currentItems: List<ShoppingItem>,
        limit: Int = 8
    ): List<ProductSuggestion> {
        val normQuery = normalizeTurkishSearch(query)
        if (normQuery.isEmpty()) return emptyList()
        val queryTokens = normQuery.split(' ').filter { it.isNotBlank() }

        val seen = mutableSetOf<String>()
        val results = mutableListOf<Pair<Int, ProductSuggestion>>()

        fun consider(
            title: String,
            unit: String,
            category: ItemCategory,
            origin: SuggestionOrigin,
            originBonus: Int
        ) {
            val normTitle = normalizeTurkishSearch(title)
            if (normTitle.isEmpty() || !seen.add(normTitle)) return

            val score = matchScore(normTitle, normQuery, queryTokens)
            if (score <= 0) return

            results.add(
                (score + originBonus) to ProductSuggestion(
                    title = title,
                    unit = unit,
                    category = category,
                    origin = origin,
                    subtitle = "$unit • ${category.label}"
                )
            )
        }

        // Prioritize user's existing items & price history
        currentItems.forEach { item ->
            consider(
                title = item.name,
                unit = item.unit,
                category = ItemCategory.fromKey(item.category),
                origin = SuggestionOrigin.HISTORY,
                originBonus = 25
            )
        }
        historyEntries.forEach { entry ->
            consider(
                title = entry.itemName,
                unit = entry.unit,
                category = inferCategory(entry.itemName),
                origin = SuggestionOrigin.HISTORY,
                originBonus = 20
            )
        }
        curatedProducts.forEach { prod ->
            consider(
                title = prod.name,
                unit = prod.unit,
                category = prod.category,
                origin = SuggestionOrigin.CATALOG,
                originBonus = 0
            )
        }

        return results
            .sortedWith(compareByDescending<Pair<Int, ProductSuggestion>> { it.first }.thenBy { it.second.title.length })
            .map { it.second }
            .take(limit)
    }

    private fun matchScore(normTitle: String, normQuery: String, queryTokens: List<String>): Int {
        if (normTitle.startsWith(normQuery)) return 100
        val words = normTitle.split(' ')
        if (words.any { it.startsWith(normQuery) }) return 80
        if (normQuery in normTitle) return 60
        if (queryTokens.size > 1 && queryTokens.all { t -> normTitle.contains(t) }) return 55
        if (queryTokens.size > 1 && queryTokens.any { t -> t.length >= 3 && normTitle.contains(t) }) return 30
        return 0
    }

    fun inferUnit(unitInfo: String, fallback: String = "adet"): String {
        val norm = normalizeTurkishSearch(unitInfo)
        return when {
            norm.contains("kg") || norm.contains("kilo") -> "kg"
            Regex("\\b(l|lt|litre)\\b").containsMatchIn(norm) -> "L"
            Regex("\\b(g|gr|gram)\\b").containsMatchIn(norm) -> "g"
            norm.contains("paket") || norm.contains("li") -> "paket"
            norm.contains("kutu") -> "kutu"
            norm.contains("adet") -> "adet"
            else -> fallback
        }
    }

    fun inferCategory(title: String): ItemCategory {
        val n = normalizeTurkishSearch(title)
        return when {
            listOf("sut", "peynir", "yogurt", "tereyagi", "yumurta", "zeytin", "labne", "kefir", "kaymak", "bal", "recel").any { it in n } -> ItemCategory.SUT
            listOf("domates", "salatalik", "patates", "sogan", "sarimsak", "biber", "patlican", "kabak", "havuc", "limon", "maydanoz", "muz", "elma", "portakal", "mandalina", "cilek", "avokado", "marul", "ispanak", "uzum").any { it in n } -> ItemCategory.MANAV
            listOf("tavuk", "pilic", "dana", "kiyma", "kusbasi", "sucuk", "salam", "sosis", "hindi", "balik", "kofte", "pastirma").any { it in n } -> ItemCategory.ET
            listOf("ekmek", "simit", "pogaca", "lavas", "yufka", "kruvasan", "borek").any { it in n } -> ItemCategory.FIRIN
            listOf("maden suyu", "soda", "ayran", "kola", "gazoz", "meyve suyu", "icme suyu", "limonata", "enerji").any { it in n } -> ItemCategory.ICECEK
            listOf("deterjan", "sabun", "sampuan", "dis macun", "kagit havlu", "tuvalet kag", "cop poseti", "bulasik", "yumusatici", "camasir", "mendil", "temizleyic").any { it in n } -> ItemCategory.TEMIZLIK
            listOf("yag", "pirinc", "bulgur", "mercimek", "nohut", "fasulye", "makarna", "salca", "un", "seker", "tuz", "cay", "kahve", "baharat", "sirke").any { it in n } -> ItemCategory.BAKLIYAT
            else -> ItemCategory.GENEL
        }
    }
}
