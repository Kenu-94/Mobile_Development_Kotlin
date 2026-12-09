package be.reststop.ui

import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import be.reststop.*
import be.reststop.R
import be.reststop.data.*
import com.google.firebase.Timestamp
import com.google.firebase.firestore.GeoPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.Calendar

// ---------------- Mijn winkel ----------------

data class StoreUiState(
    val loading: Boolean = true,
    val name: String = "",
    val category: String = "bakery",
    val street: String = "",
    val postcode: String = "",
    val city: String = "",
    val email: String = "",
    val phone: String = "",
    // Keuze van de handelaar; zonder telefoonnummer is het e-mailadres altijd zichtbaar.
    val showEmail: Boolean = false,
    val lat: Double? = null,
    val lon: Double? = null,
    val geocoding: Boolean = false,
    // true = het adres werd met de hand aangepast na de laatste pin, de pin klopt dus misschien niet meer
    val addressEdited: Boolean = false,
    val saving: Boolean = false,
    val saved: Boolean = false,
    // true = er bestaat al een opgeslagen winkel (dan tonen we eerst het overzicht)
    val hasStore: Boolean = false,
    // true = het formulier is open (nieuwe winkel of op het potlood geklikt)
    val editing: Boolean = true,
    val deleting: Boolean = false,
    @StringRes val error: Int? = null
)

class StoreViewModel(private val c: AppContainer) : ViewModel() {
    private val uid = c.auth.currentUser?.uid.orEmpty()
    private val loginEmail = c.auth.currentUser?.email.orEmpty()
    private val _ui = MutableStateFlow(StoreUiState())
    val ui: StateFlow<StoreUiState> = _ui.asStateFlow()

    // De laatst opgeslagen winkel: om "Annuleren" bij het bewerken te kunnen terugdraaien.
    private var savedStore: Store? = null

    init {
        viewModelScope.launch {
            try {
                val s = c.data.store(uid)
                savedStore = s
                _ui.update {
                    if (s == null) it.copy(loading = false, email = loginEmail, hasStore = false, editing = true)
                    else fromStore(s).copy(loading = false)
                }
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, error = e.toMessageRes()) }
            }
        }
    }

    /** Formulier vullen met een opgeslagen winkel (overzicht tonen, niet in bewerkmodus). */
    private fun fromStore(s: Store) = StoreUiState(
        loading = false, name = s.name, category = s.category, street = s.address,
        postcode = s.postcode, city = s.city,
        email = if (s.email.isNotBlank()) s.email else loginEmail,
        phone = s.phone.orEmpty(),
        showEmail = s.showEmail,
        lat = s.location.latitude, lon = s.location.longitude,
        hasStore = true, editing = false
    )

    /** Potlood: het formulier openen. */
    fun startEdit() = _ui.update { it.copy(editing = true, saved = false, error = null) }

    /** Annuleren: wijzigingen weggooien en terug naar het overzicht. */
    fun cancelEdit() {
        val s = savedStore ?: return
        _ui.value = fromStore(s)
    }

    /** Vuilbak: winkel verwijderen, pakketten gaan offline. */
    fun delete() {
        if (_ui.value.deleting) return
        viewModelScope.launch {
            _ui.update { it.copy(deleting = true, error = null) }
            try {
                c.data.deleteStore(uid)
                savedStore = null
                _ui.value = StoreUiState(loading = false, email = loginEmail, hasStore = false, editing = true)
            } catch (e: Exception) {
                _ui.update { it.copy(deleting = false, error = e.toMessageRes()) }
            }
        }
    }

    fun onName(v: String) = _ui.update { it.copy(name = v, saved = false) }
    fun onCategory(v: String) = _ui.update { it.copy(category = v, saved = false) }
    fun onStreet(v: String) = _ui.update { it.copy(street = v, addressEdited = true, saved = false) }
    fun onPostcode(v: String) = _ui.update { it.copy(postcode = v, addressEdited = true, saved = false) }
    fun onCity(v: String) = _ui.update { it.copy(city = v, addressEdited = true, saved = false) }
    fun onEmail(v: String) = _ui.update { it.copy(email = v, saved = false) }
    fun onPhone(v: String) = _ui.update { it.copy(phone = v, saved = false) }
    fun onShowEmail(v: Boolean) = _ui.update { it.copy(showEmail = v, saved = false) }

    /** Getypt adres opzoeken en de pin op de kaart daar zetten (forward geocoding). */
    fun findAddressOnMap() {
        val s = _ui.value
        if (s.street.isBlank() || s.city.isBlank()) { _ui.update { it.copy(error = R.string.err_required) }; return }
        viewModelScope.launch {
            _ui.update { it.copy(geocoding = true, error = null) }
            try {
                geocodeTypedAddress()
            } catch (e: Exception) {
                _ui.update { it.copy(error = e.toMessageRes()) }
            } finally {
                _ui.update { it.copy(geocoding = false) }
            }
        }
    }

    /** Zoekt de coördinaten van het getypte adres; true als het gevonden werd. */
    private suspend fun geocodeTypedAddress(): Boolean {
        val s = _ui.value
        val found = c.addresses.search(s.street, s.postcode, s.city)
        if (found == null) {
            _ui.update { it.copy(error = R.string.err_address_not_found) }
            return false
        }
        _ui.update { it.copy(lat = found.lat, lon = found.lon, addressEdited = false, saved = false) }
        return true
    }

    /** Pin gezet: adres automatisch invullen via reverse geocoding, zoom 18 (H2). */
    fun onPin(lat: Double, lon: Double) {
        _ui.update { it.copy(lat = lat, lon = lon, geocoding = true, error = null, saved = false) }
        viewModelScope.launch {
            try {
                val a = c.addresses.lookup(lat, lon, 18)
                if (a == null) _ui.update { it.copy(error = R.string.err_no_address) }
                else _ui.update { it.copy(street = a.displayName, postcode = a.postcode, city = a.city, addressEdited = false) }
            } catch (e: Exception) {
                _ui.update { it.copy(error = e.toMessageRes()) }
            } finally {
                _ui.update { it.copy(geocoding = false) }
            }
        }
    }

    fun save() {
        val before = _ui.value
        // Geen pin meer verplicht: een getypt adres is genoeg, de coördinaten zoeken we zelf op.
        if (before.name.isBlank() || before.street.isBlank() || before.city.isBlank()) {
            _ui.update { it.copy(error = R.string.err_required) }; return
        }
        // Klanten moeten de winkel kunnen contacteren: telefoon of e-mail (minstens één van beide).
        val mail = before.email.trim()
        if (before.phone.isBlank() && mail.isBlank()) {
            _ui.update { it.copy(error = R.string.err_contact_required) }; return
        }
        if (mail.isNotBlank() && !android.util.Patterns.EMAIL_ADDRESS.matcher(mail).matches()) {
            _ui.update { it.copy(error = R.string.err_invalid_email) }; return
        }
        if (before.saving) return
        viewModelScope.launch {
            _ui.update { it.copy(saving = true, error = null) }
            try {
                // Geen pin, of het adres werd na de pin aangepast? Dan het getypte adres opzoeken.
                if (before.lat == null || before.lon == null || before.addressEdited) {
                    val found = geocodeTypedAddress()
                    // Niet gevonden en ook geen pin? Dan kunnen we de winkel niet op de kaart zetten.
                    if (!found && (before.lat == null || before.lon == null)) return@launch
                    // Niet gevonden maar wel een pin: de bestaande pin blijft gewoon gebruikt.
                    if (!found) _ui.update { it.copy(error = null) }
                }
                val s = _ui.value
                val store = Store(
                    ownerId = uid,
                    name = s.name.trim(),
                    category = s.category,
                    location = GeoPoint(s.lat!!, s.lon!!),
                    address = s.street.trim(),
                    postcode = s.postcode.trim(),
                    city = s.city.trim(),
                    email = s.email.trim(),
                    phone = s.phone.trim().ifBlank { null },
                    // zonder telefoonnummer moet het e-mailadres zichtbaar zijn
                    showEmail = s.showEmail || s.phone.isBlank()
                )
                c.data.saveStore(store)
                savedStore = store
                // Na het opslaan: terug naar het overzicht (kaartje met naam en adres).
                _ui.value = fromStore(store).copy(saved = true)
            } catch (e: Exception) {
                _ui.update { it.copy(error = e.toMessageRes()) }
            } finally {
                _ui.update { it.copy(saving = false) }
            }
        }
    }
}

// ---------------- Mijn pakketten ----------------

data class BagWithReservations(val bag: Bag, val reservations: List<Reservation>)

data class MyBagsUiState(
    val loading: Boolean = true,
    val hasStore: Boolean = false,
    val items: List<BagWithReservations> = emptyList(),
    @StringRes val error: Int? = null
)

class MyBagsViewModel(private val c: AppContainer) : ViewModel() {
    private val uid = c.auth.currentUser?.uid.orEmpty()
    private val hasStore = MutableStateFlow(false)
    private val error = MutableStateFlow<Int?>(null)

    private val items: StateFlow<List<BagWithReservations>?> =
        combine(c.data.bagsOfStore(uid), c.data.reservationsOfStore(uid)) { bags, res ->
            bags.sortedByDescending { it.pickupEnd.toDate().time }
                .map { b -> BagWithReservations(b, res.filter { it.bagId == b.id }) }
        }
            .onEach { error.value = null }
            // Realtime-verbinding opnieuw opzetten na een fout i.p.v. voorgoed te stoppen.
            .retryWhen { e, attempt ->
                error.value = e.toMessageRes()
                delay(1000L shl attempt.coerceAtMost(5).toInt())
                c.auth.currentUser?.uid == uid
            }
            .catch { e -> error.value = e.toMessageRes(); emit(emptyList()) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val ui: StateFlow<MyBagsUiState> = combine(items, hasStore, error) { list, store, err ->
        MyBagsUiState(loading = list == null, hasStore = store, items = list.orEmpty(), error = err)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MyBagsUiState())

    // Wat al naar Firestore gestuurd is, zodat we het niet elke minuut opnieuw sturen.
    private val expiredRes = mutableSetOf<String>()
    private val expiredBags = mutableSetOf<String>()

    init {
        // Meteen en daarna elke minuut: is het ophaalvenster voorbij en werd er niet opgehaald,
        // dan wordt de reservatie geannuleerd en gaat het pakket offline (klanten zien het niet meer).
        viewModelScope.launch {
            combine(items.filterNotNull(), minuteTicker()) { list, _ -> list }.collect { list ->
                val res = list.flatMap { it.reservations }.filter { it.isOverdue() && it.id !in expiredRes }.map { it.id }
                val bags = list.map { it.bag }.filter { it.isOverdue() && it.id !in expiredBags }.map { it.id }
                expire(res, bags)
            }
        }
    }

    private fun expire(res: List<String>, bags: List<String>) {
        if (res.isEmpty() && bags.isEmpty()) return
        expiredRes += res
        expiredBags += bags
        viewModelScope.launch {
            try {
                c.data.expireOverdue(res, bags)
            } catch (_: Exception) {
                // bv. geen netwerk: bij de volgende controle opnieuw proberen
                expiredRes -= res.toSet()
                expiredBags -= bags.toSet()
            }
        }
    }

    fun refreshStore() {
        viewModelScope.launch {
            try { hasStore.value = c.data.store(uid) != null } catch (_: Exception) {}
        }
    }

    fun setActive(bag: Bag, active: Boolean) {
        viewModelScope.launch {
            try { c.data.setBagActive(bag.id, active); error.value = null }
            catch (e: Exception) { error.value = e.toMessageRes() }
        }
    }

    /** Reservatie als opgehaald markeren na controle van de code (H6). */
    fun collect(res: Reservation, enteredCode: String) {
        if (!enteredCode.trim().equals(res.pickupCode, ignoreCase = true)) {
            error.value = R.string.err_wrong_code; return
        }
        viewModelScope.launch {
            try { c.data.markCollected(res.id); error.value = null }
            catch (e: Exception) { error.value = e.toMessageRes() }
        }
    }
}

// ---------------- Pakketdetail (handelaar) ----------------

data class MerchantBagDetailUiState(
    val loading: Boolean = true,
    val bag: Bag? = null,
    val reservations: List<Reservation> = emptyList(),
    // profielen van de klanten die reserveerden (sleutel = customerId)
    val customers: Map<String, UserProfile> = emptyMap(),
    @StringRes val error: Int? = null
)

/** Eén pakket met alle reservaties en de gegevens van de klanten die reserveerden. */
class MerchantBagDetailViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    private val bagId: String = checkNotNull(handle["bagId"])
    private val _ui = MutableStateFlow(MerchantBagDetailUiState())
    val ui: StateFlow<MerchantBagDetailUiState> = _ui.asStateFlow()
    private val requested = mutableSetOf<String>()

    init {
        viewModelScope.launch {
            combine(c.data.bag(bagId), c.data.reservationsOfBag(bagId)) { bag, res -> bag to res }
                .retryWhen { e, attempt ->
                    _ui.update { it.copy(loading = false, error = e.toMessageRes()) }
                    delay(1000L shl attempt.coerceAtMost(5).toInt())
                    c.auth.currentUser != null
                }
                .catch { e -> _ui.update { it.copy(loading = false, error = e.toMessageRes()) } }
                .collect { (bag, res) ->
                    // Openstaande reservaties eerst, daarna de nieuwste.
                    val sorted = res.sortedWith(
                        compareByDescending<Reservation> { it.status == "reserved" && !it.pickupEnd.isPast() }
                            .thenByDescending { it.createdAt.toDate().time }
                    )
                    _ui.update { it.copy(loading = false, bag = bag, reservations = sorted, error = null) }
                    loadCustomers(res.map { it.customerId })
                }
        }
    }

    private fun loadCustomers(ids: List<String>) {
        ids.distinct().filter { it.isNotBlank() && requested.add(it) }.forEach { id ->
            viewModelScope.launch {
                try {
                    val p = c.data.userProfile(id) ?: return@launch
                    _ui.update { it.copy(customers = it.customers + (id to p)) }
                } catch (_: Exception) {
                    requested.remove(id) // later opnieuw proberen
                }
            }
        }
    }

    /** Reservatie als opgehaald markeren na controle van de code. */
    fun collect(res: Reservation, enteredCode: String) {
        if (!enteredCode.trim().equals(res.pickupCode, ignoreCase = true)) {
            _ui.update { it.copy(error = R.string.err_wrong_code) }; return
        }
        viewModelScope.launch {
            try { c.data.markCollected(res.id); _ui.update { it.copy(error = null) } }
            catch (e: Exception) { _ui.update { it.copy(error = e.toMessageRes()) } }
        }
    }
}

// ---------------- Pakket aanmaken / bewerken ----------------

/** Ingevulde velden van het pakketformulier (minuten = minuten sinds middernacht). */
data class BagForm(
    val title: String, val description: String, val price: String, val original: String,
    val qty: String, val startMin: Int, val endMin: Int,
    val dayMillis: Long,
    val hasDietaryInfo: Boolean = false,
    val allergens: Set<String> = emptySet(),
    val dietaryPrefs: Set<String> = emptySet()
)

data class NewBagUiState(
    val loading: Boolean = false,
    val initial: BagForm? = null,
    val photoBase64: String = "",
    val photoLoading: Boolean = false,
    val saving: Boolean = false,
    val saved: Boolean = false,
    @StringRes val error: Int? = null
)

class NewBagViewModel(private val c: AppContainer, private val bagId: String? = null) : ViewModel() {
    private val uid = c.auth.currentUser?.uid.orEmpty()
    private val _ui = MutableStateFlow(NewBagUiState(loading = bagId != null))
    val ui: StateFlow<NewBagUiState> = _ui.asStateFlow()
    val isEdit: Boolean get() = bagId != null

    init {
        if (bagId != null) viewModelScope.launch {
            try {
                val bag = c.data.bagOnce(bagId)
                if (bag == null) {
                    _ui.update { it.copy(loading = false, error = R.string.bag_not_found) }
                } else {
                    _ui.update {
                        it.copy(
                            loading = false, photoBase64 = bag.photoBase64,
                            initial = BagForm(
                                bag.title, bag.description, priceText(bag.price), priceText(bag.originalValue),
                                bag.quantityTotal.toString(), minutesOfDay(bag.pickupStart), minutesOfDay(bag.pickupEnd),
                                dayOf(bag.pickupStart), bag.hasDietaryInfo, bag.allergens.toSet(), bag.dietaryPrefs.toSet()
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, error = e.toMessageRes()) }
            }
        }
    }

    private fun priceText(v: Double) = String.format(java.util.Locale.US, "%.2f", v)

    private fun minutesOfDay(t: Timestamp): Int {
        val cal = Calendar.getInstance().apply { time = t.toDate() }
        return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    }

    fun onPhoto(uri: Uri) {
        viewModelScope.launch {
            _ui.update { it.copy(photoLoading = true, error = null) }
            try {
                _ui.update { it.copy(photoBase64 = ImageUtils.encode(c.appContext, uri)) }
            } catch (e: Exception) {
                _ui.update { it.copy(error = R.string.err_photo) }
            } finally {
                _ui.update { it.copy(photoLoading = false) }
            }
        }
    }

    private fun dayOf(t: Timestamp): Long = Calendar.getInstance().apply {
        time = t.toDate()
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun at(dayMillis: Long, minutes: Int): Timestamp {
        val cal = Calendar.getInstance().apply {
            timeInMillis = dayMillis
            set(Calendar.HOUR_OF_DAY, minutes / 60); set(Calendar.MINUTE, minutes % 60)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        return Timestamp(cal.time)
    }

    fun save(
        title: String, description: String, priceText: String, originalText: String, qtyText: String,
        dayMillis: Long, startMin: Int, endMin: Int,
        hasDietaryInfo: Boolean, allergens: Set<String>, dietaryPrefs: Set<String>
    ) {
        val price = priceText.replace(',', '.').toDoubleOrNull()
        val original = originalText.replace(',', '.').toDoubleOrNull()
        val qty = qtyText.toIntOrNull()
        val start = at(dayMillis, startMin)
        val end = at(dayMillis, endMin)
        val error = when {
            title.isBlank() || description.isBlank() -> R.string.err_required
            price == null || original == null || qty == null || price <= 0 || qty < 1 -> R.string.err_invalid_number
            original < price -> R.string.err_original_lower
            endMin <= startMin -> R.string.err_window_order
            end.toDate().time <= System.currentTimeMillis() -> R.string.err_window_past
            _ui.value.photoBase64.isEmpty() -> R.string.err_photo_required
            else -> null
        }
        if (error != null) { _ui.update { it.copy(error = error) }; return }
        if (_ui.value.saving) return
        viewModelScope.launch {
            _ui.update { it.copy(saving = true, error = null) }
            try {
                val effectiveAllergens = if (hasDietaryInfo) allergens.toList() else emptyList()
                val effectivePrefs = if (hasDietaryInfo) dietaryPrefs.toList() else emptyList()
                if (bagId != null) {
                    c.data.updateBag(
                        bagId, title.trim(), description.trim(), price!!, original!!, qty!!, start, end, _ui.value.photoBase64,
                        hasDietaryInfo, effectiveAllergens, effectivePrefs
                    )
                    _ui.update { it.copy(saved = true) }
                } else {
                    val store = c.data.store(uid)
                    if (store == null) {
                        _ui.update { it.copy(error = R.string.err_no_store) }
                    } else {
                        c.data.addBag(
                            Bag(
                                storeId = uid, storeName = store.name, category = store.category,
                                title = title.trim(), description = description.trim(),
                                price = price!!, originalValue = original!!,
                                quantityTotal = qty!!, quantityLeft = qty!!,
                                pickupStart = start, pickupEnd = end, location = store.location,
                                active = true, photoBase64 = _ui.value.photoBase64,
                                hasDietaryInfo = hasDietaryInfo,
                                allergens = effectiveAllergens,
                                dietaryPrefs = effectivePrefs
                            )
                        )
                        _ui.update { it.copy(saved = true) }
                    }
                }
            } catch (e: Exception) {
                _ui.update { it.copy(error = e.toMessageRes()) }
            } finally {
                _ui.update { it.copy(saving = false) }
            }
        }
    }
}
