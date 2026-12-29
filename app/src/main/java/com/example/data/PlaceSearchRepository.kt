package com.example.data

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.coroutines.resume

data class ResolvedPlace(
    val name: String,
    val address: String,
    val latitude: Double,
    val longitude: Double
)

/**
 * Free, key-less place search powered by OpenStreetMap Nominatim with Android Geocoder fallback.
 */
class PlaceSearchRepository(private val context: Context) {

    private val userAgent: String
        get() = "QuietZoneAndroid/1.0 (${context.packageName})"

    suspend fun search(query: String): List<PlaceSuggestion> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return@withContext emptyList()

        val nominatimResults = queryNominatim(trimmed)
        if (nominatimResults.isNotEmpty()) return@withContext nominatimResults

        // Fallback to Android Geocoder when Nominatim is unavailable or rate-limited
        geocodeQuery(trimmed)
    }

    suspend fun resolveSuggestion(suggestion: PlaceSuggestion): ResolvedPlace {
        return ResolvedPlace(
            name = suggestion.primaryText,
            address = suggestion.secondaryText.ifBlank { suggestion.primaryText },
            latitude = suggestion.latitude,
            longitude = suggestion.longitude
        )
    }

    suspend fun reverseGeocode(latitude: Double, longitude: Double): String = withContext(Dispatchers.IO) {
        val nominatimAddress = reverseNominatim(latitude, longitude)
        if (!nominatimAddress.isNullOrBlank()) return@withContext nominatimAddress

        if (!Geocoder.isPresent()) {
            return@withContext String.format(Locale.US, "%.4f, %.4f", latitude, longitude)
        }
        val geocoder = Geocoder(context, Locale.getDefault())
        val address = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    geocoder.getFromLocation(latitude, longitude, 1, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            if (cont.isActive) cont.resume(addresses.firstOrNull())
                        }

                        override fun onError(errorMessage: String?) {
                            if (cont.isActive) cont.resume(null)
                        }
                    })
                }
            } else {
                @Suppress("DEPRECATION")
                geocoder.getFromLocation(latitude, longitude, 1)?.firstOrNull()
            }
        }.getOrNull()

        address?.getAddressLine(0)
            ?: address?.featureName
            ?: String.format(Locale.US, "%.4f, %.4f", latitude, longitude)
    }

    private fun queryNominatim(query: String): List<PlaceSuggestion> {
        return runCatching {
            val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
            val url = URL("https://nominatim.openstreetmap.org/search?format=jsonv2&limit=5&addressdetails=1&q=$encoded")
            val body = httpGet(url) ?: return@runCatching emptyList()
            val array = JSONArray(body)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val lat = obj.optString("lat").toDoubleOrNull() ?: continue
                    val lon = obj.optString("lon").toDoubleOrNull() ?: continue
                    val displayName = obj.optString("display_name").ifBlank { query }
                    val name = obj.optString("name").ifBlank {
                        displayName.substringBefore(",").trim()
                    }
                    val placeId = obj.optString("place_id").ifBlank { "osm_${i}_${lat}_${lon}" }
                    add(
                        PlaceSuggestion(
                            id = placeId,
                            primaryText = name,
                            secondaryText = displayName,
                            latitude = lat,
                            longitude = lon
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun reverseNominatim(latitude: Double, longitude: Double): String? {
        return runCatching {
            val url = URL(
                String.format(
                    Locale.US,
                    "https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=%.6f&lon=%.6f",
                    latitude,
                    longitude
                )
            )
            val body = httpGet(url) ?: return@runCatching null
            val obj = JSONObject(body)
            obj.optString("display_name").takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun httpGet(url: URL): String? {
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5000
            readTimeout = 5000
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Accept", "application/json")
        }
        return try {
            if (connection.responseCode in 200..299) {
                connection.inputStream.bufferedReader().use { it.readText() }
            } else {
                null
            }
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun geocodeQuery(query: String): List<PlaceSuggestion> {
        if (!Geocoder.isPresent()) return emptyList()
        val geocoder = Geocoder(context, Locale.getDefault())
        val results = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    geocoder.getFromLocationName(query, 5, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            if (cont.isActive) cont.resume(addresses)
                        }

                        override fun onError(errorMessage: String?) {
                            if (cont.isActive) cont.resume(emptyList())
                        }
                    })
                }
            } else {
                @Suppress("DEPRECATION")
                geocoder.getFromLocationName(query, 5).orEmpty()
            }
        }.getOrDefault(emptyList())

        return results.mapIndexed { idx, addr ->
            val primary = addr.featureName ?: addr.locality ?: query
            val secondary = addr.getAddressLine(0) ?: listOfNotNull(
                addr.locality,
                addr.adminArea,
                addr.countryName
            ).joinToString(", ")
            PlaceSuggestion(
                id = "geo_${idx}_${addr.latitude}_${addr.longitude}",
                primaryText = primary,
                secondaryText = secondary,
                latitude = addr.latitude,
                longitude = addr.longitude
            )
        }
    }
}
