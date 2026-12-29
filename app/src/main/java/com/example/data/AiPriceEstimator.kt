package com.example.data

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.Locale

private const val TAG = "AiPriceEstimator"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class PriceWebSource(
    val title: String,
    val url: String
)

data class PriceEstimateResult(
    val pricesByItemId: Map<String, Map<StoreKey, Double>>,
    val webSources: List<PriceWebSource>,
    val usedWebSearch: Boolean
)

class AiPriceEstimator {
    private val priceSchema = Schema.obj(
        properties = mapOf(
            "items" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "itemId" to Schema.string(description = "Aynen gönderilen itemId değeri"),
                        "pehlivanogluPrice" to Schema.double(description = "Pehlivanoğlu Atakent birim fiyatı (TL)"),
                        "gurmarPrice" to Schema.double(description = "Gürmar Atakent Büyük Şube birim fiyatı (TL)"),
                        "migrosPrice" to Schema.double(description = "Migros birim fiyatı (TL)"),
                        "macroPrice" to Schema.double(description = "Macrocenter birim fiyatı (TL)"),
                        "carrefourPrice" to Schema.double(description = "CarrefourSA birim fiyatı (TL)")
                    )
                ),
                description = "Her ürün için 5 marketin güncel birim TL fiyatları"
            )
        )
    )

    private val searchSystemPrompt = content {
        text(
            "Sen İzmir Karşıyaka bölgesindeki ve kullanıcının konumuna en yakın büyük marketlerin güncel online satış fiyatlarını " +
                "araştıran bir alışveriş asistanısın. Google Arama aracını kullanarak şu kaynaklardan " +
                "verilen ürünlerin güncel KDV dahil BİRİM fiyatlarını (TL) bul:\n" +
                "- carrefoursa.com (CarrefourSA)\n" +
                "- migros.com.tr (Migros Sanal Market / MMM Migros)\n" +
                "- macrocenter.com.tr (Macroonline / Macrocenter)\n" +
                "- gurmar.com.tr (Gürmar Online)\n" +
                "- alipehlivanoglu.com.tr / cimri.com / akakce.com (Pehlivanoğlu & karşılaştırma)\n" +
                "Her ürün için tam itemId değerini koruyarak 5 marketin bulduğun veya en yakın " +
                "karşılaştırma kaynaklı TL birim fiyatlarını net liste halinde özetle. " +
                "Pehlivanoğlu için doğrudan online fiyat bulunamazsa güncel yerel market ve katalog " +
                "fiyat düzeyine göre belirt."
        )
    }

    private val formatSystemPrompt = content {
        text(
            "Verilen araştırma notlarındaki her ürün için 5 marketin birim TL fiyatlarını " +
                "eksiksiz JSON formatına dönüştür. Sadece verilen itemId değerlerini birebir döndür. " +
                "Fiyatlar tek BİRİM (1 L, 1 kg, 1 paket veya 1 adet) fiyatı olmalıdır."
        )
    }

    private fun buildSearchConfig(level: ThinkingLevel) = generationConfig {
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private fun buildFormatConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = priceSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    // Step 1: Grounded web search (WITHOUT responseSchema to avoid HTTP 400 conflict)
    private val primarySearchModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildSearchConfig(ThinkingLevel.LOW),
            systemInstruction = searchSystemPrompt,
            tools = listOf(Tool.googleSearch())
        )
    }

    private val fallbackSearchModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildSearchConfig(ThinkingLevel.MINIMAL),
            systemInstruction = searchSystemPrompt,
            tools = listOf(Tool.googleSearch())
        )
    }

    // Step 2: Strict structured JSON formatter (WITHOUT search tools)
    private val primaryFormatModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildFormatConfig(ThinkingLevel.LOW),
            systemInstruction = formatSystemPrompt
        )
    }

    private val fallbackFormatModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildFormatConfig(ThinkingLevel.MINIMAL),
            systemInstruction = formatSystemPrompt
        )
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase(Locale.ROOT)
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private fun isAppCheckOrAuthError(e: Exception): Boolean {
        val message = e.message.orEmpty().lowercase(Locale.ROOT)
        return "app check" in message || Regex("\\b(?:401|403)\\b").containsMatchIn(message)
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun estimatePrices(items: List<ShoppingItem>): Result<PriceEstimateResult> {
        if (items.isEmpty()) {
            return Result.success(PriceEstimateResult(emptyMap(), emptyList(), false))
        }

        val itemsPrompt = buildString {
            appendLine("Aşağıdaki ürünler için carrefoursa.com, migros.com.tr, macrocenter.com.tr, gurmar.com.tr, cimri.com ve alipehlivanoglu.com.tr kaynaklarından güncel TL birim fiyatlarını araştır:")
            items.forEach { item ->
                appendLine("- itemId=\"${item.id}\" | urun=\"${item.name}\" | birim=\"${item.unit}\" | miktar=${item.quantity}")
            }
        }

        // Step 1: Try live Google Search grounding
        var searchSummaryText: String? = null
        val webSources = mutableListOf<PriceWebSource>()
        var usedWebSearch = false

        try {
            val searchResponse = runWithFallback(primarySearchModel, fallbackSearchModel) { model ->
                model.generateContent(itemsPrompt)
            }
            val text = searchResponse.text
            if (!text.isNullOrBlank()) {
                searchSummaryText = text
                val chunks = searchResponse.candidates.firstOrNull()?.groundingMetadata?.groundingChunks
                chunks?.forEach { chunk ->
                    val web = chunk.web
                    val uri = web?.uri
                    if (!uri.isNullOrBlank()) {
                        val title = web.title?.takeIf { it.isNotBlank() } ?: uri
                        webSources.add(PriceWebSource(title = title, url = uri))
                    }
                }
                usedWebSearch = webSources.isNotEmpty()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isAppCheckOrAuthError(e)) {
                Log.e(TAG, "App Check/Auth error during grounded search", e)
                return Result.failure(e)
            }
            // Grounding tool may be unavailable on some models/tiers; proceed transparently with ungrounded estimate
            Log.w(TAG, "Web search grounding unavailable, falling back to direct AI estimation", e)
        }

        // Step 2: Convert grounded notes (or direct product list) into strict JSON
        val formatPrompt = if (searchSummaryText != null) {
            buildString {
                appendLine("Aşağıdaki online araştırma notlarından her ürünün 5 market birim TL fiyatını çıkar:")
                appendLine()
                appendLine(searchSummaryText)
                appendLine()
                appendLine("Kullanılacak kesin itemId listesi:")
                items.forEach { item ->
                    appendLine("- itemId=\"${item.id}\" | urun=\"${item.name}\" | birim=\"${item.unit}\"")
                }
            }
        } else {
            buildString {
                appendLine("Web aramasına erişilemedi. CarrefourSA, Migros, Macrocenter, Gürmar ve Pehlivanoğlu için güncel yaklaşık TL birim fiyatlarını JSON olarak üret:")
                items.forEach { item ->
                    appendLine("- itemId=\"${item.id}\" | urun=\"${item.name}\" | birim=\"${item.unit}\" | miktar=${item.quantity}")
                }
            }
        }

        return try {
            val jsonText = runWithFallback(primaryFormatModel, fallbackFormatModel) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(formatPrompt).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            }
            if (jsonText.isBlank()) {
                return Result.failure(IllegalStateException("Yapay zeka boş yanıt döndürdü."))
            }
            val parsed = parsePricesJson(jsonText)
            if (parsed.isEmpty()) {
                Result.failure(IllegalStateException("Tahmin edilen fiyat verisi okunamadı."))
            } else {
                val distinctSources = webSources.distinctBy { it.url }.take(8)
                Result.success(
                    PriceEstimateResult(
                        pricesByItemId = parsed,
                        webSources = distinctSources,
                        usedWebSearch = usedWebSearch
                    )
                )
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Price estimation timed out after fallback", e)
            Result.failure(IllegalStateException("Fiyat tahmini zaman aşımına uğradı. Lütfen tekrar deneyin."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Price estimation failed", e)
            Result.failure(e)
        }
    }

    private fun parsePricesJson(rawJson: String): Map<String, Map<StoreKey, Double>> {
        val root = JSONObject(rawJson)
        val arr = root.getJSONArray("items")
        val result = mutableMapOf<String, Map<StoreKey, Double>>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val id = obj.optString("itemId").trim()
            if (id.isBlank()) continue
            val map = buildMap<StoreKey, Double> {
                obj.optDouble("pehlivanogluPrice").takeIf { !it.isNaN() && it >= 0.0 }?.let { put(StoreKey.PEHLIVANOGLU, it) }
                obj.optDouble("gurmarPrice").takeIf { !it.isNaN() && it >= 0.0 }?.let { put(StoreKey.GURMAR, it) }
                obj.optDouble("migrosPrice").takeIf { !it.isNaN() && it >= 0.0 }?.let { put(StoreKey.MIGROS, it) }
                obj.optDouble("macroPrice").takeIf { !it.isNaN() && it >= 0.0 }?.let { put(StoreKey.MACRO, it) }
                obj.optDouble("carrefourPrice").takeIf { !it.isNaN() && it >= 0.0 }?.let { put(StoreKey.CARREFOUR, it) }
            }
            if (map.isNotEmpty()) {
                result[id] = map
            }
        }
        return result
    }
}
