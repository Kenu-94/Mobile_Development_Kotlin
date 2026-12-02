package be.reststop

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import be.reststop.data.*
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

//LocationProvider: haalt d elcoatie op
//AppContainer : maakt alle diensten dat nodig is
// de repositries hiervan verbind de app met firebase, room en nominatim

//deze voleldige bestand, doet d emeeste belangerijke dingen die locatioe van de gebruiker/winkel ophalen, vebrindingen met de database, datacloud en lokale room db, en ook mogelijkheid om addressen opteaoeken via retrofit om nominatim (via coordinatien, reverse geococing)

/** (Nominatim-voorwaarden: een identificeerbare User-Agent). */
//kenuja is de contact persoon, voor als user agent voor Nominatim server
const val USER_AGENT = "Reststop/1.0 (Android studentenproject; contact: kenuja.satheeskumar@student.ap.be)"

//classe om de hudige locatie optehalen, de context is voor dus de situatie nu en de loactie nu
class LocationProvider(private val ctx: Context) {

    /** Welke locatietoestemming de gebruiker gaf: precies (FINE), benaderend (COARSE) of geen. */
    enum class Access { FINE, COARSE, NONE }

    fun access(): Access {
        fun granted(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
        return when {
            granted(Manifest.permission.ACCESS_FINE_LOCATION) -> Access.FINE
            // Vanaf Android 12 kan de gebruiker enkel "benaderende locatie" geven: dan is alleen COARSE toegestaan.
            granted(Manifest.permission.ACCESS_COARSE_LOCATION) -> Access.COARSE
            else -> Access.NONE
        }
    }

    // Precieze toestemming -> GPS (hoge nauwkeurigheid). Enkel benaderend -> netwerk/wifi (ongeveer 100 m tot 3 km).
    private fun priorityFor(access: Access) =
        if (access == Access.FINE) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY

    /**
     * Controleert of de locatievoorziening van het toestel (GPS/netwerk) aanstaat.
     * null = alles in orde (of we kunnen het niet nagaan). Anders een exception waarmee de UI
     * het systeemvenster "Locatie aanzetten?" kan tonen, zodat de gebruiker niet zelf naar de instellingen moet.
     */
    suspend fun settingsProblem(): ResolvableApiException? {
        val access = access()
        if (access == Access.NONE) return null
        val request = LocationRequest.Builder(priorityFor(access), 10_000L).build()
        val settings = LocationSettingsRequest.Builder().addLocationRequest(request).setAlwaysShow(true).build()
        return try {
            LocationServices.getSettingsClient(ctx).checkLocationSettings(settings).await()
            null
        } catch (e: ResolvableApiException) {
            e
        } catch (e: Exception) {
            null // niet op te lossen via een venster: gewoon proberen de locatie op te halen
        }
    }

    //vraagt huidige locatie op en geeft terug een LatLon (?als er geen is is het gwn null)
    //de permissie wordt in access() zelf gecontroleerd, daarom mag de lint-waarschuwing weg
    @SuppressLint("MissingPermission")
    suspend fun current(): LatLon? {
        val access = access()
        // Geen enkele toestemming (FINE of COARSE)? Dan niets ophalen i.p.v. een SecurityException.
        if (access == Access.NONE) return null
        //een locatie klant maken waar de app de locatie van het apparaat zal ophalen via de context weeral
        val client = LocationServices.getFusedLocationProviderClient(ctx)
        val request = CurrentLocationRequest.Builder()
            .setPriority(priorityFor(access))
            .setMaxUpdateAgeMillis(60_000L) // een recente locatie (max 1 min oud) is goed genoeg
            .setDurationMillis(15_000L)     // niet eindeloos wachten
            .build()
        //nu wordt de locatie van nu opgehaald, lukt dat niet dan de laatst gekende locatie
        val loc = client.getCurrentLocation(request, null).await()
            ?: client.lastLocation.await()
            // Enkel benaderend en nog steeds niets? Nog eens proberen met de zuinigste (netwerk)modus.
            ?: if (access == Access.COARSE) client.getCurrentLocation(Priority.PRIORITY_LOW_POWER, null).await() else null
        //gevonden locatie wordt dan een latlon object
        return loc?.let { LatLon(it.latitude, it.longitude) }
    }
}

// simpele dependency-container, geen Hilt nodig
//deze container gaat alle belangeirjke obejcten en
// , dependenene van de app aanmaken en beschikbaar stellen
//ook hier maakt die gebruik van de context




class AppContainer(val appContext: Context) {
    //we halen de firebase authneticatie object om te registeren, inloggen en uitloggen
    val auth: FirebaseAuth = FirebaseAuth.getInstance()
    //hetzelfde maar van firestore cloud zodat we hierin alles gaan opslaan
    val firestore: FirebaseFirestore = FirebaseFirestore.getInstance()
    //om lokaal gegevens bij de gebruikers te kunnen oplsaan,
    // halen we de lokale room db op (gebruik maken van de current context)
   val room: AppDatabase = AppDatabase.get(appContext)
//een authentiatierepository aanmaken door de firestore en firebase mee te gebruiken
    //hier zal dus de logica zijn van het gebruikersbeheer
    val authRepo = AuthRepository(auth, firestore)
    //een reporitoy voor data maken (met hulp van de firestore cloud)
    //hier gaan de gegevns (winkels, pakketen en reservaties)
    // beheerd worden dat firestore opgeslagen heeft
    val data = DataRepository(firestore)
    //die locationproivder klas van hierboven, maken we een object van
    //zo kan de volledige app weten wat de hudige locatie is van de gebruiker
    val locations = LocationProvider(appContext)
//http client maken om aanvragen te sturen naar externe servers,
// we passen die eerst aan voordat we die maken











    private val http = OkHttpClient.Builder()
        //een interceptor die elke http aanvraag kan aanpassen voordat die verstruurd wordt
        .addInterceptor { chain ->
            //og aanvrag , voegt daar de user agent toe (kenuja) en stuurt de aangepaste versie naar d eserver
            //zo wordt de app met de identifictia van onze app meegestuurd
            chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build())
        }.build()

    //een retrofit config maken voor die nominatim api, de results gaat naar onze interface
    private val nominatim: NominatimApi = Retrofit.Builder()
        //adress instellen van de nomniaitm api, dus alle api aanvragen komt van hier
        //dit is de openstreetmap, gwn een map zoals google map
        .baseUrl("https://nominatim.openstreetmap.org/")
        //de cliente dat we eerder hadden gemaakt wordt nu gekopeld aan retrofit
        //de user agent (kenuja) wordt automatishce toegevoegd ana de aanvrag dan
        .client(http)
        //gwn josn converter toevoegen die de json results van nominatim kan omzetten naar kotlin objecten
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        //en gemaakt maar wordt gemaakt als een class van ons dat we hebben gemaakt, zodat die dan ook die methodes dat we hebben gemakat gebruiken
        .create(NominatimApi::class.java)

    //we maken hier een address repostiroy aan die 2 dingens geeft
    //toegang tot die room db (dao) , hier worden er gecachte addressen opegslaan en kunenn we het ophaeln enz en ook toevoegen
    //er wordt ook toegang tot die nominatim api geven, zodat we nieuwe aadressen kunnen krijgen
    val addresses = AddressRepository(room.addressDao(), nominatim)
}
