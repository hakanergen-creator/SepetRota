package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private const val TAG = "MarketFiyatiClient"
private const val API_SEARCH_URL = "https://api.marketfiyati.org.tr/api/v2/search"
private const val CONNECT_TIMEOUT_MS = 8_000
private const val READ_TIMEOUT_MS = 10_000

data class MarketFiyatiOffer(
    val storeKey: StoreKey?,
    val marketName: String,
    val depotName: String,
    val productTitle: String,
    val unitInfo: String,
    val price: Double,
    val unitPriceText: String?,
    val distanceKm: Double?
)

data class MarketFiyatiResult(
    val query: String,
    val matchedStores: Map<StoreKey, MarketFiyatiOffer>,
    val otherChainOffers: List<MarketFiyatiOffer>
)

data class NearbyDepotInfo(
    val storeKey: StoreKey?,
    val marketName: String,
    val depotName: String,
    val address: String,
    val latitude: Double,
    val longitude: Double,
    val distanceKm: Double?
)

enum class SuggestionOrigin(val label: String) {
    HISTORY("Geçmiş"),
    MARKET_FIYATI("marketfiyati"),
    ONLINE_MARKET("Online Site"),
    CATALOG("Öneri")
}

data class ProductSuggestion(
    val title: String,
    val unit: String,
    val category: ItemCategory,
    val origin: SuggestionOrigin,
    val subtitle: String? = null,
    val matchedStores: Map<StoreKey, MarketFiyatiOffer> = emptyMap(),
    val sourceStoreKey: StoreKey? = null
)

private data class ScoredOffer(
    val score: Int,
    val offer: MarketFiyatiOffer
)

private fun isBetterScoredOffer(candidate: ScoredOffer, existing: ScoredOffer): Boolean {
    return candidate.score > existing.score ||
        (candidate.score == existing.score && candidate.offer.price < existing.offer.price)
}

class MarketFiyatiClient {

    suspend fun fetchPrices(
        productName: String,
        expectedUnit: String = "",
        originLat: Double = MarketCatalog.ORIGIN_LAT,
        originLng: Double = MarketCatalog.ORIGIN_LNG,
        maxDistanceKm: Double = MarketCatalog.MAX_RADIUS_KM
    ): Result<MarketFiyatiResult> = withContext(Dispatchers.IO) {
        val cleanQuery = productName.trim()
        if (cleanQuery.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Ürün adı boş olamaz."))
        }

        try {
            // Try bounded search around 6421 Sk., Karşıyaka first; fall back without distance if empty/400.
            var responseJson = executeSearch(
                keywords = cleanQuery,
                latitude = originLat,
                longitude = originLng,
                distanceKm = maxDistanceKm.toInt().coerceAtLeast(1)
            )
            if (responseJson == null || responseJson.optJSONArray("content").isNullOrEmpty()) {
                responseJson = executeSearch(
                    keywords = cleanQuery,
                    latitude = originLat,
                    longitude = originLng,
                    distanceKm = null
                )
            }
            if (responseJson == null) {
                return@withContext Result.failure(
                    IllegalStateException("marketfiyati.org.tr servisine şu anda ulaşılamadı.")
                )
            }
            val parsed = parseSearchResponse(
                query = cleanQuery,
                expectedUnit = expectedUnit,
                root = responseJson,
                originLat = originLat,
                originLng = originLng
            )
            Result.success(parsed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "marketfiyati.org.tr fetch failed for '$cleanQuery'", e)
            Result.failure(
                IllegalStateException(
                    e.localizedMessage ?: "marketfiyati.org.tr fiyat sorgusu başarısız oldu."
                )
            )
        }
    }

    suspend fun discoverNearbyDepots(
        originLat: Double,
        originLng: Double,
        maxDistanceKm: Double = MarketCatalog.MAX_RADIUS_KM
    ): List<NearbyDepotInfo> = withContext(Dispatchers.IO) {
        try {
            val responseJson = executeSearch(
                keywords = "süt",
                latitude = originLat,
                longitude = originLng,
                distanceKm = maxDistanceKm.toInt().coerceAtLeast(1)
            ) ?: return@withContext emptyList()

            val content = responseJson.optJSONArray("content")
                ?: responseJson.optJSONObject("data")?.optJSONArray("content")
                ?: return@withContext emptyList()

            val seen = mutableSetOf<String>()
            val result = mutableListOf<NearbyDepotInfo>()
            for (i in 0 until content.length()) {
                val product = content.optJSONObject(i) ?: continue
                val depots = product.optJSONArray("productDepotInfoList") ?: continue
                for (j in 0 until depots.length()) {
                    val depot = depots.optJSONObject(j) ?: continue
                    val rawMarket = depot.optString("marketAdi")
                        .ifBlank { depot.optString("marketName") }
                        .trim()
                    val depotName = depot.optString("depotName")
                        .ifBlank { depot.optString("branchName") }
                        .trim()
                    val storeKey = mapMarketToStoreKey(rawMarket, depotName) ?: continue
                    val dLat = depot.optDouble("latitude", Double.NaN)
                    val dLng = depot.optDouble("longitude", Double.NaN)
                    if (dLat.isNaN() || dLng.isNaN() || dLat == 0.0 || dLng == 0.0) continue
                    val distKm = haversineKm(originLat, originLng, dLat, dLng)
                    if (distKm > maxDistanceKm) continue
                    val key = "${storeKey.key}|${depotName.lowercase(Locale.ROOT)}"
                    if (!seen.add(key)) continue
                    val address = depot.optString("address")
                        .ifBlank { depot.optString("depotAddress") }
                        .trim()
                    result.add(
                        NearbyDepotInfo(
                            storeKey = storeKey,
                            marketName = formatMarketName(rawMarket),
                            depotName = depotName.ifBlank { storeKey.displayName },
                            address = address,
                            latitude = dLat,
                            longitude = dLng,
                            distanceKm = distKm
                        )
                    )
                }
            }
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Nearby depot discovery failed", e)
            emptyList()
        }
    }

    suspend fun searchSuggestions(
        query: String,
        originLat: Double = MarketCatalog.ORIGIN_LAT,
        originLng: Double = MarketCatalog.ORIGIN_LNG,
        maxResults: Int = 8
    ): List<ProductSuggestion> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.length < 2) return@withContext emptyList()

        try {
            val responseJson = executeSearch(
                keywords = cleanQuery,
                latitude = originLat,
                longitude = originLng,
                distanceKm = null
            ) ?: return@withContext emptyList()

            val content = responseJson.optJSONArray("content")
                ?: responseJson.optJSONObject("data")?.optJSONArray("content")
                ?: return@withContext emptyList()

            val seenTitles = mutableSetOf<String>()
            val suggestions = mutableListOf<ProductSuggestion>()

            for (i in 0 until content.length()) {
                if (suggestions.size >= maxResults) break
                val product = content.optJSONObject(i) ?: continue
                val rawTitle = product.optString("title")
                    .ifBlank { product.optString("productName") }
                    .trim()
                if (rawTitle.isBlank()) continue

                val brand = product.optString("brand").trim()
                val fullTitle = if (
                    brand.isNotBlank() &&
                    !brand.equals("Markasız", ignoreCase = true) &&
                    !rawTitle.contains(brand, ignoreCase = true)
                ) {
                    "$brand $rawTitle"
                } else {
                    rawTitle
                }

                val dedupKey = normalizeTurkishSearch(fullTitle)
                if (!seenTitles.add(dedupKey)) continue

                val unitInfo = product.optString("refinedVolumeOrWeight")
                    .ifBlank { product.optString("unit") }
                    .trim()
                val inferredUnit = TurkishGrocerySuggestions.inferUnit(unitInfo, fallback = "adet")
                val inferredCategory = TurkishGrocerySuggestions.inferCategory(fullTitle)

                val matchedStores = mutableMapOf<StoreKey, MarketFiyatiOffer>()
                var lowestPrice: Double? = null
                var lowestMarket: String? = null

                val depots = product.optJSONArray("productDepotInfoList")
                if (depots != null && depots.length() > 0) {
                    for (j in 0 until depots.length()) {
                        val depot = depots.optJSONObject(j) ?: continue
                        val price = depot.optDouble("price", Double.NaN)
                        if (price.isNaN() || price <= 0.0 || price > 500_000.0) continue

                        val rawMarket = depot.optString("marketAdi")
                            .ifBlank { depot.optString("marketName") }
                            .trim()
                        val depotName = depot.optString("depotName")
                            .ifBlank { depot.optString("branchName") }
                            .trim()
                        val dLat = depot.optDouble("latitude", Double.NaN)
                        val dLng = depot.optDouble("longitude", Double.NaN)
                        val distKm = if (!dLat.isNaN() && !dLng.isNaN() && dLat != 0.0 && dLng != 0.0) {
                            haversineKm(originLat, originLng, dLat, dLng)
                        } else null

                        val formattedMarket = formatMarketName(rawMarket)
                        if (lowestPrice == null || price < lowestPrice) {
                            lowestPrice = price
                            lowestMarket = formattedMarket
                        }

                        val storeKey = mapMarketToStoreKey(rawMarket, depotName)
                        if (storeKey != null) {
                            val offer = MarketFiyatiOffer(
                                storeKey = storeKey,
                                marketName = formattedMarket,
                                depotName = depotName,
                                productTitle = fullTitle,
                                unitInfo = unitInfo,
                                price = price,
                                unitPriceText = depot.optString("unitPrice").takeIf { it.isNotBlank() },
                                distanceKm = distKm
                            )
                            val prev = matchedStores[storeKey]
                            if (prev == null || (offer.distanceKm ?: 999.0) < (prev.distanceKm ?: 999.0)) {
                                matchedStores[storeKey] = offer
                            }
                        }
                    }
                } else {
                    val flatPrice = product.optDouble("price", Double.NaN)
                    val flatMarket = product.optString("marketName")
                        .ifBlank { product.optString("marketAdi") }
                        .trim()
                    if (!flatPrice.isNaN() && flatPrice > 0.0) {
                        lowestPrice = flatPrice
                        lowestMarket = formatMarketName(flatMarket)
                    }
                }

                val primaryStoreKey = matchedStores.entries
                    .minByOrNull { it.value.price }?.key
                val subtitleParts = buildList {
                    if (unitInfo.isNotBlank()) add(unitInfo)
                    if (lowestPrice != null) {
                        val priceText = String.format(Locale.forLanguageTag("tr-TR"), "%.2f ₺", lowestPrice)
                        if (!lowestMarket.isNullOrBlank()) add("$priceText • $lowestMarket") else add(priceText)
                    }
                    if (matchedStores.size > 1) {
                        add("${matchedStores.size} market")
                    }
                }
                suggestions.add(
                    ProductSuggestion(
                        title = fullTitle.take(100),
                        unit = inferredUnit,
                        category = inferredCategory,
                        origin = SuggestionOrigin.MARKET_FIYATI,
                        subtitle = subtitleParts.joinToString(" • ").ifBlank { null },
                        matchedStores = matchedStores,
                        sourceStoreKey = primaryStoreKey
                    )
                )
            }
            suggestions
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Suggestion search failed for '$cleanQuery'", e)
            emptyList()
        }
    }

    private fun executeSearch(
        keywords: String,
        latitude: Double,
        longitude: Double,
        distanceKm: Int?
    ): JSONObject? {
        val payload = JSONObject().apply {
            put("keywords", keywords)
            put("latitude", latitude)
            put("longitude", longitude)
            put("pages", 0)
            put("size", 24)
            if (distanceKm != null) {
                put("distance", distanceKm)
            }
        }

        var conn: HttpURLConnection? = null
        return try {
            val url = URL(API_SEARCH_URL)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Accept", "application/json, text/plain, */*")
                setRequestProperty("Origin", "https://marketfiyati.org.tr")
                setRequestProperty("Referer", "https://marketfiyati.org.tr/")
                setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Mobile Safari/537.36"
                )
            }

            OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { writer ->
                writer.write(payload.toString())
                writer.flush()
            }

            val code = conn.responseCode
            if (code !in 200..299) {
                val errBody = conn.errorStream?.use { stream ->
                    BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).readText()
                }.orEmpty()
                Log.w(TAG, "HTTP $code from marketfiyati.org.tr (distance=$distanceKm): ${errBody.take(200)}")
                if (code == 400 && distanceKm != null) return null
                throw IllegalStateException("marketfiyati.org.tr yanıt kodu: HTTP $code")
            }

            val body = conn.inputStream.use { stream ->
                BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).readText()
            }
            if (body.isBlank()) return null
            JSONObject(body)
        } finally {
            conn?.disconnect()
        }
    }

    private fun parseSearchResponse(
        query: String,
        expectedUnit: String,
        root: JSONObject,
        originLat: Double,
        originLng: Double
    ): MarketFiyatiResult {
        val content = root.optJSONArray("content")
            ?: root.optJSONObject("data")?.optJSONArray("content")
            ?: return MarketFiyatiResult(query, emptyMap(), emptyList())

        val queryTokens = normalizeForMatch(query)
            .split(' ')
            .filter { it.length >= 2 }

        val matchedCandidates = mutableMapOf<StoreKey, MutableList<ScoredOffer>>()
        val otherCandidates = mutableMapOf<String, ScoredOffer>()

        for (i in 0 until content.length()) {
            val product = content.optJSONObject(i) ?: continue
            val title = product.optString("title")
                .ifBlank { product.optString("productName") }
                .trim()
            if (title.isBlank()) continue

            val brand = product.optString("brand").trim()
            val fullTitle = if (brand.isNotBlank() && !brand.equals("Markasız", ignoreCase = true) && !title.contains(brand, ignoreCase = true)) {
                "$brand $title"
            } else {
                title
            }
            val unitInfo = product.optString("refinedVolumeOrWeight")
                .ifBlank { product.optString("unit") }
                .trim()

            val relevance = computeRelevance(
                title = fullTitle,
                unitInfo = unitInfo,
                queryTokens = queryTokens,
                expectedUnit = expectedUnit
            )

            val depots = product.optJSONArray("productDepotInfoList")
            if (depots != null && depots.length() > 0) {
                for (j in 0 until depots.length()) {
                    val depot = depots.optJSONObject(j) ?: continue
                    val rawPrice = depot.optDouble("price", Double.NaN)
                    if (rawPrice.isNaN() || rawPrice <= 0.0 || rawPrice > 500_000.0) continue

                    val rawMarket = depot.optString("marketAdi")
                        .ifBlank { depot.optString("marketName") }
                        .trim()
                    val depotName = depot.optString("depotName")
                        .ifBlank { depot.optString("branchName") }
                        .trim()
                    val unitPriceText = depot.optString("unitPrice").takeIf { it.isNotBlank() }

                    val dLat = depot.optDouble("latitude", Double.NaN)
                    val dLng = depot.optDouble("longitude", Double.NaN)
                    val distKm = if (!dLat.isNaN() && !dLng.isNaN() && dLat != 0.0 && dLng != 0.0) {
                        haversineKm(originLat, originLng, dLat, dLng)
                    } else null

                    val storeKey = mapMarketToStoreKey(rawMarket, depotName)
                    val offer = MarketFiyatiOffer(
                        storeKey = storeKey,
                        marketName = formatMarketName(rawMarket),
                        depotName = depotName,
                        productTitle = fullTitle,
                        unitInfo = unitInfo,
                        price = rawPrice,
                        unitPriceText = unitPriceText,
                        distanceKm = distKm
                    )

                    if (storeKey != null) {
                        matchedCandidates.getOrPut(storeKey) { mutableListOf() }
                            .add(ScoredOffer(relevance, offer))
                    } else if (rawMarket.isNotBlank()) {
                        val chainKey = normalizeForMatch(rawMarket)
                        val prev = otherCandidates[chainKey]
                        val candidate = ScoredOffer(relevance, offer)
                        if (prev == null || isBetterScoredOffer(candidate, prev)) {
                            otherCandidates[chainKey] = candidate
                        }
                    }
                }
            } else {
                // Alternate flat format fallback (data.content[])
                val rawPrice = product.optDouble("price", Double.NaN)
                val rawMarket = product.optString("marketName")
                    .ifBlank { product.optString("marketAdi") }
                    .trim()
                if (!rawPrice.isNaN() && rawPrice > 0.0 && rawMarket.isNotBlank()) {
                    val storeKey = mapMarketToStoreKey(rawMarket, product.optString("branchName"))
                    val offer = MarketFiyatiOffer(
                        storeKey = storeKey,
                        marketName = formatMarketName(rawMarket),
                        depotName = product.optString("branchName").trim(),
                        productTitle = fullTitle,
                        unitInfo = unitInfo,
                        price = rawPrice,
                        unitPriceText = null,
                        distanceKm = product.optDouble("distanceKm", Double.NaN).takeIf { !it.isNaN() }
                    )
                    if (storeKey != null) {
                        matchedCandidates.getOrPut(storeKey) { mutableListOf() }
                            .add(ScoredOffer(relevance, offer))
                    } else {
                        val chainKey = normalizeForMatch(rawMarket)
                        val prev = otherCandidates[chainKey]
                        val candidate = ScoredOffer(relevance, offer)
                        if (prev == null || isBetterScoredOffer(candidate, prev)) {
                            otherCandidates[chainKey] = candidate
                        }
                    }
                }
            }
        }

        val bestPerStore = buildMap<StoreKey, MarketFiyatiOffer> {
            matchedCandidates.forEach { (store, list) ->
                val best = list.sortedWith(
                    compareByDescending<ScoredOffer> { it.score }
                        .thenBy { it.offer.distanceKm ?: 999.0 }
                        .thenBy { it.offer.price }
                ).firstOrNull()?.offer
                if (best != null) put(store, best)
            }
        }

        val topOtherOffers = otherCandidates.values
            .sortedWith(
                compareByDescending<ScoredOffer> { it.score }
                    .thenBy { it.offer.price }
            )
            .map { it.offer }
            .take(5)

        return MarketFiyatiResult(
            query = query,
            matchedStores = bestPerStore,
            otherChainOffers = topOtherOffers
        )
    }

    private fun mapMarketToStoreKey(rawMarket: String, depotName: String): StoreKey? {
        val m = normalizeForMatch("$rawMarket $depotName")
        return when {
            "carrefour" in m -> StoreKey.CARREFOUR
            "macrocenter" in m || "macro" in m -> StoreKey.MACRO
            "migros" in m -> StoreKey.MIGROS
            "gurmar" in m -> StoreKey.GURMAR
            "pehlivanoglu" in m || "pehlivan" in m -> StoreKey.PEHLIVANOGLU
            else -> null
        }
    }

    private fun formatMarketName(raw: String): String {
        return when (normalizeForMatch(raw)) {
            "bim" -> "BİM"
            "a101" -> "A101"
            "sok" -> "ŞOK"
            "migros" -> "Migros"
            "carrefour", "carrefoursa" -> "CarrefourSA"
            "tarim kredi", "tarim_kredi" -> "Tarım Kredi"
            "hakmar", "hakmar express" -> "Hakmar Express"
            "macrocenter", "macro" -> "Macrocenter"
            "gurmar" -> "Gürmar"
            "pehlivanoglu" -> "Pehlivanoğlu"
            else -> raw.replace('_', ' ').trim().ifBlank { "Diğer Market" }
        }
    }

    private fun computeRelevance(
        title: String,
        unitInfo: String,
        queryTokens: List<String>,
        expectedUnit: String
    ): Int {
        val normTitle = normalizeForMatch(title)
        var score = 0
        queryTokens.forEach { token ->
            if (token in normTitle) score += 10
        }
        val normUnit = normalizeForMatch(expectedUnit)
        val normInfo = normalizeForMatch(unitInfo)
        if (normUnit.isNotBlank() && normInfo.isNotBlank()) {
            when {
                normUnit in listOf("l", "lt", "litre") && ("1 l" in normInfo || "1l" in normInfo || normInfo.endsWith(" l")) -> score += 4
                normUnit in listOf("kg", "kilo") && ("1 kg" in normInfo || "1kg" in normInfo || normInfo.endsWith(" kg")) -> score += 4
            }
        }
        return score
    }

    private fun normalizeForMatch(raw: String): String = normalizeTurkishSearch(raw)

    private fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2).pow(2)
        return r * 2 * atan2(sqrt(a), sqrt(1 - a))
    }

    private fun JSONArray?.isNullOrEmpty(): Boolean = this == null || this.length() == 0

    companion object {
        fun openWebSearch(context: Context, productName: String) {
            val encoded = Uri.encode(productName.trim())
            val url = "https://marketfiyati.org.tr/arama?q=$encoded"
            try {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            } catch (_: Exception) {
                // No browser installed
            }
        }
    }
}

fun normalizeTurkishSearch(raw: String): String {
    return raw
        .replace('İ', 'i')
        .replace('I', 'ı')
        .lowercase(Locale.forLanguageTag("tr-TR"))
        .replace('ç', 'c')
        .replace('ğ', 'g')
        .replace('ı', 'i')
        .replace('ö', 'o')
        .replace('ş', 's')
        .replace('ü', 'u')
        .replace('_', ' ')
        .replace(Regex("[^a-z0-9 ]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
}
