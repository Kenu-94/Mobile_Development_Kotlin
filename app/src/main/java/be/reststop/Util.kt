package be.reststop

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import be.reststop.data.Bag
import be.reststop.data.QuantityBelowReservedException
import be.reststop.data.Reservation
import be.reststop.data.SoldOutException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale

// middleen dat hergebuikbaar zijn wordne hier verzameld omt egebruiken bij eht app
//zoals locaties en categiers,
// omzetten naar tekst,
// we gaan vanuit heir de appcontainer en activity ophalen wnr nodig
//tijdstippe
//viewmodels makeen
//fouten in tekst



//een data class waar de geografische coordinatin wordne bij gehouden,
// lat is de breedtegraad en lon de lengtegraad,
// zo kunenn we makkelijk ene cloatie doorgeven aan een obejct
data class LatLon(val lat: Double, val lon: Double)

/** Antwerpen, als er nog geen locatie is. */
//dat zijn de coorrdinatien van antwerpen, voor als de gebruiker geen locatie instelt
val DEFAULT_CENTER = LatLon(51.2194, 4.4025)
//lisjt van categories dat de winkels kunnen gebruiken
val CATEGORIES = listOf("bakery", "supermarket", "restaurant", "other")

val ALLERGENS = listOf(
    "gluten", "crustaceans", "eggs", "fish", "peanuts",
    "soy", "milk", "nuts", "celery", "mustard",
    "sesame", "sulfites", "lupin", "molluscs"
)

val DIETARY_PREFS = listOf(
    "vegan", "vegetarian", "halal", "kosher", "alcohol_free",
    "salty", "sweet", "spicy"
)

@StringRes
fun dietaryRes(key: String): Int = when (key) {
    "gluten" -> R.string.allergen_gluten
    "crustaceans" -> R.string.allergen_crustaceans
    "eggs" -> R.string.allergen_eggs
    "fish" -> R.string.allergen_fish
    "peanuts" -> R.string.allergen_peanuts
    "soy" -> R.string.allergen_soy
    "milk" -> R.string.allergen_milk
    "nuts" -> R.string.allergen_nuts
    "celery" -> R.string.allergen_celery
    "mustard" -> R.string.allergen_mustard
    "sesame" -> R.string.allergen_sesame
    "sulfites" -> R.string.allergen_sulfites
    "lupin" -> R.string.allergen_lupin
    "molluscs" -> R.string.allergen_molluscs
    "vegan" -> R.string.diet_vegan
    "vegetarian" -> R.string.diet_vegetarian
    "halal" -> R.string.diet_halal
    "kosher" -> R.string.diet_kosher
    "alcohol_free" -> R.string.diet_alcohol_free
    "salty" -> R.string.feature_salty
    "sweet" -> R.string.feature_sweet
    "spicy" -> R.string.feature_spicy
    else -> R.string.cat_other
}

@StringRes
fun categoryRes(key: String): Int = when (key) {
    "bakery" -> R.string.cat_bakery
    "supermarket" -> R.string.cat_supermarket
    "restaurant" -> R.string.cat_restaurant
    else -> R.string.cat_other
}

//hetzelfde als hierboven maar voor de status van een reservatie, opgehaald, geannuleerd, gereserveerd
@StringRes
fun statusRes(key: String, expired: Boolean = false): Int = when {
    key == "collected" -> R.string.status_collected
    key == "cancelled" -> R.string.status_cancelled
    // automatisch geannuleerd omdat het ophaalvenster voorbij is en het pakket niet opgehaald werd
    // (of nog "reserved" maar al voorbij, tot de annulering in Firestore staat)
    key == "expired" || expired -> R.string.status_expired
    else -> R.string.status_reserved
}
//vanuit de current context wordt de appcontainer gebruikt dat in de tresstop)app gemaakt werd
//zodat de rest van de app die firebase , room enz kan gebruiken
val Context.container: AppContainer get() = (applicationContext as ReststopApp).container

//methode dat de activiteit van een context zoekt, null als het neit lukt
fun Context.findActivity(): Activity? {
    //we beginnen bij deze context van nu
    var c = this
    //zoekt zolang de context een contextwrapper is,
    while (c is ContextWrapper) {
        //als de gevonde gegeven een activity is, dan is het gevonden
        if (c is Activity) return c
        //als het geen activity is, dus else gaat die verder kijken bij het volgend econtext in onze context
        c = c.baseContext
    }
    return null

    //want sommige andorid functionaliteint hebben een activity nodig, en bij jetpakc compose heb je soms alleen een context en soms heb je dus die activity nodig dus je moet het zelf gaan zoeken
}

//een functie maken bij fireback timestamp, gwn firebase tijftip converteren naar tekst
//todat zorgt gwn dat het omgezet wordt naar java date
fun Timestamp.hm(): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(toDate())
//zelfde maar dan voor long (tijstip in ms)
fun Long.hm(): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(java.util.Date(this))
//datum (dag/maand) bij een tijdstip, zodat het ophaalvenster ook de dag toont
fun Timestamp.dm(): String = SimpleDateFormat("EEE d/MM", Locale.getDefault()).format(toDate())
fun Long.dm(): String = SimpleDateFormat("EEE d/MM", Locale.getDefault()).format(java.util.Date(this))
//is het ophaalvenster voorbij?
fun Timestamp.isPast(): Boolean = toDate().time < System.currentTimeMillis()
fun Long.isPast(): Boolean = this < System.currentTimeMillis()
//gereserveerd, maar het ophaalvenster is voorbij zonder dat het pakket opgehaald werd -> moet geannuleerd worden
fun Reservation.isOverdue(): Boolean = status == "reserved" && pickupEnd.isPast()
//pakket staat nog online, maar het ophaalvenster is voorbij -> moet offline
fun Bag.isOverdue(): Boolean = active && pickupEnd.isPast()
//geeft meteen en daarna elke minuut een signaal, zodat we verlopen reservaties ook opmerken terwijl een scherm openstaat
fun minuteTicker(): Flow<Unit> = flow {
    while (true) {
        emit(Unit)
        delay(60_000L)
    }
}
//zodat de app de tijdstippen juist op een uniforme manier tonen

// Maakt een ViewModelProvider.Factory zonder boilerplate.
//G functie om die viewmodel factory te maken, VM is de type viewmodel dat we willen maken
inline fun <reified VM : ViewModel> vmFactory(crossinline build: CreationExtras.() -> VM) =
    //factory maken die de build functie uitvoert zodat die het viewmodel kan maken
    viewModelFactory { initializer { this.build() } }
//zodat we niet teleksn dezelfe code moeten doen om een viewmodel te maken

//Zet een exception om naar een duidelijke, vertaalbare foutmelding (A3, G1).
@StringRes

fun Throwable.toMessageRes(): Int = when {
    //
    this is SoldOutException || cause is SoldOutException -> R.string.err_sold_out
    this is QuantityBelowReservedException || cause is QuantityBelowReservedException -> R.string.err_qty_below_reserved
    this is FirebaseNetworkException || this is IOException -> R.string.err_network
    this is FirebaseAuthUserCollisionException -> R.string.err_email_in_use
    this is FirebaseAuthWeakPasswordException -> R.string.err_weak_password
    this is FirebaseAuthInvalidUserException || this is FirebaseAuthInvalidCredentialsException ->
        R.string.err_wrong_credentials
    this is FirebaseFirestoreException && code == FirebaseFirestoreException.Code.UNAVAILABLE ->
        R.string.err_network
    else -> R.string.err_generic
}
