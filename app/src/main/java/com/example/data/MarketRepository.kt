package com.example.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.Locale

private val EMAIL_REGEX = Regex("^[^/\\s@]+@[^/\\s@]+\\.[^/\\s@]+$")

class MarketRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
) {
    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Devam etmek için Google hesabınızla giriş yapmalısınız.")
    }

    fun currentUserId(): String = auth.currentUser?.uid.orEmpty()

    fun currentEmailLower(): String =
        auth.currentUser?.email?.trim()?.lowercase(Locale.ROOT).orEmpty()

    private fun userProfilesRef() = db.collection("userProfiles")

    private fun sharedListsRef() = db.collection("sharedLists")

    private fun sharedItemsRef(listId: String) =
        sharedListsRef().document(listId).collection("items")

    private fun listsRef(uid: String) =
        db.collection("users").document(uid).collection("lists")

    private fun itemsRef(uid: String) =
        db.collection("users").document(uid).collection("items")

    private fun itemsCollectionFor(list: ShoppingList, uid: String): CollectionReference =
        if (list.isShared) sharedItemsRef(list.id) else itemsRef(uid)

    private fun listDocFor(list: ShoppingList, uid: String) =
        if (list.isShared) sharedListsRef().document(list.id) else listsRef(uid).document(list.id)

    private fun historyRef(uid: String) =
        db.collection("users").document(uid).collection("priceHistory")

    private fun settingsDoc(uid: String) =
        db.collection("users").document(uid).collection("settings").document("preferences")

    suspend fun syncUserProfile(displayName: String?): Result<Unit> {
        var path = "userProfiles/unknown"
        return try {
            val uid = requireUserId()
            val emailLower = currentEmailLower()
            if (!EMAIL_REGEX.matches(emailLower)) return Result.success(Unit)
            val docRef = userProfilesRef().document(emailLower)
            path = docRef.path
            val payload = mutableMapOf<String, Any>(
                "uid" to uid,
                "email" to emailLower,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val cleanName = displayName?.trim()?.take(80)
            if (!cleanName.isNullOrBlank()) {
                payload["displayName"] = cleanName
            }
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun lookupUserByEmail(rawEmail: String): Result<UserProfile?> {
        val emailLower = rawEmail.trim().lowercase(Locale.ROOT)
        if (!EMAIL_REGEX.matches(emailLower)) {
            return Result.failure(IllegalArgumentException("Lütfen geçerli bir e-posta adresi girin."))
        }
        val docRef = userProfilesRef().document(emailLower)
        return try {
            requireUserId()
            val snap = docRef.get().await()
            if (!snap.exists()) {
                Result.success(null)
            } else {
                Result.success(
                    snap.toObject(
                        UserProfile::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun resolveCollaboratorStatuses(list: ShoppingList): List<CollaboratorStatus> {
        if (!list.isShared) return emptyList()
        return list.sharedEmails.distinct().map { email ->
            val cleanEmail = email.trim().lowercase(Locale.ROOT)
            val profile = lookupUserByEmail(cleanEmail).getOrNull()
            val active = profile != null && profile.uid in list.memberUids
            CollaboratorStatus(
                email = cleanEmail,
                isActive = active,
                displayName = profile?.displayName
            )
        }
    }

    fun observeLists(): Flow<List<ShoppingList>> = flow {
        val uid = requireUserId()
        val emailLower = currentEmailLower()

        val privateFlow = listsRef(uid)
            .orderBy("updatedAt", Query.Direction.DESCENDING)
            .snapshots()
            .map { snap ->
                snap.toObjects(
                    ShoppingList::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }
            .catch { error ->
                logStreamErrorIfActive(uid, error, OperationType.LIST, "users/$uid/lists")
                throw error
            }

        val sharedByUidFlow = sharedListsRef()
            .whereArrayContains("memberUids", uid)
            .snapshots()
            .map { snap ->
                snap.toObjects(
                    ShoppingList::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }
            .catch { error ->
                logStreamErrorIfActive(uid, error, OperationType.LIST, "sharedLists(memberUids)")
                emit(emptyList())
            }

        val sharedByEmailFlow = if (emailLower.isNotBlank() && EMAIL_REGEX.matches(emailLower)) {
            sharedListsRef()
                .whereArrayContains("sharedEmails", emailLower)
                .snapshots()
                .map { snap ->
                    snap.toObjects(
                        ShoppingList::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logStreamErrorIfActive(uid, error, OperationType.LIST, "sharedLists(sharedEmails)")
                    emit(emptyList())
                }
        } else {
            flowOf(emptyList())
        }

        emitAll(
            combine(privateFlow, sharedByUidFlow, sharedByEmailFlow) { priv, byUid, byEmail ->
                val merged = LinkedHashMap<String, ShoppingList>()
                (priv + byUid + byEmail).forEach { list ->
                    if (list.id.isNotBlank()) {
                        merged[list.id] = list
                    }
                }
                merged.values.sortedByDescending { it.updatedAt?.seconds ?: 0L }
            }
        )
    }

    fun observeItems(list: ShoppingList): Flow<List<ShoppingItem>> = flow {
        val uid = requireUserId()
        val path = if (list.isShared) "sharedLists/${list.id}/items" else "users/$uid/items"
        val query = if (list.isShared) {
            sharedItemsRef(list.id)
        } else {
            itemsRef(uid).whereEqualTo("listId", list.id)
        }
        emitAll(
            query
                .snapshots()
                .map { snap ->
                    snap.toObjects(
                        ShoppingItem::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    logStreamErrorIfActive(uid, error, OperationType.LIST, path)
                    throw error
                }
        )
    }

    fun observePriceHistory(): Flow<List<PriceHistoryEntry>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/priceHistory"
        emitAll(
            historyRef(uid)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(100)
                .snapshots()
                .map { snap ->
                    snap.toObjects(
                        PriceHistoryEntry::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logStreamErrorIfActive(uid, error, OperationType.LIST, path)
                    throw error
                }
        )
    }

    fun observeSettings(): Flow<VehicleSettings?> = flow {
        val uid = requireUserId()
        val path = "users/$uid/settings/preferences"
        emitAll(
            settingsDoc(uid)
                .snapshots()
                .map { snap ->
                    if (!snap.exists()) null
                    else snap.toObject(
                        VehicleSettings::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logStreamErrorIfActive(uid, error, OperationType.GET, path)
                    throw error
                }
        )
    }

    private fun logStreamErrorIfActive(
        uid: String,
        error: Throwable,
        op: OperationType,
        path: String
    ) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) return
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, op, path)
        }
    }

    suspend fun createList(rawName: String): Result<String> {
        var path = "users/unauthenticated/lists"
        return try {
            val uid = requireUserId()
            val name = rawName.trim()
            require(name.length in 1..80) { "Liste adı 1-80 karakter arasında olmalı." }
            val docRef = listsRef(uid).document()
            path = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "name" to name,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun sharePrivateList(
        list: ShoppingList,
        currentItems: List<ShoppingItem>,
        rawInviteEmail: String
    ): Result<ShareListOutcome> {
        var path = "sharedLists/new"
        return try {
            val uid = requireUserId()
            val myEmail = currentEmailLower()
            val inviteEmail = rawInviteEmail.trim().lowercase(Locale.ROOT)
            require(EMAIL_REGEX.matches(inviteEmail)) { "Lütfen geçerli bir e-posta adresi girin." }
            require(myEmail.isNotBlank()) { "Paylaşım için Google hesabınızın e-posta adresi gerekli." }
            require(inviteEmail != myEmail) { "Kendi e-posta adresinizi davet edemezsiniz." }

            val profile = lookupUserByEmail(inviteEmail).getOrNull()
            val memberUids = buildList {
                add(uid)
                if (profile != null && profile.uid.isNotBlank() && profile.uid != uid) {
                    add(profile.uid)
                }
            }

            val newSharedRef = sharedListsRef().document()
            path = newSharedRef.path
            val batch = db.batch()
            batch.set(
                newSharedRef,
                mapOf(
                    "ownerUid" to uid,
                    "ownerEmail" to myEmail,
                    "name" to list.name.trim().take(80).ifBlank { "Ortak Market Listesi" },
                    "memberUids" to memberUids,
                    "sharedEmails" to listOf(inviteEmail),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )

            currentItems.forEach { item ->
                val newItemRef = sharedItemsRef(newSharedRef.id).document()
                val itemMap = mutableMapOf<String, Any?>(
                    "userId" to uid,
                    "listId" to newSharedRef.id,
                    "name" to item.name,
                    "category" to item.category,
                    "quantity" to item.quantity,
                    "unit" to item.unit,
                    "checked" to item.checked,
                    "pehlivanogluPrice" to item.pehlivanogluPrice,
                    "pehlivanogluSource" to item.pehlivanogluSource,
                    "gurmarPrice" to item.gurmarPrice,
                    "gurmarSource" to item.gurmarSource,
                    "migrosPrice" to item.migrosPrice,
                    "migrosSource" to item.migrosSource,
                    "macroPrice" to item.macroPrice,
                    "macroSource" to item.macroSource,
                    "carrefourPrice" to item.carrefourPrice,
                    "carrefourSource" to item.carrefourSource,
                    "updatedByEmail" to myEmail,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                batch.set(newItemRef, itemMap)

                if (item.id.isNotBlank()) {
                    batch.delete(itemsRef(uid).document(item.id))
                }
            }

            if (list.id.isNotBlank()) {
                batch.delete(listsRef(uid).document(list.id))
            }

            batch.commit().await()
            Result.success(
                ShareListOutcome(
                    sharedListId = newSharedRef.id,
                    invitedEmail = inviteEmail,
                    userFoundInApp = profile != null
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun inviteToSharedList(
        list: ShoppingList,
        rawInviteEmail: String
    ): Result<ShareListOutcome> {
        var path = "sharedLists/${list.id}"
        return try {
            val uid = requireUserId()
            val myEmail = currentEmailLower()
            val inviteEmail = rawInviteEmail.trim().lowercase(Locale.ROOT)
            require(list.isShared) { "Bu liste ortak liste değil." }
            require(list.ownerUid == uid) { "Sadece liste sahibi yeni kişi davet edebilir." }
            require(EMAIL_REGEX.matches(inviteEmail)) { "Lütfen geçerli bir e-posta adresi girin." }
            require(inviteEmail != myEmail) { "Kendi e-posta adresinizi davet edemezsiniz." }
            require(list.sharedEmails.size < 20) { "Bir liste en fazla 20 kişiyle paylaşılabilir." }

            val profile = lookupUserByEmail(inviteEmail).getOrNull()
            val updatedEmails = (list.sharedEmails + inviteEmail).distinct()
            val updatedUids = buildList {
                addAll(list.memberUids)
                if (profile != null && profile.uid.isNotBlank()) add(profile.uid)
            }.distinct()

            val docRef = sharedListsRef().document(list.id)
            path = docRef.path
            docRef.update(
                mapOf(
                    "sharedEmails" to updatedEmails,
                    "memberUids" to updatedUids,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            Result.success(
                ShareListOutcome(
                    sharedListId = list.id,
                    invitedEmail = inviteEmail,
                    userFoundInApp = profile != null
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun removeCollaborator(
        list: ShoppingList,
        emailToRemove: String
    ): Result<Unit> {
        var path = "sharedLists/${list.id}"
        return try {
            val uid = requireUserId()
            require(list.isShared && list.ownerUid == uid) { "Sadece liste sahibi katılımcı çıkarabilir." }
            val cleanEmail = emailToRemove.trim().lowercase(Locale.ROOT)
            val profile = lookupUserByEmail(cleanEmail).getOrNull()
            val updatedEmails = list.sharedEmails.filterNot { it.equals(cleanEmail, ignoreCase = true) }
            val updatedUids = list.memberUids.filter { memberUid ->
                memberUid == list.ownerUid || (profile == null || memberUid != profile.uid)
            }.ifEmpty { listOf(list.ownerUid) }

            val docRef = sharedListsRef().document(list.id)
            path = docRef.path
            docRef.update(
                mapOf(
                    "sharedEmails" to updatedEmails,
                    "memberUids" to updatedUids,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun claimSharedListMembership(list: ShoppingList): Result<Unit> {
        var path = "sharedLists/${list.id}"
        return try {
            val uid = requireUserId()
            val emailLower = currentEmailLower()
            if (!list.isShared || uid in list.memberUids || emailLower !in list.sharedEmails) {
                return Result.success(Unit)
            }
            val docRef = sharedListsRef().document(list.id)
            path = docRef.path
            val updatedUids = (list.memberUids + uid).distinct()
            docRef.update(
                mapOf(
                    "memberUids" to updatedUids,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun leaveSharedList(list: ShoppingList): Result<Unit> {
        var path = "sharedLists/${list.id}"
        return try {
            val uid = requireUserId()
            val emailLower = currentEmailLower()
            require(list.isShared && list.ownerUid != uid) { "Liste sahibi listeden ayrılamaz, listeyi silebilir." }
            val updatedUids = list.memberUids.filter { it != uid }
            val updatedEmails = list.sharedEmails.filterNot { it.equals(emailLower, ignoreCase = true) }
            val docRef = sharedListsRef().document(list.id)
            path = docRef.path
            docRef.update(
                mapOf(
                    "memberUids" to updatedUids,
                    "sharedEmails" to updatedEmails,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteList(list: ShoppingList, itemIds: List<String>): Result<Unit> {
        var path = if (list.isShared) "sharedLists/${list.id}" else "users/unauthenticated/lists/${list.id}"
        return try {
            val uid = requireUserId()
            require(list.id.isNotBlank()) { "Liste ID boş olamaz." }
            if (list.isShared) {
                require(list.ownerUid == uid) { "Ortak listeyi sadece sahibi silebilir." }
            }
            val listDoc = listDocFor(list, uid)
            val col = itemsCollectionFor(list, uid)
            path = listDoc.path
            val batch = db.batch()
            itemIds.forEach { itemId ->
                if (itemId.isNotBlank()) {
                    batch.delete(col.document(itemId))
                }
            }
            batch.delete(listDoc)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun addItem(
        list: ShoppingList,
        rawName: String,
        category: ItemCategory,
        quantity: Double,
        rawUnit: String
    ): Result<String> {
        var path = "users/unauthenticated/items"
        return try {
            val uid = requireUserId()
            val name = rawName.trim()
            val unit = rawUnit.trim().ifBlank { "adet" }.take(20)
            require(list.id.isNotBlank()) { "Aktif liste bulunamadı." }
            require(name.length in 1..100) { "Ürün adı 1-100 karakter arasında olmalı." }
            require(quantity > 0.0 && quantity <= 10000.0) { "Miktar 0 ile 10.000 arasında olmalı." }

            val docRef = itemsCollectionFor(list, uid).document()
            path = docRef.path
            val payload = mutableMapOf<String, Any>(
                "userId" to uid,
                "listId" to list.id,
                "name" to name,
                "category" to category.key,
                "quantity" to quantity,
                "unit" to unit,
                "checked" to false,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (list.isShared && currentEmailLower().isNotBlank()) {
                payload["updatedByEmail"] = currentEmailLower()
            }
            docRef.set(payload).await()
            listDocFor(list, uid).update("updatedAt", FieldValue.serverTimestamp()).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun seedStarterList(listName: String): Result<String> {
        var path = "users/unauthenticated/lists"
        return try {
            val uid = requireUserId()
            val listDoc = listsRef(uid).document()
            path = listDoc.path
            val batch = db.batch()
            batch.set(
                listDoc,
                mapOf(
                    "userId" to uid,
                    "name" to listName.trim().take(80).ifBlank { "Haftalık Market" },
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            MarketCatalog.starterGroceryList.forEach { product ->
                val itemDoc = itemsRef(uid).document()
                batch.set(
                    itemDoc,
                    mapOf(
                        "userId" to uid,
                        "listId" to listDoc.id,
                        "name" to product.name,
                        "category" to product.category.key,
                        "quantity" to product.quantity,
                        "unit" to product.unit,
                        "checked" to false,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(listDoc.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleItemChecked(list: ShoppingList, itemId: String, checked: Boolean): Result<Unit> {
        var path = "users/unauthenticated/items/$itemId"
        return try {
            val uid = requireUserId()
            val docRef = itemsCollectionFor(list, uid).document(itemId)
            path = docRef.path
            val updates = mutableMapOf<String, Any>(
                "checked" to checked,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (list.isShared && currentEmailLower().isNotBlank()) {
                updates["updatedByEmail"] = currentEmailLower()
            }
            docRef.update(updates).await()
            listDocFor(list, uid).update("updatedAt", FieldValue.serverTimestamp()).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteItem(list: ShoppingList, itemId: String): Result<Unit> {
        var path = "users/unauthenticated/items/$itemId"
        return try {
            val uid = requireUserId()
            val docRef = itemsCollectionFor(list, uid).document(itemId)
            path = docRef.path
            docRef.delete().await()
            listDocFor(list, uid).update("updatedAt", FieldValue.serverTimestamp()).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun updateItemDetailsAndPrices(
        list: ShoppingList,
        item: ShoppingItem,
        newName: String,
        newQuantity: Double,
        newUnit: String,
        newPrices: Map<StoreKey, Pair<Double, PriceSource>>
    ): Result<Unit> {
        var path = "users/unauthenticated/items/${item.id}"
        return try {
            val uid = requireUserId()
            val name = newName.trim()
            val unit = newUnit.trim().ifBlank { item.unit }.take(20)
            require(name.length in 1..100) { "Ürün adı 1-100 karakter arasında olmalı." }
            require(newQuantity > 0.0 && newQuantity <= 10000.0) { "Geçersiz miktar." }
            newPrices.values.forEach { (price, _) ->
                require(price in 0.0..500000.0) { "Fiyat 0 ile 500.000 ₺ arasında olmalı." }
            }

            val updates = mutableMapOf<String, Any?>(
                "name" to name,
                "quantity" to newQuantity,
                "unit" to unit,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (list.isShared && currentEmailLower().isNotBlank()) {
                updates["updatedByEmail"] = currentEmailLower()
            }
            val batch = db.batch()
            newPrices.forEach { (store, pair) ->
                val (price, source) = pair
                when (store) {
                    StoreKey.PEHLIVANOGLU -> {
                        updates["pehlivanogluPrice"] = price
                        updates["pehlivanogluSource"] = source.key
                    }
                    StoreKey.GURMAR -> {
                        updates["gurmarPrice"] = price
                        updates["gurmarSource"] = source.key
                    }
                    StoreKey.MIGROS -> {
                        updates["migrosPrice"] = price
                        updates["migrosSource"] = source.key
                    }
                    StoreKey.MACRO -> {
                        updates["macroPrice"] = price
                        updates["macroSource"] = source.key
                    }
                    StoreKey.CARREFOUR -> {
                        updates["carrefourPrice"] = price
                        updates["carrefourSource"] = source.key
                    }
                }
                val oldPrice = item.priceFor(store)
                if (oldPrice == null || kotlin.math.abs(oldPrice - price) > 0.01) {
                    val hDoc = historyRef(uid).document()
                    batch.set(
                        hDoc,
                        mapOf(
                            "userId" to uid,
                            "itemName" to name,
                            "storeKey" to store.key,
                            "unit" to unit,
                            "price" to price,
                            "source" to source.key,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }

            val itemDoc = itemsCollectionFor(list, uid).document(item.id)
            path = itemDoc.path
            batch.update(itemDoc, updates.filterValues { it != null })
            batch.update(listDocFor(list, uid), "updatedAt", FieldValue.serverTimestamp())
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun applyAiPriceEstimates(
        list: ShoppingList,
        items: List<ShoppingItem>,
        estimatesByItemId: Map<String, Map<StoreKey, Double>>,
        overwriteManual: Boolean
    ): Result<Int> {
        var path = "users/unauthenticated/items"
        return try {
            val uid = requireUserId()
            val col = itemsCollectionFor(list, uid)
            val batch = db.batch()
            var updatedCount = 0

            items.forEach { item ->
                val storePrices = estimatesByItemId[item.id] ?: return@forEach
                val updates = mutableMapOf<String, Any?>()
                storePrices.forEach { (store, rawPrice) ->
                    val price = rawPrice.coerceIn(0.0, 500000.0)
                    val existingSource = item.sourceFor(store)
                    if ((existingSource == PriceSource.MANUAL || existingSource == PriceSource.MARKET_FIYATI) && !overwriteManual) return@forEach

                    when (store) {
                        StoreKey.PEHLIVANOGLU -> {
                            updates["pehlivanogluPrice"] = price
                            updates["pehlivanogluSource"] = PriceSource.AI_ESTIMATE.key
                        }
                        StoreKey.GURMAR -> {
                            updates["gurmarPrice"] = price
                            updates["gurmarSource"] = PriceSource.AI_ESTIMATE.key
                        }
                        StoreKey.MIGROS -> {
                            updates["migrosPrice"] = price
                            updates["migrosSource"] = PriceSource.AI_ESTIMATE.key
                        }
                        StoreKey.MACRO -> {
                            updates["macroPrice"] = price
                            updates["macroSource"] = PriceSource.AI_ESTIMATE.key
                        }
                        StoreKey.CARREFOUR -> {
                            updates["carrefourPrice"] = price
                            updates["carrefourSource"] = PriceSource.AI_ESTIMATE.key
                        }
                    }

                    val hDoc = historyRef(uid).document()
                    batch.set(
                        hDoc,
                        mapOf(
                            "userId" to uid,
                            "itemName" to item.name,
                            "storeKey" to store.key,
                            "unit" to item.unit,
                            "price" to price,
                            "source" to PriceSource.AI_ESTIMATE.key,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    )
                }

                if (updates.isNotEmpty()) {
                    updates["updatedAt"] = FieldValue.serverTimestamp()
                    if (list.isShared && currentEmailLower().isNotBlank()) {
                        updates["updatedByEmail"] = currentEmailLower()
                    }
                    val docRef = col.document(item.id)
                    path = docRef.path
                    batch.update(docRef, updates.filterValues { it != null })
                    updatedCount++
                }
            }

            if (updatedCount > 0) {
                batch.update(listDocFor(list, uid), "updatedAt", FieldValue.serverTimestamp())
                batch.commit().await()
            }
            Result.success(updatedCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun applyMarketFiyatiPrices(
        list: ShoppingList,
        itemId: String,
        itemName: String,
        itemUnit: String,
        offersByStore: Map<StoreKey, MarketFiyatiOffer>
    ): Result<Int> {
        var path = "users/unauthenticated/items/$itemId"
        return try {
            val uid = requireUserId()
            if (offersByStore.isEmpty()) return Result.success(0)

            val batch = db.batch()
            val updates = mutableMapOf<String, Any?>()
            var updatedStores = 0

            offersByStore.forEach { (store, offer) ->
                val price = offer.price.coerceIn(0.0, 500000.0)
                when (store) {
                    StoreKey.PEHLIVANOGLU -> {
                        updates["pehlivanogluPrice"] = price
                        updates["pehlivanogluSource"] = PriceSource.MARKET_FIYATI.key
                    }
                    StoreKey.GURMAR -> {
                        updates["gurmarPrice"] = price
                        updates["gurmarSource"] = PriceSource.MARKET_FIYATI.key
                    }
                    StoreKey.MIGROS -> {
                        updates["migrosPrice"] = price
                        updates["migrosSource"] = PriceSource.MARKET_FIYATI.key
                    }
                    StoreKey.MACRO -> {
                        updates["macroPrice"] = price
                        updates["macroSource"] = PriceSource.MARKET_FIYATI.key
                    }
                    StoreKey.CARREFOUR -> {
                        updates["carrefourPrice"] = price
                        updates["carrefourSource"] = PriceSource.MARKET_FIYATI.key
                    }
                }
                val hDoc = historyRef(uid).document()
                batch.set(
                    hDoc,
                    mapOf(
                        "userId" to uid,
                        "itemName" to itemName.trim().take(100),
                        "storeKey" to store.key,
                        "unit" to itemUnit.trim().ifBlank { "adet" }.take(20),
                        "price" to price,
                        "source" to PriceSource.MARKET_FIYATI.key,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
                updatedStores++
            }

            if (updates.isNotEmpty()) {
                updates["updatedAt"] = FieldValue.serverTimestamp()
                if (list.isShared && currentEmailLower().isNotBlank()) {
                    updates["updatedByEmail"] = currentEmailLower()
                }
                val docRef = itemsCollectionFor(list, uid).document(itemId)
                path = docRef.path
                batch.update(docRef, updates.filterValues { it != null })
                batch.update(listDocFor(list, uid), "updatedAt", FieldValue.serverTimestamp())
                batch.commit().await()
            }
            Result.success(updatedStores)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteHistoryEntry(entryId: String): Result<Unit> {
        var path = "users/unauthenticated/priceHistory/$entryId"
        return try {
            val uid = requireUserId()
            val docRef = historyRef(uid).document(entryId)
            path = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun saveSettings(
        existing: VehicleSettings?,
        fuelType: FuelType,
        consumptionPer100Km: Double,
        fuelPricePerUnit: Double,
        trafficSlot: TrafficSlot,
        activeListId: String?
    ): Result<Unit> {
        var path = "users/unauthenticated/settings/preferences"
        return try {
            val uid = requireUserId()
            require(consumptionPer100Km > 0.0 && consumptionPer100Km <= 50.0) {
                "Yakıt tüketimi 0 ile 50 arasında olmalı."
            }
            require(fuelPricePerUnit >= 0.0 && fuelPricePerUnit <= 500.0) {
                "Yakıt birim fiyatı 0 ile 500 ₺ arasında olmalı."
            }
            val docRef = settingsDoc(uid)
            path = docRef.path
            val cleanListId = activeListId?.takeIf { it.isNotBlank() }

            if (existing == null) {
                val payload = mapOf(
                    "userId" to uid,
                    "fuelType" to fuelType.key,
                    "consumptionPer100Km" to consumptionPer100Km,
                    "fuelPricePerUnit" to fuelPricePerUnit,
                    "trafficSlot" to trafficSlot.key,
                    "activeListId" to cleanListId,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(payload).await()
            } else {
                val updates = mutableMapOf<String, Any?>(
                    "fuelType" to fuelType.key,
                    "consumptionPer100Km" to consumptionPer100Km,
                    "fuelPricePerUnit" to fuelPricePerUnit,
                    "trafficSlot" to trafficSlot.key,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (cleanListId != null) {
                    updates["activeListId"] = cleanListId
                }
                docRef.update(updates.filterValues { it != null }).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }
}
