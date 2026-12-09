package be.reststop.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import be.reststop.*
import be.reststop.R
import be.reststop.data.CachedReservation
import be.reststop.data.FavoriteStore
import be.reststop.data.Store

private data class NavTab(val route: String, @StringRes val label: Int, val icon: ImageVector)

fun NavController.goTab(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomerApp(onLogout: () -> Unit) {
    val c = LocalContext.current.container
    val uid = c.auth.currentUser?.uid.orEmpty()
    val home: HomeViewModel = viewModel(key = "home-$uid", factory = vmFactory { HomeViewModel(c) })
    val orders: OrdersViewModel = viewModel(key = "orders-$uid", factory = vmFactory { OrdersViewModel(c) })
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val tabs = listOf(
        NavTab("discover", R.string.tab_discover, Icons.Default.Home),
        NavTab("map", R.string.tab_map, Icons.Default.Place),
        NavTab("orders", R.string.tab_orders, Icons.Default.ShoppingCart),
        NavTab("favorites", R.string.tab_favorites, Icons.Default.Favorite),
        NavTab("profile", R.string.tab_profile, Icons.Default.Person)
    )
    val isTab = tabs.any { it.route == route }

    val homeState by home.uiState.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        if (route == "discover") {
                            OutlinedTextField(
                                value = homeState.searchQuery,
                                onValueChange = home::setSearchQuery,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp),
                                placeholder = {
                                    Text(
                                        stringResource(R.string.search_hint),
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1
                                    )
                                },
                                singleLine = true,
                                leadingIcon = { Icon(Icons.Default.Search, null, modifier = Modifier.size(18.dp)) },
                                trailingIcon = {
                                    if (homeState.searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { home.setSearchQuery("") }, modifier = Modifier.size(24.dp)) {
                                            Icon(Icons.Default.Clear, null, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                },
                                textStyle = MaterialTheme.typography.bodySmall,
                                shape = RoundedCornerShape(22.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                                    unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                                )
                            )
                        }
                    }
                },
                navigationIcon = {
                    if (!isTab && route != null) IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
                actions = {
                    if (isTab) IconButton(onClick = onLogout) {
                        Icon(Icons.AutoMirrored.Filled.ExitToApp, stringResource(R.string.logout))
                    }
                }
            )
        },
        bottomBar = {
            if (isTab) NavigationBar {
                tabs.forEach { t ->
                    NavigationBarItem(
                        selected = route == t.route,
                        onClick = { nav.goTab(t.route) },
                        icon = { Icon(t.icon, null) },
                        label = {
                            Text(
                                stringResource(t.label),
                                maxLines = 1,
                                softWrap = false,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    )
                }
            }
        }
    ) { pad ->
        NavHost(nav, startDestination = "discover", modifier = Modifier.padding(pad)) {
            composable("discover") {
                DiscoverScreen(
                    home,
                    onOpenBag = { nav.navigate("detail/$it") },
                    onOpenStore = { nav.navigate("storeDetail/$it") },
                    onPickMap = { nav.navigate("pick") }
                )
            }
            composable("map") {
                MapScreen(
                    home,
                    onOpenBag = { nav.navigate("detail/$it") },
                    onOpenStore = { nav.navigate("storeDetail/$it") },
                    onPickMap = { nav.navigate("pick") }
                )
            }
            composable("orders") {
                OrdersScreen(orders, onOpenStore = { nav.navigate("storeDetail/$it") })
            }
            composable("favorites") {
                FavoritesScreen(onOpenStore = { nav.navigate("storeDetail/$it") })
            }
            composable("profile") { ProfileScreen(onLogout = onLogout) }
            composable("detail/{bagId}") {
                DetailScreen(
                    onGoToOrders = { nav.popBackStack(); nav.goTab("orders") },
                    onOpenStore = { nav.navigate("storeDetail/$it") }
                )
            }
            composable("storeDetail/{storeId}") {
                StoreDetailScreen(onOpenBag = { nav.navigate("detail/$it") })
            }
            composable("pick") {
                PickLocationScreen(initial = homeState.location) { lat, lon ->
                    home.setLocation(lat, lon)
                    nav.popBackStack()
                }
            }
        }
    }
}

// ---------------- Ontdekken ----------------

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DiscoverScreen(vm: HomeViewModel, onOpenBag: (String) -> Unit, onOpenStore: (String) -> Unit, onPickMap: () -> Unit) {
    val s by vm.uiState.collectAsStateWithLifecycle()
    val isSearching = s.searchQuery.isNotBlank()
    var showDietaryFilterSheet by rememberSaveable { mutableStateOf(false) }

    if (showDietaryFilterSheet) {
        ModalBottomSheet(onDismissRequest = { showDietaryFilterSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.dietary_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    if (s.hasDietaryFilterActive) {
                        TextButton(onClick = vm::clearDietaryFilters) {
                            Text(stringResource(R.string.clear_all_filters))
                        }
                    }
                }

                Text(
                    stringResource(R.string.allergens_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    ALLERGENS.forEach { key ->
                        val isSelected = key in s.selectedAllergens
                        FilterChip(
                            selected = isSelected,
                            onClick = { vm.toggleAllergenFilter(key) },
                            label = { Text("Zonder ${stringResource(dietaryRes(key))}") },
                            leadingIcon = if (isSelected) { { Icon(Icons.Default.Check, null, modifier = Modifier.size(16.dp)) } } else null
                        )
                    }
                }

                Text(
                    stringResource(R.string.dietary_prefs_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    DIETARY_PREFS.forEach { key ->
                        val isSelected = key in s.selectedDietary
                        FilterChip(
                            selected = isSelected,
                            onClick = { vm.toggleDietaryFilter(key) },
                            label = { Text(stringResource(dietaryRes(key))) },
                            leadingIcon = if (isSelected) { { Icon(Icons.Default.Check, null, modifier = Modifier.size(16.dp)) } } else null
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))
                Button(onClick = { showDietaryFilterSheet = false }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.confirm))
                }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (!isSearching) {
            Text(
                s.city?.let { stringResource(R.string.near_city, it) } ?: stringResource(R.string.near_unknown),
                style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(16.dp)
            )
            LocationPrompt(s, vm, onPickMap)

            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(s.maxKm == null, { vm.setMaxKm(null) }, { Text(stringResource(R.string.all_distances)) })
                listOf(1, 5, 10).forEach { km ->
                    FilterChip(s.maxKm == km, { vm.setMaxKm(km) }, { Text(stringResource(R.string.km_value, km)) })
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(s.category == null, { vm.setCategory(null) }, { Text(stringResource(R.string.all_categories)) })
                CATEGORIES.forEach { cat ->
                    FilterChip(s.category == cat, { vm.setCategory(cat) }, { Text(stringResource(categoryRes(cat))) })
                }
            }
            Row(
                Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ElevatedFilterChip(
                    selected = s.hasDietaryFilterActive,
                    onClick = { showDietaryFilterSheet = true },
                    label = {
                        Text(
                            if (s.hasDietaryFilterActive)
                                "${stringResource(R.string.dietary_title)} (${s.selectedAllergens.size + s.selectedDietary.size})"
                            else
                                stringResource(R.string.dietary_title)
                        )
                    },
                    leadingIcon = { Icon(Icons.Default.List, null, modifier = Modifier.size(16.dp)) }
                )

                s.selectedAllergens.forEach { key ->
                    InputChip(
                        selected = true,
                        onClick = { vm.toggleAllergenFilter(key) },
                        label = { Text("Zonder ${stringResource(dietaryRes(key))}") },
                        trailingIcon = { Icon(Icons.Default.Clear, null, modifier = Modifier.size(14.dp)) }
                    )
                }
                s.selectedDietary.forEach { key ->
                    InputChip(
                        selected = true,
                        onClick = { vm.toggleDietaryFilter(key) },
                        label = { Text(stringResource(dietaryRes(key))) },
                        trailingIcon = { Icon(Icons.Default.Clear, null, modifier = Modifier.size(14.dp)) }
                    )
                }
                if (s.hasDietaryFilterActive) {
                    TextButton(onClick = vm::clearDietaryFilters) {
                        Text(stringResource(R.string.clear_all_filters), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        } else {
            SecondaryTabRow(selectedTabIndex = s.searchTab.ordinal, modifier = Modifier.fillMaxWidth()) {
                Tab(
                    selected = s.searchTab == SearchTab.PRODUCTS,
                    onClick = { vm.setSearchTab(SearchTab.PRODUCTS) },
                    text = { Text(stringResource(R.string.search_tab_products)) }
                )
                Tab(
                    selected = s.searchTab == SearchTab.MERCHANTS,
                    onClick = { vm.setSearchTab(SearchTab.MERCHANTS) },
                    text = { Text(stringResource(R.string.search_tab_merchants)) }
                )
            }
        }

        s.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) }

        when {
            s.loading || s.locating -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            isSearching && s.searchTab == SearchTab.PRODUCTS -> {
                if (s.items.isEmpty()) {
                    Text(
                        stringResource(R.string.no_product_results, s.searchQuery.trim()),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(16.dp)
                    )
                } else {
                    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(s.items, key = { it.bag.id }) { BagCard(it, onOpenStore = onOpenStore) { onOpenBag(it.bag.id) } }
                    }
                }
            }
            isSearching && s.searchTab == SearchTab.MERCHANTS -> {
                if (s.matchingStores.isEmpty()) {
                    Text(
                        stringResource(R.string.no_merchant_results, s.searchQuery.trim()),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(16.dp)
                    )
                } else {
                    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(s.matchingStores, key = { it.ownerId }) { store ->
                            MerchantSearchCard(store) { onOpenStore(store.ownerId) }
                        }
                    }
                }
            }
            s.hasDietaryFilterActive -> {
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        Text(
                            stringResource(R.string.verified_results_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (s.items.isEmpty()) {
                        item {
                            Text(
                                stringResource(R.string.no_dietary_verified_bags),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.outline,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                        }
                    } else {
                        items(s.items, key = { it.bag.id }) { BagCard(it, onOpenStore = onOpenStore) { onOpenBag(it.bag.id) } }
                    }

                    if (s.unverifiedItems.isNotEmpty()) {
                        item {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                stringResource(R.string.dietary_info_unavailable_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        item {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f))
                            ) {
                                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                                    Text(
                                        stringResource(R.string.dietary_info_unavailable_warning),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        }
                        items(s.unverifiedItems, key = { it.bag.id }) { BagCard(it, onOpenStore = onOpenStore) { onOpenBag(it.bag.id) } }
                    }
                }
            }
            s.items.isEmpty() -> Text(stringResource(R.string.no_bags), modifier = Modifier.padding(16.dp))
            else -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(s.items, key = { it.bag.id }) { BagCard(it, onOpenStore = onOpenStore) { onOpenBag(it.bag.id) } }
            }
        }
    }
}

@Composable
private fun MerchantSearchCard(store: Store, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(store.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    stringResource(categoryRes(store.category)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                if (store.address.isNotBlank()) {
                    Text("${store.address}, ${store.postcode} ${store.city}".trim(',', ' '), style = MaterialTheme.typography.bodySmall)
                }
            }
            Icon(Icons.Default.KeyboardArrowRight, null, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun BagCard(item: BagItem, onOpenStore: ((String) -> Unit)? = null, onClick: () -> Unit) {
    val bag = item.bag
    Card(onClick = onClick, Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Base64Image(bag.photoBase64, Modifier.size(80.dp).clip(RoundedCornerShape(12.dp)), sample = 4)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    bag.storeName,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = if (onOpenStore != null && bag.storeId.isNotBlank()) Modifier.clickable { onOpenStore(bag.storeId) } else Modifier
                )
                Text(bag.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.price_eur, bag.price), fontWeight = FontWeight.Bold)
                    Text(
                        stringResource(R.string.price_eur, bag.originalValue),
                        textDecoration = TextDecoration.LineThrough, color = MaterialTheme.colorScheme.outline
                    )
                }
                Text(stringResource(R.string.pickup_window, bag.pickupStart.dm(), bag.pickupStart.hm(), bag.pickupEnd.hm()), style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.left_count, bag.quantityLeft), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    item.distanceKm?.let {
                        Text(stringResource(R.string.distance_km, it), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

// ---------------- Kaart ----------------

@Composable
fun MapScreen(vm: HomeViewModel, onOpenBag: (String) -> Unit, onOpenStore: (String) -> Unit, onPickMap: () -> Unit) {
    val s by vm.uiState.collectAsStateWithLifecycle()
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val pins = s.items.distinctBy { it.bag.storeId }.map {
        MapPin(it.bag.storeId, it.bag.location.latitude, it.bag.location.longitude, it.bag.storeName)
    }
    val selectedBags = s.items.filter { it.bag.storeId == selected }

    Column(Modifier.fillMaxSize()) {
        LocationPrompt(s, vm, onPickMap)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            OsmMap(Modifier.fillMaxSize(), center = s.location ?: DEFAULT_CENTER, pins = pins, me = s.location, onPinClick = { selected = it })
            if (s.loading || s.locating) CircularProgressIndicator(Modifier.align(Alignment.TopCenter).padding(16.dp))
            if (selectedBags.isNotEmpty()) {
                val storeId = selectedBags.first().bag.storeId
                Card(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            selectedBags.first().bag.storeName,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = if (storeId.isNotBlank()) Modifier.clickable { onOpenStore(storeId) } else Modifier
                        )
                        selectedBags.forEach { item ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(item.bag.title, Modifier.weight(1f))
                                Button(onClick = { onOpenBag(item.bag.id) }) { Text(stringResource(R.string.view)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PickLocationScreen(initial: LatLon?, onPicked: (Double, Double) -> Unit) {
    var lat by rememberSaveable { mutableStateOf<Double?>(null) }
    var lon by rememberSaveable { mutableStateOf<Double?>(null) }
    val pins = if (lat != null && lon != null) listOf(MapPin("pin", lat!!, lon!!, "")) else emptyList()
    Column(Modifier.fillMaxSize()) {
        Text(stringResource(R.string.pick_hint), Modifier.padding(16.dp))
        OsmMap(Modifier.weight(1f).fillMaxWidth(), center = initial ?: DEFAULT_CENTER, pins = pins, onMapTap = { a, b -> lat = a; lon = b })
        Button(
            onClick = { onPicked(lat!!, lon!!) }, enabled = lat != null && lon != null,
            modifier = Modifier.fillMaxWidth().padding(16.dp)
        ) { Text(stringResource(R.string.use_this_location)) }
    }
}

// ---------------- Detail ----------------

@Composable
fun DetailScreen(onGoToOrders: () -> Unit, onOpenStore: (String) -> Unit) {
    val c = LocalContext.current.container
    val vm: DetailViewModel = viewModel(factory = vmFactory { DetailViewModel(c, createSavedStateHandle()) })
    val ui by vm.ui.collectAsStateWithLifecycle()
    val bag = ui.bag

    if (ui.loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    if (bag == null) {
        Text(stringResource(ui.error ?: R.string.bag_not_found), Modifier.padding(16.dp))
        return
    }
    ui.code?.let { code ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.reserved_title)) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.pickup_code_explain))
                    Spacer(Modifier.height(12.dp))
                    Text(code, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
            },
            confirmButton = { TextButton(onClick = { vm.dismissCode(); onGoToOrders() }) { Text(stringResource(R.string.to_orders)) } }
        )
    }
    val soldOut = bag.quantityLeft <= 0
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Base64Image(bag.photoBase64, Modifier.fillMaxWidth().height(220.dp))
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(bag.title, style = MaterialTheme.typography.headlineSmall)
                    Text(
                        bag.storeName,
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = if (bag.storeId.isNotBlank()) Modifier.clickable { onOpenStore(bag.storeId) } else Modifier
                    )
                }
                IconButton(onClick = vm::toggleFavorite) {
                    Icon(
                        if (ui.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        stringResource(R.string.favorite), tint = MaterialTheme.colorScheme.secondary
                    )
                }
            }
            ui.store?.let { Text("${it.address}, ${it.postcode} ${it.city}", style = MaterialTheme.typography.bodyMedium) }
            Text(bag.description)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.price_eur, bag.price), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                Text(
                    stringResource(R.string.price_eur, bag.originalValue),
                    textDecoration = TextDecoration.LineThrough, color = MaterialTheme.colorScheme.outline
                )
            }
            Text(stringResource(R.string.pickup_window, bag.pickupStart.dm(), bag.pickupStart.hm(), bag.pickupEnd.hm()))
            Text(
                if (soldOut) stringResource(R.string.sold_out) else stringResource(R.string.left_count, bag.quantityLeft),
                color = MaterialTheme.colorScheme.secondary
            )
            OsmMap(
                Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(12.dp)),
                center = LatLon(bag.location.latitude, bag.location.longitude), zoom = 16.0,
                pins = listOf(MapPin(bag.storeId, bag.location.latitude, bag.location.longitude, bag.storeName)),
                interactive = false
            )
            if (!soldOut) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.quantity))
                    OutlinedIconButton(onClick = vm::decrease, enabled = ui.quantity > 1) { Icon(Icons.Default.Clear, stringResource(R.string.less)) }
                    Text(ui.quantity.toString(), style = MaterialTheme.typography.titleLarge)
                    OutlinedIconButton(onClick = vm::increase, enabled = ui.quantity < bag.quantityLeft) { Icon(Icons.Default.Add, stringResource(R.string.more)) }
                }
            }
            ui.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
            if (ui.reserving) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            Button(onClick = vm::reserve, enabled = !soldOut && !ui.reserving, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.reserve))
            }
        }
    }
}

// ---------------- Winkel Detail ----------------

@Composable
fun StoreDetailScreen(onOpenBag: (String) -> Unit) {
    val c = LocalContext.current.container
    val vm: StoreDetailViewModel = viewModel(factory = vmFactory { StoreDetailViewModel(c, createSavedStateHandle()) })
    val ui by vm.ui.collectAsStateWithLifecycle()
    val store = ui.store

    if (ui.loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    if (store == null) {
        Text(stringResource(ui.error ?: R.string.store_not_found), Modifier.padding(16.dp))
        return
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(store.name, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text(
                        stringResource(categoryRes(store.category)),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(onClick = vm::toggleFavorite) {
                    Icon(
                        if (ui.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        stringResource(R.string.favorite), tint = MaterialTheme.colorScheme.secondary
                    )
                }
            }

            Text("${store.address}, ${store.postcode} ${store.city}".trim(',', ' '), style = MaterialTheme.typography.bodyLarge)

            OsmMap(
                Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(12.dp)),
                center = LatLon(store.location.latitude, store.location.longitude), zoom = 16.0,
                pins = listOf(MapPin(store.ownerId, store.location.latitude, store.location.longitude, store.name)),
                interactive = false
            )

            // E-mail enkel als de handelaar dat wil (of als er geen telefoonnummer is).
            val visibleEmail = store.visibleEmail
            if (visibleEmail != null || !store.phone.isNullOrBlank()) {
                HorizontalDivider()
                Text(stringResource(R.string.store_contact), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (visibleEmail != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Email, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        Text(visibleEmail, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (!store.phone.isNullOrBlank()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Phone, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        Text(store.phone, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            HorizontalDivider()

            Text(stringResource(R.string.available_bags), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

            if (ui.bags.isEmpty()) {
                Text(stringResource(R.string.no_store_bags), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.outline)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ui.bags.forEach { bag ->
                        BagCard(BagItem(bag, null)) { onOpenBag(bag.id) }
                    }
                }
            }
        }
    }
}

// ---------------- Bestellingen ----------------

@Composable
fun OrdersScreen(vm: OrdersViewModel, onOpenStore: (String) -> Unit) {
    val orders by vm.orders.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val list = orders
    Column(Modifier.fillMaxSize()) {
        error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) }
        when {
            list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            list.isEmpty() -> Text(stringResource(R.string.no_orders), Modifier.padding(16.dp))
            else -> {
                // Actief = gereserveerd en het ophaalvenster is nog niet voorbij; de rest is "vroeger".
                val (active, past) = list.partition { it.status == "reserved" && !it.pickupEnd.isPast() }
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (active.isNotEmpty()) item { Text(stringResource(R.string.active_orders), style = MaterialTheme.typography.titleMedium) }
                    items(active, key = { it.id }) { OrderCard(it, onOpenStore = onOpenStore, onCancel = { vm.cancel(it.id) }) }
                    if (past.isNotEmpty()) {
                        item { Text(stringResource(R.string.order_history), style = MaterialTheme.typography.titleMedium) }
                        item { HistorySummary(past) }
                    }
                    items(past, key = { it.id }) { OrderCard(it, onOpenStore = onOpenStore, onCancel = null) }
                }
            }
        }
    }
}

@Composable
private fun OrderCard(order: CachedReservation, onOpenStore: (String) -> Unit, onCancel: (() -> Unit)?) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                order.storeName,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = if (order.storeId.isNotBlank()) Modifier.clickable { onOpenStore(order.storeId) } else Modifier
            )
            Text("${order.quantity} × ${order.bagTitle}", style = MaterialTheme.typography.titleMedium)
            if (order.createdAt > 0) Text(
                stringResource(R.string.ordered_at, order.createdAt.dm(), order.createdAt.hm()),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline
            )
            // Oudere reservaties hebben nog geen prijs opgeslagen.
            if (order.price > 0) Text(
                stringResource(R.string.order_total, order.price * order.quantity),
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold
            )
            val expired = order.status == "expired" || (order.status == "reserved" && order.pickupEnd.isPast())
            Text(stringResource(R.string.pickup_window, order.pickupStart.dm(), order.pickupStart.hm(), order.pickupEnd.hm()))
            Text(
                stringResource(statusRes(order.status, expired)),
                color = if (expired) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
            )
            if (order.status == "reserved" && !expired) {
                Text(stringResource(R.string.pickup_code_label, order.pickupCode), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            }
            if (onCancel != null && order.status == "reserved" && order.pickupStart > System.currentTimeMillis()) {
                OutlinedButton(onClick = onCancel) { Text(stringResource(R.string.cancel_order)) }
            }
        }
    }
}

/** Korte samenvatting van de historiek: aantal opgehaalde pakketten en wat je bespaarde. */
@Composable
private fun HistorySummary(past: List<CachedReservation>) {
    val collected = past.filter { it.status == "collected" }
    val bags = collected.sumOf { it.quantity }
    val saved = collected.sumOf { (it.originalValue - it.price).coerceAtLeast(0.0) * it.quantity }
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.history_collected, bags), style = MaterialTheme.typography.titleMedium)
            if (saved > 0) Text(stringResource(R.string.history_saved, saved), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

// ---------------- Profiel ----------------

@Composable
fun ProfileScreen(onLogout: () -> Unit) {
    val c = LocalContext.current.container
    val vm: ProfileViewModel = viewModel(factory = vmFactory { ProfileViewModel(c) })
    val ui by vm.ui.collectAsStateWithLifecycle()
    if (ui.loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Default.AccountCircle, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
            Column {
                Text(ui.name.ifBlank { stringResource(R.string.tab_profile) }, style = MaterialTheme.typography.headlineSmall)
                Text(ui.email, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.outline)
            }
        }
        OutlinedTextField(ui.name, vm::onName, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.name)) })
        OutlinedTextField(
            ui.phone, vm::onPhone, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.profile_phone)) },
            supportingText = { Text(stringResource(R.string.profile_phone_hint)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone)
        )
        // E-mail komt van de login en kan hier niet aangepast worden.
        OutlinedTextField(
            ui.email, {}, Modifier.fillMaxWidth(), singleLine = true, enabled = false,
            label = { Text(stringResource(R.string.email)) }
        )
        ui.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        ui.info?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.primary) }
        if (ui.saved) Text(stringResource(R.string.profile_saved), color = MaterialTheme.colorScheme.primary)
        if (ui.saving) CircularProgressIndicator() else Button(onClick = vm::save, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.save))
        }
        HorizontalDivider()
        TextButton(onClick = vm::resetPassword) { Text(stringResource(R.string.change_password)) }
        OutlinedButton(onClick = onLogout, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.logout)) }
    }
}

// ---------------- Favorieten ----------------

@Composable
fun FavoritesScreen(onOpenStore: (String) -> Unit) {
    val c = LocalContext.current.container
    val uid = c.auth.currentUser?.uid.orEmpty()
    val vm: FavoritesViewModel = viewModel(key = "favs-$uid", factory = vmFactory { FavoritesViewModel(c) })
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    if (favorites.isEmpty()) {
        Text(stringResource(R.string.no_favorites), Modifier.padding(16.dp))
    } else {
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(favorites, key = { it.storeId }) { fav -> FavoriteRow(fav, onOpenStore = onOpenStore) { vm.remove(fav.storeId) } }
        }
    }
}

@Composable
private fun FavoriteRow(fav: FavoriteStore, onOpenStore: (String) -> Unit, onRemove: () -> Unit) {
    Card(onClick = { if (fav.storeId.isNotBlank()) onOpenStore(fav.storeId) }, Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(fav.name, style = MaterialTheme.typography.titleMedium)
                if (fav.address.isNotBlank()) Text(fav.address, style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = onRemove) {
                Icon(Icons.Default.Favorite, stringResource(R.string.remove_favorite), tint = MaterialTheme.colorScheme.secondary)
            }
        }
    }
}
