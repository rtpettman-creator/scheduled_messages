package org.fossify.messages.autoreply

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.suspendCancellableCoroutine
import org.fossify.messages.scheduled.data.AppDatabase
import org.fossify.messages.scheduled.data.SavedPlace
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Where you are, for location auto-replies: the phone's location, whether that's Home, and a
 * name for the place: the business from Google Places when an API key is set, otherwise
 * the street address from the phone's geocoder.
 */
object Whereabouts {
    private const val PREFS = "whereabouts"
    private const val KEY_HOME_LAT = "home_lat"
    private const val KEY_HOME_LNG = "home_lng"
    private const val KEY_API = "places_api_key"

    /** Within this many meters of Home counts as home. */
    const val HOME_RADIUS_M = 150f

    /** Places further than this from you aren't "where you are". */
    private const val NEARBY_RADIUS_M = 80.0

    /**
     * Small things inside or beside a business that aren't worth naming. Only Places "Table A"
     * types are allowed in this filter; anything else makes the request fail.
     */
    private val SKIP_TYPES = setOf(
        "atm", "parking", "bus_stop", "bus_station", "transit_station", "electric_vehicle_charging_station",
    )

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hasLocationPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Replies are sent while the app is closed, so the location must be allowed "all the time". */
    fun hasBackgroundPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun apiKey(context: Context): String = prefs(context).getString(KEY_API, "").orEmpty()

    fun setApiKey(context: Context, key: String) = prefs(context).edit { putString(KEY_API, key.trim()) }

    fun home(context: Context): Location? {
        val p = prefs(context)
        if (!p.contains(KEY_HOME_LAT)) return null
        return Location("home").apply {
            latitude = p.getFloat(KEY_HOME_LAT, 0f).toDouble()
            longitude = p.getFloat(KEY_HOME_LNG, 0f).toDouble()
        }
    }

    fun setHome(context: Context, at: Location?) = prefs(context).edit {
        if (at == null) {
            remove(KEY_HOME_LAT); remove(KEY_HOME_LNG)
        } else {
            // Float keeps about 1 m of precision here, plenty for a 150 m circle.
            putFloat(KEY_HOME_LAT, at.latitude.toFloat()); putFloat(KEY_HOME_LNG, at.longitude.toFloat())
        }
    }

    fun isHome(context: Context, at: Location): Boolean = home(context)?.let { at.distanceTo(it) <= HOME_RADIUS_M } ?: false

    /** A fresh location fix, or the last known one if a fix can't be had within 30 seconds. */
    @SuppressLint("MissingPermission") // checked by hasLocationPermission()
    suspend fun currentLocation(context: Context): Location? {
        if (!hasLocationPermission(context)) return null
        val client = LocationServices.getFusedLocationProviderClient(context)
        val cancel = CancellationTokenSource()
        val fresh = try {
            withTimeoutOrNull(30_000) { client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cancel.token).awaitOrNull() }
        } finally {
            cancel.cancel()
        }
        return fresh ?: client.lastLocation.awaitOrNull()
    }

    /**
     * What to call where you are: one of your own saved places, else the place from
     * OpenStreetMap, else from Google Places (when a key is set), else "near 123 Main St".
     * Null when nothing at all can be worked out. Blocking network. [lastSource] says which
     * one answered.
     */
    fun describe(context: Context, at: Location): String? {
        lastError = null
        savedPlace(context, at)?.let { lastSource = "My places"; return it.name }
        openStreetMapPlace(at)?.let { lastSource = "OpenStreetMap"; return it }
        apiKey(context).takeIf { it.isNotBlank() }?.let { nearbyBusiness(it, at) }?.let { lastSource = "Google Maps"; return it }
        address(context, at)?.let { lastSource = "street address"; return "near $it" }
        lastSource = null
        return null
    }

    fun distanceTo(at: Location, p: SavedPlace): Float =
        FloatArray(1).also { Location.distanceBetween(at.latitude, at.longitude, p.latitude, p.longitude, it) }[0]

    /** The saved place whose circle you're in; the smallest circle wins (an office inside the church). */
    fun savedPlace(context: Context, at: Location): SavedPlace? = try {
        AppDatabase.get(context).dao().savedPlacesSync()
            .filter { distanceTo(at, it) <= it.radiusM }
            .minByOrNull { it.radiusM }
    } catch (e: Exception) {
        null
    }

    /** The nearest saved place and how far away it is, for tuning radii in the "Where am I?" test. */
    fun nearestSaved(context: Context, at: Location): Pair<SavedPlace, Float>? = try {
        AppDatabase.get(context).dao().savedPlacesSync().map { it to distanceTo(at, it) }.minByOrNull { it.second }
    } catch (e: Exception) {
        null
    }

    /** Which lookup answered the last [describe], for the "Where am I?" test. */
    @Volatile var lastSource: String? = null

    /** Tags that make a mapped thing a place worth naming. */
    private const val PLACE_KEYS = "shop|amenity|leisure|tourism|office|craft|healthcare|club|sport"

    /** Street furniture and the like that sit in or beside a place but aren't "where you are". */
    private val OSM_SKIP = setOf(
        "parking", "parking_space", "parking_entrance", "bicycle_parking", "motorcycle_parking", "bench",
        "waste_basket", "waste_disposal", "recycling", "atm", "vending_machine", "toilets", "post_box",
        "telephone", "drinking_water", "charging_station", "shelter", "fountain", "bicycle_rental",
        "letter_box", "parcel_locker", "clock", "smoking_area",
    )

    /**
     * The place you're inside, from OpenStreetMap via Overpass (free, no key): the smallest
     * named shop/church/park/etc. outline containing you, else the nearest named point within
     * 40 m. Big stores and churches are usually mapped as outlines; small shops often as points.
     */
    private fun openStreetMapPlace(at: Location): String? = try {
        val lat = "%.6f".format(Locale.US, at.latitude)
        val lon = "%.6f".format(Locale.US, at.longitude)
        val query = """
            [out:json][timeout:20];
            is_in($lat,$lon)->.a;
            (way(pivot.a)[name][~"^($PLACE_KEYS)$"~"."];
             relation(pivot.a)[name][~"^($PLACE_KEYS)$"~"."];);
            out tags bb;
            node(around:40,$lat,$lon)[name][~"^($PLACE_KEYS)$"~"."];
            out;
        """.trimIndent()
        val conn = (URL("https://overpass-api.de/api/interpreter").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 25_000
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            // Overpass asks clients to identify themselves; keep it generic.
            setRequestProperty("User-Agent", "ScheduledMessages-Android/1.0")
        }
        conn.outputStream.use { it.write(("data=" + java.net.URLEncoder.encode(query, "UTF-8")).toByteArray()) }
        if (conn.responseCode != 200) throw IllegalStateException("OpenStreetMap: HTTP ${conn.responseCode}")
        val elements = Json.parseToJsonElement(conn.inputStream.bufferedReader().readText()).jsonObject["elements"]?.jsonArray
        elements?.let { pickOsm(it.map { e -> e.jsonObject }, at) }
    } catch (e: Exception) {
        lastError = e.message
        null
    }

    private fun pickOsm(elements: List<JsonObject>, at: Location): String? {
        fun tags(e: JsonObject) = e["tags"]?.jsonObject
        fun str(o: JsonObject?, k: String) = o?.get(k)?.jsonPrimitive?.content
        fun skip(t: JsonObject?) = t == null || str(t, "amenity") in OSM_SKIP
        fun num(o: JsonObject?, k: String) = o?.get(k)?.jsonPrimitive?.doubleOrNull

        // Outlines you're inside: smallest bounding box wins (a store inside a mall beats the mall).
        val outline = elements.filter { it["type"]?.jsonPrimitive?.content != "node" && !skip(tags(it)) }
            .mapNotNull { e ->
                val b = e["bounds"]?.jsonObject
                val area = ((num(b, "maxlat") ?: return@mapNotNull null) - (num(b, "minlat") ?: return@mapNotNull null)) *
                    ((num(b, "maxlon") ?: return@mapNotNull null) - (num(b, "minlon") ?: return@mapNotNull null))
                str(tags(e), "name")?.let { it to area }
            }
            .minByOrNull { it.second }?.first
        if (outline != null) return outline

        // Otherwise the nearest named point.
        return elements.filter { it["type"]?.jsonPrimitive?.content == "node" && !skip(tags(it)) }
            .mapNotNull { e ->
                val name = str(tags(e), "name") ?: return@mapNotNull null
                val lat = num(e, "lat") ?: return@mapNotNull null
                val lon = num(e, "lon") ?: return@mapNotNull null
                name to FloatArray(1).also { Location.distanceBetween(at.latitude, at.longitude, lat, lon, it) }[0]
            }
            .minByOrNull { it.second }?.first
    }

    /** The business you're at, via Google Places (New) Nearby Search ranked by distance. */
    private fun nearbyBusiness(apiKey: String, at: Location): String? = try {
        val body = buildJsonObject {
            put("maxResultCount", 10)
            put("rankPreference", "DISTANCE")
            putJsonObject("locationRestriction") {
                putJsonObject("circle") {
                    putJsonObject("center") {
                        put("latitude", at.latitude)
                        put("longitude", at.longitude)
                    }
                    put("radius", NEARBY_RADIUS_M)
                }
            }
            put("excludedPrimaryTypes", buildJsonArray { SKIP_TYPES.forEach { add(JsonPrimitive(it)) } })
        }.toString()
        val conn = (URL("https://places.googleapis.com/v1/places:searchNearby").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 15_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("X-Goog-Api-Key", apiKey)
            setRequestProperty("X-Goog-FieldMask", "places.displayName,places.location,places.viewport,places.primaryType")
        }
        conn.outputStream.use { it.write(body.toByteArray()) }
        if (conn.responseCode != 200) {
            throw IllegalStateException(conn.errorStream?.bufferedReader()?.readText()?.take(300) ?: "HTTP ${conn.responseCode}")
        }
        val json = Json.parseToJsonElement(conn.inputStream.bufferedReader().readText()).jsonObject
        pickPlace(json, at)
    } catch (e: Exception) {
        lastError = e.message
        null
    }

    /** Last Places error, shown by the "Where am I?" test. */
    @Volatile var lastError: String? = null

    /**
     * Prefers a place whose map outline contains you, the smallest one (so a store inside a
     * mall beats the mall); otherwise the nearest within 60 m.
     */
    private fun pickPlace(json: JsonObject, at: Location): String? {
        data class Candidate(val name: String, val distance: Float, val area: Double?)

        val places = json["places"]?.jsonArray ?: return null
        val candidates = places.mapNotNull { el ->
            val p = el.jsonObject
            val name = p["displayName"]?.jsonObject?.get("text")?.jsonPrimitive?.content ?: return@mapNotNull null
            val loc = p["location"]?.jsonObject
            val lat = loc?.get("latitude")?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            val lng = loc["longitude"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            val distance = FloatArray(1).also { Location.distanceBetween(at.latitude, at.longitude, lat, lng, it) }[0]
            val area = p["viewport"]?.jsonObject?.let { vp ->
                val low = vp["low"]?.jsonObject
                val high = vp["high"]?.jsonObject
                val lowLat = low?.get("latitude")?.jsonPrimitive?.doubleOrNull
                val lowLng = low?.get("longitude")?.jsonPrimitive?.doubleOrNull
                val highLat = high?.get("latitude")?.jsonPrimitive?.doubleOrNull
                val highLng = high?.get("longitude")?.jsonPrimitive?.doubleOrNull
                if (lowLat == null || lowLng == null || highLat == null || highLng == null) return@let null
                val inside = at.latitude in lowLat..highLat && at.longitude in lowLng..highLng
                if (inside) (highLat - lowLat) * (highLng - lowLng) else null
            }
            Candidate(name, distance, area)
        }
        return candidates.filter { it.area != null }.minByOrNull { it.area!! }?.name
            ?: candidates.filter { it.distance <= 60f }.minByOrNull { it.distance }?.name
    }

    /** "123 Main St, Boise" from the phone's own geocoder (free, no key). */
    @Suppress("DEPRECATION") // the callback version needs API 33; this runs on a worker thread
    private fun address(context: Context, at: Location): String? = try {
        if (!Geocoder.isPresent()) null
        else Geocoder(context, Locale.getDefault()).getFromLocation(at.latitude, at.longitude, 1)?.firstOrNull()?.let { a ->
            val street = listOfNotNull(a.subThoroughfare, a.thoroughfare).joinToString(" ").ifBlank { null }
            listOfNotNull(street, a.locality).joinToString(", ").ifBlank { a.getAddressLine(0) }
        }
    } catch (e: Exception) {
        null
    }

    private suspend fun <T> Task<T>.awaitOrNull(): T? = suspendCancellableCoroutine { cont ->
        addOnCompleteListener { t -> cont.resume(if (t.isSuccessful) t.result else null) }
    }
}
