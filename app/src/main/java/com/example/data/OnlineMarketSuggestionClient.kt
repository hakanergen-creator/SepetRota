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
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "OnlineMarketSuggestions"
private const val PRIMARY_TIMEOUT_MS = 18_000L
private const val FALLBACK_TIMEOUT_MS = 25_000L
private const val MAX_CACHE_ENTRIES = 60

private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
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

/**
 * Fetches real product names directly from the 5 tracked Turkish supermarkets'
 * online sites via Firebase AI Logic with Google Search grounding.
 */
class OnlineMarketSuggestionClient {

    private val cache = ConcurrentHashMap<String, List<ProductSuggestion>>()

    private val suggestionSchema = Schema.obj(
        properties = mapOf(
            "products" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "title" to Schema.string(description = "Marketin online sitesindeki tam ürün adı (marka + gramaj/hacim dahil)"),
                        "store" to Schema.string(description = "carrefour, migros, macro, gurmar veya pehlivanoglu"),
                        "unitInfo" to Schema.string(description = "Gramaj veya hacim bilgisi, örn: 1 L, 500 g, 15'li"),
                        "priceTry" to Schema.double(description = "Bulunduysa TL fiyat, yoksa 0")
                    )
                ),
                description = "Marketlerin online sitelerinde bulunan gerçek ürün adları"
            )
        )
    )

    private val searchSystemPrompt = content {
        text(
            "Sen Türkiye'deki marketlerin online sitelerinde gerçek ürün adlarını arayan bir asistansın. " +
                "Google Arama aracını kullanarak şu sitelerde kullanıcının aradığı ürünün gerçek satış başlıklarını (marka + gramaj/hacim dahil) bul:\n" +
                "- carrefoursa.com (carrefour)\n" +
                "- migros.com.tr (migros)\n" +
                "- macrocenter.com.tr (macro)\n" +
                "- gurmar.com.tr (gurmar)\n" +
                "- alipehlivanoglu.com.tr veya pehlivanoglu.com.tr (pehlivanoglu)\n" +
                "En fazla 10 farklı, net ürün başlığı listele. Her satırda ürünün tam online başlığını, " +
                "bulunduğu market adını, gramaj/hacim bilgisini ve varsa TL fiyatını yaz. " +
                "Kesinlikle uydurma ürün veya sahte fiyat yazma."
        )
    }

    private val formatSystemPrompt = content {
        text(
            "Verilen arama sonuçlarındaki gerçek market ürünlerini JSON dizisine dönüştür. " +
                "store alanı yalnızca şu değerlerden biri olmalı: carrefour, migros, macro, gurmar, pehlivanoglu. " +
                "Fiyat belirtilmediyse priceTry değerini 0 yap."
        )
    }

    private fun buildSearchConfig(level: ThinkingLevel) = generationConfig {
        maxOutputTokens = 2048
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private fun buildFormatConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = suggestionSchema
        maxOutputTokens = 2048
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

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

    fun getCached(rawQuery: String): List<ProductSuggestion>? {
        val key = normalizeTurkishSearch(rawQuery.trim())
        if (key.length < 2) return null
        return cache[key]
    }

    suspend fun searchOnlineProductNames(rawQuery: String): Result<List<ProductSuggestion>> {
        val cleanQuery = rawQuery.trim()
        if (cleanQuery.length < 2) {
            return Result.success(emptyList())
        }
        val cacheKey = normalizeTurkishSearch(cleanQuery)
        cache[cacheKey]?.let { return Result.success(it) }

        val prompt = buildString {
            append("Aranan ürün: \"")
            append(cleanQuery)
            append("\". ")
            append("Şu sitelerde gerçek ürün başlıklarını bul: ")
            append("carrefoursa.com, migros.com.tr, macrocenter.com.tr, gurmar.com.tr, alipehlivanoglu.com.tr.")
        }

        return try {
            val searchResponse = runWithFallback(primarySearchModel, fallbackSearchModel) { model ->
                model.generateContent(prompt)
            }
            val notes = searchResponse.text.orEmpty().trim()
            if (notes.isBlank()) {
                return Result.success(emptyList())
            }

            val formatPrompt = "Aşağıdaki online market arama sonuçlarını JSON'a dönüştür:\n\n$notes"
            val jsonText = runWithFallback(primaryFormatModel, fallbackFormatModel) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(formatPrompt).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            }
            if (jsonText.isBlank()) {
                return Result.success(emptyList())
            }

            val parsed = parseSuggestionsJson(jsonText)
            if (parsed.isNotEmpty()) {
                if (cache.size >= MAX_CACHE_ENTRIES) {
                    val firstKey = cache.keys().takeIf { it.hasMoreElements() }?.nextElement()
                    if (firstKey != null) cache.remove(firstKey)
                }
                cache[cacheKey] = parsed
            }
            Result.success(parsed)
        } catch (e: TimeoutCancellationException) {
            Log.w(TAG, "Online product suggestion search timed out for '$cleanQuery'", e)
            Result.failure(IllegalStateException("Online market araması zaman aşımına uğradı."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Online product suggestion search failed for '$cleanQuery'", e)
            Result.failure(
                IllegalStateException(
                    e.localizedMessage ?: "Online market sitelerinde arama yapılamadı."
                )
            )
        }
    }

    private fun parseSuggestionsJson(rawJson: String): List<ProductSuggestion> {
        val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONArray("products") ?: return emptyList()
        val trLocale = Locale.forLanguageTag("tr-TR")
        val seen = mutableSetOf<String>()
        val results = mutableListOf<ProductSuggestion>()

        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val title = obj.optString("title").trim()
            if (title.length < 2) continue

            val storeKey = parseStoreKey(obj.optString("store"))
            val dedupKey = "${normalizeTurkishSearch(title)}|${storeKey?.key.orEmpty()}"
            if (!seen.add(dedupKey)) continue

            val unitInfo = obj.optString("unitInfo").trim()
            val inferredUnit = TurkishGrocerySuggestions.inferUnit(
                unitInfo.ifBlank { title },
                fallback = "adet"
            )
            val inferredCategory = TurkishGrocerySuggestions.inferCategory(title)
            val rawPrice = obj.optDouble("priceTry", 0.0)
            val validPrice = rawPrice.takeIf { !it.isNaN() && it > 0.0 && it <= 500_000.0 }

            val siteDomain = siteLabelFor(storeKey)
            val subtitleParts = buildList {
                if (storeKey != null) add(storeKey.shortName)
                if (siteDomain != null) add(siteDomain)
                if (unitInfo.isNotBlank()) add(unitInfo)
                if (validPrice != null) {
                    add(String.format(trLocale, "%.2f ₺", validPrice))
                }
            }

            results.add(
                ProductSuggestion(
                    title = title.take(100),
                    unit = inferredUnit,
                    category = inferredCategory,
                    origin = SuggestionOrigin.ONLINE_MARKET,
                    subtitle = subtitleParts.joinToString(" • ").ifBlank { null },
                    sourceStoreKey = storeKey
                )
            )
            if (results.size >= 10) break
        }
        return results
    }

    private fun parseStoreKey(raw: String): StoreKey? {
        val m = normalizeTurkishSearch(raw.trim())
        return when {
            "carrefour" in m -> StoreKey.CARREFOUR
            "macro" in m -> StoreKey.MACRO
            "migros" in m -> StoreKey.MIGROS
            "gurmar" in m -> StoreKey.GURMAR
            "pehlivan" in m -> StoreKey.PEHLIVANOGLU
            else -> null
        }
    }

    private fun siteLabelFor(storeKey: StoreKey?): String? = when (storeKey) {
        StoreKey.CARREFOUR -> "carrefoursa.com"
        StoreKey.MIGROS -> "migros.com.tr"
        StoreKey.MACRO -> "macrocenter.com.tr"
        StoreKey.GURMAR -> "gurmar.com.tr"
        StoreKey.PEHLIVANOGLU -> "alipehlivanoglu.com.tr"
        null -> null
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase(Locale.ROOT)
            if ("app check" in message || NON_TRANSIENT_HTTP_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_REGEX.containsMatchIn(message) ||
                TRANSIENT_PHRASES.any { phrase -> phrase in message }
        }
        return false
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
            Log.w(TAG, "Primary suggestion model timed out; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) throw e
            Log.w(TAG, "Primary suggestion model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }
}
