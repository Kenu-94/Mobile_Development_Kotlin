package be.reststop.ui

import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import be.reststop.*
import be.reststop.R
import be.reststop.data.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import org.osmdroid.util.GeoPoint as OsmGeoPoint

data class BagItem(val bag: Bag, val distanceKm: Double?)

enum class SearchTab { PRODUCTS, MERCHANTS }

data class HomeUiState(
    val loading: Boolean = true,
    val location: LatLon? = null,
    val city: String? = null,
    val locating: Boolean = false,
    val items: List<BagItem> = emptyList(),
    val unverifiedItems: List<BagItem> = emptyList(),
    val matchingStores: List<Store> = emptyList(),
    val maxKm: Int? = null,
    val category: String? = null,
    val selectedAllergens: Set<String> = emptySet(),
    val selectedDietary: Set<String> = emptySet(),
    val searchQuery: String = "",
    val searchTab: SearchTab = SearchTab.PRODUCTS,
    @StringRes val error: Int? = null
) {
    val hasDietaryFilterActive: Boolean get() = selectedAllergens.isNotEmpty() || selectedDietary.isNotEmpty()
}

/** Gedeeld door de tabbladen Ontdekken en Kaart. */
class HomeViewModel(private val c: AppContainer) : ViewModel() {
    private data class Meta(
        val city: String? = null, val locating: Boolean = false, val error: Int? = null,
        val bagsError: Int? = null
    )
    private data class Filters(
        val maxKm: Int? = null,
        val category: String? = null,
        val selectedAllergens: Set<String> = emptySet(),
        val selectedDietary: Set<String> = emptySet()
    )

    private val meta = MutableStateFlow(Meta())
    private val location = MutableStateFlow<LatLon?>(null)
    private val filters = MutableStateFlow(Filters())
    private val searchQuery = MutableStateFlow("")
    private val searchTab = MutableStateFlow(SearchTab.PRODUCTS)

    private val stores = c.data.allStores()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // null = nog aan het laden. Realtime via Firestore snapshots (K5).
    private val bags: StateFlow<List<Bag>?> = c.data.availableBags()
        .onEach { meta.update { it.copy(bagsError = null) } }
        .retryWhen { e, attempt ->
            meta.update { it.copy(bagsError = e.toMessageRes()) }
            delay((1000L shl attempt.coerceAtMost(5).toInt())) // 1s, 2s, 4s ... max 32s
            c.auth.currentUser != null // niet meer proberen als er niemand ingelogd is
        }
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val baseState = combine(bags, location, filters, meta) { list, loc, f, m ->
        val hasDietaryFilter = f.selectedAllergens.isNotEmpty() || f.selectedDietary.isNotEmpty()

        val verifiedList = mutableListOf<BagItem>()
        val unverifiedList = mutableListOf<BagItem>()

        list.orEmpty().forEach { bag ->
            val km = loc?.let {
                OsmGeoPoint(it.lat, it.lon)
                    .distanceToAsDouble(OsmGeoPoint(bag.location.latitude, bag.location.longitude)) / 1000.0
            }

            val passesDistance = f.maxKm == null || (km != null && km <= f.maxKm)
            val passesCategory = f.category == null || bag.category == f.category

            if (passesDistance && passesCategory) {
                val item = BagItem(bag, km)
                if (!hasDietaryFilter) {
                    verifiedList.add(item)
                } else if (bag.hasDietaryInfo) {
                    val avoidsAllergens = bag.allergens.none { it in f.selectedAllergens }
                    val meetsDietaryPrefs = bag.dietaryPrefs.containsAll(f.selectedDietary)
                    if (avoidsAllergens && meetsDietaryPrefs) {
                        verifiedList.add(item)
                    }
                } else {
                    unverifiedList.add(item)
                }
            }
        }

        val sortedVerified = verifiedList.sortedWith(compareBy<BagItem, Double?>(nullsLast<Double>()) { it.distanceKm })
        val sortedUnverified = unverifiedList.sortedWith(compareBy<BagItem, Double?>(nullsLast<Double>()) { it.distanceKm })

        HomeUiState(
            loading = list == null, location = loc, city = m.city, locating = m.locating,
            items = sortedVerified, unverifiedItems = sortedUnverified,
            maxKm = f.maxKm, category = f.category,
            selectedAllergens = f.selectedAllergens, selectedDietary = f.selectedDietary,
            error = m.error ?: m.bagsError
        )
    }

    val uiState: StateFlow<HomeUiState> = combine(baseState, searchQuery, searchTab, stores) { state, query, tab, storeList ->
        val q = query.trim()
        val filteredBags = if (q.isBlank()) state.items else state.items.filter { item ->
            item.bag.title.contains(q, ignoreCase = true) ||
            item.bag.description.contains(q, ignoreCase = true)
        }
        val filteredUnverified = if (q.isBlank()) state.unverifiedItems else state.unverifiedItems.filter { item ->
            item.bag.title.contains(q, ignoreCase = true) ||
            item.bag.description.contains(q, ignoreCase = true)
        }

        val filteredStores = if (q.isBlank()) emptyList() else storeList.filter { store ->
            store.name.contains(q, ignoreCase = true)
        }

        state.copy(
            items = filteredBags,
            unverifiedItems = filteredUnverified,
            matchingStores = filteredStores,
            searchQuery = query,
            searchTab = tab
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeUiState())

    fun setMaxKm(km: Int?) = filters.update { it.copy(maxKm = km) }
    fun setCategory(cat: String?) = filters.update { it.copy(category = cat) }
    fun toggleAllergenFilter(key: String) {
        filters.update {
            val set = if (key in it.selectedAllergens) it.selectedAllergens - key else it.selectedAllergens + key
            it.copy(selectedAllergens = set)
        }
    }
    fun toggleDietaryFilter(key: String) {
        filters.update {
            val set = if (key in it.selectedDietary) it.selectedDietary - key else it.selectedDietary + key
            it.copy(selectedDietary = set)
        }
    }
    fun clearDietaryFilters() {
        filters.update { it.copy(selectedAllergens = emptySet(), selectedDietary = emptySet()) }
    }
    fun setSearchQuery(q: String) { searchQuery.value = q }
    fun setSearchTab(tab: SearchTab) { searchTab.value = tab }

    /** Huidige GPS-locatie ophalen (na toestemming). */
    fun fetchLocation() {
        viewModelScope.launch {
            meta.update { it.copy(locating = true, error = null) }
            try {
                val l = c.locations.current()
                if (l == null) meta.update { it.copy(error = R.string.err_no_location) } else applyLocation(l)
            } catch (e: Exception) {
                meta.update { it.copy(error = R.string.err_no_location) }
            } finally {
                meta.update { it.copy(locating = false) }
            }
        }
    }

    /** Locatie gekozen via een pin op de kaart (K1). */
    fun setLocation(lat: Double, lon: Double) {
        viewModelScope.launch { applyLocation(LatLon(lat, lon)) }
    }

    private suspend fun applyLocation(l: LatLon) {
        location.value = l
        meta.update { it.copy(city = null, error = null) }
        try {
            val a = c.addresses.lookup(l.lat, l.lon, 10) // zoom 10 = gemeente (K2)
            meta.update { it.copy(city = a?.city?.ifBlank { null }) }
        } catch (e: Exception) {
            meta.update { it.copy(error = e.toMessageRes()) }
        }
    }
}

data class DetailUiState(
    val loading: Boolean = true,
    val bag: Bag? = null,
    val store: Store? = null,
    val favIds: Set<String> = emptySet(),
    val quantity: Int = 1,
    val reserving: Boolean = false,
    @StringRes val error: Int? = null,
    val code: String? = null
) {
    val isFavorite: Boolean get() = bag != null && bag.storeId in favIds
}

class DetailViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    private val bagId: String = checkNotNull(handle["bagId"])
    private val uid: String = c.auth.currentUser?.uid.orEmpty()
    private val _ui = MutableStateFlow(DetailUiState())
    val ui: StateFlow<DetailUiState> = _ui.asStateFlow()
    private var loadingStore = false

    init {
        viewModelScope.launch {
            c.data.bag(bagId)
                .catch { e -> _ui.update { it.copy(loading = false, error = e.toMessageRes()) } }
                .collect { bag ->
                    _ui.update {
                        it.copy(
                            loading = false, bag = bag,
                            quantity = it.quantity.coerceIn(1, maxOf(1, bag?.quantityLeft ?: 1))
                        )
                    }
                    if (bag != null && _ui.value.store == null) loadStore(bag.storeId)
                }
        }
        if (uid.isNotBlank()) {
            viewModelScope.launch {
                c.room.favoriteDao().allOfCustomer(uid).collect { list ->
                    _ui.update { it.copy(favIds = list.map { f -> f.storeId }.toSet()) }
                }
            }
        }
    }

    private fun loadStore(id: String) {
        if (loadingStore) return
        loadingStore = true
        viewModelScope.launch {
            try {
                _ui.update { it.copy(store = c.data.store(id)) }
            } catch (_: Exception) {
            } finally {
                loadingStore = false
            }
        }
    }

    fun increase() = _ui.update {
        val max = it.bag?.quantityLeft ?: 1
        it.copy(quantity = (it.quantity + 1).coerceAtMost(maxOf(1, max)))
    }

    fun decrease() = _ui.update { it.copy(quantity = (it.quantity - 1).coerceAtLeast(1)) }
    fun dismissCode() = _ui.update { it.copy(code = null) }

    fun toggleFavorite() {
        val st = _ui.value
        val bag = st.bag ?: return
        if (uid.isBlank()) return
        viewModelScope.launch {
            if (st.isFavorite) c.room.favoriteDao().delete(uid, bag.storeId)
            else c.room.favoriteDao().upsert(
                FavoriteStore(
                    uid, bag.storeId, bag.storeName,
                    st.store?.let { "${it.address}, ${it.postcode} ${it.city}".trim(',', ' ') } ?: "",
                    System.currentTimeMillis()
                )
            )
        }
    }

    fun reserve() {
        val st = _ui.value
        val bag = st.bag ?: return
        val uid = c.auth.currentUser?.uid ?: return
        if (st.reserving) return
        viewModelScope.launch {
            _ui.update { it.copy(reserving = true, error = null) }
            try {
                val code = c.data.reserve(bag, st.quantity, uid)
                _ui.update { it.copy(code = code) }
            } catch (e: Exception) {
                _ui.update { it.copy(error = e.toMessageRes()) }
            } finally {
                _ui.update { it.copy(reserving = false) }
            }
        }
    }
}

/** Spiegelt de reservaties uit Firestore naar Room; het scherm leest enkel uit Room (K10). */
class OrdersViewModel(private val c: AppContainer) : ViewModel() {
    val orders: StateFlow<List<CachedReservation>?> = c.room.reservationDao().all()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _error = MutableStateFlow<Int?>(null)
    val error: StateFlow<Int?> = _error.asStateFlow()

    // reservaties die we al als verlopen doorgestuurd hebben
    private val expired = mutableSetOf<String>()

    init {
        val uid = c.auth.currentUser?.uid
        if (uid != null) {
            viewModelScope.launch {
                c.data.reservationsOfCustomer(uid)
                    .onEach { _error.value = null }
                    .retryWhen { e, attempt ->
                        _error.value = e.toMessageRes()
                        delay(1000L shl attempt.coerceAtMost(5).toInt())
                        c.auth.currentUser?.uid == uid // enkel opnieuw proberen voor dezelfde gebruiker
                    }
                    .catch { e -> _error.value = e.toMessageRes() }
                    .collect { list -> c.room.reservationDao().replaceAll(list.map { it.toCached() }) }
            }
            // Meteen en daarna elke minuut: reservaties waarvan het ophaalvenster voorbij is
            // en die niet opgehaald werden, worden automatisch geannuleerd.
            viewModelScope.launch {
                combine(c.room.reservationDao().all(), minuteTicker()) { list, _ -> list }.collect { list ->
                    val overdue = list.filter { it.status == "reserved" && it.pickupEnd.isPast() && it.id !in expired }
                        .map { it.id }
                    if (overdue.isEmpty() || c.auth.currentUser?.uid != uid) return@collect
                    expired += overdue
                    viewModelScope.launch {
                        try { c.data.expireOverdue(overdue) }
                        catch (_: Exception) { expired -= overdue.toSet() } // bv. offline: later opnieuw proberen
                    }
                }
            }
        }
    }

    fun cancel(id: String) {
        viewModelScope.launch {
            try {
                c.data.cancel(id)
                _error.value = null
            } catch (e: Exception) {
                _error.value = e.toMessageRes()
            }
        }
    }
}

class FavoritesViewModel(private val c: AppContainer) : ViewModel() {
    private val uid: String = c.auth.currentUser?.uid.orEmpty()
    val favorites: StateFlow<List<FavoriteStore>> =
        if (uid.isNotBlank()) {
            c.room.favoriteDao().allOfCustomer(uid)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
        } else {
            MutableStateFlow(emptyList())
        }

    fun remove(storeId: String) {
        if (uid.isBlank()) return
        viewModelScope.launch { c.room.favoriteDao().delete(uid, storeId) }
    }
}

data class StoreDetailUiState(
    val loading: Boolean = true,
    val store: Store? = null,
    val bags: List<Bag> = emptyList(),
    val favIds: Set<String> = emptySet(),
    @StringRes val error: Int? = null
) {
    val isFavorite: Boolean get() = store != null && store.ownerId in favIds
}

class StoreDetailViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    val storeId: String = checkNotNull(handle["storeId"])
    private val uid: String = c.auth.currentUser?.uid.orEmpty()
    private val _ui = MutableStateFlow(StoreDetailUiState())
    val ui: StateFlow<StoreDetailUiState> = _ui.asStateFlow()

    init {
        viewModelScope.launch {
            try {
                val s = c.data.store(storeId)
                _ui.update { it.copy(store = s, loading = false) }
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, error = e.toMessageRes()) }
            }
        }
        viewModelScope.launch {
            c.data.bagsOfStore(storeId)
                .catch { e -> _ui.update { it.copy(error = e.toMessageRes()) } }
                .collect { list ->
                    val now = System.currentTimeMillis()
                    val available = list.filter { it.active && it.quantityLeft > 0 && it.pickupEnd.toDate().time > now }
                    _ui.update { it.copy(bags = available) }
                }
        }
        if (uid.isNotBlank()) {
            viewModelScope.launch {
                c.room.favoriteDao().allOfCustomer(uid).collect { list ->
                    _ui.update { it.copy(favIds = list.map { f -> f.storeId }.toSet()) }
                }
            }
        }
    }

    fun toggleFavorite() {
        val st = _ui.value
        val store = st.store ?: return
        if (uid.isBlank()) return
        viewModelScope.launch {
            if (st.isFavorite) {
                c.room.favoriteDao().delete(uid, store.ownerId)
            } else {
                c.room.favoriteDao().upsert(
                    FavoriteStore(
                        uid, store.ownerId, store.name,
                        "${store.address}, ${store.postcode} ${store.city}".trim(',', ' '),
                        System.currentTimeMillis()
                    )
                )
            }
        }
    }
}

// ---------------- Profiel ----------------

data class ProfileUiState(
    val loading: Boolean = true,
    val name: String = "",
    val phone: String = "",
    val email: String = "",
    val saving: Boolean = false,
    val saved: Boolean = false,
    @StringRes val info: Int? = null,
    @StringRes val error: Int? = null
)

/** Profiel van de klant: naam en telefoon aanpassen, e-mail tonen, wachtwoord opnieuw instellen. */
class ProfileViewModel(private val c: AppContainer) : ViewModel() {
    private val uid = c.auth.currentUser?.uid.orEmpty()
    private val _ui = MutableStateFlow(ProfileUiState(email = c.auth.currentUser?.email.orEmpty()))
    val ui: StateFlow<ProfileUiState> = _ui.asStateFlow()

    init {
        viewModelScope.launch {
            try {
                val p = if (uid.isNotBlank()) c.data.userProfile(uid) else null
                _ui.update { it.copy(loading = false, name = p?.name.orEmpty(), phone = p?.phone.orEmpty()) }
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, error = e.toMessageRes()) }
            }
        }
    }

    fun onName(v: String) = _ui.update { it.copy(name = v, saved = false) }
    fun onPhone(v: String) = _ui.update { it.copy(phone = v, saved = false) }

    fun save() {
        val s = _ui.value
        if (s.name.isBlank()) { _ui.update { it.copy(error = R.string.err_required) }; return }
        if (s.saving) return
        viewModelScope.launch {
            _ui.update { it.copy(saving = true, error = null, info = null) }
            try {
                c.authRepo.updateProfile(s.name.trim(), s.phone.trim())
                _ui.update { it.copy(saved = true) }
            } catch (e: Exception) {
                _ui.update { it.copy(error = e.toMessageRes()) }
            } finally {
                _ui.update { it.copy(saving = false) }
            }
        }
    }

    /** Mail sturen om het wachtwoord opnieuw in te stellen. */
    fun resetPassword() {
        val mail = _ui.value.email
        if (mail.isBlank()) return
        viewModelScope.launch {
            try {
                c.authRepo.resetPassword(mail)
                _ui.update { it.copy(info = R.string.reset_sent, error = null) }
            } catch (e: Exception) {
                _ui.update { it.copy(error = e.toMessageRes()) }
            }
        }
    }
}
