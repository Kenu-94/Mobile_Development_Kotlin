package be.reststop.data

import android.util.Log
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
//bevat 2 repo , authrepo en datarepo
//authrepositories: regelt de gebruikers acc, registeren, inloggen, wachtwoord resseten e uitloggen
//datarepository: ophalen, opslaan en aanpaasen van winkels, pakketen en reservatie in firebase firestore




//auth is voor de acountbeheer, db is voor de gebruikersgegevns op te slaan
class AuthRepository(private val auth: FirebaseAuth, private val db: FirebaseFirestore) {
    //unieke id van de momentele ingelogd gebruiker, niemand ingelogd? =null
    //zo kan de app herkene wie nu actief is op de apparaat enz
    val uid: String? get() = auth.currentUser?.uid

    //account amjen, email, password en role nodig
    suspend fun register(name: String, email: String, password: String, role: String) {
     //neiuwe acc maken via firebase authentication met de email en wachtwpprd
        val result = auth.createUserWithEmailAndPassword(email, password).await()
      //unieke id van de neiuwe acc pakken, !! is voor tegen dat we zeker zijn dat het niet null is
        val id = result.user!!.uid
        //bij de firestore colelctie 'users' wordt er een document gemaakt met hetzelfde id als de gebruiker
        //deze document bevat de naam, email, en rol
        db.collection("users").document(id)
            .set(mapOf("name" to name, "email" to email, "role" to role)).await()
    }

    //inloggen
    suspend fun login(email: String, password: String) {
        //de gegevens contorlerne bij de firebase authenticie,
        //als het correct is wordt die gebruiker ingelogd
        auth.signInWithEmailAndPassword(email, password).await()
    }

    // Geeft "customer", "merchant" of null (niet ingelogd / geen profiel).
    suspend fun role(): String? {
        //de user is wordt gehaald, als niemand ingelogd is stopt het en geeft het ene null
        val id = uid ?: return null
        //die document wordt opgehaald van firestore, de role wordt uitgelezen
        return db.collection("users").document(id).get().await().getString("role")
    }
//een email wordt gestuurd naar de gebruiker email via firebase, daarin kan de gebruikt de ww resetten
    suspend fun resetPassword(email: String) {
        auth.sendPasswordResetEmail(email).await()
    }

    // Profiel aanpassen: naam en telefoonnummer (e-mail komt van de login en blijft zo).
    suspend fun updateProfile(name: String, phone: String) {
        val id = uid ?: return
        db.collection("users").document(id)
            .set(mapOf("name" to name, "phone" to phone), com.google.firebase.firestore.SetOptions.merge()).await()
    }

    //gwn uitloggen
    fun logout() = auth.signOut()
}

//repositoy dat toegang tot firestore heeft, beheert dus de winkels, pakketen , reservaties ezn
class DataRepository(private val db: FirebaseFirestore) {
    //de alphabet voor de ophaal codes, er is geen i 0 o 1 om verwarring te vermeidne
    private val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    // ---- Realtime lezen ----
    //real time gegevns ophalen
    //bekijkt hoeveel pakketen er aanwezig zijn, dit is voortdurend
    fun availableBags(): Flow<List<Bag>> =
        db.collection("bags").whereGreaterThan("quantityLeft", 0).snapshots().map { snap ->
            //zoekt bags op, gebruikt een filter van waar een pakket meer dan 0 heeft
            //we gebruiken snapshots om zo makkeljijk en snel alles geupadte te houden
            val now = System.currentTimeMillis()
            //de tijd nu in ms
            snap.toObjects(Bag::class.java).filter { it.active && it.pickupEnd.toDate().time > now }
               // firestore document wordt omgezet nar een bag en wordt gefilteerd op alleen pakketne die actief zijn en ophlaamomentn niet voorbij is
        }//zo krijg je alleen pakketne die beschikbaar zijn
    //specifieke pakket getting via id
    fun bag(id: String): Flow<Bag?> =
        db.collection("bags").document(id).snapshots().map { it.toObject(Bag::class.java) }

    //pakketen van een specifieke winkel ophalen
    fun bagsOfStore(storeId: String): Flow<List<Bag>> =
        db.collection("bags").whereEqualTo("storeId", storeId).snapshots()
            .map { it.toObjects(Bag::class.java) }

    //alle reservaties van een winkel ophalen
    fun reservationsOfStore(storeId: String): Flow<List<Reservation>> =
        db.collection("reservations").whereEqualTo("storeId", storeId).snapshots()
            .map { it.toObjects(Reservation::class.java) }

    //alle reservaties van één pakket (voor de handelaar)
    fun reservationsOfBag(bagId: String): Flow<List<Reservation>> =
        db.collection("reservations").whereEqualTo("bagId", bagId).snapshots()
            .map { it.toObjects(Reservation::class.java) }

    //profiel (naam, e-mail, telefoon) van een gebruiker, bv. de klant die reserveerde
    suspend fun userProfile(uid: String): UserProfile? =
        db.collection("users").document(uid).get().await().toObject(UserProfile::class.java)

    //alle reservaties van een klant ophalen
    fun reservationsOfCustomer(uid: String): Flow<List<Reservation>> =
        db.collection("reservations").whereEqualTo("customerId", uid).snapshots()
            .map { it.toObjects(Reservation::class.java) }

    // ---- Winkel ----
    //alle winkels ophalen (voor het zoeken op handelaars)
    fun allStores(): Flow<List<Store>> =
        db.collection("stores").snapshots().map { it.toObjects(Store::class.java) }
            .catch { emit(emptyList()) }

    //winkel ophalen via id
    suspend fun store(id: String): Store? =
        db.collection("stores").document(id).get().await().toObject(Store::class.java)

    //winkel oplslaan
    suspend fun saveStore(store: Store) {
        db.collection("stores").document(store.ownerId).set(store.toMap()).await()
        syncStoreToBags(store)
    }

    // Naam, categorie en locatie staan ook gekopieerd in elk pakket (voor de lijsten van de klanten).
    // Na het aanpassen van de winkel zetten we die kopieën gelijk.
    private suspend fun syncStoreToBags(store: Store) {
        val bags = db.collection("bags").whereEqualTo("storeId", store.ownerId).get().await()
        if (bags.isEmpty) return
        val batch = db.batch()
        bags.documents.forEach {
            batch.update(
                it.reference,
                mapOf<String, Any>("storeName" to store.name, "category" to store.category, "location" to store.location)
            )
        }
        batch.commit().await()
    }

    // Winkel verwijderen: alle pakketten gaan offline (bestaande reservaties blijven bewaard).
    suspend fun deleteStore(storeId: String) {
        val bags = db.collection("bags").whereEqualTo("storeId", storeId).get().await()
        val batch = db.batch()
        bags.documents.forEach { batch.update(it.reference, "active", false) }
        batch.delete(db.collection("stores").document(storeId))
        batch.commit().await()
    }

    // ---- Pakketten ----
    //pakket toevoegen
    suspend fun addBag(bag: Bag) {
        db.collection("bags").add(bag.toMap()).await()
    }

    //pakket één keer ophalen (voor het bewerkformulier)
    suspend fun bagOnce(id: String): Bag? =
        db.collection("bags").document(id).get().await().toObject(Bag::class.java)

    // Pakket bewerken. Het aantal mag niet lager dan wat al gereserveerd is;
    // de resterende voorraad schuift mee met het nieuwe totaal.
    suspend fun updateBag(
        bagId: String, title: String, description: String, price: Double, originalValue: Double,
        quantityTotal: Int, pickupStart: Timestamp, pickupEnd: Timestamp, photoBase64: String,
        hasDietaryInfo: Boolean, allergens: List<String>, dietaryPrefs: List<String>
    ) {
        val ref = db.collection("bags").document(bagId)
        db.runTransaction { tx ->
            val snap = tx.get(ref)
            val oldTotal = snap.getLong("quantityTotal") ?: 0L
            val oldLeft = snap.getLong("quantityLeft") ?: 0L
            val reserved = (oldTotal - oldLeft).coerceAtLeast(0L)
            if (quantityTotal < reserved) throw QuantityBelowReservedException()
            tx.update(
                ref, mapOf<String, Any>(
                    "title" to title, "description" to description, "price" to price,
                    "originalValue" to originalValue, "quantityTotal" to quantityTotal,
                    "quantityLeft" to quantityTotal - reserved,
                    "pickupStart" to pickupStart, "pickupEnd" to pickupEnd, "photoBase64" to photoBase64,
                    "hasDietaryInfo" to hasDietaryInfo, "allergens" to allergens, "dietaryPrefs" to dietaryPrefs
                )
            )
            Unit
        }.await()
    }

    //pakket online/offline zetten
    suspend fun setBagActive(bagId: String, active: Boolean) {
        db.collection("bags").document(bagId).update("active", active).await()
    }

    // ---- Reservaties (transacties: aantal daalt correct, nooit onder 0) ----
    //hier wordt de reservatoe zelf gemaajt
    suspend fun reserve(bag: Bag, quantity: Int, customerId: String): String {
        val bagRef = db.collection("bags").document(bag.id)
        //de pakket dat gereserveerd wordt
        val resRef = db.collection("reservations").document()
        //niuewe doucment verwijzingen voor deze reservatie wordt gemaakt, firestore maakt ene id
        val code = (1..6).map { alphabet.random() }.joinToString("")
    //ophaal code
        db.runTransaction { tx ->
            //transactie van firestore begint
            val snap = tx.get(bagRef)
            //gegevns van de pakket opahlen binnen deze transactie
            val left = snap.getLong("quantityLeft") ?: 0L
            //checken hoevele van die pakket nog over is
            //ophaalvenster al voorbij? dan kan je niet meer reserveren
            val ended = (snap.getTimestamp("pickupEnd")?.toDate()?.time ?: 0L) < System.currentTimeMillis()
            if (left < quantity || snap.getBoolean("active") == false || ended) throw SoldOutException()
            tx.update(bagRef, "quantityLeft", left - quantity)
           //we passen de voorraad aan want we gaan reserveen
            tx.set(
                //reservatie document wordt gemaakt bij firestores
                resRef, mapOf(
                    "bagId" to bag.id, "storeId" to bag.storeId, "customerId" to customerId,
                    "quantity" to quantity, "pickupCode" to code, "status" to "reserved",
                    "createdAt" to Timestamp.now(), "bagTitle" to bag.title, "storeName" to bag.storeName,
                    "pickupStart" to bag.pickupStart, "pickupEnd" to bag.pickupEnd,
                    "price" to bag.price, "originalValue" to bag.originalValue
                )
            )
            Unit
        }.await()
        return code
    }

    //reservatie annuleren
    suspend fun cancel(reservationId: String) {
        //de reservatie dat geannuleerd wordt
        val resRef = db.collection("reservations").document(reservationId)
        db.runTransaction { tx ->
            //reservatie gegevns ophalen
            val r = tx.get(resRef)
            if (r.getString("status") != "reserved") throw IllegalStateException("not reserved")
         //id van pakket ophalen en verwijzen ernaar
            val bagRef = db.collection("bags").document(r.getString("bagId")!!)
           //veranderen de status en aantal
            tx.update(resRef, "status", "cancelled")
            tx.update(bagRef, "quantityLeft", FieldValue.increment(r.getLong("quantity") ?: 1L))
            Unit
        }.await()
    }

    // Ophaalvenster voorbij en niet opgehaald: reservaties automatisch annuleren (status "expired"),
    // gereserveerde voorraad atomisch terug bij het pakket optellen (quantityLeft) en verlopen pakketten offline zetten.
    suspend fun expireOverdue(reservationIds: Collection<String>, bagIds: Collection<String> = emptyList()) {
        if (reservationIds.isEmpty() && bagIds.isEmpty()) return

        for (resId in reservationIds) {
            val resRef = db.collection("reservations").document(resId)
            try {
                db.runTransaction { tx ->
                    val rSnap = tx.get(resRef)
                    if (rSnap.getString("status") == "reserved") {
                        val quantity = rSnap.getLong("quantity") ?: 1L
                        val bagId = rSnap.getString("bagId")

                        // Status van de reservatie bijwerken
                        tx.update(resRef, "status", "expired")

                        // Atomisch de gereserveerde voorraad teruggeven en het pakket offline zetten
                        if (!bagId.isNullOrBlank()) {
                            val bagRef = db.collection("bags").document(bagId)
                            tx.update(
                                bagRef, mapOf<String, Any>(
                                    "quantityLeft" to FieldValue.increment(quantity),
                                    "active" to false
                                )
                            )
                        }
                    }
                    Unit
                }.await()
            } catch (e: Exception) {
                Log.e("Reststop", "expireOverdue transaction error for $resId", e)
            }
        }

        if (bagIds.isNotEmpty()) {
            try {
                val batch = db.batch()
                bagIds.forEach { batch.update(db.collection("bags").document(it), "active", false) }
                batch.commit().await()
            } catch (e: Exception) {
                Log.e("Reststop", "expireOverdue bag batch error", e)
            }
        }
    }

    //gwnr eservatie wordt opgehaald
    suspend fun markCollected(reservationId: String) {
        db.collection("reservations").document(reservationId).update("status", "collected").await()
    }
}
