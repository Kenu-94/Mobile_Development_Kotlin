package be.reststop.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import be.reststop.LocationProvider
import be.reststop.R
import be.reststop.container
import be.reststop.findActivity
import com.google.android.gms.common.api.ResolvableApiException
import kotlinx.coroutines.launch


 //Vraagt pas na uitleg en een actie van de gebruiker om de locatie (K1).
 //Gevallen: precies, benaderend, geweigerd, definitief geweigerd (knop naar instellingen).

@Composable
fun LocationPrompt(state: HomeUiState, vm: HomeViewModel, onPickOnMap: () -> Unit) {
    val context = LocalContext.current
    val locations = context.container.locations
    val scope = rememberCoroutineScope()
    var denied by rememberSaveable { mutableStateOf(false) }
    var permanent by rememberSaveable { mutableStateOf(false) }
    var approximate by rememberSaveable { mutableStateOf(false) }
    // Toestemming is er, maar de locatievoorziening van het toestel staat uit.
    var locationOff by rememberSaveable { mutableStateOf(false) }
    // Venster om de locatie aan te zetten, zodat dit niet manueel in de instellingen moet.
    var pendingFix by remember { mutableStateOf<ResolvableApiException?>(null) }

    // Systeemvenster "Locatie aanzetten?" (Google Play services). OK -> meteen de locatie ophalen.
    val settingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            locationOff = false
            vm.fetchLocation()
        } else {
            locationOff = true
        }
    }

    fun showFix(fix: ResolvableApiException) {
        try {
            settingsLauncher.launch(IntentSenderRequest.Builder(fix.resolution).build())
        } catch (e: Exception) {
            locationOff = true
        }
    }

    // Controleert eerst of de locatie van het toestel aanstaat en haalt dan de locatie op.
    // askToEnable = true enkel na een actie van de gebruiker (K1): dan tonen we meteen het venster.
    fun startLocating(askToEnable: Boolean) {
        approximate = locations.access() == LocationProvider.Access.COARSE
        scope.launch {
            val problem = locations.settingsProblem()
            when {
                problem == null -> { locationOff = false; vm.fetchLocation() }
                askToEnable -> showFix(problem)
                else -> { pendingFix = problem; locationOff = true }
            }
        }
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        // Zowel precieze (FINE) als enkel benaderende (COARSE) toestemming is goed genoeg.
        val fine = result[Manifest.permission.ACCESS_FINE_LOCATION] == true
        val coarse = result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (fine || coarse) {
            denied = false; permanent = false
            startLocating(askToEnable = true)
        } else {
            denied = true
            val activity = context.findActivity()
            permanent = activity != null &&
                !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.ACCESS_FINE_LOCATION) &&
                !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.ACCESS_COARSE_LOCATION)
        }
    }

    // Is de toestemming (precies of benaderend) al eerder gegeven? Dan zonder vragen de locatie ophalen.
    LaunchedEffect(Unit) {
        if (locations.access() != LocationProvider.Access.NONE && state.location == null) {
            startLocating(askToEnable = false)
        }
    }

    val request = {
        if (locations.access() != LocationProvider.Access.NONE) {
            // Toestemming is er al: enkel nog de locatie van het toestel (laten) aanzetten.
            val fix = pendingFix
            if (fix != null) { pendingFix = null; showFix(fix) } else startLocating(askToEnable = true)
        } else {
            launcher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }

    if (state.location != null) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically
        ) {
            // Enkel benaderende locatie gegeven: even melden dat afstanden minder nauwkeurig zijn.
            if (approximate) Text(
                stringResource(R.string.location_approximate), Modifier.weight(1f).padding(start = 8.dp),
                style = MaterialTheme.typography.bodySmall
            )
            TextButton(onClick = onPickOnMap) { Text(stringResource(R.string.change_location)) }
        }
        return
    }

    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.location_explain))
            if (approximate) Text(stringResource(R.string.location_approximate))
            if (locationOff) Text(stringResource(R.string.location_off), color = MaterialTheme.colorScheme.error)
            if (denied) Text(
                stringResource(if (permanent) R.string.location_denied_permanent else R.string.location_denied),
                color = MaterialTheme.colorScheme.error
            )
            if (state.locating) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (permanent) {
                        Button(onClick = {
                            context.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                            )
                        }) { Text(stringResource(R.string.open_settings)) }
                    } else {
                        Button(onClick = { request() }) {
                            Text(stringResource(if (locationOff) R.string.turn_on_location else R.string.allow_location))
                        }
                    }
                    OutlinedButton(onClick = onPickOnMap) { Text(stringResource(R.string.pick_on_map)) }
                }
            }
        }
    }
}
