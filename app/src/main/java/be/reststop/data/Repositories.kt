package be.reststop.data

import android.util.Log
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class AuthRepository(private val auth: FirebaseAuth, private val db: FirebaseFirestore) {
    val uid: String? get() = auth.currentUser?.uid

    suspend fun register(name: String, email: String, password: String, role: String) {
        val result = auth.createUserWithEmailAndPassword(email, password).await()
        val id = result.user!!.uid
        db.collection("users").document(id)
            .set(mapOf("name" to name, "email" to email, "role" to role)).await()
    }

    suspend fun login(email: String, password: String) {
        auth.signInWithEmailAndPassword(email, password).await()
    }

    suspend fun role(): String? {
        val id = uid ?: return null
        return db.collection("users").document(id).get().await().getString("role")
    }

    suspend fun resetPassword(email: String) {
        auth.sendPasswordResetEmail(email).await()
    }

    fun logout() = auth.signOut()
}

class DataRepository(private val db: FirebaseFirestore) {
    private val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    // ---- Realtime lezen ----
    fun availableBags(): Flow<List<Bag>> =
        db.collection("bags").whereGreaterThan("quantityLeft", 0).snapshots().map { snap ->
            val now = System.currentTimeMillis()
            snap.toObjects(Bag::class.java).filter { it.active && it.pickupEnd.toDate().time > now }
        }.catch { emit(emptyList()) }

    fun bag(id: String): Flow<Bag?> =
        db.collection("bags").document(id).snapshots().map { it.toObject(Bag::class.java) }
            .catch { emit(null) }

    fun bagsOfStore(storeId: String): Flow<List<Bag>> =
        if (storeId.isBlank()) flowOf(emptyList())
        else db.collection("bags").whereEqualTo("storeId", storeId).snapshots()
            .map { it.toObjects(Bag::class.java) }
            .catch { emit(emptyList()) }

    fun reservationsOfStore(storeId: String): Flow<List<Reservation>> =
        if (storeId.isBlank()) flowOf(emptyList())
        else db.collection("reservations").whereEqualTo("storeId", storeId).snapshots()
            .map { it.toObjects(Reservation::class.java) }
            .catch { emit(emptyList()) }

    fun reservationsOfCustomer(uid: String): Flow<List<Reservation>> =
        if (uid.isBlank()) flowOf(emptyList())
        else db.collection("reservations").whereEqualTo("customerId", uid).snapshots()
            .map { it.toObjects(Reservation::class.java) }
            .catch { emit(emptyList()) }

    // ---- Winkel ----
    suspend fun store(id: String): Store? =
        if (id.isBlank()) null else db.collection("stores").document(id).get().await().toObject(Store::class.java)

    suspend fun saveStore(store: Store) {
        db.collection("stores").document(store.ownerId).set(store.toMap()).await()
    }

    // ---- Pakketten ----
    suspend fun addBag(bag: Bag) {
        db.collection("bags").add(bag.toMap()).await()
    }

    suspend fun setBagActive(bagId: String, active: Boolean) {
        db.collection("bags").document(bagId).update("active", active).await()
    }

    // ---- Reservaties ----
    suspend fun reserve(bag: Bag, quantity: Int, customerId: String): String {
        val bagRef = db.collection("bags").document(bag.id)
        val resRef = db.collection("reservations").document()
        val code = (1..6).map { alphabet.random() }.joinToString("")

        db.runTransaction { tx ->
            val snap = tx.get(bagRef)
            val left = snap.getLong("quantityLeft") ?: 0L
            val active = snap.getBoolean("active") ?: true
            val pickupEnd = snap.getTimestamp("pickupEnd")
            val now = System.currentTimeMillis()
            val isExpired = pickupEnd != null && pickupEnd.toDate().time <= now
            if (left < quantity || !active || isExpired) throw SoldOutException()
            tx.update(bagRef, "quantityLeft", left - quantity)
            tx.set(
                resRef, mapOf(
                    "bagId" to bag.id, "storeId" to bag.storeId, "customerId" to customerId,
                    "quantity" to quantity, "pickupCode" to code, "status" to "reserved",
                    "createdAt" to Timestamp.now(), "bagTitle" to bag.title, "storeName" to bag.storeName,
                    "pickupStart" to bag.pickupStart, "pickupEnd" to bag.pickupEnd
                )
            )
            Unit
        }.await()
        return code
    }

    suspend fun cancel(reservationId: String) {
        val resRef = db.collection("reservations").document(reservationId)
        db.runTransaction { tx ->
            val r = tx.get(resRef)
            if (r.getString("status") != "reserved") throw IllegalStateException("not reserved")
            val bagRef = db.collection("bags").document(r.getString("bagId")!!)
            val bagSnap = tx.get(bagRef)
            val currentLeft = bagSnap.getLong("quantityLeft") ?: 0L
            val qty = r.getLong("quantity") ?: 1L
            val pickupEnd = bagSnap.getTimestamp("pickupEnd")
            val now = System.currentTimeMillis()

            tx.update(resRef, "status", "cancelled")
            tx.update(bagRef, "quantityLeft", currentLeft + qty)
            if (pickupEnd != null && pickupEnd.toDate().time > now) {
                tx.update(bagRef, "active", true)
            }
            Unit
        }.await()
    }

    suspend fun markCollected(reservationId: String) {
        db.collection("reservations").document(reservationId).update("status", "collected").await()
    }

    /** Automatische annulering van niet-opgehaalde reservaties voor een specifieke klant. */
    suspend fun checkAndCancelExpiredForCustomer(uid: String) {
        try {
            if (uid.isBlank()) return
            val now = Timestamp.now()
            val snap = db.collection("reservations")
                .whereEqualTo("customerId", uid)
                .whereEqualTo("status", "reserved")
                .get()
                .await()

            for (doc in snap.documents) {
                val pickupEnd = doc.getTimestamp("pickupEnd")
                if (pickupEnd != null && pickupEnd.toDate().time <= now.toDate().time) {
                    val resId = doc.id
                    val bagId = doc.getString("bagId") ?: continue
                    val quantity = doc.getLong("quantity") ?: 1L

                    val bagRef = db.collection("bags").document(bagId)
                    val resRef = db.collection("reservations").document(resId)

                    db.runTransaction { tx ->
                        val rSnap = tx.get(resRef)
                        if (rSnap.getString("status") == "reserved") {
                            val bSnap = tx.get(bagRef)
                            val left = bSnap.getLong("quantityLeft") ?: 0L
                            tx.update(
                                resRef, mapOf(
                                    "status" to "expired",
                                    "autoCancelledAt" to Timestamp.now()
                                )
                            )
                            tx.update(
                                bagRef, mapOf(
                                    "quantityLeft" to left + quantity,
                                    "active" to false
                                )
                            )
                        }
                        Unit
                    }.await()
                }
            }
        } catch (e: Exception) {
            Log.e("Reststop", "Customer AutoCancel error", e)
        }
    }

    /** Automatische annulering van niet-opgehaalde reservaties voor een specifieke winkel. */
    suspend fun checkAndCancelExpiredForStore(storeId: String) {
        try {
            if (storeId.isBlank()) return
            val now = Timestamp.now()
            val snap = db.collection("reservations")
                .whereEqualTo("storeId", storeId)
                .whereEqualTo("status", "reserved")
                .get()
                .await()

            for (doc in snap.documents) {
                val pickupEnd = doc.getTimestamp("pickupEnd")
                if (pickupEnd != null && pickupEnd.toDate().time <= now.toDate().time) {
                    val resId = doc.id
                    val bagId = doc.getString("bagId") ?: continue
                    val quantity = doc.getLong("quantity") ?: 1L

                    val bagRef = db.collection("bags").document(bagId)
                    val resRef = db.collection("reservations").document(resId)

                    db.runTransaction { tx ->
                        val rSnap = tx.get(resRef)
                        if (rSnap.getString("status") == "reserved") {
                            val bSnap = tx.get(bagRef)
                            val left = bSnap.getLong("quantityLeft") ?: 0L
                            tx.update(
                                resRef, mapOf(
                                    "status" to "expired",
                                    "autoCancelledAt" to Timestamp.now()
                                )
                            )
                            tx.update(
                                bagRef, mapOf(
                                    "quantityLeft" to left + quantity,
                                    "active" to false
                                )
                            )
                        }
                        Unit
                    }.await()
                }
            }
        } catch (e: Exception) {
            Log.e("Reststop", "Store AutoCancel error", e)
        }
    }
}
