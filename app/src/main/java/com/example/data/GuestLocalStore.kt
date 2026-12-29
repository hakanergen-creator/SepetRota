package com.example.data

import android.content.Context
import android.content.SharedPreferences
import com.google.firebase.Timestamp
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date
import java.util.UUID

/**
 * Strictly device-local JSON persistence used only when the user chooses
 * "Giriş Yapmadan Devam Et (Cihazda Kullan)" (no Firestore reads/writes).
 */
class GuestLocalStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    data class Snapshot(
        val lists: List<ShoppingList>,
        val items: List<ShoppingItem>,
        val history: List<PriceHistoryEntry>,
        val settings: VehicleSettings
    )

    fun load(): Snapshot {
        val raw = prefs.getString(KEY_STATE, null) ?: return defaultSnapshot()
        return runCatching {
            val root = JSONObject(raw)
            val lists = parseLists(root.optJSONArray("lists"))
            val items = parseItems(root.optJSONArray("items"))
            val history = parseHistory(root.optJSONArray("history"))
            val settings = parseSettings(root.optJSONObject("settings"))
            Snapshot(
                lists = lists,
                items = items,
                history = history,
                settings = settings
            )
        }.getOrElse { defaultSnapshot() }
    }

    fun save(snapshot: Snapshot) {
        val root = JSONObject()
        root.put("lists", serializeLists(snapshot.lists))
        root.put("items", serializeItems(snapshot.items))
        root.put("history", serializeHistory(snapshot.history.take(100)))
        root.put("settings", serializeSettings(snapshot.settings))
        prefs.edit().putString(KEY_STATE, root.toString()).apply()
    }

    fun newId(): String = UUID.randomUUID().toString()

    fun nowTimestamp(): Timestamp = Timestamp(Date())

    private fun defaultSnapshot(): Snapshot = Snapshot(
        lists = emptyList(),
        items = emptyList(),
        history = emptyList(),
        settings = VehicleSettings(id = "local", userId = GUEST_UID)
    )

    private fun parseLists(array: JSONArray?): List<ShoppingList> {
        if (array == null) return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                add(
                    ShoppingList(
                        id = obj.optString("id"),
                        userId = GUEST_UID,
                        name = obj.optString("name"),
                        createdAt = obj.optLong("createdAtMs").takeIf { it > 0L }?.let { Timestamp(Date(it)) },
                        updatedAt = obj.optLong("updatedAtMs").takeIf { it > 0L }?.let { Timestamp(Date(it)) }
                    )
                )
            }
        }
    }

    private fun parseItems(array: JSONArray?): List<ShoppingItem> {
        if (array == null) return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                add(
                    ShoppingItem(
                        id = obj.optString("id"),
                        userId = GUEST_UID,
                        listId = obj.optString("listId"),
                        name = obj.optString("name"),
                        category = obj.optString("category", ItemCategory.GENEL.key),
                        quantity = obj.optDouble("quantity", 1.0),
                        unit = obj.optString("unit", "adet"),
                        checked = obj.optBoolean("checked", false),
                        pehlivanogluPrice = obj.optNullableDouble("pehlivanogluPrice"),
                        pehlivanogluSource = obj.optNullableString("pehlivanogluSource"),
                        gurmarPrice = obj.optNullableDouble("gurmarPrice"),
                        gurmarSource = obj.optNullableString("gurmarSource"),
                        migrosPrice = obj.optNullableDouble("migrosPrice"),
                        migrosSource = obj.optNullableString("migrosSource"),
                        macroPrice = obj.optNullableDouble("macroPrice"),
                        macroSource = obj.optNullableString("macroSource"),
                        carrefourPrice = obj.optNullableDouble("carrefourPrice"),
                        carrefourSource = obj.optNullableString("carrefourSource"),
                        createdAt = obj.optLong("createdAtMs").takeIf { it > 0L }?.let { Timestamp(Date(it)) },
                        updatedAt = obj.optLong("updatedAtMs").takeIf { it > 0L }?.let { Timestamp(Date(it)) }
                    )
                )
            }
        }
    }

    private fun parseHistory(array: JSONArray?): List<PriceHistoryEntry> {
        if (array == null) return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                add(
                    PriceHistoryEntry(
                        id = obj.optString("id"),
                        userId = GUEST_UID,
                        itemName = obj.optString("itemName"),
                        storeKey = obj.optString("storeKey", StoreKey.MIGROS.key),
                        unit = obj.optString("unit", "adet"),
                        price = obj.optDouble("price", 0.0),
                        source = obj.optString("source", PriceSource.MANUAL.key),
                        createdAt = obj.optLong("createdAtMs").takeIf { it > 0L }?.let { Timestamp(Date(it)) }
                    )
                )
            }
        }
    }

    private fun parseSettings(obj: JSONObject?): VehicleSettings {
        if (obj == null) return VehicleSettings(id = "local", userId = GUEST_UID)
        return VehicleSettings(
            id = "local",
            userId = GUEST_UID,
            fuelType = obj.optString("fuelType", FuelType.GASOLINE.key),
            consumptionPer100Km = obj.optDouble("consumptionPer100Km", FuelType.GASOLINE.defaultConsumption),
            fuelPricePerUnit = obj.optDouble("fuelPricePerUnit", FuelType.GASOLINE.defaultUnitPrice),
            trafficSlot = obj.optString("trafficSlot", TrafficSlot.NOW.key),
            activeListId = obj.optNullableString("activeListId")
        )
    }

    private fun serializeLists(lists: List<ShoppingList>): JSONArray = JSONArray().apply {
        lists.forEach { list ->
            put(
                JSONObject()
                    .put("id", list.id)
                    .put("name", list.name)
                    .put("createdAtMs", list.createdAt?.toDate()?.time ?: System.currentTimeMillis())
                    .put("updatedAtMs", list.updatedAt?.toDate()?.time ?: System.currentTimeMillis())
            )
        }
    }

    private fun serializeItems(items: List<ShoppingItem>): JSONArray = JSONArray().apply {
        items.forEach { item ->
            put(
                JSONObject().apply {
                    put("id", item.id)
                    put("listId", item.listId)
                    put("name", item.name)
                    put("category", item.category)
                    put("quantity", item.quantity)
                    put("unit", item.unit)
                    put("checked", item.checked)
                    item.pehlivanogluPrice?.let { put("pehlivanogluPrice", it) }
                    item.pehlivanogluSource?.let { put("pehlivanogluSource", it) }
                    item.gurmarPrice?.let { put("gurmarPrice", it) }
                    item.gurmarSource?.let { put("gurmarSource", it) }
                    item.migrosPrice?.let { put("migrosPrice", it) }
                    item.migrosSource?.let { put("migrosSource", it) }
                    item.macroPrice?.let { put("macroPrice", it) }
                    item.macroSource?.let { put("macroSource", it) }
                    item.carrefourPrice?.let { put("carrefourPrice", it) }
                    item.carrefourSource?.let { put("carrefourSource", it) }
                    put("createdAtMs", item.createdAt?.toDate()?.time ?: System.currentTimeMillis())
                    put("updatedAtMs", item.updatedAt?.toDate()?.time ?: System.currentTimeMillis())
                }
            )
        }
    }

    private fun serializeHistory(history: List<PriceHistoryEntry>): JSONArray = JSONArray().apply {
        history.forEach { entry ->
            put(
                JSONObject()
                    .put("id", entry.id)
                    .put("itemName", entry.itemName)
                    .put("storeKey", entry.storeKey)
                    .put("unit", entry.unit)
                    .put("price", entry.price)
                    .put("source", entry.source)
                    .put("createdAtMs", entry.createdAt?.toDate()?.time ?: System.currentTimeMillis())
            )
        }
    }

    private fun serializeSettings(settings: VehicleSettings): JSONObject = JSONObject().apply {
        put("fuelType", settings.fuelType)
        put("consumptionPer100Km", settings.consumptionPer100Km)
        put("fuelPricePerUnit", settings.fuelPricePerUnit)
        put("trafficSlot", settings.trafficSlot)
        settings.activeListId?.let { put("activeListId", it) }
    }

    private fun JSONObject.optNullableDouble(key: String): Double? =
        if (has(key) && !isNull(key)) optDouble(key) else null

    private fun JSONObject.optNullableString(key: String): String? =
        if (has(key) && !isNull(key)) optString(key).takeIf { it.isNotBlank() } else null

    companion object {
        const val GUEST_UID = "local_guest"
        private const val PREFS_NAME = "sepetrota_guest_store"
        private const val KEY_STATE = "guest_snapshot_v1"
    }
}
