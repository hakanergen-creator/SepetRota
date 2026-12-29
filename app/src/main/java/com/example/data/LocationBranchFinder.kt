package com.example.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private const val TAG = "LocationBranchFinder"
private const val OVERPASS_URL = "https://overpass-api.de/api/interpreter"
private const val MAX_STALE_LOCATION_MS = 5 * 60 * 1000L

data class DiscoveredBranchResult(
    val branches: List<StoreBranch>,
    val unavailableStores: List<StoreKey>,
    val usedLiveNetwork: Boolean
)

class LocationBranchFinder(
    private val marketFiyatiClient: MarketFiyatiClient = MarketFiyatiClient()
) {

    fun hasLocationPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    suspend fun getCurrentDeviceLocation(context: Context): Location? = withContext(Dispatchers.Main) {
        if (!hasLocationPermission(context)) return@withContext null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return@withContext null

        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER
        ).filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }

        if (providers.isEmpty()) return@withContext null

        val now = System.currentTimeMillis()
        val bestLastKnown = providers.mapNotNull { provider ->
            runCatching { lm.getLastKnownLocation(provider) }.getOrNull()
        }.filter { loc ->
            now - loc.time <= MAX_STALE_LOCATION_MS
        }.minByOrNull { it.accuracy }

        if (bestLastKnown != null) return@withContext bestLastKnown

        // Request a single fresh foreground fix with timeout
        for (provider in providers) {
            val fresh = withTimeoutOrNull(8_000L) {
                requestSingleLocation(context, lm, provider)
            }
            if (fresh != null) return@withContext fresh
        }

        // Fallback to any older last-known fix if fresh fix timed out
        providers.mapNotNull { provider ->
            runCatching { lm.getLastKnownLocation(provider) }.getOrNull()
        }.minByOrNull { it.accuracy }
    }

    @SuppressLint("MissingPermission")
    private suspend fun requestSingleLocation(
        context: Context,
        lm: LocationManager,
        provider: String
    ): Location? = suspendCancellableCoroutine { cont ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val signal = CancellationSignal()
            cont.invokeOnCancellation { signal.cancel() }
            try {
                lm.getCurrentLocation(
                    provider,
                    signal,
                    ContextCompat.getMainExecutor(context)
                ) { loc ->
                    if (cont.isActive) cont.resume(loc)
                }
            } catch (e: Exception) {
                if (cont.isActive) cont.resume(null)
            }
        } else {
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    runCatching { lm.removeUpdates(this) }
                    if (cont.isActive) cont.resume(location)
                }
                override fun onProviderDisabled(provider: String) {
                    runCatching { lm.removeUpdates(this) }
                    if (cont.isActive) cont.resume(null)
                }
            }
            cont.invokeOnCancellation { runCatching { lm.removeUpdates(listener) } }
            try {
                @Suppress("DEPRECATION")
                lm.requestSingleUpdate(provider, listener, Looper.getMainLooper())
            } catch (e: Exception) {
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    @Suppress("DEPRECATION")
    suspend fun reverseGeocode(
        context: Context,
        lat: Double,
        lng: Double
    ): Pair<String, String> = withContext(Dispatchers.IO) {
        val coordFallback = String.format(Locale.US, "%.4f, %.4f", lat, lng)
        try {
            if (!Geocoder.isPresent()) return@withContext coordFallback to coordFallback
            val geocoder = Geocoder(context, Locale.forLanguageTag("tr-TR"))
            val addresses = geocoder.getFromLocation(lat, lng, 1)
            val addr = addresses?.firstOrNull() ?: return@withContext coordFallback to coordFallback
            val neighborhood = addr.subLocality?.takeIf { it.isNotBlank() }
            val thoroughfare = addr.thoroughfare?.takeIf { it.isNotBlank() }
            val district = addr.subAdminArea?.takeIf { it.isNotBlank() }
            val city = addr.adminArea?.takeIf { it.isNotBlank() }
            val shortLabel = listOfNotNull(neighborhood ?: thoroughfare, district)
                .joinToString(", ")
                .ifBlank { city ?: coordFallback }
            val fullLabel = listOfNotNull(thoroughfare, neighborhood, district, city)
                .joinToString(", ")
                .ifBlank { shortLabel }
            fullLabel to shortLabel
        } catch (e: Exception) {
            Log.w(TAG, "Reverse geocode failed", e)
            coordFallback to coordFallback
        }
    }

    suspend fun discoverNearestBranches(
        originLat: Double,
        originLng: Double,
        maxRadiusKm: Double = MarketCatalog.MAX_RADIUS_KM
    ): DiscoveredBranchResult = withContext(Dispatchers.IO) {
        val candidatesByStore = mutableMapOf<StoreKey, MutableList<Pair<Double, StoreBranch>>>()
        var liveSuccess = false

        // 1) Query real supermarket locations from OpenStreetMap Overpass API within maxRadiusKm
        val overpassBranches = runCatching {
            queryOverpassSupermarkets(originLat, originLng, maxRadiusKm)
        }.getOrElse { err ->
            Log.w(TAG, "Overpass query failed", err)
            emptyList()
        }
        if (overpassBranches.isNotEmpty()) {
            liveSuccess = true
            overpassBranches.forEach { (straightKm, branch) ->
                if (straightKm <= maxRadiusKm) {
                    candidatesByStore.getOrPut(branch.storeKey) { mutableListOf() }
                        .add(straightKm to branch)
                }
            }
        }

        // 2) Also query real nearby depots from marketfiyati.org.tr
        val depotOffers = runCatching {
            marketFiyatiClient.discoverNearbyDepots(originLat, originLng, maxRadiusKm)
        }.getOrElse { err ->
            Log.w(TAG, "marketfiyati depot discovery failed", err)
            emptyList()
        }
        if (depotOffers.isNotEmpty()) {
            liveSuccess = true
            depotOffers.forEach { depot ->
                val store = depot.storeKey ?: return@forEach
                val distKm = depot.distanceKm ?: return@forEach
                if (distKm <= maxRadiusKm) {
                    val roadKm = ((distKm * 1.25).coerceAtLeast(0.2) * 10.0).roundToInt() / 10.0
                    if (roadKm <= maxRadiusKm + 0.4) {
                        val branch = StoreBranch(
                            storeKey = store,
                            branchName = depot.depotName.ifBlank { store.displayName },
                            address = depot.address.ifBlank { "${store.displayName} şubesi" },
                            formatLabel = "marketfiyati.org.tr şubesi",
                            routeNote = "Konumunuza ${String.format(Locale.forLanguageTag("tr-TR"), "%.1f", roadKm)} km",
                            latitude = depot.latitude,
                            longitude = depot.longitude,
                            oneWayDistanceKm = roadKm,
                            baseOneWayMinutes = ((roadKm / 26.0) * 60.0).roundToInt().coerceAtLeast(3),
                            rushHourPenaltyFactor = rushFactorFor(store)
                        )
                        candidatesByStore.getOrPut(store) { mutableListOf() }
                            .add(distKm to branch)
                    }
                }
            }
        }

        // 3) Include verified home branches ONLY if they are strictly within maxRadiusKm of the active origin
        MarketCatalog.branches.forEach { homeBranch ->
            val straightKm = haversineKm(originLat, originLng, homeBranch.latitude, homeBranch.longitude)
            if (straightKm <= maxRadiusKm) {
                val roadKm = ((straightKm * 1.25).coerceAtLeast(0.2) * 10.0).roundToInt() / 10.0
                val isAtHome = haversineKm(originLat, originLng, MarketCatalog.ORIGIN_LAT, MarketCatalog.ORIGIN_LNG) < 0.25
                val adjusted = if (isAtHome) homeBranch else homeBranch.copy(
                    oneWayDistanceKm = roadKm,
                    baseOneWayMinutes = ((roadKm / 26.0) * 60.0).roundToInt().coerceAtLeast(3),
                    routeNote = "Konumunuza ${String.format(Locale.forLanguageTag("tr-TR"), "%.1f", roadKm)} km"
                )
                // Prefer verified home branch when right at home address and no closer live branch
                candidatesByStore.getOrPut(homeBranch.storeKey) { mutableListOf() }
                    .add(straightKm to adjusted)
            }
        }

        val nearestPerStore = mutableListOf<StoreBranch>()
        val unavailable = mutableListOf<StoreKey>()
        val isAtHome = haversineKm(originLat, originLng, MarketCatalog.ORIGIN_LAT, MarketCatalog.ORIGIN_LNG) < 0.25

        StoreKey.entries.forEach { storeKey ->
            val list = candidatesByStore[storeKey]
            if (list.isNullOrEmpty()) {
                unavailable.add(storeKey)
            } else {
                val best = if (isAtHome) {
                    // When at home address, prefer the nearest verified/known large branch if within 3 km
                    list.minByOrNull { it.first }!!.second
                } else {
                    list.minByOrNull { it.first }!!.second
                }
                nearestPerStore.add(best)
            }
        }

        DiscoveredBranchResult(
            branches = nearestPerStore.sortedBy { it.oneWayDistanceKm },
            unavailableStores = unavailable,
            usedLiveNetwork = liveSuccess
        )
    }

    private fun queryOverpassSupermarkets(
        lat: Double,
        lng: Double,
        radiusKm: Double
    ): List<Pair<Double, StoreBranch>> {
        val radiusMeters = (radiusKm * 1000.0).roundToInt().coerceIn(500, 3000)
        val ql = """
            [out:json][timeout:10];
            (
              node["shop"~"supermarket|convenience"](around:$radiusMeters,$lat,$lng);
              way["shop"~"supermarket|convenience"](around:$radiusMeters,$lat,$lng);
            );
            out center 80;
        """.trimIndent()

        var conn: HttpURLConnection? = null
        return try {
            val url = URL(OVERPASS_URL)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 7_000
                readTimeout = 9_000
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                setRequestProperty("User-Agent", "SepetRotaAndroid/1.0")
            }
            val body = "data=" + java.net.URLEncoder.encode(ql, "UTF-8")
            OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { writer ->
                writer.write(body)
                writer.flush()
            }
            if (conn.responseCode !in 200..299) return emptyList()
            val text = conn.inputStream.use { stream ->
                BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).readText()
            }
            val root = JSONObject(text)
            val elements = root.optJSONArray("elements") ?: return emptyList()
            val results = mutableListOf<Pair<Double, StoreBranch>>()

            for (i in 0 until elements.length()) {
                val el = elements.optJSONObject(i) ?: continue
                val tags = el.optJSONObject("tags") ?: continue
                val name = tags.optString("name").trim()
                val brand = tags.optString("brand").trim()
                val combined = "$brand $name"
                val storeKey = mapNameToStoreKey(combined) ?: continue

                val elLat = if (el.has("lat")) el.optDouble("lat") else el.optJSONObject("center")?.optDouble("lat") ?: Double.NaN
                val elLng = if (el.has("lon")) el.optDouble("lon") else el.optJSONObject("center")?.optDouble("lon") ?: Double.NaN
                if (elLat.isNaN() || elLng.isNaN()) continue

                val straightKm = haversineKm(lat, lng, elLat, elLng)
                if (straightKm > radiusKm) continue
                val roadKm = ((straightKm * 1.25).coerceAtLeast(0.2) * 10.0).roundToInt() / 10.0
                val street = tags.optString("addr:street").trim()
                val houseNo = tags.optString("addr:housenumber").trim()
                val suburb = tags.optString("addr:suburb").trim()
                val addr = listOf(
                    listOf(street, houseNo).filter { it.isNotBlank() }.joinToString(" "),
                    suburb
                ).filter { it.isNotBlank() }.joinToString(", ")
                    .ifBlank { "Konumunuza en yakın şube" }

                val displayName = name.ifBlank { storeKey.displayName }
                results.add(
                    straightKm to StoreBranch(
                        storeKey = storeKey,
                        branchName = displayName,
                        address = addr,
                        formatLabel = if (tags.optString("shop") == "supermarket") "Süpermarket" else "Market",
                        routeNote = "Konumunuza ${String.format(Locale.forLanguageTag("tr-TR"), "%.1f", roadKm)} km",
                        latitude = elLat,
                        longitude = elLng,
                        oneWayDistanceKm = roadKm,
                        baseOneWayMinutes = ((roadKm / 26.0) * 60.0).roundToInt().coerceAtLeast(3),
                        rushHourPenaltyFactor = rushFactorFor(storeKey)
                    )
                )
            }
            results
        } finally {
            conn?.disconnect()
        }
    }

    private fun mapNameToStoreKey(raw: String): StoreKey? {
        val m = normalizeTurkishSearch(raw)
        return when {
            "carrefour" in m -> StoreKey.CARREFOUR
            "macrocenter" in m || "macro center" in m -> StoreKey.MACRO
            "migros" in m -> StoreKey.MIGROS
            "gurmar" in m -> StoreKey.GURMAR
            "pehlivanoglu" in m || "pehlivan" in m -> StoreKey.PEHLIVANOGLU
            else -> null
        }
    }

    private fun rushFactorFor(storeKey: StoreKey): Double = when (storeKey) {
        StoreKey.PEHLIVANOGLU -> 1.55
        StoreKey.GURMAR -> 1.70
        StoreKey.MIGROS -> 1.80
        StoreKey.MACRO -> 1.90
        StoreKey.CARREFOUR -> 1.85
    }

    companion object {
        fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val r = 6371.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2).pow(2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLon / 2).pow(2)
            return r * 2 * atan2(sqrt(a), sqrt(1 - a))
        }
    }
}
