package be.reststop.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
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
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import be.reststop.*
import be.reststop.R
import be.reststop.data.Reservation
import be.reststop.data.UserProfile

private data class MerchantTab(val route: String, @StringRes val label: Int, val icon: ImageVector)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MerchantApp(onLogout: () -> Unit) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val tabs = listOf(
        MerchantTab("bags", R.string.tab_my_bags, Icons.AutoMirrored.Filled.List),
        MerchantTab("store", R.string.tab_my_store, Icons.Default.Home)
    )
    val isTab = tabs.any { it.route == route }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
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
        NavHost(nav, startDestination = "bags", modifier = Modifier.padding(pad)) {
            composable("bags") {
                MyBagsScreen(
                    onNewBag = { nav.navigate("newbag") },
                    onEditBag = { nav.navigate("editbag/$it") },
                    onOpenBag = { nav.navigate("bagdetail/$it") },
                    onGoToStore = { nav.goTab("store") }
                )
            }
            composable("bagdetail/{bagId}") {
                MerchantBagDetailScreen(onEditBag = { nav.navigate("editbag/$it") })
            }
            composable("store") { StoreScreen() }
            composable("newbag") { NewBagScreen(bagId = null, onSaved = { nav.popBackStack() }) }
            composable("editbag/{bagId}") { entry ->
                NewBagScreen(bagId = entry.arguments?.getString("bagId"), onSaved = { nav.popBackStack() })
            }
        }
    }
}

// ---------------- Mijn winkel ----------------

@Composable
fun StoreScreen() {
    val c = LocalContext.current.container
    val vm: StoreViewModel = viewModel(factory = vmFactory { StoreViewModel(c) })
    val ui by vm.ui.collectAsStateWithLifecycle()
    if (ui.loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    // Winkel bestaat al en we zijn niet aan het bewerken: overzicht tonen.
    if (ui.hasStore && !ui.editing) {
        StoreOverview(ui, onEdit = vm::startEdit, onDelete = vm::delete)
        return
    }
    val pins = if (ui.lat != null && ui.lon != null) listOf(MapPin("store", ui.lat!!, ui.lon!!, ui.name)) else emptyList()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(ui.name, vm::onName, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.store_name)) })
        Text(stringResource(R.string.category))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScrollCompat()) {
            CATEGORIES.forEach { cat ->
                FilterChip(ui.category == cat, { vm.onCategory(cat) }, { Text(stringResource(categoryRes(cat))) })
            }
        }
        Text(stringResource(R.string.store_pick_hint))
        OsmMap(
            Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(12.dp)),
            center = if (ui.lat != null && ui.lon != null) LatLon(ui.lat!!, ui.lon!!) else DEFAULT_CENTER,
            pins = pins, onMapTap = vm::onPin
        )
        if (ui.geocoding) LinearProgressIndicator(Modifier.fillMaxWidth())
        OutlinedTextField(ui.street, vm::onStreet, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.street)) })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(ui.postcode, vm::onPostcode, Modifier.weight(1f), singleLine = true, label = { Text(stringResource(R.string.postcode)) })
            OutlinedTextField(ui.city, vm::onCity, Modifier.weight(2f), singleLine = true, label = { Text(stringResource(R.string.city)) })
        }
        // Getypt adres opzoeken en de pin op de kaart verplaatsen (pin zetten is niet verplicht).
        OutlinedButton(onClick = vm::findAddressOnMap, enabled = !ui.geocoding && !ui.saving, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.find_address_on_map))
        }
        Text(stringResource(R.string.store_contact), style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            ui.phone, vm::onPhone, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.store_phone)) },
            supportingText = { Text(stringResource(R.string.store_phone_hint)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone)
        )
        // E-mailadres komt van de login; de handelaar kiest of klanten het zien.
        OutlinedTextField(
            ui.email, vm::onEmail, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.store_email)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email)
        )
        val phoneGiven = ui.phone.isNotBlank()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.show_email_to_customers), Modifier.weight(1f))
            // Zonder telefoonnummer staat de schakelaar vast op "aan".
            Switch(checked = ui.showEmail || !phoneGiven, onCheckedChange = vm::onShowEmail, enabled = phoneGiven)
        }
        if (!phoneGiven) Text(
            stringResource(R.string.email_always_visible), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline
        )
        ui.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        if (ui.saving) {
            CircularProgressIndicator()
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Bij een bestaande winkel kan je het bewerken annuleren.
                if (ui.hasStore) OutlinedButton(onClick = vm::cancelEdit, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.cancel))
                }
                Button(onClick = vm::save, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.save)) }
            }
        }
    }
}

/** Overzicht van de opgeslagen winkel: naam groot, adres klein, potlood en vuilbak. */
@Composable
private fun StoreOverview(ui: StoreUiState, onEdit: () -> Unit, onDelete: () -> Unit) {
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.delete_store_title)) },
            text = { Text(stringResource(R.string.delete_store_text)) },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDelete() }) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (ui.saved) Text(stringResource(R.string.store_saved), color = MaterialTheme.colorScheme.primary)
        Card(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(ui.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(stringResource(categoryRes(ui.category)), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Text(
                        listOf(ui.street, listOf(ui.postcode, ui.city).filter { it.isNotBlank() }.joinToString(" "))
                            .filter { it.isNotBlank() }.joinToString(", "),
                        style = MaterialTheme.typography.bodySmall
                    )
                    // Contactgegevens zoals de klant ze ziet
                    if (ui.phone.isNotBlank()) Text(stringResource(R.string.contact_phone, ui.phone), style = MaterialTheme.typography.bodySmall)
                    if (ui.email.isNotBlank()) Text(
                        stringResource(
                            if (ui.showEmail || ui.phone.isBlank()) R.string.contact_email_visible else R.string.contact_email_hidden,
                            ui.email
                        ),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                IconButton(onClick = onEdit, enabled = !ui.deleting) {
                    Icon(Icons.Default.Edit, stringResource(R.string.edit_store))
                }
                IconButton(onClick = { confirmDelete = true }, enabled = !ui.deleting) {
                    Icon(Icons.Default.Delete, stringResource(R.string.delete_store_title), tint = MaterialTheme.colorScheme.error)
                }
            }
        }
        if (ui.deleting) LinearProgressIndicator(Modifier.fillMaxWidth())
        ui.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        if (ui.lat != null && ui.lon != null) {
            OsmMap(
                Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(12.dp)),
                center = LatLon(ui.lat, ui.lon), zoom = 16.0,
                pins = listOf(MapPin("store", ui.lat, ui.lon, ui.name)), interactive = false
            )
        }
    }
}

@Composable
private fun Modifier.horizontalScrollCompat(): Modifier =
    this.then(Modifier.horizontalScroll(rememberScrollState()))

// ---------------- Mijn pakketten ----------------

@Composable
fun MyBagsScreen(onNewBag: () -> Unit, onEditBag: (String) -> Unit, onOpenBag: (String) -> Unit, onGoToStore: () -> Unit) {
    val c = LocalContext.current.container
    val vm: MyBagsViewModel = viewModel(factory = vmFactory { MyBagsViewModel(c) })
    val ui by vm.ui.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.refreshStore() }

    var codeFor by rememberSaveable { mutableStateOf<String?>(null) }
    var code by rememberSaveable { mutableStateOf("") }
    val pending: Reservation? = ui.items.flatMap { it.reservations }.firstOrNull { it.id == codeFor }
    if (pending != null) {
        AlertDialog(
            onDismissRequest = { codeFor = null; code = "" },
            title = { Text(stringResource(R.string.check_code_title)) },
            text = {
                OutlinedTextField(code, { code = it.uppercase().take(6) }, singleLine = true, label = { Text(stringResource(R.string.pickup_code)) })
            },
            confirmButton = {
                TextButton(onClick = { vm.collect(pending, code); codeFor = null; code = "" }) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = { TextButton(onClick = { codeFor = null; code = "" }) { Text(stringResource(R.string.cancel)) } }
        )
    }

    Column(Modifier.fillMaxSize()) {
        if (!ui.hasStore && !ui.loading) {
            Card(Modifier.fillMaxWidth().padding(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.create_store_first))
                    Button(onClick = onGoToStore) { Text(stringResource(R.string.go_to_store)) }
                }
            }
        }
        ui.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) }
        Button(onClick = onNewBag, enabled = ui.hasStore, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Text(stringResource(R.string.new_bag))
        }
        when {
            ui.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            ui.items.isEmpty() -> Text(stringResource(R.string.no_own_bags), Modifier.padding(16.dp))
            else -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(ui.items, key = { it.bag.id }) { item ->
                    val bag = item.bag
                    val live = item.reservations.filter { it.status != "cancelled" }
                    // Klikbaar: opent het detail met alle reservaties en de gegevens van de klanten.
                    Card(onClick = { onOpenBag(bag.id) }, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Base64Image(bag.photoBase64, Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)), sample = 4)
                                Column(Modifier.weight(1f)) {
                                    Text(bag.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    Text(stringResource(R.string.pickup_window, bag.pickupStart.dm(), bag.pickupStart.hm(), bag.pickupEnd.hm()), style = MaterialTheme.typography.bodySmall)
                                    Text(stringResource(R.string.stock, bag.quantityLeft, bag.quantityTotal), style = MaterialTheme.typography.bodySmall)
                                    Text(stringResource(R.string.reservation_count, live.size), color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
                                }
                                IconButton(onClick = { onEditBag(bag.id) }) {
                                    Icon(Icons.Default.Edit, stringResource(R.string.edit_bag))
                                }
                                val expired = bag.pickupEnd.isPast()
                                // Afgerond = alles verkocht en geen openstaande reservaties meer (alles opgehaald/geannuleerd).
                                val openReservations = item.reservations.any { it.status == "reserved" && !it.pickupEnd.isPast() }
                                val finished = bag.quantityLeft <= 0 && !openReservations
                                if (expired) {
                                    // Ophaalvenster voorbij: niet meer online te zetten (klanten zien het niet meer).
                                    Text(
                                        stringResource(R.string.bag_expired), color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                } else if (finished) {
                                    // Niets meer te doen voor dit pakket: geen online/offline-knop meer.
                                    Text(
                                        stringResource(R.string.bag_finished), color = MaterialTheme.colorScheme.primary,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                } else {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Switch(bag.active, { vm.setActive(bag, it) })
                                        Text(stringResource(if (bag.active) R.string.online else R.string.offline), style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                            live.forEach { r ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    val resExpired = r.status == "expired" || r.isOverdue()
                                    Text("${r.quantity}× · ${stringResource(statusRes(r.status, resExpired))}", Modifier.weight(1f))
                                    if (r.status == "reserved" && !resExpired) TextButton(onClick = { codeFor = r.id }) { Text(stringResource(R.string.mark_collected)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------- Pakketdetail (handelaar) ----------------

@Composable
fun MerchantBagDetailScreen(onEditBag: (String) -> Unit) {
    val c = LocalContext.current.container
    val vm: MerchantBagDetailViewModel = viewModel(factory = vmFactory { MerchantBagDetailViewModel(c, createSavedStateHandle()) })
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

    var codeFor by rememberSaveable { mutableStateOf<String?>(null) }
    var code by rememberSaveable { mutableStateOf("") }
    val pending = ui.reservations.firstOrNull { it.id == codeFor }
    if (pending != null) {
        AlertDialog(
            onDismissRequest = { codeFor = null; code = "" },
            title = { Text(stringResource(R.string.check_code_title)) },
            text = {
                OutlinedTextField(code, { code = it.uppercase().take(6) }, singleLine = true, label = { Text(stringResource(R.string.pickup_code)) })
            },
            confirmButton = {
                TextButton(onClick = { vm.collect(pending, code); codeFor = null; code = "" }) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = { TextButton(onClick = { codeFor = null; code = "" }) { Text(stringResource(R.string.cancel)) } }
        )
    }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Base64Image(bag.photoBase64, Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(12.dp)))
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(bag.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.pickup_window, bag.pickupStart.dm(), bag.pickupStart.hm(), bag.pickupEnd.hm()))
                    Text(stringResource(R.string.price_eur, bag.price), fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.stock, bag.quantityLeft, bag.quantityTotal), style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = { onEditBag(bag.id) }) { Icon(Icons.Default.Edit, stringResource(R.string.edit_bag)) }
            }
        }
        if (bag.description.isNotBlank()) item { Text(bag.description, style = MaterialTheme.typography.bodyMedium) }
        ui.error?.let { err -> item { Text(stringResource(err), color = MaterialTheme.colorScheme.error) } }
        item {
            HorizontalDivider()
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.reservations_title, ui.reservations.size), style = MaterialTheme.typography.titleMedium)
        }
        if (ui.reservations.isEmpty()) {
            item { Text(stringResource(R.string.no_reservations), color = MaterialTheme.colorScheme.outline) }
        }
        items(ui.reservations, key = { it.id }) { r ->
            ReservationCard(r, ui.customers[r.customerId], onCollect = { codeFor = r.id })
        }
    }
}

/** Eén reservatie met de gegevens van de klant (naam, e-mail, telefoon). */
@Composable
private fun ReservationCard(r: Reservation, customer: UserProfile?, onCollect: () -> Unit) {
    val expired = r.status == "expired" || r.isOverdue()
    val open = r.status == "reserved" && !expired
    Card(
        Modifier.fillMaxWidth(),
        colors = if (open) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer) else CardDefaults.cardColors()
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Person, null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    customer?.name?.ifBlank { null } ?: stringResource(R.string.unknown_customer),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)
                )
                Text("${r.quantity}×", style = MaterialTheme.typography.titleMedium)
            }
            customer?.email?.takeIf { it.isNotBlank() }?.let {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Email, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.outline)
                    Text(it, style = MaterialTheme.typography.bodyMedium)
                }
            }
            customer?.phone?.takeIf { it.isNotBlank() }?.let {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Phone, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.outline)
                    Text(it, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Text(
                stringResource(R.string.reserved_at, r.createdAt.dm(), r.createdAt.hm()),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(statusRes(r.status, expired)), Modifier.weight(1f),
                    color = if (expired) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
                )
                if (open) Button(onClick = onCollect) { Text(stringResource(R.string.mark_collected)) }
            }
        }
    }
}

// ---------------- Pakket aanmaken ----------------

@Composable
fun NewBagScreen(bagId: String?, onSaved: () -> Unit) {
    val context = LocalContext.current
    val c = context.container
    val vm: NewBagViewModel = viewModel(factory = vmFactory { NewBagViewModel(c, bagId) })
    val ui by vm.ui.collectAsStateWithLifecycle()
    var title by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var price by rememberSaveable { mutableStateOf("") }
    var original by rememberSaveable { mutableStateOf("") }
    var qty by rememberSaveable { mutableStateOf("1") }
    var startMin by rememberSaveable { mutableIntStateOf(17 * 60) }
    var endMin by rememberSaveable { mutableIntStateOf(18 * 60) }
    var dayMillis by rememberSaveable { mutableLongStateOf(startOfDay(System.currentTimeMillis())) }
    var hasDietaryInfo by rememberSaveable { mutableStateOf(false) }
    var selectedAllergens by rememberSaveable { mutableStateOf(setOf<String>()) }
    var selectedDietaryPrefs by rememberSaveable { mutableStateOf(setOf<String>()) }
    var filled by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(ui.initial) {
        val f = ui.initial
        if (f != null && !filled) {
            title = f.title; description = f.description; price = f.price; original = f.original
            qty = f.qty; startMin = f.startMin; endMin = f.endMin; dayMillis = f.dayMillis
            hasDietaryInfo = f.hasDietaryInfo
            selectedAllergens = f.allergens
            selectedDietaryPrefs = f.dietaryPrefs
            filled = true
        }
    }
    if (ui.loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }

    LaunchedEffect(ui.saved) { if (ui.saved) onSaved() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(vm::onPhoto) }
    fun pickTime(current: Int, onPicked: (Int) -> Unit) {
        TimePickerDialog(context, { _, h, m -> onPicked(h * 60 + m) }, current / 60, current % 60, true).show()
    }
    fun fmt(min: Int) = String.format(java.util.Locale.getDefault(), "%02d:%02d", min / 60, min % 60)
    fun pickDate() {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = dayMillis }
        DatePickerDialog(
            context, { _, y, m, d ->
                dayMillis = java.util.Calendar.getInstance().apply { clear(); set(y, m, d) }.timeInMillis
            },
            cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH), cal.get(java.util.Calendar.DAY_OF_MONTH)
        ).apply { datePicker.minDate = startOfDay(System.currentTimeMillis()) }.show()
    }

    @OptIn(ExperimentalLayoutApi::class)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.bag_title)) })
        OutlinedTextField(description, { description = it }, Modifier.fillMaxWidth(), minLines = 3, label = { Text(stringResource(R.string.bag_description)) })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                price, { price = it }, Modifier.weight(1f), singleLine = true, label = { Text(stringResource(R.string.bag_price)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            )
            OutlinedTextField(
                original, { original = it }, Modifier.weight(1f), singleLine = true, label = { Text(stringResource(R.string.bag_original)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            )
        }
        OutlinedTextField(
            qty, { qty = it.filter(Char::isDigit) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.bag_quantity)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
        )
        OutlinedButton(onClick = { pickDate() }, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.pickup_day, dayMillis.dm()))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { pickTime(startMin) { startMin = it } }, Modifier.weight(1f)) { Text(stringResource(R.string.from_time, fmt(startMin))) }
            OutlinedButton(onClick = { pickTime(endMin) { endMin = it } }, Modifier.weight(1f)) { Text(stringResource(R.string.until_time, fmt(endMin))) }
        }

        HorizontalDivider()
        Text(stringResource(R.string.dietary_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.dietary_ask_merchant), style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = hasDietaryInfo,
                onClick = { hasDietaryInfo = true },
                label = { Text(stringResource(R.string.yes_option)) }
            )
            FilterChip(
                selected = !hasDietaryInfo,
                onClick = { hasDietaryInfo = false },
                label = { Text(stringResource(R.string.no_option)) }
            )
        }

        if (hasDietaryInfo) {
            Text(stringResource(R.string.allergens_merchant_hint), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                ALLERGENS.forEach { key ->
                    val isChecked = key in selectedAllergens
                    FilterChip(
                        selected = isChecked,
                        onClick = {
                            selectedAllergens = if (isChecked) selectedAllergens - key else selectedAllergens + key
                        },
                        label = { Text(stringResource(dietaryRes(key))) },
                        leadingIcon = if (isChecked) { { Icon(Icons.Default.Check, null, modifier = Modifier.size(16.dp)) } } else null
                    )
                }
            }

            Text(stringResource(R.string.dietary_merchant_hint), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                DIETARY_PREFS.forEach { key ->
                    val isChecked = key in selectedDietaryPrefs
                    FilterChip(
                        selected = isChecked,
                        onClick = {
                            selectedDietaryPrefs = if (isChecked) selectedDietaryPrefs - key else selectedDietaryPrefs + key
                        },
                        label = { Text(stringResource(dietaryRes(key))) },
                        leadingIcon = if (isChecked) { { Icon(Icons.Default.Check, null, modifier = Modifier.size(16.dp)) } } else null
                    )
                }
            }
        }

        if (ui.photoBase64.isNotEmpty()) Base64Image(ui.photoBase64, Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(12.dp)))
        if (ui.photoLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
        OutlinedButton(
            onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            enabled = !ui.photoLoading, modifier = Modifier.fillMaxWidth()
        ) { Text(stringResource(if (ui.photoBase64.isEmpty()) R.string.add_photo else R.string.change_photo)) }
        ui.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        if (ui.saving) {
            CircularProgressIndicator()
        } else {
            Button(
                onClick = {
                    vm.save(
                        title, description, price, original, qty, dayMillis, startMin, endMin,
                        hasDietaryInfo, selectedAllergens, selectedDietaryPrefs
                    )
                },
                enabled = !ui.photoLoading, modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(if (vm.isEdit) R.string.save_bag else R.string.publish_bag)) }
        }
    }
}

/** Middernacht van de dag van [millis]. */
private fun startOfDay(millis: Long): Long = java.util.Calendar.getInstance().apply {
    timeInMillis = millis
    set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
    set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
}.timeInMillis
