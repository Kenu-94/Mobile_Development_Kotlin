# ProGuard / R8-regels voor Reststop (gebruikt bij de release-build, zie app/build.gradle.kts).

# Debug-info behouden zodat crashrapporten leesbare regelnummers hebben.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Annotaties en generieke types zijn nodig voor Firestore, Gson en Retrofit (reflectie).
-keepattributes Signature,*Annotation*,InnerClasses,EnclosingMethod,Exceptions

# ---- Firestore-modellen ----
# toObject()/toObjects() lezen de velden via reflectie: namen en no-arg constructors moeten blijven.
-keep class be.reststop.data.Store { *; }
-keep class be.reststop.data.Bag { *; }
-keep class be.reststop.data.Reservation { *; }
-keep class be.reststop.data.UserProfile { *; }

# ---- Nominatim (Retrofit + Gson) ----
# Gson koppelt JSON-sleutels aan veldnamen (bv. house_number); niet hernoemen.
-keep class be.reststop.data.NominatimResponse { *; }
-keep class be.reststop.data.NominatimAddress { *; }
-keep class be.reststop.data.NominatimPlace { *; }
# De Retrofit-interface wordt via een dynamische proxy aangemaakt.
-keep,allowobfuscation interface be.reststop.data.NominatimApi
-keepclassmembers interface be.reststop.data.NominatimApi { *; }

# Retrofit gebruikt kotlin.coroutines.Continuation en Response als generiek type bij suspend-functies.
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-dontwarn retrofit2.**
-dontwarn okhttp3.**
-dontwarn okio.**

# ---- Room ----
# Room genereert zijn eigen code (KSP); entiteiten en DAO's behouden voor de zekerheid.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }

# ---- OSMDroid ----
-keep class org.osmdroid.** { *; }
-dontwarn org.osmdroid.**
